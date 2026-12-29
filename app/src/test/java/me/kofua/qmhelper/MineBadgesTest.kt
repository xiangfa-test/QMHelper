package me.kofua.qmhelper

import me.kofua.qmhelper.hook.MineBadges
import me.kofua.qmhelper.hook.filterMineBadges
import me.kofua.qmhelper.setting.BackupPreferences
import org.junit.Assert.*
import org.junit.Test

class MineBadgesTest {
    private val vip = MineBadges.VIP
    private val medal = MineBadges.MEDAL

    @Test fun independentTogglesPreserveOrderAndAllowLaterBadgesToFit() {
        val icons = arrayListOf(medal, "other", vip, medal, "last")
        assertEquals(2, filterMineBadges(icons, false, true) { it as String })
        assertEquals(listOf("other", vip, "last"), icons)
        assertEquals(1, filterMineBadges(icons, true, false) { it as String })
        assertEquals(listOf("other", "last"), icons)
    }

    @Test fun eitherOrBothMayBeAbsent() {
        val icons = arrayListOf<Any?>(null, medal, "unknown")
        assertEquals(0, filterMineBadges(icons, true, false) { it as? String })
        assertEquals(1, filterMineBadges(icons, true, true) { it as? String })
        assertEquals(listOf(null, "unknown"), icons)
        val pair = arrayListOf(vip, medal)
        assertEquals(2, filterMineBadges(pair, true, true) { it as String })
        assertTrue(pair.isEmpty())
    }

    @Test fun disabledSkipsLookupAndFailureLeavesOriginalList() {
        val icons = arrayListOf(vip, medal)
        assertEquals(0, filterMineBadges(icons, false, false) { error("unexpected lookup") })
        assertThrows(IllegalStateException::class.java) {
            filterMineBadges(icons, true, true) { if (it == vip) vip else error("missing method") }
        }
        assertEquals(listOf(vip, medal), icons)
    }

    @Test fun backupOnlyAcceptsBooleanValues() {
        for (key in listOf(vip, medal)) {
            assertTrue(BackupPreferences.accepts(key, true))
            assertFalse(BackupPreferences.accepts(key, "true"))
        }
    }
}
