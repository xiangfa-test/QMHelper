package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.sPrefs

internal object PlayerMenuFilter {
    const val PREF = "hidden_player_menu_actions"
    val choices = linkedMapOf(
        "ACTION_ADD_TO_LIST" to "加到歌单", "ACTION_PLAY_MODE" to "播放模式", "ACTION_PLAY_LIST" to "播放列表",
        "ACTION_NEGATIVE_FEEDBACK" to "不喜欢", "ACTION_AUTO_CLOSE" to "定时关闭", "ACTION_SHARE_SONG" to "分享",
        "ACTION_PLAYER_STYLE" to "播放器样式", "ACTION_QPLAY" to "设备投放", "ACTION_VIEW_ALBUM" to "专辑",
        "ACTION_VIEW_SINGER" to "歌手", "ACTION_QUALITY" to "音质", "ACTION_RINGTONG_SETTING" to "设置铃声",
        "ACTION_BUY_SONG" to "单曲购买", "ACTION_LANDSCAPE_PLAYER" to "横屏模式", "ACTION_LAUNCH_TO_RADAR" to "启动时默认进入刷歌模式",
        "ACTION_AUDIO_SPEED" to "倍速", "ACTION_AUDIO_SETTING" to "播放设置", "ACTION_MUSIC_HEAT" to "加热歌曲",
        "ACTION_ACCOMPANIMENT_VOICE" to "伴唱模式"
    )

    // Preserve even empty groups: an empty outer list means 'use the other config'.
    fun filtered(source: Any?, hidden: Set<String>): List<MutableList<String>>? {
        if (hidden.isEmpty() || source !is List<*>) return null
        var changed = false
        val result = source.map { group ->
            if (group !is List<*>) return null
            val kept = ArrayList<String>()
            for (key in group) {
                if (key !is String) return null
                if (key in hidden) changed = true else kept.add(key)
            }
            kept
        }
        return result.takeIf { changed }
    }

    fun install(host: HostApi): Int {
        val build = host.featureMethod(FeatureMethod.PLAYER_MENU_BUILD) ?: return 0
        val type = build.parameterTypes.first()
        val groups = runCatching { type.getDeclaredField("groups").apply { isAccessible = true } }.getOrNull() ?: return 0
        val copy = runCatching { type.getDeclaredMethod("copyOf", type).apply { isAccessible = true } }.getOrNull() ?: return 0
        fun hidden() = sPrefs.getStringSet(PREF, null).orEmpty()
        var count = 0
        if (host.hookBefore(build) { call ->
                val selection = hidden()
                val original = call.args.firstOrNull() ?: return@hookBefore ModuleDiagnostics.result("playerMenu", "NO_MODEL", true)
                if (selection.isEmpty()) return@hookBefore ModuleDiagnostics.result("playerMenu", "DISABLED", false)
                val revised = filtered(groups.get(original), selection) ?: return@hookBefore ModuleDiagnostics.result("playerMenu", "NO_CHANGE", false)
                val replacement = copy.invoke(null, original) ?: return@hookBefore ModuleDiagnostics.result("playerMenu", "COPY_FAILED", true)
                if (replacement !== original) {
                    groups.set(replacement, revised)
                    call.args[0] = replacement
                    ModuleDiagnostics.result("playerMenu", "FILTERED")
                } else ModuleDiagnostics.result("playerMenu", "SAME_INSTANCE", true)
            }) count++
        host.featureMethod(FeatureMethod.PLAYER_MENU_OVERRIDE)?.let { override ->
            if (host.hookAfter(override) { call -> filtered(call.result, hidden())?.let { call.result = it } }) count++
        }
        return count
    }
}
