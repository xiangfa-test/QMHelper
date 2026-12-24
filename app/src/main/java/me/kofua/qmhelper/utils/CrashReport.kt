package me.kofua.qmhelper.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import android.util.AtomicFile
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.hook.HostProfile
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** One private report per kind. Never include messages, arguments, thread names or account data. */
internal object CrashReport {
    private const val FATAL = "qmhelper_last_crash.txt"
    private const val RECOVERED = "qmhelper_last_callback.txt"
    private val writing = AtomicBoolean()
    private val fatalWriting = AtomicBoolean()
    @Volatile private var directory: File? = null
    private var installed: Thread.UncaughtExceptionHandler? = null
    private val limit = CallbackLimit()
    private val reports by lazy {
        val queue = Channel<String>(4)
        mainScope.launch(Dispatchers.IO) {
            val recent = ArrayDeque<String>()
            for (text in queue) {
                if (recent.size == 4) recent.removeFirst()
                recent.addLast(text)
                runCatching { save(RECOVERED, recent.joinToString("\n")) }
                    .onFailure { Log.w("Callback report failed: " + it.javaClass.simpleName) }
            }
        }
        queue
    }

    @Synchronized fun install(context: Context) {
        if (installed != null) return
        val original = Thread.getDefaultUncaughtExceptionHandler() ?: return
        directory = context.noBackupFilesDir
        val handler = forwarding(original) { error -> save(FATAL, format("uncaught", error)) }
        Thread.setDefaultUncaughtExceptionHandler(handler)
        installed = handler
    }

    internal fun forwarding(original: Thread.UncaughtExceptionHandler, save: (Throwable) -> Unit) =
        Thread.UncaughtExceptionHandler { thread, error ->
            try { runCatching { save(error) } } finally { original.uncaughtException(thread, error) }
        }

    fun report(context: Context, fatal: Boolean) = File(context.noBackupFilesDir, if (fatal) FATAL else RECOVERED)

    fun recovered(feature: String, phase: String, error: Throwable) {
        runCatching {
            ModuleDiagnostics.incident(feature, "CALLBACK_FALLBACK", error)
            if (directory == null) return
            if (!limit.accept("$feature $phase " + error.javaClass.name, System.nanoTime())) return
            Log.w("Callback fallback: $feature $phase " + error.javaClass.simpleName)
            // Queue only the redacted text. Never retain host objects or exceptions.
            reports.trySend(format("$feature $phase", error))
        }
    }

    internal fun stack(error: Throwable) = buildString {
        var current: Throwable? = error
        repeat(6) {
            val cause = current ?: return@buildString
            appendLine(cause.javaClass.name.take(200))
            cause.stackTrace.take(32).forEach { appendLine("  at " + it.toString().take(240)) }
            current = cause.cause
        }
    }

    private fun format(source: String, error: Throwable) =
        "QMHelper ${BuildConfig.MODULE_VERSION_NAME} / QQ Music ${HostProfile.hostVersionCode}\n" +
            "${java.util.Date()} $source\n" + stack(error)

    private fun save(name: String, report: String) {
        val dir = directory ?: return
        val guard = if (name == FATAL) fatalWriting else writing
        if (!guard.compareAndSet(false, true)) return
        try {
            val file = AtomicFile(File(dir, name))
            val stream = file.startWrite()
            try {
                stream.write(report.toByteArray())
                file.finishWrite(stream)
            } catch (failure: Throwable) {
                file.failWrite(stream)
                throw failure
            }
        } finally {
            guard.set(false)
        }
    }
}

/** At most four independent sources per rolling 30 seconds. */
internal class CallbackLimit {
    private val recent = linkedMapOf<String, Long>()

    @Synchronized fun accept(source: String, now: Long): Boolean {
        recent.entries.removeAll { now - it.value >= 30_000_000_000L }
        if (source in recent || recent.size >= 4) return false
        recent[source] = now
        return true
    }
}
