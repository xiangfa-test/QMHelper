package me.kofua.qmhelper

import me.kofua.qmhelper.hook.clearSingerPromotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SingerPromotionTest {
    @Test fun clearsOnlyTheObservedEntry() {
        val delegate = Any()
        val args = arrayOf<Any?>(delegate, Any())
        assertEquals("CLEARED", clearSingerPromotion(args, 1, true))
        assertSame(delegate, args[0])
        assertNull(args[1])
    }

    @Test fun keepsSharedDataIntactWhenRebinding() {
        val header = mutableListOf("fans", "medals")
        val args = arrayOf<Any?>(header)
        assertEquals("CLEARED", clearSingerPromotion(args, 0, true))
        assertEquals("EMPTY", clearSingerPromotion(args, 0, true))
        assertEquals(listOf("fans", "medals"), header)
    }

    @Test fun disabledKeepsTheOriginalBinding() {
        val entry = Any()
        val args = arrayOf<Any?>(entry)
        assertEquals("DISABLED", clearSingerPromotion(args, 0, false))
        assertSame(entry, args[0])
    }
}
