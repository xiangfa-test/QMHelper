package me.kofua.qmhelper

import me.kofua.qmhelper.hook.HomeTopTabOption
import me.kofua.qmhelper.hook.HomeTopTabOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTopTabOptionsTest {
    private val tabs = HomeTopTabOptions(
        listOf(
            HomeTopTabOption("6", "乐馆"),
            HomeTopTabOption("7", "听书／有声"),
            HomeTopTabOption("37", "刷歌"),
            HomeTopTabOption("ai_create_song", "AI 作歌"),
        )
    )

    @Test
    fun discoversServerTabsAndKeepsTheirIdentityAcrossReordering() {
        assertFalse(tabs.shouldHide("coin_test", 0, "金币", emptySet()))
        assertFalse(tabs.shouldHide("memory_test", 0, "记忆歌曲", emptySet()))
        val chosen = tabs.snapshot().single { it.label == "记忆歌曲" }.key
        assertTrue(tabs.shouldHide("memory_test", 0, "记忆歌曲", setOf(chosen)))
        assertFalse(tabs.shouldHide("coin_test", 0, "金币", setOf(chosen)))
        assertEquals(1, tabs.snapshot().count { it.key == chosen })
    }

    @Test
    fun preservesLegacyKeysAndMatchesRadarBeforeTheHostRenamesIt() {
        assertTrue(tabs.shouldHide("some_radar_id", 37, "雷达", setOf("37")))
        assertTrue(tabs.shouldHide("some_audio_id", 0, "有声", setOf("7")))
        assertTrue(tabs.shouldHide("ab_experiment", 0, "AI 作歌", setOf("ai_create_song")))
        assertTrue(tabs.shouldHide("06", 0, null, setOf("6")))
        assertEquals(4, tabs.snapshot().size)
    }

    @Test
    fun keepsRecommendationAndUsesTitleOnlyWhenNoUsableIdExists() {
        assertFalse(tabs.shouldHide("recommend", 0, "推荐", setOf("tab_id:recommend")))
        assertFalse(tabs.snapshot().any { it.label == "推荐" })
        assertFalse(tabs.shouldHide("-1", 0, "金币", emptySet()))
        val chosen = tabs.snapshot().single { it.label == "金币" }.key
        assertTrue(tabs.shouldHide("0", 0, "金币", setOf(chosen)))
    }
}
