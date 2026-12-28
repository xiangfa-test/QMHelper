package me.kofua.qmhelper

import me.kofua.qmhelper.hook.handleReminderClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkReminderTest {
    private val reports = mutableListOf<String>()
    private lateinit var checkLater: () -> Unit
    private var off: Boolean? = false
    private var calls = 0

    private fun click(
        save: () -> Boolean = { off = true; true },
        original: () -> Any? = { ++calls },
    ) = handleReminderClick(save, original, { off }, { checkLater = it }) { reason, failed ->
        reports.add(if (failed) "!$reason" else reason)
    }

    @Test fun savesBeforePlaybackAndChecksAfterwards() {
        val result = click(original = { assertEquals(true, off); ++calls })
        assertEquals(1, result)
        checkLater()
        assertEquals(1, calls)
        assertEquals(listOf("TRIGGERED", "APPLIED", "CONFIRMED"), reports)
    }

    @Test fun doesNotRewriteAChangedSetting() {
        click()
        off = false
        checkLater()
        assertEquals(false, off)
        assertEquals("!REVERTED", reports.last())
    }

    @Test fun originalCanRecoverFromFailedCommit() {
        click(save = { false }, original = { off = true; ++calls })
        checkLater()
        assertEquals(1, calls)
        assertEquals(listOf("TRIGGERED", "!WRITE_FAILED", "APPLIED", "CONFIRMED"), reports)
    }

    @Test fun missingStorageDoesNotCountAsSuccess() {
        off = null
        click(save = { error("storage unavailable") })
        checkLater()
        assertEquals(1, calls)
        assertEquals(listOf("TRIGGERED", "!WRITE_FAILED", "!READ_FAILED", "!READ_FAILED"), reports)
    }

    @Test fun failedReadbackIsNotReportedAsReversion() {
        click(original = { off = false })
        checkLater()
        assertEquals(listOf("TRIGGERED", "!NOT_APPLIED", "!NOT_APPLIED"), reports)
    }

    @Test fun diagnosticsCannotInterruptPlayback() {
        val result = handleReminderClick(
            save = { true },
            original = { ++calls },
            read = { error("getter unavailable") },
            later = { error("no handler") },
            record = { _, _ -> error("recorder unavailable") },
        )
        assertEquals(1, result)
        assertEquals(1, calls)
    }

    @Test fun neverRetriesOrSwallowsPlaybackFailure() {
        val failure = IllegalStateException()
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            click(original = { calls++; throw failure })
        })
        assertEquals(1, calls)
        assertEquals(listOf("TRIGGERED"), reports)
    }
}
