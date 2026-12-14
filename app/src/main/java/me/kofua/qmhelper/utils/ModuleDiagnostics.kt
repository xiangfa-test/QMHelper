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
        val header = "QMHelper ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · QQ Music $hostVersion\n" +
            "device=${Build.MODEL} sdk=${Build.VERSION.SDK_INT} density=${metrics.density} " +
            "dpi=${metrics.densityDpi} fontScale=${configuration.fontScale} " +
            "screen=${metrics.widthPixels}x${metrics.heightPixels}px smallestWidth=${configuration.smallestScreenWidthDp}dp"
        val process = HookEnv.processName.ifEmpty { context.packageName }
        val suffix = process.substringAfter(':', "").replace(Regex("[^A-Za-z0-9_]"), "_")
        val filename = if (suffix.isEmpty()) FILE_NAME else "$PROCESS_FILE_PREFIX$suffix.txt"
        val session = Session(File(context.cacheDir, filename), "$header\nprocess=$process")
        latest = session
        active = session
        writer.start()
        event("recording", "start")
        if (suffix.isNotEmpty()) mainScope.launch(Dispatchers.IO) {
            while (active === session) {
                delay(2_000)
                if (!sPrefs.getBoolean(KEY, false)) setEnabled(context, false)
            }
        }
    }

    @JvmStatic fun event(stage: String, detail: String) = append(stage, detail, deduplicate = false)
    @JvmStatic fun changed(stage: String, detail: String) = append(stage, detail, deduplicate = true)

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
                if (current != null) output.write(current.snapshot()) else output.write(archived.readText())
                val children = context.cacheDir.listFiles { _, name ->
                    name.startsWith(PROCESS_FILE_PREFIX) && name.endsWith(".txt")
                }.orEmpty().sortedByDescending { it.lastModified() }.take(6)
                for (child in children) {
                    if (child.length() == 0L) continue
                    output.newLine()
                    runCatching { AtomicFile(child).openRead().bufferedReader().use { it.copyTo(output) } }
                }
            }
        }
    }

    internal fun target(executable: java.lang.reflect.Executable): String =
        executable.declaringClass.name + "#" + executable.name +
            executable.parameterTypes.joinToString(prefix = "(", postfix = ")") { it.simpleName }

    internal fun moduleLog(priority: Int, value: Any?) {
        if (!isRecording()) return
        val origin = Throwable().stackTrace.firstOrNull {
            it.className.startsWith("me.kofua.qmhelper.") &&
                it.className != Log::class.java.name && it.className != javaClass.name
        }
        val error = (value as? Throwable)?.javaClass?.simpleName
        // Existing logs may contain response bodies, preference values and song or account data.
        event("moduleLog", "priority=$priority at=$origin" + if (error == null) "" else " error=$error")
    }

    private class Session(val file: File, val header: String) {
        val started = SystemClock.elapsedRealtime()
        private val lines = ArrayDeque<String>(MAX_EVENTS)
        private val previous = mutableMapOf<String, String>()
        private val pinned = LinkedHashMap<String, String>()
        private val navigation = LinkedHashMap<String, String>()
        private var pinnedChars = 0
        private var traceChars = 0
        private var evicted = 0

        @Synchronized
        fun append(stage: String, detail: String, deduplicate: Boolean): Boolean {
            if (deduplicate && previous.put(stage, detail) == detail) return false
            val line = "+${SystemClock.elapsedRealtime() - started} ms · $stage · $detail"
            if (stage in NAVIGATION_STAGES || stage.startsWith("tabs[")) navigation[stage] = line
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

        @Synchronized
        fun snapshot(): String = buildString {
            appendLine(header)
            appendLine("olderEventsDiscarded=$evicted")
            appendLine("Initial targets and layout")
            pinned.values.forEach { appendLine(it) }
            if (navigation.isNotEmpty()) {
                appendLine("Latest bottom navigation")
                navigation.values.forEach { appendLine(it) }
            }
            appendLine("Recent events")
            lines.forEach { appendLine(it) }
        }
    }
}
