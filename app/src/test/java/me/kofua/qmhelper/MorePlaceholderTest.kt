package me.kofua.qmhelper

import me.kofua.qmhelper.hook.MorePlaceholder
import org.junit.Assert.assertEquals
import org.junit.Test

class MorePlaceholderTest {
    private val header = "blank space header"
    private val footer = "blank space footer"
    private val gap = "blank space"
    private fun positions(rows: List<String?>) =
        (-1..rows.size + 2).filter { MorePlaceholder.matches(it, rows.size, rows::get) }

    @Test fun onlyCompleteEmptyGroupsUseSpacers() {
        val rows = listOf("entry", header, footer, gap, header, "item", footer, gap, header, footer)
        assertEquals(listOf(3, 4, 5, 10, 11), positions(rows))
        assertEquals("item", rows[5])
    }

    @Test fun unknownAndTruncatedRowsKeepTheirTypes() {
        assertEquals(emptyList<Int>(), positions(listOf(footer, gap, header, null, footer, gap, header)))
        assertEquals(emptyList<Int>(), positions(emptyList()))
    }

    @Test fun restoredItemImmediatelyDisablesPlaceholders() {
        val rows = mutableListOf(header, footer, gap)
        assertEquals(listOf(2, 3, 4), positions(rows))
        rows.add(1, "restored")
        assertEquals(emptyList<Int>(), positions(rows))
    }

    @Test fun adapterNamesFollowHostVersions() {
        assertEquals("com.tencent.qqmusic.fragment.morefeatures.n0", MorePlaceholder.adapterName(7858))
        assertEquals("com.tencent.qqmusic.fragment.morefeatures.l0", MorePlaceholder.adapterName(7903))
        assertEquals(null, MorePlaceholder.adapterName(7904))
    }
}
