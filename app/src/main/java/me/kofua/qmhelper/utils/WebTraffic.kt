package me.kofua.qmhelper.utils

import java.io.BufferedWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 页面内网页抓包：每次启动建一份 `files/qmhelper/web/web_<时间>.txt`，逐条追加
 * 页面跳转、WebView 请求和响应体。
 *
 * 用来排查会员签到、礼包领取这类 H5 流程：先看带参数跳到了哪个页面，
 * 再看页面里发了哪些请求、回了什么。开关打开即持续记录，关闭时写结束行。
 */
object WebTraffic {

    const val KEY = "dump_web_traffic"

    /** 单条响应最多留这么多字，够看清字段又不至于把文件撑爆。 */
    private const val MAX_PAYLOAD = 4000
    private const val FLUSH_EVERY = 10

    private val lock = Any()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val worker = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128),
        { work -> Thread(work, "QMHelper-WebTraffic").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    @Volatile
    var recording: Boolean = false
        private set

    private var writer: BufferedWriter? = null
    @Volatile
    private var session: File? = null
    private var pending = 0

    val sessionFile: File?
        get() = synchronized(lock) { session }

    @Volatile
    var lines: Int = 0
        private set

    /** 启动时按偏好决定是否开始记录（主进程调用一次）。 */
    fun startIfEnabled() {
        val enabled = runCatching { sPrefs.getBoolean(KEY, false) }.getOrDefault(false)
        if (enabled) setRecording(true)
    }

    fun setRecording(enabled: Boolean) {
        synchronized(lock) {
            if (enabled == recording) return
            recording = enabled
            if (enabled) openSession() else {
                closeSession()
                worker.queue.clear()
            }
        }
    }

    /** 记一条页面跳转（WebView 打开新页面）。 */
    fun page(url: String?, from: String? = null) {
        if (!recording || url.isNullOrBlank()) return
        val extra = from?.takeIf { it.isNotBlank() }?.let { "  ← $it" } ?: ""
        record("页面  $url$extra")
    }

    /** 记一条请求（URL + 方法 + 关键请求头）。 */
    fun request(url: String?, method: String?, headers: Map<String, String>? = null) {
        if (!recording || url.isNullOrBlank()) return
        val head = headers?.let { mask(it) }.orEmpty()
        record("请求  ${method ?: "GET"}  $url${if (head.isEmpty()) "" else "  $head"}")
    }

    /** 记一条响应体。 */
    fun response(url: String?, body: String?, note: String? = null) {
        if (!recording || url.isNullOrBlank()) return
        val text = body.orEmpty()
        val tail = note?.takeIf { it.isNotBlank() }?.let { "  [$it]" } ?: ""
        val shown = text.take(MAX_PAYLOAD)
        val cut = if (text.length > MAX_PAYLOAD) "…(${text.length} 字)" else ""
        record("响应  $url$tail\n      $shown$cut")
    }

    /** 记一条自由文本（失败原因、回调节点等）。 */
    fun note(text: String) {
        if (!recording) return
        record("说明  $text")
    }

    private fun record(line: String) {
        val target = session ?: return
        val stamped = "${now()}  $line"
        worker.execute { append(target, stamped) }
    }

    /** 只保留 Cookie / UA / Referer 的键，值打码，避免文件外泄后被人直接复用登录态。 */
    internal fun mask(headers: Map<String, String>): String =
        headers.entries
            .filter { it.key.lowercase() in KEEP_HEADERS }
            .joinToString("  ") { (k, v) -> "$k=${maskValue(v)}" }

    internal fun maskValue(value: String): String = when {
        value.length <= 12 -> "***"
        else -> value.take(6) + "***" + value.takeLast(4)
    }

    private val KEEP_HEADERS = setOf("cookie", "user-agent", "referer", "content-type", "x-requested-with")

    private fun append(target: File, line: String) {
        synchronized(lock) {
            if (session !== target) return
            val out = writer ?: return
            runCatching {
                out.write(line)
                out.write("\n")
                pending++
                lines++
                if (pending >= FLUSH_EVERY) {
                    out.flush()
                    pending = 0
                }
            }.onFailure { recording = false; closeSession() }
        }
    }

    private fun openSession() {
        closeSession()
        val dir = dir() ?: run { recording = false; return }
        val file = File(dir, "web_" + SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date()) + ".txt")
        val opened = runCatching {
            file.bufferedWriter().also { out ->
                out.write("# 网页抓包\n")
                out.write("# 宿主：${getPackageVersion(hostPackageName)}\n")
                out.write("# 进程：${HookEnv.processName}\n")
                out.write("# 开始：${now()}\n")
                out.write("# Cookie 等敏感头的值已打码，只保留首尾片段\n")
                out.flush()
            }
        }.getOrNull()
        if (opened == null) {
            recording = false
            return
        }
        writer = opened
        session = file
        lines = 0
        pending = 0
        Log.done("网页抓包：开始记录 → ${file.absolutePath}")
    }

    private fun closeSession() {
        val out = writer
        writer = null
        val file = session
        session = null
        pending = 0
        if (out != null) {
            runCatching {
                out.write("# 结束：${now()}，共 $lines 条\n")
                out.flush()
                out.close()
            }
        }
        if (file != null) Log.done("网页抓包：已停止记录（$lines 条）")
    }

    /** 最近一次创建的会话文件（用于分享）。 */
    fun latestSession(): File? {
        synchronized(lock) {
            session?.let {
                runCatching { writer?.flush() }
                if (it.isFile && it.length() > 0) return it
            }
        }
        val dir = dir() ?: return null
        return dir.listFiles { f -> f.isFile && f.name.startsWith("web_") && f.length() > 0 }
            ?.maxByOrNull { it.lastModified() }
    }

    fun dir(): File? = runCatching {
        val base = currentContext.getExternalFilesDir(null) ?: currentContext.filesDir
        File(File(base, "qmhelper"), "web").apply { mkdirs() }
    }.getOrNull()

    private fun now(): String = synchronized(stamp) { stamp.format(Date()) }
}