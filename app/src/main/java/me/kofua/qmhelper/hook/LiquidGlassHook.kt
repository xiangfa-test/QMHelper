package me.kofua.qmhelper.hook

import android.os.Build
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.ui.glass.NavigationGlass
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.lang.ref.WeakReference
import java.util.WeakHashMap

object LiquidGlassHook : HostFeatureHook("LiquidGlassHook") {
    const val PREF_ENABLED = "desktop_navigation_glass"

    fun isSupported(host: HostApi): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && target(host) != null

    private fun target(host: HostApi) = host.featureMethod(FeatureMethod.BOTTOM_NAV_REFRESH)
        ?.takeIf { ViewGroup::class.java.isAssignableFrom(it.declaringClass) }

    override fun install(host: HostApi): AdapterResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !sPrefs.getBoolean(PREF_ENABLED, false)) {
            return AdapterResult.skipped()
        }
        return installNavigationHook(host)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun installNavigationHook(host: HostApi): AdapterResult {
        val refresh = target(host) ?: return AdapterResult.failed("未定位到底部导航")
        val controllers = WeakHashMap<ViewGroup, WeakReference<NavigationGlass>>()
        val installed = host.hookAfter(refresh) { call ->
            val bar = call.thisObject as? ViewGroup ?: return@hookAfter
            // The host updates labels and icons first. Selection and drawing stay on the UI thread.
            bar.post {
                val existing = controllers[bar]?.get()
                if (existing != null) {
                    existing.onHostRefresh()
                } else {
                    runCatching {
                        val glass = NavigationGlass(bar)
                        glass.bind()
                        controllers[bar] = WeakReference(glass)
                        Log.done(if (glass.includesMiniPlayer) {
                                "液态玻璃：已接管迷你播放栏和底部导航"
                            } else "液态玻璃：已接管底部导航背景")
                    }.onFailure { Log.w("液态玻璃：底部导航初始化失败 ${it.message}") }
                }
            }
        }
        return if (installed) AdapterResult.ok(1) else AdapterResult.failed("底部导航 Hook 安装失败")
    }
}
