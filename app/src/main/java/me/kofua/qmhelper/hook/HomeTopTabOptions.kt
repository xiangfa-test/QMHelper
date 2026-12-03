package me.kofua.qmhelper.hook

internal data class HomeTopTabOption(val key: String, val label: String)

/** Preference keys are independent of a tab's position in the host list. */
internal class HomeTopTabOptions(private val defaults: List<HomeTopTabOption>) {
    private val defaultsByKey = defaults.associateBy(HomeTopTabOption::key)
    private val discovered = linkedMapOf<String, HomeTopTabOption>()

    @Synchronized
    fun snapshot(): List<HomeTopTabOption> = defaults + discovered.values

    fun shouldHide(tabId: String?, nativeId: Int?, title: String?, hidden: Set<String>): Boolean {
        val name = title?.trim().orEmpty()
        val normalized = name.filterNot(Char::isWhitespace)
        if (normalized == "推荐") return false

        val rawId = tabId?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it != "-1" }
        val legacyId = rawId?.toIntOrNull()?.toString()
        val nativeKey = nativeId?.takeIf { it > 0 }?.toString()
        val alias = when (normalized) {
            "听书", "有声" -> "7"
            "AI作歌" -> "ai_create_song"
            "刷歌", "雷达", "音乐雷达" -> "37"
            else -> defaults.firstOrNull { it.label == name }?.key
        }
        val known = defaultsByKey[alias] ?: defaultsByKey[legacyId] ?: defaultsByKey[nativeKey]
        val option = known ?: name.takeIf(String::isNotEmpty)?.let {
            val key = when {
                rawId != null -> "tab_id:$rawId"
                nativeKey != null -> "tab_native:$nativeKey"
                else -> "tab_title:$normalized"
            }
            HomeTopTabOption(key, it)
        }
        if (known == null && option != null) {
            // Observe even filtered tabs so they can be deselected after a restart.
            synchronized(this) { discovered[option.key] = option }
        }
        return option?.key in hidden || legacyId in hidden || nativeKey in hidden
    }
}
