package me.kofua.qmhelper

import me.kofua.qmhelper.hook.GreenTrialOffer
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GreenTrialOfferTest {
    @Test
    fun acceptsRewardMarkerWithoutOneSpecificTitle() {
        assertTrue(GreenTrialOffer.matches("""{"exp_ext":{"is_reward_one_day_vip":1}}"""))
        assertTrue(GreenTrialOffer.matches("""{"exp_ext":{"is_reward_one_day_vip":1.0}}"""))
        val nested = JSONObject().put("exp_ext", JSONObject().put("is_reward_one_day_vip", true).toString())
        assertTrue(GreenTrialOffer.matches(JSONObject().put("popupData", nested).toString()))
    }

    @Test
    fun acceptsOneDayTitleAndLeavesOtherOffersAlone() {
        assertTrue(GreenTrialOffer.matches("""{"title_text":"恭喜获得 １天豪华绿钻体验卡"}"""))
        assertFalse(GreenTrialOffer.matches("""{"title_text":"恭喜获得21天豪华绿钻体验卡"}"""))
        assertFalse(GreenTrialOffer.matches("""{"is_reward_one_day_vip":0,"title":"开通豪华绿钻"}"""))
        assertFalse(GreenTrialOffer.matches("is_reward_one_day_vip"))
    }

    @Test
    fun asyncTaskMustBeTheBlockingRewardPopup() {
        val offer = JSONObject().put("is_reward_one_day_vip", 1)
        val data = JSONObject().put("extParam", offer)
        val rsp = JSONObject().put("rsp", data)
        assertFalse(GreenTrialOffer.matchesRewardTask(rsp.toString()))
        offer.put("vip_blocking_popup", "1")
        assertTrue(GreenTrialOffer.matchesRewardTask(rsp.toString()))
    }
}
