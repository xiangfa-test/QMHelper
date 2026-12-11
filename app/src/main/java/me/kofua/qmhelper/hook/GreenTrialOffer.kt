package me.kofua.qmhelper.hook

import org.json.JSONObject

/** Match the reward in the host's popup data, independent of the displayed ad creative. */
internal object GreenTrialOffer {
    private const val REWARD_MARKER = "is_reward_one_day_vip"
    private const val BLOCKING_POPUP = "vip_blocking_popup"
    private const val MAX_ENVELOPE_DEPTH = 6
    private val envelopes = listOf("exp_ext", "extParam", "popupData", "params", "rsp", "data")
    private val titleKeys = listOf("title_text", "title")
    private val oneDayTitle = Regex("(?<![\\p{Nd}])1天豪华绿钻体验卡|一天豪华绿钻体验卡")

    fun matches(raw: String): Boolean {
        if (REWARD_MARKER !in raw && "绿钻" !in raw && !raw.contains("\\u", ignoreCase = true)) {
            return false
        }
        return matchesObject(raw, depth = 0, requireBlockingPopup = false)
    }

    fun matchesRewardTask(raw: String): Boolean =
        REWARD_MARKER in raw && BLOCKING_POPUP in raw &&
            matchesObject(raw, depth = 0, requireBlockingPopup = true)

    private fun matchesObject(value: Any?, depth: Int, requireBlockingPopup: Boolean): Boolean {
        if (depth > MAX_ENVELOPE_DEPTH) return false
        val data = when (value) {
            is JSONObject -> value
            is String -> runCatching { JSONObject(value) }.getOrNull()
            else -> null
        } ?: return false
        if (data.isEnabled(REWARD_MARKER) && (!requireBlockingPopup || data.isEnabled(BLOCKING_POPUP))) {
            return true
        }
        if (!requireBlockingPopup && titleKeys.any { isTrialTitle(data.optString(it)) }) return true
        return envelopes.any { matchesObject(data.opt(it), depth + 1, requireBlockingPopup) }
    }

    private fun JSONObject.isEnabled(key: String): Boolean =
        optString(key).let { it == "1" || it.equals("true", ignoreCase = true) }

    private fun isTrialTitle(title: String): Boolean {
        val normalized = title.filterNot { it.isWhitespace() || it == '\u200B' }.replace('１', '1')
        return oneDayTitle.containsMatchIn(normalized)
    }
}
