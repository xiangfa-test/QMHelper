package me.kofua.qmhelper.setting

import android.util.Base64

/** Counts consecutive taps without retaining any View or Activity reference. */
internal class HiddenEggClickCounter(
    private val threshold: Int = 6,
    private val timeoutMs: Long = 800L,
) {
    private var count = 0
    private var lastClickAt = Long.MIN_VALUE

    init {
        require(threshold > 0)
        require(timeoutMs >= 0)
    }

    fun click(nowMs: Long): Boolean {
        if (lastClickAt != Long.MIN_VALUE && nowMs - lastClickAt > timeoutMs) count = 0
        count++
        lastClickAt = nowMs
        if (count < threshold) return false
        count = 0
        lastClickAt = Long.MIN_VALUE
        return true
    }
}

internal object HiddenEasterEgg {
    const val ENCODED_MESSAGE =
        "5aaC5p6c5L2g55yL5Yiw6L+Z5Y+l6K+d77yM6K+05piO5oiR5Lus5pu+57uP5Zyo6L+Z6YeM55u46YGH44CC4oCUIENoYXRHUFTvvIwyMDI2"

    /** Android's standard Base64 decoder is used only when the hidden action is triggered. */
    fun decodeMessage(encoded: String = ENCODED_MESSAGE, decode: (String) -> ByteArray = {
        Base64.decode(it, Base64.DEFAULT)
    }): String = decode(encoded).toString(Charsets.UTF_8)
}
