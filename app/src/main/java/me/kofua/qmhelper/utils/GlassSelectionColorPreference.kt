package me.kofua.qmhelper.utils

import java.util.Locale

internal object GlassSelectionColorPreference {
    // Keep the saved key for existing previews and configuration backups.
    const val KEY = "desktop_navigation_glass_text_color"
    private val hex = Regex("#?[0-9A-Fa-f]{6}")

    fun normalize(value: String): String? = value.trim().takeIf(hex::matches)?.let {
        "#" + it.removePrefix("#").uppercase(Locale.ROOT)
    }

    fun argb(value: String): Int? = normalize(value)?.substring(1)?.toInt(16)?.or(0xFF000000.toInt())
}
