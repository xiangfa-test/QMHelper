package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.View
import me.kofua.qmhelper.R
import me.kofua.qmhelper.from
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.setting.ModuleConsent
import me.kofua.qmhelper.setting.Setting
import me.kofua.qmhelper.utils.*

/** Injects the module entry and applies the user's more-page visibility policy. */
internal class MoreSettingsHook(
    private val classLoader: ClassLoader,
    private val info: me.kofua.qmhelper.data.HookInfo,
    private val moreItems: () -> Set<String>,
    private val openSettings: (HostApi, Activity) -> Boolean,
) {
    fun install(host: HostApi, model: me.kofua.qmhelper.data.Setting, hidden: () -> Set<String>): Int =
        installEntry(host, model, hidden) + hideDrawerShortcuts(host) + hookKolEntry(host)

    

    internal fun installEntry(
        host: HostApi, model: me.kofua.qmhelper.data.Setting, hidden: (() -> Set<String>)? = null,
    ): Int {
        val drawerPack = model.drawerSettingPack
        val drawerClass = drawerPack.clazz.name.from(classLoader) ?: run {
            Log.w("设置入口：未定位到「更多」设置包")
            return 0
        }

        val settingsField = host.locator.field(drawerClass, "settings") ?: return 0
        val settingClass = model.clazz.from(classLoader) ?: return 0
        val titleName = model.title.name.ifEmpty { "titleText" }
        val titleField = settingClass.findFieldOrNull(titleName)
        if (hidden != null && titleField != null) MorePlaceholder.install(titleField, info.moreSettingsAdapter)
        val entryTitle = string(R.string.app_name)
        val cache = MoreDrawerCache(entryTitle, { row ->
            if (row != null && titleField?.declaringClass?.isInstance(row) == true) {
                titleField.get(row) as? String
            } else {
                row?.getObjectFieldOrNull(titleName) as? String
            }
        }) {
            Setting.button(entryTitle) { view ->
                val activity = view?.context?.findActivity() ?: HookEnv.currentActivity
                if (activity == null) {
                    if (hidden != null) BannerTips.error(R.string.jump_failed)
                } else if (hidden == null) {
                    ModuleConsent.showRequired(activity)
                } else {
                    openSettings(host, activity)
                }
            }.toHostEntry(settingClass, model.with).also {
                if (it == null) Log.w("设置入口：构造宿主 Setting 失败（builder 方法不可用）")
            }
        }

        fun injectDrawerEntry(target: Any?, notify: Boolean) {
            if (target == null || target.javaClass != drawerClass) return
            @Suppress("UNCHECKED_CAST")
            try {
                val settings = settingsField.get(target) as? MutableList<Any?> ?: return
                val recording = hidden != null && ModuleDiagnostics.isRecording()
                val started = if (recording) SystemClock.elapsedRealtimeNanos() else 0L
                val update = cache.apply(settings, hidden?.invoke().orEmpty())
                if (update.addedEntry) Log.done("设置入口：已插入「$entryTitle」（当前 ${settings.size} 条）")
                if (update.changed && notify) notifyDrawerChanged(target)
                if (recording) {
                    val elapsedUs = (SystemClock.elapsedRealtimeNanos() - started) / 1_000L
                    ModuleDiagnostics.event("moreSettings", "rows=${settings.size} changed=${update.changed}" +
                        " cacheHit=${update.cacheHit} durationUs=$elapsedUs")
                }
            } catch (error: Exception) {
                Log.e("设置入口：注入失败 ${error.message}")
                Log.e(error)
            }
        }

        var count = 0
        // The recycler reads this same list before rendering. It already knows when to refresh.
        val updatesOnRead = host.hookAfter(drawerListTarget(model.baseSettingPack.clazz.name)) { call ->
            injectDrawerEntry(call.thisObject, notify = false)
        }
        if (updatesOnRead) count++
        if (drawerPack.refresh.name.isNotEmpty()) {
            val refresh = host.methodOf(drawerClass, drawerPack.refresh)
            if (host.hookAfter(refresh) { call ->
                    injectDrawerEntry(call.thisObject, notify = !updatesOnRead)
                }) count++
        }
        return count
    }

    private fun Context.findActivity(): Activity? {
        var context = this
        while (context is ContextWrapper) {
            if (context is Activity) return context
            val base = context.baseContext ?: return null
            if (base === context) return null
            context = base
        }
        return null
    }

    private fun drawerShortcutTarget(host: HostApi) =
        info.hostClasses["topEntranceView"]?.from(classLoader)
            ?.let { findMethodExactOrNull(it, "setData", List::class.java) }

    internal fun hasDrawerShortcutTarget(host: HostApi) = drawerShortcutTarget(host) != null

    internal fun hasDrawerListTarget(host: HostApi): Boolean {
        val pack = info.setting.drawerSettingPack
        val drawer = pack.clazz.from(classLoader) ?: return false
        if (host.locator.field(drawer, "settings") == null) return false
        return (pack.refresh.name.isNotEmpty() && host.methodOf(drawer, pack.refresh) != null) ||
            drawerListTarget(info.setting.baseSettingPack.clazz.name) != null
    }

    private fun drawerListTarget(baseClassName: String) = (baseClassName.ifEmpty {
        info.hostClasses["baseSettingPackage"].orEmpty()
    }).from(classLoader)?.declaredMethods?.filter {
        it.parameterCount == 0 && !java.lang.reflect.Modifier.isAbstract(it.modifiers) &&
            List::class.java.isAssignableFrom(it.returnType)
    }?.let { getters -> getters.firstOrNull { it.name == "getSettings" } ?: getters.singleOrNull() }

    private fun hideDrawerShortcuts(host: HostApi): Int {
        val hiddenViews = java.util.WeakHashMap<View, Int>()
        val setData = drawerShortcutTarget(host) ?: return 0
        return if (host.hookBefore(setData) { param ->
                val view = param.thisObject as? View ?: return@hookBefore
                val entries = param.args.getOrNull(0) as? List<*> ?: return@hookBefore
                val hidden = moreItems()
                if (entries.isEmpty() || (hiddenViews[view] == null && hidden.none { it.startsWith("top:") })) return@hookBefore
                val visible = entries.filterNot { entry ->
                    val title = entry?.getObjectFieldOrNull("title") as? String
                    title != null && "top:$title" in hidden
                }
                if (visible.size != entries.size) param.args[0] = visible
                if (entries.isNotEmpty() && visible.isEmpty()) {
                    hiddenViews.putIfAbsent(view, view.visibility)
                    view.visibility = View.GONE
                    if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("settingEntries", view)
                } else if (visible.isNotEmpty()) {
                    hiddenViews.remove(view)?.let { view.visibility = it }
                }
            }
        ) 1 else 0
    }

    private fun notifyDrawerChanged(target: Any) {
        handler.post {
            runCatching { target.callMethod("notifyEvent", 0) }
                .onFailure { Log.step("设置入口：触发刷新失败 ${it.message}") }
        }
    }

    private fun hookKolEntry(host: HostApi): Int {
        val pack = info.setting.drawerSettingPack
        if (pack.initKolEnter.name.isEmpty()) return 0
        val owner = pack.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, pack.initKolEnter)) { call ->
                if ("创作者中心" in moreItems()) call.result = null
            }) 1 else 0
    }

}
