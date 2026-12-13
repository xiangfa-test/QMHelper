package me.kofua.qmhelper.hook

import android.os.Build
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import io.github.liuran001.mmliquidglass.MusicNavigation
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.StartupDiagnostics
import me.kofua.qmhelper.utils.sPrefs

object LiquidGlassHook : HostFeatureHook("LiquidGlassHook") {
    const val PREF_ENABLED = "desktop_navigation_glass"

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

    override fun install(host: HostApi): AdapterResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !sPrefs.getBoolean(PREF_ENABLED, false)) {
            ModuleDiagnostics.event("binding", "glass hook skipped: deviceReady=${isDeviceSupported()}")
            return AdapterResult.skipped()
        }
        updateSelectionContentColor(sPrefs.getString(GlassSelectionColorPreference.KEY, "").orEmpty())
        return installNavigationHook(host)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun installNavigationHook(host: HostApi): AdapterResult {
        val refresh = target(host) ?: run {
            ModuleDiagnostics.event("binding", "host bottom navigation target unresolved")
            return AdapterResult.failed("未定位到底部导航")
        }
        // DexKit verifies this setter on the refresh method's declaring class.
        val setter = refresh.declaringClass.declaredMethods.singleOrNull {
            it.name == "setSelectedItem" && it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
        }
        var measuredInitialLayout = false
        val onRefresh: me.kofua.qmhelper.utils.HookCallback = callback@{ call ->
            val bar = call.thisObject as? ViewGroup ?: return@callback
            // The host updates labels and icons first. Selection and drawing stay on the UI thread.
            bar.post {
                runCatching {
                    if (StartupDiagnostics.isRecording && !measuredInitialLayout
                        && bar.isAttachedToWindow && bar.width > 0
                    ) {
                        measuredInitialLayout = true
                        StartupDiagnostics.measure("布局", "液态玻璃底栏首次绑定", logcat = true) {
                            MusicNavigation.refresh(bar)
                        }
                    } else {
                        MusicNavigation.refresh(bar)
                    }
                }.onFailure { Log.w("液态玻璃：底部导航初始化失败 ${it.message}") }
            }
        }
        if (!host.hookAfter(refresh, onRefresh)) return AdapterResult.failed("底部导航 Hook 安装失败")
        val tracksSelection = setter != null && host.hookAfter(setter, onRefresh)
        if (ModuleDiagnostics.isRecording()) {
            ModuleDiagnostics.event("binding", "target=${ModuleDiagnostics.target(refresh)} selectionHook=$tracksSelection")
        }
        return AdapterResult.ok(if (tracksSelection) 2 else 1)
    }
}
