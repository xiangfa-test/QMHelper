package me.kofua.qmhelper.hook

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.WebTraffic
import me.kofua.qmhelper.utils.sPrefs
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 页面内网页抓包：记录 WebView 打开的页面、发出的请求和关键响应体。
 *
 * 抓三处：
 * - WebView 自身的 `loadUrl`：页面级跳转；
 * - WebViewClient 的 `onPageStarted`：宿主自己发起的加载；
 * - WebViewClient 的 `shouldInterceptRequest`：页内资源与 XHR。
 *
 * 响应体不依赖 hook 返回值：只有 GET、且命中白名单域名时，才在后台线程按同一份请求头
 * 复制一次请求，把响应体写进抓包文件。这样既不改动宿主拿到的响应，也不会把 POST 重放一遍。
 */
object WebTrafficHook : HostFeatureHook("WebTrafficHook") {

    /** 单次复制响应最多读这么多，超出只保留前缀。 */
    private const val COPY_LIMIT = 4000
    private const val TIMEOUT_MS = 8000

    /** 只抓和签到、领取、会员权益相关的地址，避免把整站资源都拉一遍。 */
    private val RESPONSE_HOSTS = listOf(
        "y.qq.com", "music.qq.com", "y.gtimg.cn", "i.y.qq.com", "c.y.qq.com",
        "u6.y.qq.com", "graph.qq.com", "tmeadcomm.qq.com",
    )
    private val RESPONSE_KEYWORDS = listOf(
        "sign", "receive", "award", "reward", "vip", "privilege", "task", "lottery",
    )

    private val copier = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(32),
        { work -> Thread(work, "QMHelper-WebCopy").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(WebTraffic.KEY, false)) return AdapterResult.skipped()

        var installed = 0
        installed += hookLoadUrl(host)
        installed += hookClients(host)
        if (installed == 0) return AdapterResult.failed("网页抓包锚点全部未命中")
        Log.done("网页抓包：已接管 $installed 处")
        return AdapterResult.ok(installed)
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
        for (name in QmLocators.webPageClients) {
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
                                    onIntercept(param.args.getOrNull(1), param.result)
                                }
                            }.getOrDefault(false)
                        ) installed++
                    }
                }
            }
        }
        return installed
    }

    private fun onIntercept(request: Any?, result: Any?) {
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

        // 已经有响应就说明是宿主自己拦下的（可能是本地缓存或注入），不再复制请求
        if (result is WebResourceResponse) return
        if (!method.equals("GET", ignoreCase = true)) return
        if (!worthCopying(url)) return
        // 复制请求有成本，同一个地址 5 秒内只复制一次
        if (!firstSeen("copy:$url", 5_000)) return
        copier.execute { copyResponse(url, headers) }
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

    private fun worthCopying(url: String): Boolean {
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return false
        if (RESPONSE_HOSTS.none { host == it || host.endsWith(".$it") }) return false
        val lower = url.lowercase()
        return RESPONSE_KEYWORDS.any { lower.contains(it) }
    }

    private fun copyResponse(url: String, headers: Map<String, String>) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                for ((key, value) in headers) {
                    // 头里的 Host/Length 交给系统自己算
                    if (key.equals("host", true) || key.contains("length", true)) continue
                    runCatching { setRequestProperty(key, value) }
                }
            }
            val code = connection.responseCode
            val encoding = connection.contentEncoding.orEmpty().lowercase()
            var stream: InputStream = runCatching { connection.inputStream }
                .getOrElse { connection.errorStream ?: return }
            // 站点普遍 gzip，不解压只能读到乱码的前几个字节
            stream = when {
                encoding.contains("gzip") -> java.util.zip.GZIPInputStream(stream)
                encoding.contains("deflate") -> java.util.zip.InflaterInputStream(stream)
                else -> stream
            }
            val body = stream.use { input ->
                val buffer = ByteArray(COPY_LIMIT)
                var read = 0
                while (read < COPY_LIMIT) {
                    val count = runCatching { input.read(buffer, read, COPY_LIMIT - read) }.getOrDefault(-1)
                    if (count <= 0) break
                    read += count
                }
                String(buffer, 0, read, Charsets.UTF_8)
            }
            val type = connection.contentType.orEmpty().substringBefore(';')
            val textLike = type.isEmpty() || type.contains("json") || type.contains("text") ||
                type.contains("javascript") || type.contains("xml")
            // 图片、字体这类二进制没必要落盘，只留一行说明，避免把文件撑大
            if (textLike) {
                WebTraffic.response(url, body, "HTTP $code${if (type.isNotBlank()) " $type" else ""}")
            } else {
                WebTraffic.response(url, null, "HTTP $code $type 二进制，已跳过")
            }
        } catch (error: Throwable) {
            WebTraffic.note("复制响应失败 $url → ${error.javaClass.simpleName}")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}