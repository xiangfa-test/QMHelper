package me.kofua.qmhelper

import me.kofua.qmhelper.setting.MusicEasterEgg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicEasterEggTest {
    @Test fun historyKeepsOriginalUnlockAndPlayableEntries() {
        val history = MusicEasterEgg.history
        assertEquals(MusicEasterEgg.current, history.first())
        assertTrue(history.any { it.unlockToken == "001bJ9vS49MmOi:赞美挽昼女士！" })
        assertEquals(history.size, history.distinctBy { it.unlockToken }.size)
        assertTrue(history.all { it.menuTitle.isNotBlank() && it.songMid.isNotBlank() && it.introducedIn.isNotBlank() })
    }
}
