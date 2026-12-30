package me.kofua.qmhelper.hook

import android.webkit.WebResourceRequest
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.WebTraffic
import me.kofua.qmhelper.utils.sPrefs

/** 网页抓包：只记录 WebView 已发出的页面与请求元数据，不读取或重放网页内容。 */
object WebTrafficHook : BaseHook("WebTrafficHook") {

    override fun install(host: HostApi) {
        if (!sPrefs.getBoolean(WebTraffic.KEY, false)) return

        var installed = 0
        installed += hookLoadUrl(host)
        installed += hookClients(host)
        if (installed == 0) return failed("网页抓包锚点全部未命中")
        Log.done("网页抓包：已接管 $installed 处")
    }

    private fun hookLoadUrl(host: HostApi): Int {
        var installed = 0
        for (owner in QmLocators.webViewOwners) {
            val clazz = host.clazz(ClassLocator(owner, "WebView 自身加载")) ?: continue
            val methods = clazz.declaredMethods.filter { it.name == "loadUrl" }
            for (method in methods) {
                // (String) 记一次；带 Map 的重载只在没有单参版本时才用，避免同一次加载记两条
                if (methods.any { it.parameterCount == 1 } && method.parameterCount > 1) continue
                if (host.hookAfter(method) { param ->
                        val url = param.args.firstOrNull() as? String
                        WebTraffic.page(url, "loadUrl")
                    }
                ) installed++
            }
        }
        return installed
    }

    private fun hookClients(host: HostApi): Int {
        var installed = 0
        val callbackNames = hookInfo.webPageClients.takeIf { it.isNotEmpty() }
            ?: QmLocators.webPageClients
        for (name in callbackNames) {
            val clazz = host.clazz(ClassLocator(name, "H5 页面回调")) ?: continue
            for (method in clazz.declaredMethods) {
                // 接口/抽象类上的声明没有方法体，挂上去会抛 Cannot hook abstract methods
                if (java.lang.reflect.Modifier.isAbstract(method.modifiers)) continue
                when (method.name) {
                    "onPageStarted" -> {
                        if (runCatching {
                                host.hookAfter(method) { param ->
                                    val url = param.args.getOrNull(1) as? String
                                    // 同一页会穿过多层 client，1 秒内只记一次
                                    if (url != null && firstSeen("page:$url", 1_000)) {
                                        WebTraffic.page(url, "onPageStarted")
                                    }
                                }
                            }.getOrDefault(false)
                        ) installed++
                    }

                    "shouldInterceptRequest" -> {
                        // 单个方法挂不上不影响其它客户端
                        if (runCatching {
                                host.hookAfter(method) { param ->
                                    onIntercept(param.args.getOrNull(1))
                                }
                            }.getOrDefault(false)
                        ) installed++
                    }
                }
            }
        }
        return installed
    }

    private fun onIntercept(request: Any?) {
        val url: String
        val method: String
        val headers: Map<String, String>
        when (request) {
            is WebResourceRequest -> {
                url = request.url?.toString() ?: return
                method = request.method ?: "GET"
                headers = runCatching { request.requestHeaders.orEmpty() }.getOrDefault(emptyMap())
            }

            is String -> {
                url = request
                method = "GET"
                headers = emptyMap()
            }

            else -> return
        }
        // 一次加载会穿过多层 client（宿主回调 → X5 → RIF），同一地址只记一次
        if (firstSeen("log:$method:$url", 500)) WebTraffic.request(url, method, headers)

        // 不主动复制请求或响应，避免改变被测页面的网络行为。
    }

    private val recent = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 上一次记录这个 key 是不是已经超过 [windowMs] 毫秒；顺便清掉过期项防止无限增长。 */
    private fun firstSeen(key: String, windowMs: Long): Boolean {
        val now = System.currentTimeMillis()
        if (recent.size > 512) recent.entries.removeIf { now - it.value > 60_000 }
        val previous = recent.put(key, now) ?: return true
        if (now - previous < windowMs) {
            recent[key] = previous
            return false
        }
        return true
    }

}
