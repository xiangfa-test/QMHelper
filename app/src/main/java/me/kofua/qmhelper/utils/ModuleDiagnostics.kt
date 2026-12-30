package me.kofua.qmhelper.utils

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kofua.qmhelper.BuildConfig
import java.io.File
import java.util.UUID

/** Opt-in module execution trace. Disk writes run off the UI thread. */
object ModuleDiagnostics {
    const val KEY = "record_module_diagnostics"
    const val FILE_NAME = "qmhelper_module_debug.txt"
    private const val PROCESS_FILE_PREFIX = "qmhelper_module_debug_"
    private const val MAX_DETAIL_LENGTH = 6000

    @Volatile private var active: DiagnosticSession? = null
    @Volatile private var latest: DiagnosticSession? = null
    private val fileWriter = DiagnosticFileWriter { latest }

    @JvmStatic fun isRecording() = active != null
    @JvmStatic fun sessionId() = active?.started ?: 0L

    private fun batchFile(context: Context) = File(context.cacheDir, "qmhelper_recording.id")

    private fun readBatch(context: Context) =
        runCatching { batchFile(context).readText().trim().takeIf { it.length == 36 } }.getOrNull()

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        if (!enabled) {
            event("recording", "stop")
            active = null
            return
        }
        if (active != null) return
        val metrics = context.resources.displayMetrics
        val configuration = context.resources.configuration
        @Suppress("DEPRECATION")
        val hostVersion = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
                .let { "${it.versionName} (${it.versionCode})" }
        }.getOrDefault("unknown")
        val header = "QMHelper ${BuildConfig.MODULE_VERSION_NAME} (${BuildConfig.MODULE_VERSION_CODE}) · QQ Music $hostVersion\n" +
            "device=${Build.MODEL} sdk=${Build.VERSION.SDK_INT} density=${metrics.density} " +
            "dpi=${metrics.densityDpi} fontScale=${configuration.fontScale} " +
            "screen=${metrics.widthPixels}x${metrics.heightPixels}px smallestWidth=${configuration.smallestScreenWidthDp}dp"
        val process = HookEnv.processName.ifEmpty { context.packageName }
        val suffix = process.substringAfter(':', "").replace(Regex("[^A-Za-z0-9_]"), "_")
        val filename = if (suffix.isEmpty()) FILE_NAME else "$PROCESS_FILE_PREFIX$suffix.txt"
        // A fresh main-process recording owns a batch. Never reuse an unverified child file.
        val batch = if (suffix.isEmpty()) {
            UUID.randomUUID().toString().also { id ->
                runCatching {
                    val marker = batchFile(context)
                    val tmp = File(marker.parentFile, marker.name + ".tmp")
                    tmp.writeText(id)
                    check(tmp.renameTo(marker))
                }.onFailure { android.util.Log.w("QMHelperGlass", "录制批次写入失败", it) }
            }
        } else readBatch(context)
        val session = DiagnosticSession(File(context.cacheDir, filename), "$header\nprocess=$process\n" +
            "recordingId=${batch.orEmpty()} startedAtMs=${System.currentTimeMillis()} " +
            "processStartElapsedMs=${android.os.Process.getStartElapsedRealtime()}")
        latest = session
        active = session
        fileWriter.start()
        event("recording", "start")
        if (batch == null) event("recording", "missing main marker")
        if (suffix.isNotEmpty()) mainScope.launch(Dispatchers.IO) {
            while (active === session) {
                delay(2_000)
                if (active !== session) break
                if (!sPrefs.getBoolean(KEY, false)) setEnabled(context, false)
                else if (readBatch(context)?.let { it != batch } == true) {
                    setEnabled(context, false)
                    setEnabled(context, true)
                    event("recording", "joined new main recording")
                }
            }
        }
    }

    @JvmStatic fun event(stage: String, detail: String) = append(stage, detail, deduplicate = false)
    @JvmStatic fun changed(stage: String, detail: String) = append(stage, detail, deduplicate = true)

    internal fun state(target: String, state: RuntimeState) {
        val session = active ?: return
        session.incidents.note(SystemClock.elapsedRealtime() - session.started, "$target $state")
        if (state == RuntimeState.REVERTED || state == RuntimeState.UNEXPECTED) incident(target, state.name)
        result("ui:$target", state.name,
            state == RuntimeState.REVERTED || state == RuntimeState.UNEXPECTED)
    }

    // 只观察，不修正宿主。按控件合并短时间内重复绑定，避免队列持有页面。
    internal fun checkHidden(target: String, view: android.view.View) {
        val session = active ?: return
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return
        if (session.pendingViews.put(view, true) != null) return
        state(target, RuntimeState.APPLIED)
        val ref = java.lang.ref.WeakReference(view)
        val id = session.started
        handler.postDelayed({
            val current = active
            if (current != null && current.started == id) {
                val item = ref.get()
                if (item != null) current.pendingViews.remove(item)
                state(target, visibilityResult(item?.isAttachedToWindow == true, item?.visibility == android.view.View.GONE))
            }
        }, 48L)
    }

    internal fun incident(target: String, code: String, error: Throwable? = null) {
        val session = active ?: return
        val at = SystemClock.elapsedRealtime()
        session.incidents.capture(at - session.started, target, code,
            HookEnv.currentActivity?.javaClass?.name, error)
        fileWriter.signal()
    }

    internal fun begin(name: String): Operation? {
        val session = active ?: return null
        val at = SystemClock.elapsedRealtime() - session.started
        val id = session.operations.start(name, at)
        session.incidents.note(at, "task#$id start $name")
        fileWriter.signal()
        return Operation(session.operations, id)
    }

    internal class Operation(private val owner: DiagnosticOperations, private val id: Long) {
        fun step(stage: DiagnosticStep, count: Int? = null) {
            val session = active ?: return
            if (session.operations !== owner) return
            val at = SystemClock.elapsedRealtime() - session.started
            owner.step(id, stage, count, at)
            session.incidents.note(at, "task#$id $stage")
            fileWriter.signal()
        }

        fun end(code: String) {
            val session = active ?: return
            if (session.operations !== owner) return
            val at = SystemClock.elapsedRealtime() - session.started
            owner.end(id, code, at)
            session.incidents.note(at, "task#$id end")
            fileWriter.signal()
        }
    }

    @JvmStatic fun result(target: String, reason: String, failed: Boolean = false) {
        val session = active ?: return
        if (failed && target != "import" && !target.startsWith("ui:") &&
            !target.startsWith("interceptor:") && !target.startsWith("callback:")) {
            incident(target, "BUSINESS_FAILURE")
        }
        session.result(target, reason, failed)
        fileWriter.signal()
    }

    private fun append(stage: String, detail: String, deduplicate: Boolean) {
        val session = active ?: return
        if (session.append(stage, detail.take(MAX_DETAIL_LENGTH), deduplicate)) fileWriter.signal()
    }

    suspend fun fileForSharing(context: Context): File? = withContext(Dispatchers.IO) {
        val current = latest
        val archived = File(context.cacheDir, FILE_NAME)
        if (current == null && archived.length() == 0L) return@withContext null
        File(context.cacheDir, "module_debug_share/$FILE_NAME").apply {
            parentFile?.mkdirs()
            bufferedWriter().use { output ->
                val main = current?.snapshot() ?: AtomicFile(archived).openRead().bufferedReader().use { it.readText() }
                output.write(main)
                val batch = recordingId(main)
                val children = context.cacheDir.listFiles { _, name ->
                    name.startsWith(PROCESS_FILE_PREFIX) && name.endsWith(".txt")
                }.orEmpty().sortedByDescending { it.lastModified() }
                var included = 0
                var stale = 0
                var unreadable = 0
                var excess = 0
                for (child in children) {
                    val text = runCatching { AtomicFile(child).openRead().bufferedReader().use { it.readText() } }.getOrNull()
                    when {
                        text.isNullOrBlank() -> unreadable++
                        !sameRecording(batch, text) -> stale++
                        included >= 6 -> excess++
                        else -> {
                            output.newLine()
                            output.write(text)
                            included++
                        }
                    }
                }
                output.appendLine()
                output.appendLine("childFiles included=$included stale=$stale unreadable=$unreadable excess=$excess")
            }
        }
    }

    private val signatures = java.util.concurrent.ConcurrentHashMap<java.lang.reflect.Executable, String>()

    internal fun target(executable: java.lang.reflect.Executable): String =
        signatures.getOrPut(executable) {
            executable.declaringClass.name + "#" + executable.name +
                executable.parameterTypes.joinToString(prefix = "(", postfix = ")") { it.simpleName }
        }

    internal fun hookEvent(stage: String, key: String, outcome: String, failed: Boolean, durationUs: Long,
                           replaced: Boolean = false, edited: Boolean = false) {
        val session = active ?: return
        synchronized(session) {
            val now = SystemClock.elapsedRealtime()
            val at = now - session.started
            if (session.calls.record(key, outcome, failed, durationUs, at, replaced, edited)) {
                session.append(stage, "$key $outcome durationUs=$durationUs".take(MAX_DETAIL_LENGTH), false)
            }
        }
        fileWriter.signal()
    }

    internal fun moduleLog(priority: Int, value: Any?) {
        val session = active ?: return
        val origin = Throwable().stackTrace.firstOrNull {
            it.className.startsWith("me.kofua.qmhelper.") &&
                it.className != Log::class.java.name && it.className != javaClass.name
        }
        if (value is Throwable) incident("log:${origin?.className}#${origin?.methodName}", "THROWN", value)
        val error = (value as? Throwable)?.javaClass?.simpleName
        val detail = "priority=$priority " + if (error != null) "error=$error" else safeLogSummary(value)
        session.append("moduleLog", "$detail at=$origin", true)
        fileWriter.signal()
    }


}
