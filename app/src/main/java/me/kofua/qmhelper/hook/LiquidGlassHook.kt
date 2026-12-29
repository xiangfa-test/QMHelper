package me.kofua.qmhelper.hook

import android.os.Build
import android.view.ViewGroup
import android.app.Activity
import android.view.MotionEvent
import android.view.View
import me.kofua.qmhelper.host.ClassLocator
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import io.github.liuran001.mmliquidglass.MusicNavigation
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.sPrefs

object LiquidGlassHook : BaseHook("LiquidGlassHook") {
    const val PREF_ENABLED = "desktop_navigation_glass"
    const val PREF_PINNED = "glass_pinned_compact"
    const val PREF_IDLE = "glass_idle_compact"
    const val PREF_CLASSIC = "glass_idle_classic"
    fun updateClassicStyle(classic: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MusicNavigation.setClassicStyle(classic)
    }
    const val PREF_HIDDEN = "glass_always_hidden"
    const val PREF_SCROLL = "glass_scroll_hide"
    const val PREF_WEB_PANEL = "glass_web_panel"
    const val PREF_SWIPE = "glass_half_swipe"
    const val PREF_GRAVITY = "glass_gravity_highlight"
    const val PREF_GESTURE_AREA = "glass_gesture_area"

    fun isSupported(host: HostApi): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && target(host) != null

    /** Settings gate: below Android 12 the switch refuses the change with a prompt. */
    fun isDeviceSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun updateSelectionContentColor(value: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MusicNavigation.setSelectionContentColor(GlassSelectionColorPreference.argb(value))
        }
    }

    private fun target(host: HostApi) = host.featureMethod(FeatureMethod.BOTTOM_NAV_REFRESH)
        ?.takeIf { ViewGroup::class.java.isAssignableFrom(it.declaringClass) }

    override fun install(host: HostApi) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !sPrefs.getBoolean(PREF_ENABLED, false)) {
            ModuleDiagnostics.event("binding", "glass hook skipped: deviceReady=${isDeviceSupported()}")
            return
        }
        updateSelectionContentColor(sPrefs.getString(GlassSelectionColorPreference.KEY, "").orEmpty())
        MusicNavigation.setWebPanelEnabled(sPrefs.getBoolean(PREF_WEB_PANEL, false))
        MusicNavigation.configureGravityHighlight(sPrefs.getBoolean(PREF_GRAVITY, false))
        MusicNavigation.configureGestureArea(sPrefs.getBoolean(PREF_GESTURE_AREA, false))
        refreshMotion()
        // StackLayout draws a full-width gradient above the page, independently of the dock.
        val layer = runCatching {
            Class.forName("com.tencent.qqmusic.activity.base.StackLayout", false, me.kofua.qmhelper.classLoader)
                .getDeclaredMethod("drawMinibarTransitionLayer", android.graphics.Canvas::class.java)
        }.getOrNull()
        if (layer != null) host.hookBefore(layer) { call ->
            val stack = call.thisObject as? View ?: return@hookBefore
            if (MusicNavigation.suppressWebMinibarLayer(stack)) call.result = null
        }
        // Embedded browsers may never become StackLayout.top(). No traffic logging required.
        // X5 on 7858 inherits the attach callback from CustomWebView. Desktop tabs
        // stay under the same top page, so the secondary page scan never sees them.
        for (owner in QmLocators.webViewOwners + "com.tencent.mobileqq.webviewplugin.CustomWebView") {
            val type = runCatching { Class.forName(owner, false, me.kofua.qmhelper.classLoader) }
                .getOrNull() ?: continue
            val attach = runCatching { type.getDeclaredMethod("onAttachedToWindow") }.getOrNull()
                ?: continue
            host.hookAfter(attach) { call ->
                (call.thisObject as? View)?.let(MusicNavigation::trackWebView)
            }
        }
        val dispatch = Activity::class.java.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
        host.hookBefore(dispatch) { call ->
                val activity = call.thisObject as? Activity ?: return@hookBefore
                val event = call.args.firstOrNull() as? MotionEvent ?: return@hookBefore
                MusicNavigation.onWindowTouch(activity.window, event)
            }
        host.hookAfter(dispatch) { call ->
            val event = call.args.firstOrNull() as? MotionEvent ?: return@hookAfter
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)
                (call.thisObject as? Activity)?.let { MusicNavigation.finishPagerGesture(it.window) }
        }
        val pager = host.clazz(ClassLocator("com.tencent.qqmusic.fragment.mainpage.MainDeskViewPager", "桌面分页"))
        val gate = pager?.methods?.singleOrNull { it.name == "isViewPagerScroll" && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType }
        if (gate != null) host.hookBefore(gate) { call ->
            val view = call.thisObject as? View ?: return@hookBefore
            if (view.javaClass == pager && MusicNavigation.allowPagerGesture(view)) call.result = true
        }
        host.clazz(ClassLocator("com.tencent.qqmusic.fragment.morefeatures.MoreFeaturesFragment", "更多页"))
            ?.declaredMethods?.firstOrNull { it.name == "onViewCreated" && it.parameterTypes.firstOrNull() == View::class.java }
            ?.let { method -> host.hookAfter(method) { call -> (call.args.firstOrNull() as? View)?.let(MusicNavigation::markMorePage) } }
        host.clazz(ClassLocator("com.tencent.qqmusic.fragment.debug.BaseRecyclerSettingFragment", "原生设置页"))
            ?.methods?.firstOrNull { it.name == "onViewCreated" && it.parameterTypes.contentEquals(arrayOf(View::class.java, android.os.Bundle::class.java)) }
            ?.let { method -> host.hookAfter(method) { call ->
                if (me.kofua.qmhelper.setting.NativeSettingsPage.isModulePage(call.thisObject)) {
                    (call.args.firstOrNull() as? View)?.let(MusicNavigation::markMorePage)
                }
            } }
        installNavigationHook(host)
    }

    fun refreshMotion() {
        if (isDeviceSupported()) MusicNavigation.configureMotion(sPrefs.getBoolean(PREF_IDLE, false),
            sPrefs.getBoolean(PREF_SWIPE, false), sPrefs.getBoolean(PREF_SCROLL, false), sPrefs.getBoolean(PREF_CLASSIC, false),
            sPrefs.getBoolean(PREF_PINNED, false), sPrefs.getBoolean(PREF_HIDDEN, false))
        if (isDeviceSupported()) {
            MusicNavigation.configureGravityHighlight(sPrefs.getBoolean(PREF_GRAVITY, false))
            MusicNavigation.configureGestureArea(sPrefs.getBoolean(PREF_GESTURE_AREA, false))
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun installNavigationHook(host: HostApi) {
        val refresh = target(host) ?: run {
            ModuleDiagnostics.event("binding", "host bottom navigation target unresolved")
            return failed("未定位到底部导航")
        }
        // DexKit verifies this setter on the refresh method's declaring class.
        val setter = refresh.declaringClass.declaredMethods.singleOrNull {
            it.name == "setSelectedItem" && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
        }
        val onRefresh = navigationRefreshCallback()
        if (!host.hookAfter(refresh, onRefresh)) return failed("底部导航 Hook 安装失败")
        val tracksSelection = setter != null && host.hookAfter(setter, onRefresh)
        if (ModuleDiagnostics.isRecording()) {
            ModuleDiagnostics.event("binding", "target=${ModuleDiagnostics.target(refresh)} selectionHook=$tracksSelection")
        }
    }
}
