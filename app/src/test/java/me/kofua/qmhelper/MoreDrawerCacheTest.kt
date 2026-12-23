package me.kofua.qmhelper

import me.kofua.qmhelper.hook.MoreDrawerCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreDrawerCacheTest {
    @Test
    fun changingFiltersRestoresOriginalObjectsBeforeProjectingAgain() {
        val first = Row("A")
        val second = Row("B")
        val rows = mutableListOf<Any?>(first, second)
        cache.apply(rows, setOf("B"))
        val hit = cache.apply(rows, setOf("B"))
        assertSame(hit, cache.apply(rows, setOf("B")))
        cache.apply(rows, setOf("A"))
        assertSame(second, rows.first())
        assertFalse(rows.contains(first))
    }

    @Test fun skipsOnlyEmptyGroupsAndRestoresTheirRows() {
        val header = Row("blank space header")
        val footer = Row("blank space footer")
        val gap = Row("blank space")
        val item = Row("A")
        val entry = Row("Q音助手")
        val rows = mutableListOf<Any?>(entry, header, item, footer, gap, header, null, footer)
        cache.apply(rows, setOf("A"))
        assertEquals(listOf(entry, header, null, footer), rows)
        cache.apply(rows, emptySet())
        assertEquals(listOf(entry, header, item, footer, gap, header, null, footer), rows)
    }

    private class Row(var title: String)
    private val cache = MoreDrawerCache("Q音助手", { (it as? Row)?.title }, { Row("Q音助手") })

    @Test
    fun reusesPlanForANewDrawerWithoutReusingItsHostRows() {
        val hidden = setOf("小游戏中心")
        val first = mutableListOf<Any?>(Row("设置"), Row("小游戏中心"))
        assertTrue(cache.apply(first, hidden).addedEntry)
        val settled = cache.apply(first, hidden)
        assertTrue(settled.cacheHit)
        assertFalse(settled.changed)

        val newSettings = Row("设置")
        val reopened = mutableListOf<Any?>(newSettings, Row("小游戏中心"))
        assertTrue(cache.apply(reopened, hidden).cacheHit)
        assertSame(newSettings, reopened[0])
        assertEquals(listOf("设置", "Q音助手"), reopened.titles())
    }

    @Test
    fun keepsBothTheInitialAndRefreshedDrawerPlans() {
        val hidden = setOf("小游戏中心")
        fun drawer(vararg titles: String) = titles.mapTo(mutableListOf<Any?>()) { Row(it) }
        assertFalse(cache.apply(drawer("设置", "小游戏中心"), hidden).cacheHit)
        assertFalse(cache.apply(drawer("设置", "活动", "小游戏中心"), hidden).cacheHit)
        assertTrue(cache.apply(drawer("设置", "小游戏中心"), hidden).cacheHit)
        assertTrue(cache.apply(drawer("设置", "活动", "小游戏中心"), hidden).cacheHit)
    }

    @Test
    fun changesPreferencesWithoutDuplicatingTheModuleEntry() {
        val promotion = Row("未成年人模式")
        val rows = mutableListOf<Any?>(Row("设置"), promotion)
        cache.apply(rows, setOf("青少年模式"))
        val entry = rows[1]

        val update = cache.apply(rows, emptySet())
        assertFalse(update.cacheHit)
        assertTrue(update.changed)
        assertEquals(listOf("设置", "Q音助手", "未成年人模式"), rows.titles())
        assertSame(entry, rows[1])
        assertSame(promotion, rows[2])
    }

    @Test
    fun detectsAnInPlaceTitleChangeEvenWhenTheListSizeIsTheSame() {
        val dynamic = Row("活动")
        val rows = mutableListOf<Any?>(Row("设置"), dynamic)
        val hidden = setOf("小游戏中心")
        cache.apply(rows, hidden)
        dynamic.title = "小游戏中心"

        val update = cache.apply(rows, hidden)
        assertFalse(update.cacheHit)
        assertEquals(listOf("设置", "Q音助手"), rows.titles())
    }

    @Test
    fun retriesTheEntryBuilderAfterAFailedFirstAttempt() {
        var ready = false
        val retrying = MoreDrawerCache("Q音助手", { (it as? Row)?.title }, {
            if (ready) Row("Q音助手") else null
        })
        val rows = mutableListOf<Any?>(Row("设置"))
        assertFalse(retrying.apply(rows, emptySet()).addedEntry)
        ready = true
        assertTrue(retrying.apply(rows, emptySet()).addedEntry)
        assertEquals(listOf("设置", "Q音助手"), rows.titles())
    }

    private fun List<Any?>.titles() = map { (it as? Row)?.title }
}
