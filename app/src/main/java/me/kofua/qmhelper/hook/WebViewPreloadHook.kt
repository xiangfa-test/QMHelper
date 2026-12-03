package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** Skip the XSonic pool warm-up. X5WebViewFragment creates a view on a pool miss. */
object WebViewPreloadHook : HostFeatureHook("WebViewPreloadHook") {
    const val PREF_SKIP_WEBVIEW_PRELOAD = "skip_webview_pool_preload"

    fun isSupported() = HostProfile.hostVersionCode == QmLocators.WEBVIEW_POOL_HOST_VERSION

    override fun install(host: HostApi): AdapterResult {
        if (!isSupported() || !sPrefs.getBoolean(PREF_SKIP_WEBVIEW_PRELOAD, false)) {
            return AdapterResult.skipped()
        }

        val preload = host.method(QmLocators.xsonicWebViewPoolPreload) ?: return AdapterResult.ok(0)
        if (preload.returnType != Void.TYPE) {
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, QmLocators.xsonicWebViewPoolPreload.describe())
            return AdapterResult.ok(0)
        }

        val logged = AtomicBoolean(false)
        val installed = host.hookBefore(preload) { param ->
            param.result = null
            if (logged.compareAndSet(false, true)) Log.i("网页预建：已跳过备用 WebView 创建")
        }
        return AdapterResult.ok(if (installed) 1 else 0)
    }
}
