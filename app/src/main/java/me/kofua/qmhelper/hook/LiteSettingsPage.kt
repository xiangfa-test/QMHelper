package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.host.*
import me.kofua.qmhelper.setting.RestartAction
import me.kofua.qmhelper.setting.Setting
import me.kofua.qmhelper.utils.*
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

internal const val LITE_NOTICE = "仅影响 QQ 音乐服务，修改后重新进入对应页面"

internal enum class LiteSection(val label: String, private vararg val ids: FeatureMethod) {
    ROOT("Q 音助手"),
    HOME("启动与首页", LITE_SPLASH, LITE_HOT_SPLASH, LITE_PRELOAD, LITE_HOME_VIP, LITE_HOME_FLOAT,
        LITE_FREE_TAB, LITE_BELT, LITE_QUICK, LITE_VIP_CARD, LITE_VIP_EXPIRE, LITE_AUDIO_VIP),
    MINE("我的与收藏", LITE_MINE_BANNER, LITE_COIN, LITE_DUNNING, LITE_REWARD_FLOAT, LITE_FAVOR_AD, LITE_FAVOR_GUIDE),
    SEARCH("搜索", LITE_HOT_WORDS, LITE_SEARCH_TOOLS, LITE_SEARCH_FREE),
    PLAYER("播放页与迷你播放栏", LITE_PLAYER_AD, LITE_PLAYER_VIP, LITE_FAVOR_ANIM, LITE_PLAYER_TIP,
        LITE_AUTO_TIP, LITE_BUBBLE, LITE_MINI_GUIDE, LITE_QUALITY),
    GUIDE("提醒与引导", LITE_RETAIN, LITE_DOT, LITE_ACCOMPANY_DOT, LITE_WIDGET),
    EXPERIMENT("实验性功能", LITE_PLAYLIST),
    DIAGNOSTICS("日志与诊断");

    fun targets() = liteTargets.filter { it.id in ids }
}

// Compose 和 Kotlin 属于宿主类加载器，代理需返回该加载器自己的 Unit。
internal fun liteCallback(type: Class<*>, unit: Any, action: (Any?) -> Unit): Any =
    Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
        when (method.name) {
            "invoke" -> {
                runCatching { action(args?.firstOrNull()) }.onFailure {
                    ModuleDiagnostics.result("liteSettings", "ACTION_FAILED", true)
                    Log.e(it)
                }
                unit
            }
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "QMHelper.LiteSettings"
            else -> null
        }
    }

/** 借用宿主 basic 路由和 Compose 主题。只有自己的导航参数才会创建 Page。 */
internal object LiteSettingsPage {
    private const val KEY = "qmhelper.lite.section"
    private var findController: Method? = null

    private class Page(val activity: Activity, val section: LiteSection, val revision: Any) : ScrollView(activity) {
        var rows = emptyList<Setting>()
        var failed = false
    }

    private fun page(fragment: Any?) = fragment?.callMethodOrNull("getView") as? Page

    fun isModulePage(fragment: Any) = page(fragment) != null

    private fun arguments(fragment: Any): Bundle? {
        val holder = fragment.callMethodOrNull("getParentFragment") ?: return null
        return (holder.callMethodOrNull("getArguments") as? Bundle)?.takeIf { it.getString("fragment_label") == "basic" }
    }

    fun open(fragment: Any, section: LiteSection): Boolean {
        val find = findController ?: return false
        if (!MiMusicHost.canShowSettings()) return false
        return runCatching {
            val args = Bundle(checkNotNull(arguments(fragment))).apply { putString(KEY, section.name) }
            if (fragment.callMethod("isResumed") != true) return true // 转场期间忽略重复点击
            val nav = checkNotNull(find.invoke(null, fragment))
            val id = checkNotNull(nav.callMethod("getCurrentDestination")).callMethod("getId") as Int
            nav.javaClass.getMethod("navigate", Int::class.javaPrimitiveType, Bundle::class.java).invoke(nav, id, args)
            ModuleDiagnostics.result("liteSettings", "NAVIGATE_" + section.name)
            true
        }.getOrElse {
            Log.e(it)
            ModuleDiagnostics.result("liteSettings", "NAVIGATION_FAILED", true)
            false
        }
    }

