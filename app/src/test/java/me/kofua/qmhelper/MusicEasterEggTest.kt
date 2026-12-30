package me.kofua.qmhelper

import me.kofua.qmhelper.setting.MusicEasterEgg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun currentEntryUsesNativePlaybackAndSingleToast() {
        val egg = MusicEasterEgg.current
        assertEquals("003vrBXk0MCZeJ", egg.songMid)
        assertEquals(null, egg.detailUrl)
        assertEquals(false, egg.detailOnly)
        assertEquals(listOf("致青年", "致新年", "致拓金日"), egg.toastMessages)
        assertEquals("新艾利都 永不落幕！", egg.notificationText)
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

    @Test fun secondaryReminderDoesNotShowBeforeMainEggUnlock() {
        assertFalse(MusicEasterEgg.shouldRemindSecondary(null, null, "current"))
        assertFalse(MusicEasterEgg.shouldRemindSecondary("old", null, "current"))
    }

    @Test fun secondaryReminderShowsOnlyOnceForTheCurrentToken() {
        assertTrue(MusicEasterEgg.shouldRemindSecondary("current", null, "current"))
        assertFalse(MusicEasterEgg.shouldRemindSecondary("current", "current", "current"))
    }

    @Test fun secondaryReminderShowsAgainWhenTheUnlockTokenChanges() {
        assertTrue(MusicEasterEgg.shouldRemindSecondary("new", "old", "new"))
        assertFalse(MusicEasterEgg.shouldRemindSecondary("old", "old", "new"))
    }
}
