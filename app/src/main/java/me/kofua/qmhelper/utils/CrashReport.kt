package me.kofua.qmhelper.utils

import android.content.Context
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
    private var lastCallback = 0L

    @Synchronized fun install(context: Context) {
        if (installed != null) return
        val original = Thread.getDefaultUncaughtExceptionHandler() ?: return
        directory = context.noBackupFilesDir
        val handler = forwarding(original) { error -> save(FATAL, "uncaught", error) }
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
            val now = System.nanoTime()
            synchronized(this) {
                if (lastCallback != 0L && now - lastCallback < 30_000_000_000L) return
                lastCallback = now
            }
            Log.w("Callback fallback: $feature $phase " + error.javaClass.simpleName)
            save(RECOVERED, "$feature $phase", error)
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

    private fun save(name: String, source: String, error: Throwable) {
        val dir = directory ?: return
        val guard = if (name == FATAL) fatalWriting else writing
        if (!guard.compareAndSet(false, true)) return
        try {
            val report = "QMHelper ${BuildConfig.MODULE_VERSION_NAME} / QQ Music ${HostProfile.hostVersionCode}\n" +
                "${java.util.Date()} $source\n" + stack(error)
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