    fun install(host: HostApi, info: HookInfo, title: Method, arrow: Method, unit: Any) {
        val methods = litePageMethods.associate { target ->
            val spec = info.featureMethods[target.id]
            val m = spec?.takeIf(target::accepts)?.let { host.featureMethod(target.id, info.featureMethods) }
            if (m == null || m.returnType.name != target.returnType ||
                Modifier.isStatic(m.modifiers) != (target.owner == liteSettingsRow.owner)) {
                return HookReporter.noteMiss(HookStatus.METADATA_INCOMPLETE, target.method)
            }
            target.id to m
        }
        val find = host.method(MethodLocator("androidx.navigation.fragment.NavHostFragment",
            "findNavController", listOf("androidx.fragment.app.Fragment"))) ?: return
        val states = host.clazz(ClassLocator("androidx.compose.runtime.SnapshotStateKt")) ?: return
        val renderer = Renderer(arrow, methods.getValue(LITE_SETTINGS_SWITCH), methods.getValue(LITE_SETTINGS_TIP),
            methods.getValue(LITE_SETTINGS_SECTION), unit)
        if (!host.hookBefore(title) { call ->
                page(call.thisObject)?.let { call.args[0] = it.section.label }
            }) return
        for (key in listOf(LITE_SETTINGS_ONLINE, LITE_SETTINGS_OFFLINE)) {
            if (!host.hookBefore(methods.getValue(key)) { call ->
                    val fragment = call.thisObject ?: return@hookBefore
                    val page = page(fragment) ?: return@hookBefore
                    call.result = null
                    if (page.failed || !MiMusicHost.canShowSettings()) return@hookBefore
                    runCatching { renderer.render(page, checkNotNull(call.args[0])) }.onFailure {
                        page.failed = true
                        Log.e(it)
                        ModuleDiagnostics.result("liteSettings", "RENDER_FAILED", true)
                        page.post { if (page.isAttachedToWindow) MiMusicHost.showFallback(page.activity) }
                    }
                }) return
        }
        if (!host.hookAfter(methods.getValue(LITE_SETTINGS_VIEW)) { call ->
                val fragment = call.thisObject ?: return@hookAfter
                val name = arguments(fragment)?.getString(KEY) ?: return@hookAfter
                val section = LiteSection.entries.firstOrNull { it.name == name } ?: return@hookAfter
                val original = call.result as? View ?: return@hookAfter
                val activity = fragment.callMethodOrNull("getActivity") as? Activity ?: return@hookAfter
                if (MiMusicHost.settingsLabel(activity) == null || !MiMusicHost.canShowSettings()) return@hookAfter
                runCatching {
                    val policy = states.callStaticMethod("structuralEqualityPolicy")
                    val state = checkNotNull(states.callStaticMethod("mutableStateOf", 0, policy))
                    val page = Page(activity, section, state)
                    page.rows = if (section == LiteSection.ROOT) menu(activity, fragment)
                        else MiMusicHost.sectionRows(activity, section)
                    wrap(page, original)
                    call.result = page
                    ModuleDiagnostics.result("liteSettings", "PAGE_" + section.name)
                }.onFailure {
                    Log.e(it)
                    ModuleDiagnostics.result("liteSettings", "FALLBACK", true)
                    activity.window.decorView.post { MiMusicHost.showFallback(activity) }
                }
            }) return
        findController = find
    }

    private fun menu(activity: Activity, fragment: Any) = buildList {
        add(Setting.category(LITE_NOTICE))
        for (section in LiteSection.entries.drop(1)) {
            if (section == LiteSection.DIAGNOSTICS) add(Setting.category("模块管理"))
            add(Setting.button(section.label) {
                if (!open(fragment, section)) MiMusicHost.showFallback(activity)
            })
        }
    }

    private fun wrap(page: Page, original: View) {
        val activity = page.activity
        val dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val button = RestartAction.button(activity, if (dark) Color.WHITE else Color.BLACK)
        val content = FrameLayout(activity)
        content.addView(original, -1, -2)
        content.addView(button, FrameLayout.LayoutParams(48.dp, 48.dp, Gravity.TOP or Gravity.END).apply {
            marginEnd = 8.dp
        })
        button.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            val top = if (android.os.Build.VERSION.SDK_INT >= 30)
                insets.getInsets(android.view.WindowInsets.Type.statusBars()).top else insets.systemWindowInsetTop
            v.translationY = top.toFloat()
            insets
        }
        page.setBackgroundColor(if (dark) 0xff121212.toInt() else 0xfff4f7fa.toInt())
        page.addView(content, -1, -2)
    }

    private class Renderer(val arrow: Method, val toggle: Method, val tip: Method, val section: Method, val unit: Any) {
        fun render(page: Page, composer: Any) {
            // 在父级组合中读取宿主 State，写入偏好后重新读取实际开关值。
            page.revision.callMethod("getValue")
            for (item in page.rows) {
                when {
                    !item.enabled -> section.invoke(null, "${item.title} · ${item.summary}", composer, 0)
                    item.type == Setting.Type.CATEGORY -> section.invoke(null, item.title, composer, 0)
                    item.type == Setting.Type.SWITCH -> {
                        val checked = item.isSwitchOn?.invoke() == true
                        val callback = liteCallback(toggle.parameterTypes[2], unit) { value ->
                            if (value is Boolean && page.isAttachedToWindow && MiMusicHost.canShowSettings()) {
                                item.changeSwitch(value)
                                if (item.isSwitchOn?.invoke() != value) {
                                    ModuleDiagnostics.result("liteSettings", "READBACK_FAILED", true)
                                }
                                val rev = page.revision.callMethod("getValue") as Int
                                page.revision.callMethod("setValue", rev + 1)
                            }
                        }
                        if (item.summary.isNullOrBlank()) toggle.invoke(null, item.title, checked, callback, composer, 0)
                        else tip.invoke(null, item.title, item.summary, checked, callback, composer, 0)
                    }
                    else -> {
                        val click = liteCallback(arrow.parameterTypes[3], unit) {
                            if (page.isAttachedToWindow && MiMusicHost.canShowSettings()) item.clickListener?.onClick(page)
                        }
                        arrow.invoke(null, item.title, item.summary.orEmpty(), null, click, composer, 0, 4)
                    }
                }
            }
        }
    }
}
