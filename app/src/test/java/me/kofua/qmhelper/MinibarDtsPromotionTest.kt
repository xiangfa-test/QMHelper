package me.kofua.qmhelper

import me.kofua.qmhelper.hook.VipPromoHook.blockMinibarTip
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinibarDtsPromotionTest {
    @Test fun blocksEntirePlacementWithoutReadingText() {
        for (vip in listOf(false, true)) assertTrue(blockMinibarTip(true, vip) { error("text must not be inspected") })
    }

    @Test fun bothOffPassThroughWithoutReadingText() {
        assertFalse(blockMinibarTip(false, false) { error("text must not be inspected") })
    }

    @Test fun membershipOnlyKeepsOtherMessages() {
        assertTrue(blockMinibarTip(false, true) { "开通会员享上亿曲库，立即开通" })
        assertFalse(blockMinibarTip(false, true) { "解锁新体验：用AI唱这首歌试试" })
        assertFalse(blockMinibarTip(false, true) { null })
    }
}
