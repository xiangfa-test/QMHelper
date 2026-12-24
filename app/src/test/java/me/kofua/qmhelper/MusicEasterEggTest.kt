package me.kofua.qmhelper

import me.kofua.qmhelper.setting.MusicEasterEgg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicEasterEggTest {
    @Test fun reminderRunsOncePerEntryWithoutRequiringAnUnlock() {
        val first = MusicEasterEgg("A", "1", songMid = "001abc")
        val next = MusicEasterEgg("B", "2", songId = 123L)
        assertTrue(next.needsReminder(null))
        assertTrue(next.needsReminder(""))
        assertTrue(next.needsReminder(first.unlockToken))
        assertEquals(false, next.needsReminder(next.unlockToken))
    }

    @Test fun playbackRequiresOneUsableIdentifier() {
        assertTrue(runCatching { MusicEasterEgg("A", "1") }.isFailure)
        assertTrue(runCatching { MusicEasterEgg("A", "1", songId = 0) }.isFailure)
        assertTrue(runCatching { MusicEasterEgg("A", "1", songMid = " ") }.isFailure)
        assertTrue(runCatching { MusicEasterEgg("A", "1", 123L, "abc") }.isFailure)
    }

    @Test fun currentEntryUsesVerifiedDetailAndSingleToast() {
        val egg = MusicEasterEgg.current
        assertEquals("003f74h73jn7jh", egg.songMid)
        assertEquals("https://y.qq.com/n/ryqq_v2/songDetail/003f74h73jn7jh", egg.detailUrl)
        assertEquals(listOf("人生几十年~ 总会有风雨来陪~"), egg.toastMessages)
        assertEquals("哦~~~~", egg.notificationText)
        assertTrue(egg.needsReminder(MusicEasterEgg.history[1].unlockToken))
    }

    @Test fun observerHasTwoToastsAndOneIndependentNotification() {
        val egg = MusicEasterEgg.history.single { it.songId == 599899506L }
        assertEquals("雾中观察者，被黑夜侵蚀者", egg.menuTitle)
        assertEquals(listOf("寒雾中的史前巨龙", "历史洪流交错时的沉默见证者"), egg.toastMessages)
        assertEquals("她是一位观察者，也是黑夜的侵蚀者", egg.notificationText)
    }

    @Test fun historyKeepsOriginalUnlockAndPlayableEntries() {
        val history = MusicEasterEgg.history
        assertEquals(MusicEasterEgg.current, history.first())
        assertTrue(history.any { it.unlockToken == "001bJ9vS49MmOi:赞美挽昼女士！" })
        assertEquals(history.size, history.distinctBy { it.unlockToken }.size)
        assertTrue(history.all { it.menuTitle.isNotBlank() && ((it.songId ?: 0L) > 0 || !it.songMid.isNullOrBlank()) && it.introducedIn.isNotBlank() })
    }
}
