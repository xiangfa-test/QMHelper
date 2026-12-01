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
 * 广告 CGI 记录：每次启动建一份 `files/qmhelper/cgi/ad_cgi_<时间>.txt`，逐条追加接口响应。
 * 开关打开即持续记录，关闭时写入结束行；分享取最近创建的那份文件。
 */
object AdCgiDump {

    const val KEY = "dump_ad_cgi"

    private const val MAX_PAYLOAD = 1600
    private const val FLUSH_EVERY = 10

    private val lock = Any()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val worker = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128),
        { work -> Thread(work, "QMHelper-CgiDump").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    @Volatile
    var recording: Boolean = false
        private set

    private var writer: BufferedWriter? = null
    @Volatile
    private var session: File? = null
    private var pending = 0

    /** 当前进程是否已经建好本次会话文件。 */
    val sessionFile: File?
        get() = synchronized(lock) { session }

    /** 记录条数（本次会话）。 */
    @Volatile
    var lines: Int = 0
        private set

    /** 启动时按偏好决定是否开始记录（主进程调用一次）。 */
    fun startIfEnabled() {
        val enabled = runCatching { sPrefs.getBoolean(KEY, false) }.getOrDefault(false)
        if (enabled) setRecording(true)
    }

    /** 开关：打开就建一份新的会话文件；关掉就收尾。 */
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

    /** 记一条响应。 */
    fun record(path: String?, payload: String?) {
        if (!recording || path == null) return
        val target = session ?: return
        val line = format(path, payload ?: "")
        worker.execute { append(target, line) }
    }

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
        val file = File(dir, "ad_cgi_" + SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date()) + ".txt")
        val opened = runCatching {
            file.bufferedWriter().also { out ->
                out.write("# 广告 CGI 记录\n")
                out.write("# 宿主：${getPackageVersion(hostPackageName)}\n")
                out.write("# 进程：${HookEnv.processName}\n")
                out.write("# 开始：${now()}\n")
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
        Log.done("广告CGI：开始记录 → ${file.absolutePath}")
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
        // 上次会话文件留档，不清空：分享用最近一份
        if (file != null) Log.done("广告CGI：已停止记录（$lines 条）")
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
        return dir.listFiles { f -> f.isFile && f.name.startsWith("ad_cgi_") && f.length() > 0 }
            ?.maxByOrNull { it.lastModified() }
    }

    fun dir(): File? = runCatching {
        val base = currentContext.getExternalFilesDir(null) ?: currentContext.filesDir
        File(File(base, "qmhelper"), "cgi").apply { mkdirs() }
    }.getOrNull()

    private fun now(): String = synchronized(stamp) { stamp.format(Date()) }

    /** 一行记录：时间 + cgi 路径 + 响应体（超长截断）。 */
    internal fun format(path: String, payload: String, time: String = now()): String =
        buildString {
            append(time)
            append("  ")
            append(path)
            if (payload.isNotEmpty()) {
                append("  ")
                append(payload.take(MAX_PAYLOAD))
                if (payload.length > MAX_PAYLOAD) append("…(${payload.length} 字)")
            }
        }
}