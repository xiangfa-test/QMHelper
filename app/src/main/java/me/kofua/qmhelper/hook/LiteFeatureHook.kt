package me.kofua.qmhelper.hook

import android.app.Activity
import android.view.View
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.host.*
import me.kofua.qmhelper.setting.HotfixGate
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.HookEnv
import me.kofua.qmhelper.utils.hookAfterAllConstructors
import me.kofua.qmhelper.utils.sPrefs
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

internal class LiteFeatureHook(private val target: LiteTarget, private val info: HookInfo) :
    BaseHook(target.id.name) {

    private fun enabled(): Boolean = !HotfixGate.blocked && MiMusicHost.active() && sPrefs.getBoolean(target.key, target.enabledByDefault)

    override fun install(host: HostApi) {
        if (target.action == LiteAction.VIEW) {
            val owner = info.liteViews[target.id] ?: return missing()
            val type = host.clazz(ClassLocator(owner)) ?: return missing()
            if (type.name != target.owner || !View::class.java.isAssignableFrom(type)) return missing()
            // 只处理 QQMusicLite 的专用推广控件，避免对全局 View.setVisibility 挂钩。
            if (type.hookAfterAllConstructors { call ->
                    val view = call.thisObject as? View ?: return@hookAfterAllConstructors
                    if (view.javaClass === type && enabled()) hideOnBind(view)
                }.isEmpty()) failed("无法挂接 $feature")
            return
        }
        val spec = info.featureMethods[target.id] ?: return missing()
        if (!target.accepts(spec)) return missing()
        val method = host.featureMethod(target.id, info.featureMethods) ?: return missing()
        if (method.declaringClass.name != target.owner || method.returnType.name != target.returnType) return missing()
        val ok = when (target.action) {
            LiteAction.SETTINGS -> return installSettings(host, method)
            LiteAction.PAUSE -> host.hookBefore(method) { LitePlaylist.release(it.thisObject) }
            LiteAction.RESUME -> host.hookAfter(method) { call ->
                if (!MiMusicHost.active() || HotfixGate.blocked || !MiMusicHost.canRestorePlaylist()) return@hookAfter
                val request = sPrefs.getBoolean(target.key, target.enabledByDefault)
                if (!request && !ModuleDiagnostics.isRecording()) return@hookAfter
                val fragment = call.thisObject ?: return@hookAfter
                val activity = fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
                if (activity != null) LitePlaylist.request(fragment, activity, request)
                else ModuleDiagnostics.result(feature, "NO_ACTIVITY", true)
            }
            LiteAction.COLD -> {
                // 保留宿主自己的无广告分支，确保通知启动完成。
                val disabled = method.returnType.enumConstants?.singleOrNull {
                    (it as? Enum<*>)?.name == "DISABLE_AMS_CLOSE"
                } ?: return missing()
                host.hookAfter(method) { call ->
                    if (enabled() && (call.result as? Enum<*>)?.name == "ENABLE") {
                        call.result = disabled
                        ModuleDiagnostics.result(feature, "DISABLED_SPLASH")
                    }
                }
            }
            LiteAction.VOID, LiteAction.BOOLEAN -> host.hookBefore(method) { call ->
                if (!enabled()) return@hookBefore
                call.result = if (target.action == LiteAction.BOOLEAN) false else null
                ModuleDiagnostics.result(feature, "SUPPRESSED")
            }
            LiteAction.VIEW -> return
        }
        if (!ok) failed("无法挂接 $feature")
    }

    private fun missing() = HookReporter.noteMiss(HookStatus.METADATA_INCOMPLETE, feature)

    private fun installSettings(host: HostApi, title: Method) {
        if (target.id != liteSettingsTarget.id || Modifier.isStatic(title.modifiers)) return missing()
        val spec = info.featureMethods[liteSettingsRow.id]
        val row = spec?.takeIf(liteSettingsRow::accepts)?.let {
            host.featureMethod(liteSettingsRow.id, info.featureMethods)
        }
        if (row == null || row.declaringClass.name != liteSettingsRow.owner ||
            row.returnType != Void.TYPE || !Modifier.isStatic(row.modifiers) ||
            row.parameterTypes[4] != title.parameterTypes[1] || !row.parameterTypes[3].isInterface) {
            return HookReporter.noteMiss(HookStatus.METADATA_INCOMPLETE, liteSettingsRow.method)
        }
        // Kotlin 来自宿主类加载器。回调只读取当前 Activity 的弱引用，不跨页面持有窗口。
        val callback = row.parameterTypes[3]
        val unit = host.clazz(ClassLocator("kotlin.Unit"))?.getField("INSTANCE")?.get(null) ?: return missing()
        val click = Proxy.newProxyInstance(callback.classLoader, arrayOf(callback)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    HookEnv.currentActivity?.let(MiMusicHost::openSettings)
                    unit
                }
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "QMHelper.LiteSettings"
                else -> null
            }
        }
        if (!host.hookAfter(title) { call ->
                if (!isLiteSettingsPageCall(call.args[2]) || !MiMusicHost.active()) return@hookAfter
                val fragment = call.thisObject ?: return@hookAfter
                val activity = fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
                val label = MiMusicHost.settingsLabel(activity) ?: return@hookAfter
                // 与宿主「音效设置」同一组件，默认图标参数的掩码为 4。
                row.invoke(null, label, "", null, click, call.args[1], 0, 4)
                ModuleDiagnostics.result("liteSettings", "INSERTED")
            }) failed("无法挂接 ${target.method}")
    }

    private val bound = java.util.WeakHashMap<View, Boolean>()

    private fun hideOnBind(view: View) {
        // 多个构造器可能委托至同一实例。只装一次监听，不持有页面引用。
        if (bound.put(view, true) != null) return
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (v.visibility == View.VISIBLE && enabled()) hide(v)
            }
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        view.addOnLayoutChangeListener { item, _, _, _, _, _, _, _, _ ->
            if (item.visibility == View.VISIBLE && enabled()) hide(item)
        }
        hide(view)
    }

    private fun hide(view: View) {
        view.visibility = View.GONE
        ModuleDiagnostics.result(feature, "HIDDEN")
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden(feature, view)
    }
}

// 4.51 页面根 Column 以 0 调用标题。标题独立重组会置位 1，预览则置位 6。
// 在后两种情况下输出兄弟节点会破坏 Compose 的组结构。
internal fun isLiteSettingsPageCall(changed: Any?) = changed == 0
