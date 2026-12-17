package me.kofua.qmhelper.utils

import android.app.Activity
import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.view.ViewTreeObserver
import io.github.libxposed.api.XposedInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import me.kofua.qmhelper.BuildConfig
import java.io.File
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** An opt-in, bounded trace of the host main process's startup. */
internal object StartupDiagnostics {
    const val KEY = "record_startup_diagnostics"
    private const val FILE_NAME = "qmhelper_startup.txt"
    private const val TAG = "QMHelperStartup"
    private const val WINDOW_MS = 25_000L
    private const val MAX_EVENTS = 512

    @Volatile
    private var recording: Recording? = null

    val isRecording get() = recording != null

    fun file(context: Context) = File(context.cacheDir, FILE_NAME)

    fun start(context: Context) {
        val now = SystemClock.elapsedRealtime()
        val session = Recording(Process.getStartElapsedRealtime(), now + WINDOW_MS)
        recording = session
        session.event("启动", "开始记录，模块 ${BuildConfig.MODULE_VERSION_NAME} (${BuildConfig.MODULE_VERSION_CODE})，PID ${Process.myPid()}", now)
        mainScope.launch(Dispatchers.IO) {
            runCatching {
                file(context).bufferedWriter().use { writer ->
                    writer.appendLine("QMHelper 启动诊断 · 时间从 QQ 音乐主进程创建开始")
                    for (line in session.entries) {
                        writer.appendLine(line)
                        while (true) {
                            val next = session.entries.tryReceive().getOrNull() ?: break
                            writer.appendLine(next)
                        }
                        writer.flush()
                    }
                    val dropped = (session.eventCount.get() - MAX_EVENTS).coerceAtLeast(0)
                    writer.appendLine("记录结束 · 超出上限的事件数 $dropped")
                }
            }.onFailure { android.util.Log.w(TAG, "写入启动诊断日志失败", it) }
        }
        handler.postDelayed({
            recording = null
            session.removeDrawListener?.invoke()
            session.entries.close()
        }, WINDOW_MS)
    }

    fun event(operation: String, target: String, started: Long = SystemClock.elapsedRealtime(), duration: Long? = null) {
        recording?.event(operation, target, started, duration)
    }

    fun <T> measure(operation: String, target: String, logcat: Boolean = false, action: () -> T): T {
        val moduleTrace = ModuleDiagnostics.isRecording()
        val session = recording?.takeIf { it.isOpen() }
        if (session == null && !moduleTrace) return action()
        val started = SystemClock.elapsedRealtime()
        val cpuStarted = SystemClock.currentThreadTimeMillis()
        var failed = true
        try {
            return action().also { failed = false }
        } finally {
            val duration = SystemClock.elapsedRealtime() - started
            val cpu = SystemClock.currentThreadTimeMillis() - cpuStarted
            session?.event(operation, target, started, duration, cpu = cpu, failed = failed, logcat = logcat)
            if (moduleTrace) ModuleDiagnostics.event(
                "operation", "$operation $target durationMs=$duration cpuMs=$cpu failed=$failed",
            )
        }
    }

    fun wrapHook(method: Executable, interceptor: XposedInterface.Hooker): XposedInterface.Hooker {
        if (!isRecording) return interceptor
        val target = "${method.declaringClass.name}#${method.name}"
        val called = AtomicBoolean()
        return XposedInterface.Hooker { chain ->
            if (isRecording && called.compareAndSet(false, true)) {
                measure("首次执行 Hook", target) { interceptor.intercept(chain) }
            } else {
                interceptor.intercept(chain)
            }
        }
    }

    fun activityResumed(activity: Activity) {
        val session = recording ?: return
        val name = activity.javaClass.simpleName
        session.event("生命周期", "$name.onResume", SystemClock.elapsedRealtime())
        if (session.trackedFirstDraw) return

        val view = activity.window?.decorView ?: return
        val observer = view.viewTreeObserver
        if (!observer.isAlive) return
        session.trackedFirstDraw = true
        val listener = object : ViewTreeObserver.OnDrawListener {
            private var recorded = false
            override fun onDraw() {
                if (recorded) return
                recorded = true
                session.event("绘制", "$name 首次绘制", SystemClock.elapsedRealtime(), logcat = true)
                handler.post { session.removeDrawListener?.invoke() }
            }
        }
        observer.addOnDrawListener(listener)
        session.removeDrawListener = {
            if (observer.isAlive) observer.removeOnDrawListener(listener)
            else if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(listener)
            session.removeDrawListener = null
        }
    }

    private class Recording(private val start: Long, private val deadline: Long) {
        val entries = Channel<String>(MAX_EVENTS)
        val eventCount = AtomicInteger()
        var trackedFirstDraw = false
        var removeDrawListener: (() -> Unit)? = null

        fun isOpen() = SystemClock.elapsedRealtime() <= deadline

        fun event(
            operation: String, target: String, started: Long, duration: Long? = null,
            cpu: Long? = null, failed: Boolean = false, logcat: Boolean = false,
        ) {
            if (started > deadline || eventCount.getAndIncrement() >= MAX_EVENTS) return
            val line = buildString {
                append("+${(started - start).coerceAtLeast(0)} ms")
                if (duration != null) append(" · 耗时 $duration ms")
                if (cpu != null) append(" · 线程 CPU $cpu ms")
                append(" · TID ${Process.myTid()} · $operation · $target")
                if (failed) append(" · 异常")
            }
            entries.trySend(line)
            if (logcat) android.util.Log.i(TAG, line)
        }
    }
}
