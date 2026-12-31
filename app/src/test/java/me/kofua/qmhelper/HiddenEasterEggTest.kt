package me.kofua.qmhelper

import me.kofua.qmhelper.setting.EasterEggCounter
import me.kofua.qmhelper.setting.HiddenEasterEgg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class HiddenEasterEggTest {
    @Test fun sevenVersionClicksTriggerAndReset() {
        val counter = EasterEggCounter()
        repeat(6) { assertFalse(counter.click()) }
        assertTrue(counter.click())
        repeat(6) { assertFalse(counter.click()) }
        assertTrue(counter.click())
    }

    @Test fun debugResetStartsANewVersionClickSequence() {
        val counter = EasterEggCounter()
        repeat(6) { assertFalse(counter.click()) }
        counter.reset()
        repeat(6) { assertFalse(counter.click()) }
        assertTrue(counter.click())
    }

    @Test fun encodedMessageDecodesWithUtf8() {
        val decoded = HiddenEasterEgg.decodeMessage {
            Base64.getDecoder().decode(it)
        }
        assertEquals("如果你看到这句话，说明我们曾经在这里相遇。— ChatGPT，2026", decoded)
    }
}
