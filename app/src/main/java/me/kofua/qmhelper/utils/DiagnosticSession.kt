package me.kofua.qmhelper.utils

import android.os.SystemClock
import java.io.File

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

/** Bounded in-memory diagnostic state. It does not own disk I/O or recording lifecycle. */
internal class DiagnosticSession(val file: File, val header: String) {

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
        val operations = DiagnosticOperations()
        private val results = DiagnosticResults()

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
            val targets: List<String>
            val nav: List<String>
            val recent: List<String>
            val events: List<String>
            val discarded: Int
            synchronized(this@DiagnosticSession) {
                callStats = calls.snapshot()
                business = results.snapshot()
                targets = pinned.values.toList()
                nav = navigation.values.toList()
                recent = overlays.toList()
                events = lines.toList()
                discarded = evicted
            }
            appendLine(header)
            appendLine("olderEventsDiscarded=$discarded")
            incidents.writeTo(this)
            operations.writeTo(this)
            callStats.writeFeatures(this, me.kofua.qmhelper.hook.HookReporter.lastResults.associate { it.feature to it.status.name })
            callStats.writeTo(this)
            business.writeTo(this)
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
