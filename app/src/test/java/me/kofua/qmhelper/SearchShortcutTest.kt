package me.kofua.qmhelper

import me.kofua.qmhelper.hook.matchesSettingsShortcut
import org.junit.Assert.*
import org.junit.Test

class SearchShortcutTest {
    @Test fun matchesOnlyWholeCommand() {
        assertTrue(matchesSettingsShortcut(StringBuilder("Q音助手")))
        assertTrue(matchesSettingsShortcut("q音助手"))
        for (query in listOf(null, "", "Q音助", "QQ音助手", "Q音助手歌曲", " Q音助手", "Q音助手 ")) {
            assertFalse(matchesSettingsShortcut(query))
        }
    }
}
