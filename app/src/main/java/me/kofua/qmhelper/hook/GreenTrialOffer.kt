package me.kofua.qmhelper.hook

import android.os.Bundle
import org.json.JSONObject

/** Match the reward in the host's popup data, independent of the displayed ad creative. */
internal object GreenTrialOffer {
    private const val REWARD_MARKER = "is_reward_one_day_vip"
    private const val BLOCKING_POPUP = "vip_blocking_popup"
    private const val MAX_ENVELOPE_DEPTH = 6
    private val envelopes = listOf("exp_ext", "extParam", "popupData", "params", "rsp", "data", "config", "HIPPY_EXT")
    private val titleKeys = listOf("title_text", "title")
    private val oneDayTitle = Regex("(?<![\\p{Nd}])1天豪华绿钻体验卡|一天豪华绿钻体验卡")

    fun matches(raw: String): Boolean {
        if (REWARD_MARKER !in raw && "绿钻" !in raw && !raw.contains("\\u", ignoreCase = true)) {
            return false
        }
        return matchesObject(raw, depth = 0, requireBlockingPopup = false)
    }

    fun matches(bundle: Bundle): Boolean = matchesObject(bundle, depth = 0, requireBlockingPopup = false)

    fun matchesRewardTask(raw: String): Boolean =
        REWARD_MARKER in raw && BLOCKING_POPUP in raw &&
            matchesObject(raw, depth = 0, requireBlockingPopup = true)

    private fun matchesObject(value: Any?, depth: Int, requireBlockingPopup: Boolean): Boolean {
        if (depth > MAX_ENVELOPE_DEPTH) return false
        @Suppress("DEPRECATION")
        val read: (String) -> Any? = when (value) {
            is JSONObject -> value::opt
            is Bundle -> value::get
            is String -> runCatching { JSONObject(value) }.getOrNull()?.let { it::opt } ?: return false
            else -> return false
        }
        if (isEnabled(read(REWARD_MARKER)) && (!requireBlockingPopup || isEnabled(read(BLOCKING_POPUP)))) {
            return true
        }
        if (!requireBlockingPopup && titleKeys.any { isTrialTitle(read(it) as? String ?: "") }) return true
        return envelopes.any { matchesObject(read(it), depth + 1, requireBlockingPopup) }
    }

    private fun isEnabled(value: Any?) = when (value) {
        is Number -> value.toDouble() == 1.0
        is String -> value == "1" || value.equals("true", ignoreCase = true)
        else -> value == true
    }

    private fun isTrialTitle(title: String): Boolean {
        val normalized = title.filterNot { it.isWhitespace() || it == '\u200B' }.replace('１', '1')
        return oneDayTitle.containsMatchIn(normalized)
    }
}
