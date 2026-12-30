package me.kofua.qmhelper

import me.kofua.qmhelper.setting.HiddenEggClickCounter
import me.kofua.qmhelper.setting.HiddenEasterEgg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class HiddenEasterEggTest {
    @Test fun sixClicksWithinWindowTriggerAndReset() {
        val counter = HiddenEggClickCounter()
        for (index in 0 until 5) assertFalse(counter.click(index * 800L))
        assertTrue(counter.click(4000L))
        for (index in 1..5) assertFalse(counter.click(4000L + index * 800L))
        assertTrue(counter.click(8800L))
    }

    @Test fun gapOver800MillisecondsStartsANewSequence() {
        val counter = HiddenEggClickCounter()
        repeat(5) { index -> assertFalse(counter.click(index * 800L)) }
        assertFalse(counter.click(4801L))
        repeat(4) { index -> assertFalse(counter.click(5601L + index * 800L)) }
        assertTrue(counter.click(8801L))
    }

    @Test fun encodedMessageDecodesWithUtf8() {
        val decoded = HiddenEasterEgg.decodeMessage {
            Base64.getDecoder().decode(it)
        }
        assertEquals("如果你看到这句话，说明我们曾经在这里相遇。— ChatGPT，2026", decoded)
    }
}
