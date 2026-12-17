package me.kofua.qmhelper

import me.kofua.qmhelper.utils.*
import org.junit.Assert.*
import org.junit.Test

class DiagnosticResultsTest {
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
