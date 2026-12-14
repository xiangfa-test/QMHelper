package me.kofua.qmhelper.hook

import android.os.Build
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import io.github.liuran001.mmliquidglass.MusicNavigation
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.sPrefs

object LiquidGlassHook : BaseHook("LiquidGlassHook") {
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

    override fun install(host: HostApi) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !sPrefs.getBoolean(PREF_ENABLED, false)) {
            ModuleDiagnostics.event("binding", "glass hook skipped: deviceReady=${isDeviceSupported()}")
            return
        }
        updateSelectionContentColor(sPrefs.getString(GlassSelectionColorPreference.KEY, "").orEmpty())
        installNavigationHook(host)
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
