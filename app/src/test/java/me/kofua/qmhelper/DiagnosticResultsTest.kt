package me.kofua.qmhelper

import me.kofua.qmhelper.utils.*
import org.junit.Assert.*
import org.junit.Test

class DiagnosticResultsTest {
    @Test fun snapshotsDoNotObserveLaterUpdates() {
        val calls = DiagnosticCalls()
        val results = DiagnosticResults()
        calls.record("a", "ok", false, 1, 0)
        results.add("a", "ok", false, 0)
        val first = calls.snapshot()
        val second = results.snapshot()
        calls.record("a", "late", true, 2, 1)
        results.add("a", "late", true, 1)
        val text = buildString { first.writeTo(this); second.writeTo(this) }
        assertTrue(text.contains("calls=1"))
        assertTrue(text.contains("counts={ok=1}"))
        assertFalse(text.contains("late=1"))
        assertFalse(text.contains("1ms late"))
    }

    @Test fun redactsUnreviewedMessagesEvenWithValidPrefix() {
        val ok = "推广：已接管 12 处"
        assertEquals(ok, safeLogSummary(ok))
        for (unsafe in listOf("$ok token=secret", "$ok\nprivate", "补封面：已写入 private.mp3",
            "https://example.org?q=private", "Config: 12345678", RuntimeException("private"))) {
            assertEquals("[omitted]", safeLogSummary(unsafe))
        }
    }

    @Test fun keepsFirstAndMostRecentFailuresAcrossFlood() {
        val summary = DiagnosticResults()
        summary.add("file", "FIRST", true, 1)
        summary.add("file", "LAST", true, 2)
        repeat(10000) { summary.add("file", "OK", false, 3) }
        val text = buildString { summary.writeTo(this) }
        assertTrue(text.contains("firstFailure=+1ms FIRST"))
        assertTrue(text.contains("lastFailure=+2ms LAST"))
        assertTrue(text.contains("OK=10000"))
    }

    @Test fun operationsKeepPairsAcrossInterleavedTasksAndBoundMemory() {
        val ops = DiagnosticOperations()
        val slow = ops.start("slow", 1)
        repeat(100) { ops.end(ops.start("fast", 2), "DONE", 3) }
        ops.start("stillRunning", 4)
        ops.end(slow, "ERROR", 11)
        ops.end(slow, "DUPLICATE", 12)
        val log = buildString { ops.writeTo(this) }
        assertTrue(log.contains("discarded=37"))
        assertTrue(log.contains("slow start=+1ms end=+11ms durationMs=10 result=ERROR"))
        assertTrue(log.contains("stillRunning start=+4ms PENDING"))
        assertFalse(log.contains("DUPLICATE"))
    }

    @Test fun hookFloodCountsInvocationsAndRetainsChangesAndFailures() {
        val calls = DiagnosticCalls()
        val kept = (1..6400).count { calls.record("feature", "same", false, 10, 1) }
        assertEquals(103, kept)
        assertTrue(calls.record("feature", "edited", false, 120, 2, true, true))
        repeat(2) { assertTrue(calls.record("feature", "error", true, 9, 3)) }
        assertTrue(calls.record("other", "same", false, 1, 4))
        val text = buildString { calls.writeTo(this) }
        assertTrue(text.contains("feature calls=6403 failures=2 sampled=106 replaced=1 argsEdited=1 maxUs=120"))
        assertTrue(text.contains("other calls=1"))
    }

    @Test fun stepsAreBoundToOneTaskAndLateWritesAreIgnored() {
        val ops = DiagnosticOperations()
        val first = ops.start("import", 10)
        val second = ops.start("scan", 12)
        ops.step(second, DiagnosticStep.FILES, 111, 20)
        ops.step(first, DiagnosticStep.READ, null, 22)
        ops.end(first, "ERROR", 25)
        ops.step(first, DiagnosticStep.WRITE, null, 30)
        val lines = buildString { ops.writeTo(this) }.lines()
        assertTrue(lines[1].endsWith("steps=[+12ms READ]"))
        assertTrue(lines[2].endsWith("PENDING steps=[+8ms FILES=111]"))
    }

