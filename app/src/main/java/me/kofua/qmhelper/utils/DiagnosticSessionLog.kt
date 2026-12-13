package me.kofua.qmhelper.utils

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 单进程内，每种诊断使用一个实例。prefix 为文件名前缀（如 web 或 ad_cgi）。
 * 打开/关闭与分享刷新是同步操作；record 不等待磁盘。一个后台线程按入队顺序写，队满
 * （128 条）丢弃新记录。关闭时取消未写任务，已写记录保留；旧任务永远不复用新会话的流。
 * lines 只计成功写入的逻辑记录（多行正文仍算一条），不含标题、附加头、开始/结束行。
 * 达 2000 条或 1 MiB（包括所有 UTF-8 字节及换行）即停；放不下的记录整条舍弃并停止。
 * 正常关闭/限额尽量补结束行，剩余空间不够则省略。I/O 异常关闭并保留已写部分，不自动重试。
 * 文件名沿用 yyyyMMdd-HHmmss-SSS；同毫秒原子创建递增的六位后缀，时钟回拨延用上次时间。
 * 每次打开按文件名时间与序号淘汰最旧文件，含新会话至多 5 份、共 5 MiB。
 * 仅处理指定目录直属、符合本前缀及日期格式的普通非链接文件，兼容无序号旧名；不递归。
 */
class DiagnosticSessionLog internal constructor(
    prefix: String,
    private val title: String,
    private val directory: () -> File?,
    private val header: () -> String,
    private val clock: () -> Long,
) {
    constructor(prefix: String, title: String, directory: () -> File?, header: () -> String) :
        this(prefix, title, directory, header, System::currentTimeMillis)

    private val stem = prefix.removeSuffix("_").also { require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]*"))) }
    private val pattern = Regex("${Regex.escape(stem)}_(\\d{8}-\\d{6}-\\d{3})(?:_(\\d{6}))?\\.txt")
    private val lock = Any()
    private val worker = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128),
        { task -> Thread(task, "QMHelper-$stem-log").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    private class Session(val file: File, val output: OutputStream, var bytes: Int)
    @Volatile private var current: Session? = null
    val recording: Boolean get() = current != null
    val sessionFile: File? get() = current?.file
    @Volatile var lines = 0
        private set

    fun setRecording(enabled: Boolean) {
        synchronized(lock) {
            if (enabled == recording) return
            if (!enabled) { finish(true); return }
            var file: File? = null
            var output: OutputStream? = null
            try {
                val dir = directory()?.canonicalFile ?: return
                if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return
                val date = Date(clock())
                val extra = header()
                val text = buildString {
                    append("# $title\n")
                    if (extra.isNotEmpty()) { append(extra); if (!extra.endsWith('\n')) append('\n') }
                    append("# 开始：${format(date)}\n")
                }
                if (text.length > MAX_BYTES) return
                val bytes = text.toByteArray(Charsets.UTF_8)
                if (bytes.size > MAX_BYTES) return
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(date)
                file = reserve(dir, stamp)
                output = file.outputStream().buffered()
                output.write(bytes)
                output.flush()
                prune(dir, file)
                lines = 0
                current = Session(file, output, bytes.size)
                if (bytes.size == MAX_BYTES) finish(true)
            } catch (_: Exception) {
                try { output?.close() } catch (_: Exception) { }
                try { file?.delete() } catch (_: Exception) { }
            }
        }
    }

    fun record(line: String) {
        val target = current ?: return
        // An oversized input signals the limit without retaining its string in the queue.
        val value = line.takeIf { it.length < MAX_BYTES }
        worker.execute { synchronized<Unit>(lock) {
            if (current !== target) return@synchronized
            try {
                val bytes = value?.toByteArray(Charsets.UTF_8)
                if (bytes == null || bytes.size + 1 > MAX_BYTES - target.bytes) {
                    finish(true)
                } else {
                    target.output.write(bytes)
                    target.output.write(10)
                    target.bytes += bytes.size + 1
                    if ((lines + 1) % 10 == 0) target.output.flush()
                    lines++
                    if (lines >= MAX_LINES || target.bytes == MAX_BYTES) finish(true)
                }
            } catch (_: Exception) { finish(false) }
        } }
    }

    private fun finish(footer: Boolean) {
        val s = current ?: return
        current = null
        worker.queue.clear()
        try {
            if (footer) {
                val tail = "# 结束：${format(Date(clock()))}，共 $lines 条\n".toByteArray(Charsets.UTF_8)
                if (tail.size <= MAX_BYTES - s.bytes) s.output.write(tail)
            }
        } catch (_: Exception) { } finally {
            try { s.output.close() } catch (_: Exception) { }
        }
    }

    /** 刷新已写记录但不等待队列；停止后也能从磁盘找到最近的非空会话。 */
    fun latestSession(): File? = synchronized(lock) {
        try {
            current?.let { s ->
                try { s.output.flush() } catch (_: Exception) { finish(false) }
                if (s.file.isFile && s.file.canonicalFile == s.file && s.file.length() > 0) return@synchronized s.file
            }
            directory()?.canonicalFile?.let { dir -> owned(dir).firstOrNull { it.length() > 0 } }
        } catch (_: Exception) { null }
    }

    private fun format(date: Date) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(date)

    private fun reserve(dir: File, stamp: String): File {
        // The unsuffixed file may already have been pruned; never reuse a lower ordinal.
        val newest = owned(dir).firstOrNull()?.let { pattern.matchEntire(it.name)!! }
        val lastStamp = newest?.groupValues?.get(1).orEmpty()
        val effectiveStamp = maxOf(stamp, lastStamp)
        val start = if (lastStamp == effectiveStamp) (newest!!.groupValues[2].toIntOrNull() ?: 0) + 1 else 0
        for (seq in start..999999) {
            val suffix = if (seq == 0) "" else "_" + seq.toString().padStart(6, '0')
            val f = File(dir, "${stem}_$effectiveStamp$suffix.txt")
            if (f.createNewFile()) return f
        }
        throw IOException("Session names exhausted")
    }

    private fun owned(dir: File): List<File> = (dir.listFiles() ?: throw IOException("Cannot list log directory"))
        .filter { pattern.matches(it.name) && it.isFile && it.canonicalFile == it }
        .sortedByDescending { it.nameWithoutExtension }

    private fun prune(dir: File, active: File) {
        val older = owned(dir).filter { it != active }.toMutableList()
        // Reserve a full session so append never needs to scan the directory on the hot path.
        var total = older.sumOf { it.length() } + MAX_BYTES
        while (older.size >= MAX_FILES || total > TOTAL_BYTES) {
            val oldest = older.removeAt(older.lastIndex)
            val size = oldest.length()
            if (!oldest.delete()) throw IOException("Cannot prune old log")
            total -= size
        }
    }

    private companion object {
        const val MAX_BYTES = 1024 * 1024
        const val MAX_LINES = 2000
        const val MAX_FILES = 5
        const val TOTAL_BYTES = 5L * MAX_BYTES
    }
}
