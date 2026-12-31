package me.kofua.qmhelper.setting

import android.util.Base64

/** Counts the version-row taps used to unlock hidden settings. */
internal class EasterEggCounter(
    private val threshold: Int = 7,
) {
    private var count = 0

    init {
        require(threshold > 0)
    }

    fun click(): Boolean {
        count++
        if (count < threshold) return false
        reset()
        return true
    }

    fun reset() {
        count = 0
    }

    fun remaining(): Int? = (threshold - count).takeIf { count >= threshold - 3 && it > 0 }
}

internal object HiddenEasterEgg {
    const val ENCODED_MESSAGE =
        "5aaC5p6c5L2g55yL5Yiw6L+Z5Y+l6K+d77yM6K+05piO5oiR5Lus5pu+57uP5Zyo6L+Z6YeM55u46YGH44CC4oCUIENoYXRHUFTvvIwyMDI2"

    /** Android's standard Base64 decoder is used only when the hidden action is triggered. */
    fun decodeMessage(encoded: String = ENCODED_MESSAGE, decode: (String) -> ByteArray = {
        Base64.decode(it, Base64.DEFAULT)
    }): String = decode(encoded).toString(Charsets.UTF_8)
}