    @Test fun runtimeDoesNotInferSuccessFromInstallationOrDoubleCountCallbacks() {
        val calls = DiagnosticCalls()
        for (stage in listOf("enter", "callback", "exit")) {
            calls.record("A before $stage method", "ok", false, 0, 1, replaced = stage == "callback")
        }
        val log = buildString { calls.writeFeatures(this, mapOf("A" to "PARTIAL", "B" to "SUCCESS")) }
        assertTrue(log.contains("A install=PARTIAL runtime=APPLIED entered=1 exited=1"))
        assertTrue(log.contains("B install=SUCCESS runtime=NO_EVIDENCE"))
    }

    @Test fun hiddenVerificationNeedsAnAttachedView() {
        assertEquals(RuntimeState.DETACHED, visibilityResult(false, false))
        assertEquals(RuntimeState.DETACHED, visibilityResult(false, true))
        assertEquals(RuntimeState.VERIFIED, visibilityResult(true, true))
        assertEquals(RuntimeState.REVERTED, visibilityResult(true, false))
    }

    @Test fun snapshotsKeepContextAndSymbolsButNeverExceptionMessages() {
        val incidents = DiagnosticIncidents()
        val error = IllegalArgumentException("private-contents")
        incidents.note(1, "READ")
        incidents.capture(2, "import", "FIRST", "Settings", error, true)
        repeat(100) { incidents.note(3, "AFTER$it") }
        incidents.capture(4, "import", "SECOND", null, error, false)
        incidents.capture(5, "import", "LAST", null, error, false)
        val log = buildString { incidents.writeTo(this) }
        assertTrue(log.contains("before +1ms READ"))
        assertTrue(log.contains("after +3ms AFTER2"))
        assertTrue(log.contains("DiagnosticResultsTest#snapshots"))
        assertTrue(log.contains("reason=LAST"))
        assertFalse(log.contains("private-contents"))
        assertFalse(log.contains("SECOND"))
        assertFalse(log.contains("after +3ms AFTER3"))
    }

    @Test fun deepModeOverridesSamplingOnlyWhileEnabled() {
        val calls = DiagnosticCalls()
        repeat(4) { calls.record("hot", "OK", false, 1, 1) }
        assertTrue(calls.record("hot", "OK", false, 1, 2, deep = true))
        assertFalse(calls.record("hot", "OK", false, 1, 3))
    }

    @Test fun refusesMissingOrPreviousRecording() {
        assertFalse(sameRecording(null, "old file"))
        assertFalse(sameRecording("a", "recordingId=b startedAtMs=42"))
        assertFalse(sameRecording("a", "recordingId= startedAtMs=42"))
        assertTrue(sameRecording("a", "module\ndevice\nprocess=player\nrecordingId=a startedAtMs=42"))
    }

    @Test fun firstFailureSurvivesRepeatedSuccess() {
        val summary = DiagnosticResults()
        summary.add("badge", "NO_FIELDS", true, 15)
        repeat(5000) { summary.add("badge", "OK", false, 16) }
        val text = buildString { summary.writeTo(this) }
        assertTrue(text.contains("firstFailure=+15ms NO_FIELDS"))
        assertTrue(text.contains("latest=+16ms OK"))
        assertTrue(text.contains("OK=5000"))
    }

    @Test fun limitsNumberOfTargetsAndReasons() {
        val summary = DiagnosticResults()
        repeat(100) { summary.add("target$it", "OK", false, 0) }
        repeat(100) { summary.add("target0", "code$it", false, 0) }
        val text = buildString { summary.writeTo(this) }
        assertTrue(text.contains("overflow=4"))
        assertTrue(text.contains("OTHER=77"))
    }
}
