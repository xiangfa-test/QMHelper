package me.kofua.qmhelper

import me.kofua.qmhelper.hook.VipPromoHook
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MinibarDtsPromotionTest {
    @Test
    fun matchesDtsPromotionCopy() {
        assertTrue(VipPromoHook.isDtsPromotion("用DTS音效开启影院级听觉盛宴 立即使用>"))
        assertTrue(VipPromoHook.isDtsPromotion("用dts音效开启影院级听觉盛宴"))
    }

    @Test
    fun keepsOtherPromotionsAndAudioStatusMessages() {
        assertFalse(VipPromoHook.isDtsPromotion("DTS音效已开启"))
        assertFalse(VipPromoHook.isDtsPromotion("用其他音效开启影院级听觉盛宴 立即使用>"))
        assertFalse(VipPromoHook.isDtsPromotion("开通会员享上亿曲库，立即开通"))
    }
}
