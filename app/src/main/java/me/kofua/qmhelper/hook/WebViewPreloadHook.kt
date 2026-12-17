package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** Skip the XSonic pool warm-up; a pool miss makes X5WebViewFragment create a view. */
object WebViewPreloadHook : BaseHook("WebViewPreloadHook") {
    const val PREF_SKIP_WEBVIEW_PRELOAD = "skip_webview_pool_preload"

    fun isSupported() = hookInfo.featureMethods.containsKey(FeatureMethod.WEBVIEW_POOL)

    override fun install(host: HostApi) {
        if (!isSupported()) {
            return
        }

        val preload = host.featureMethod(FeatureMethod.WEBVIEW_POOL) ?: return
        if (preload.returnType != Void.TYPE) return failed("WebView 预建方法签名不匹配")

        val logged = AtomicBoolean(false)
        host.hookBefore(preload) { param ->
            if (!sPrefs.getBoolean(PREF_SKIP_WEBVIEW_PRELOAD, false)) return@hookBefore
            param.result = null
            if (logged.compareAndSet(false, true)) Log.i("网页预建：已跳过备用 WebView 创建")
        }
    }
}
