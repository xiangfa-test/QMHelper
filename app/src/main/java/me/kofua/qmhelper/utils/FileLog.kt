package me.kofua.qmhelper.utils

import android.util.Log as AndroidLog
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

internal fun <T> fileLogQueue(dropped: AtomicLong) = Channel<T>(
    capacity = 128,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
    onUndeliveredElement = { dropped.incrementAndGet() },
)

/** 将已通过模块日志级别过滤的文本写入文件。 */
object FileLog {
    private const val PREF_KEY = "save_log"
    private const val MAX_FILE_BYTES = 1024L * 1024
    private const val BATCH_SIZE = 32

    private data class Entry(val time: Long, val priority: Int, val text: String)

    private val directory by lazy { currentContext.externalCacheDir ?: currentContext.cacheDir }
    val currentFile by lazy { File(directory, "qmhelper_log.txt") }
    val previousFile by lazy { File(directory, "${currentFile.name}.1") }

    @Volatile
    private var recording = false

    private val dropped = AtomicLong()
    private val entries = fileLogQueue<Entry>(dropped)
    private val writer = mainScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
            .withZone(ZoneId.systemDefault())
        var lastWriteFailed = false
        for (first in entries) {
            val lost = dropped.getAndSet(0)
            val bytes = buildString {
                if (lost > 0) appendEntry(formatter, Entry(first.time, AndroidLog.WARN, "日志队列已满，丢弃 $lost 条旧记录"))
                appendEntry(formatter, first)
                repeat(BATCH_SIZE - 1) {
                    val next = entries.tryReceive().getOrNull() ?: return@buildString
                    appendEntry(formatter, next)
                }
            }.toByteArray(Charsets.UTF_8)
            try {
                val size = currentFile.length()
                if (size > 0 && size + bytes.size > MAX_FILE_BYTES) {
                    Files.move(currentFile.toPath(), previousFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                currentFile.appendBytes(bytes)
                lastWriteFailed = false
            } catch (error: IOException) {
                if (lost > 0) dropped.addAndGet(lost)
                if (!lastWriteFailed) AndroidLog.w(Log.TAG, "写入模块日志失败", error)
                lastWriteFailed = true
            }
        }
    }

    val isEnabled: Boolean
        get() = sPrefs.getBoolean(PREF_KEY, false)

    fun updateEnabled(enabled: Boolean) {
        sPrefs.edit { putBoolean(PREF_KEY, enabled) }
        setEnabled(enabled)
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled) writer.start()
        recording = enabled
    }

    fun append(priority: Int, text: String) {
        if (recording) entries.trySend(Entry(System.currentTimeMillis(), priority, text))
    }

    private fun StringBuilder.appendEntry(formatter: DateTimeFormatter, entry: Entry) {
        val priority = when (entry.priority) {
            AndroidLog.ERROR -> 'E'
            AndroidLog.WARN -> 'W'
            AndroidLog.INFO -> 'I'
            AndroidLog.DEBUG -> 'D'
            else -> 'V'
        }
        append(formatter.format(Instant.ofEpochMilli(entry.time)))
        append(' ').append(priority).append(' ').append(Log.TAG).append(": ")
        appendLine(entry.text)
    }
}
