package me.kofua.qmhelper.utils

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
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
    private const val MAX_EVENTS = 2400
    private const val MAX_TRACE_CHARS = 192_000
    private const val MAX_PINNED_CHARS = 80_000
    private const val MAX_DETAIL_LENGTH = 6000

    private val INITIAL_STAGES = setOf("recording", "binding", "hookPlan", "hookMiss", "startup")
    private val NAVIGATION_STAGES = setOf(
        "playerBinding", "playerPlate", "playerLayout", "playerTip", "playerCover", "navigationGesture", "webBackdrop",
        "layout", "width", "insets", "selection", "selectionSource", "theme",
        "settingsRoute", "settingsConstructor", "settingsPackage",
        "importStart", "importResult", "importPreview", "importEnd",
    )
    @Volatile private var active: Session? = null
    @Volatile private var latest: Session? = null
    private val pending = Channel<Unit>(Channel.CONFLATED)
    private val writer by lazy {
        mainScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            for (signal in pending) {
                delay(1_500)
                val session = latest ?: continue
                val file = AtomicFile(session.file)
                runCatching {
                    val stream = file.startWrite()
                    try {
                        stream.write(session.snapshot().toByteArray(Charsets.UTF_8))
                        file.finishWrite(stream)
                    } catch (error: Exception) {
                        file.failWrite(stream)
                        throw error
                    }
                }.onFailure { android.util.Log.w("QMHelperGlass", "写入模块详细日志失败", it) }
            }
        }
    }

    @JvmStatic fun isRecording() = active != null
    @JvmStatic fun sessionId() = active?.started ?: 0L

    private fun batchFile(context: Context) = File(context.cacheDir, "qmhelper_recording.id")

    private fun readBatch(context: Context) =
        runCatching { batchFile(context).readText().trim().takeIf { it.length == 36 } }.getOrNull()

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        if (!enabled) {
            active?.deepUntil = 0L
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
        val session = Session(File(context.cacheDir, filename), "$header\nprocess=$process\n" +
            "recordingId=${batch.orEmpty()} startedAtMs=${System.currentTimeMillis()} " +
            "processStartElapsedMs=${android.os.Process.getStartElapsedRealtime()}")
        latest = session
        active = session
        writer.start()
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

    internal fun toggleDeep(): Boolean {
        val session = active ?: return false
        val now = SystemClock.elapsedRealtime()
        val enable = !session.deep(now)
        session.deepUntil = if (enable) now + 60_000L else 0L
        event("deepTrace", if (enable) "START durationMs=60000" else "STOP")
        return enable
    }

    internal fun incident(target: String, code: String, error: Throwable? = null) {
        val session = active ?: return
        val at = SystemClock.elapsedRealtime()
        session.incidents.capture(at - session.started, target, code,
            HookEnv.currentActivity?.javaClass?.name, error, session.deep(at))
        pending.trySend(Unit)
    }

    internal fun begin(name: String): Operation? {
        val session = active ?: return null
        val at = SystemClock.elapsedRealtime() - session.started
        val id = session.operations.start(name, at)
        session.incidents.note(at, "task#$id start $name")
        pending.trySend(Unit)
        return Operation(session.operations, id)
    }

    internal class Operation(private val owner: DiagnosticOperations, private val id: Long) {
        fun step(stage: DiagnosticStep, count: Int? = null) {
            val session = active ?: return
            if (session.operations !== owner) return
            val at = SystemClock.elapsedRealtime() - session.started
            owner.step(id, stage, count, at)
            session.incidents.note(at, "task#$id $stage")
            pending.trySend(Unit)
        }

        fun end(code: String) {
            val session = active ?: return
            if (session.operations !== owner) return
            val at = SystemClock.elapsedRealtime() - session.started
            owner.end(id, code, at)
            session.incidents.note(at, "task#$id end")
            pending.trySend(Unit)
        }
    }

    @JvmStatic fun result(target: String, reason: String, failed: Boolean = false) {
        val session = active ?: return
        if (failed && target != "import" && !target.startsWith("ui:") &&
            !target.startsWith("interceptor:") && !target.startsWith("callback:")) {
            incident(target, "BUSINESS_FAILURE")
        }
        session.result(target, reason, failed)
        pending.trySend(Unit)
    }

    private fun append(stage: String, detail: String, deduplicate: Boolean) {
        val session = active ?: return
        if (session.append(stage, detail.take(MAX_DETAIL_LENGTH), deduplicate)) pending.trySend(Unit)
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
            val deep = session.deep(now)
            if (session.calls.record(key, outcome, failed, durationUs, at, replaced, edited, deep)) {
                if (deep) session.incidents.note(at, "$key $outcome")

                session.append(stage, "$key $outcome durationUs=$durationUs".take(MAX_DETAIL_LENGTH), false)
            }
        }
        pending.trySend(Unit)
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
        session.log(origin?.toString() ?: "unknown", detail, priority >= android.util.Log.WARN || error != null)
        session.append("moduleLog", "$detail at=$origin", true)
        pending.trySend(Unit)
    }

    private class Session(val file: File, val header: String) {
        val started = SystemClock.elapsedRealtime()
        private val lines = ArrayDeque<String>(MAX_EVENTS)
        private val overlays = ArrayDeque<String>(8)
        private val previous = mutableMapOf<String, String>()
        private val pinned = LinkedHashMap<String, String>()
        private val navigation = LinkedHashMap<String, String>()
        private var pinnedChars = 0
        private var traceChars = 0
        private var evicted = 0
        val pendingViews = java.util.WeakHashMap<android.view.View, Boolean>()
        val calls = DiagnosticCalls()
        val incidents = DiagnosticIncidents()
        @Volatile var deepUntil = 0L
        fun deep(now: Long) = now < deepUntil
        val operations = DiagnosticOperations()
        private val results = DiagnosticResults()
        private val logs = DiagnosticResults()

        @Synchronized fun log(source: String, detail: String, failed: Boolean) {
            logs.add(source, detail, failed, SystemClock.elapsedRealtime() - started)
        }

        @Synchronized fun result(target: String, reason: String, failed: Boolean) {
            results.add(target, reason, failed, SystemClock.elapsedRealtime() - started)
        }

        @Synchronized
        fun append(stage: String, detail: String, deduplicate: Boolean): Boolean {
            if (deduplicate && previous.put(stage, detail) == detail) return false
            val line = "+${SystemClock.elapsedRealtime() - started} ms · $stage · $detail"
            if (stage == "playerOverlay") {
                if (overlays.size == 8) overlays.removeFirst()
                overlays.addLast(line)
                return true
            }
            if (stage in NAVIGATION_STAGES || stage.startsWith("tabs[") || stage.startsWith("playerTip:") || stage == "moreClearance") navigation[stage] = line
            if (stage.startsWith("nativeTabs") || stage in INITIAL_STAGES || stage == "hookInstall") {
                val key = when (stage) {
                    "hookInstall", "binding", "hookPlan", "hookMiss" -> stage + detail
                    else -> stage
                }
                if (key !in pinned && pinnedChars + line.length <= MAX_PINNED_CHARS) {
                    pinned[key] = line
                    pinnedChars += line.length
                }
            }
            while (lines.size == MAX_EVENTS || traceChars + line.length > MAX_TRACE_CHARS) {
                traceChars -= lines.removeFirst().length
                evicted++
            }
            lines.addLast(line)
            traceChars += line.length
            return true
        }

        fun snapshot(): String = buildString {
            val callStats: DiagnosticCalls
            val business: DiagnosticResults
            val logStats: DiagnosticResults
            val targets: List<String>
            val nav: List<String>
            val recent: List<String>
            val events: List<String>
            val discarded: Int
            synchronized(this@Session) {
                callStats = calls.snapshot()
                business = results.snapshot()
                logStats = logs.snapshot()
                targets = pinned.values.toList()
                nav = navigation.values.toList()
                recent = overlays.toList()
                events = lines.toList()
                discarded = evicted
            }
            appendLine(header)
            appendLine("olderEventsDiscarded=$discarded")
            appendLine("deepTraceRemainingMs=${(deepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)}")
            incidents.writeTo(this)
            operations.writeTo(this)
            callStats.writeFeatures(this, me.kofua.qmhelper.hook.HookReporter.lastResults.associate { it.feature to it.status.name })
            callStats.writeTo(this)
            business.writeTo(this)
            logStats.writeTo(this, "Module log summary")
            appendLine("Initial targets and layout")
            targets.forEach { appendLine(it) }
            if (nav.isNotEmpty()) {
                appendLine("Latest bottom navigation")
                nav.forEach { appendLine(it) }
            }
            if (recent.isNotEmpty()) {
                appendLine("Recent player overlays")
                recent.forEach { appendLine(it) }
            }
            appendLine("Recent events")
            events.forEach { appendLine(it) }
        }
    }
}
