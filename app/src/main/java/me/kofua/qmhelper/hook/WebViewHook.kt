package me.kofua.qmhelper.hook

import android.graphics.Bitmap
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.utils.HookEnv
import me.kofua.qmhelper.qmPackage
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.HookCallback
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.callMethod
import me.kofua.qmhelper.utils.hookBefore
import me.kofua.qmhelper.utils.runCatchingOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.toJSONObject

/**
 * 主题 / 播放页的网页解锁：在 WebView 的 `onPageStarted` 里注入脚本，并替换 CGI 响应。
 *
 * 宿主的 WebView 有系统版和 X5 版两套，各自挂一次；某个壳不存在只影响它自己。
 */
object WebViewHook : HostFeatureHook("WebViewHook") {

    private val hidden by lazy { sPrefs.getBoolean("hidden", false) }
    private val unlockTheme by lazy { sPrefs.getBoolean("unlock_theme", false) }

    private val hookedClient = HashSet<Class<*>>()

    private val hooker: HookCallback = { param ->
        runCatching {
            val url = param.args[1] as? String ?: return@runCatching
            if (isThemePage(url)) {
                param.args.getOrNull(0)?.callMethod(
                    "evaluateJavascript",
                    "(function(){${js}})()",
                    null,
                )
            }
        }.onFailure { Log.e(it) }
    }

    private val jsHooker = object : Any() {
        @Suppress("UNUSED")
        @JavascriptInterface
        fun hook(url: String, requestBody: String?, text: String): String =
            this@WebViewHook.hook(url, requestBody, text)
    }

    private val js by lazy {
        runCatchingOrNull {
            HookEnv.moduleResources?.assets?.open("xhook.js")?.use { it.bufferedReader().readText() }
        } ?: ""
    }

    override fun install(host: HostApi): AdapterResult {
        if (BuildConfig.DEBUG) {
            runCatching { WebView.setWebContentsDebuggingEnabled(true) }
        }

        var installed = 0
        installed += hookSystemWebView(host)
        installed += hookX5WebView(host)

        if (installed > 0) Log.done("网页解锁：已接管 $installed 个 WebView")
        return AdapterResult.ok(installed)
    }

    /** 系统 WebView。 */
    private fun hookSystemWebView(host: HostApi): Int {
        val spec = method {
            name = "setWebViewClient"
            paramTypes = arrayOf(WebViewClient::class.java.name)
        }
        val method = host.methodOf(WebView::class.java, spec)
        return if (host.hookBefore(method) { param ->
                val client = param.args.getOrNull(0)?.javaClass ?: return@hookBefore
                (param.thisObject as? WebView)?.addJavascriptInterface(jsHooker, "hooker")
                attachPageStarted(client, WebView::class.java)
            }
        ) 1 else 0
    }

    /** X5（腾讯浏览服务）WebView。 */
    private fun hookX5WebView(host: HostApi): Int {
        val webViewClass = qmPackage.x5WebViewClass ?: return 0
        if (BuildConfig.DEBUG) {
            runCatching { webViewClass.callMethod("setWebContentsDebuggingEnabled", true) }
        }
        val spec = method {
            name = "setWebViewClient"
            paramTypes = arrayOf("com.tencent.smtt.sdk.WebViewClient")
        }
        val method = host.methodOf(webViewClass, spec)
        return if (host.hookBefore(method) { param ->
                val client = param.args.getOrNull(0)?.javaClass ?: return@hookBefore
                param.thisObject?.callMethod("addJavascriptInterface", jsHooker, "hooker")
                attachPageStarted(client, webViewClass)
            }
        ) 1 else 0
    }

    /** 给页面回调挂 onPageStarted（每个 client 类只挂一次）。 */
    private fun attachPageStarted(client: Class<*>, webViewType: Class<*>) {
        if (!hookedClient.add(client)) return
        runCatching {
            client.getDeclaredMethod(
                "onPageStarted",
                webViewType,
                String::class.java,
                Bitmap::class.java,
            ).apply { isAccessible = true }.hookBefore(hooker)
            Log.done("网页解锁：已挂 $client#onPageStarted")
        }.onFailure { Log.step("网页解锁：$client 没有 onPageStarted（${it.message}）") }
    }

    private fun isThemePage(url: String): Boolean =
        url.startsWith("https://i.y.qq.com/n2/m/theme/index.html") ||
            url.startsWith("https://i.y.qq.com/n2/m/basic/client/themev2/home/index.html") ||
            url.startsWith("https://y.qq.com/m/basic/client/themev2/detail/index.html") ||
            url.startsWith("https://y.qq.com/m/client/player_detail/index.html")

    /** JS 桥回调：按 CGI 路径改响应，实现主题 / 挂件解锁。 */
    fun hook(url: String, requestBody: String?, text: String): String {
        if (BuildConfig.DEBUG && Log.level >= Log.LEVEL_FULL) {
            Log.d("net.webview, url: ${me.kofua.qmhelper.utils.DiagnosticPrivacy.url(url)}, responseChars=${text.length}")
        }
        if (!hidden || !unlockTheme) return text

        return when {
            url.contains("/cgi-bin/musics.fcg?_webcgikey=GetSubject") ||
                url.contains("/cgi-bin/musics.fcg?_webcgikey=GetIcon") -> {
                val json = text.runCatchingOrNull { toJSONObject() } ?: return text
                val data = json.optJSONObject("req_0")?.optJSONObject("data") ?: return text
                data.optJSONObject("auth")?.run {
                    put("enable", 1)
                    put("authType", 0)
                }
                json.toString()
            }

            url.contains("/cgi-bin/musics.fcg?_webcgikey=get_subject_info") -> {
                val json = text.runCatchingOrNull { toJSONObject() } ?: return text
                val data = json.optJSONObject("req_0")?.optJSONObject("data") ?: return text
                val themeList = data.optJSONArray("vlist") ?: return text
                data.optJSONObject("alert")?.put("revertTheme", 0)
                for (i in 0 until themeList.length()) {
                    themeList.optJSONObject(i)?.put("enable", 1)
                }
                json.toString()
            }

            url.contains("/cgi-bin/musics.fcg?_webcgikey=GetPlayerStyleDetail") -> {
                val json = text.runCatchingOrNull { toJSONObject() } ?: return text
                val data = json.optJSONObject("req_0")?.optJSONObject("data") ?: return text
                val styleConf = data.optJSONObject("styleConf") ?: return text
                data.optJSONObject("alert")?.put("revertTheme", 0)
                styleConf.put("status", 0)
                json.toString()
            }

            else -> text
        }
    }
}