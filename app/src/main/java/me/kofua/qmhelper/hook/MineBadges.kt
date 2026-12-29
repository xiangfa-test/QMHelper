package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.sPrefs

internal object MineBadges {
    const val VIP = "hide_mine_vip_badge"
    const val MEDAL = "hide_mine_medal_badge"

    private val supported = mutableSetOf<String>()

    fun supports(key: String) = key in supported

    fun install(host: HostApi): Int {
        supported.clear()
        fun resolve(target: FeatureMethod) = host.featureMethod(target) ?: null.also {
            HookReporter.noteMiss(HookStatus.METADATA_INCOMPLETE, target.name)
        }

        val vip = resolve(MINE_ICON_VIP)
        val medal = resolve(MINE_ICON_MEDAL)
        if (vip == null && medal == null) return 0

        val installed = listOf(MINE_ICONS_MEASURE_20, MINE_ICONS_MEASURE_21).count { target ->
            val measure = resolve(target) ?: return@count false
            host.hookBefore(measure) { call ->
                val hideVip = vip != null && sPrefs.getBoolean(VIP, false)
                val hideMedal = medal != null && sPrefs.getBoolean(MEDAL, false)
                if (!hideVip && !hideMedal) return@hookBefore

                // 宿主用同一个临时 ArrayList 测宽、裁剪和绑定，替换参数会让绑定仍拿到旧列表。
                val icons = call.args.getOrNull(1) as? ArrayList<*>
                if (icons == null) {
                    ModuleDiagnostics.result("mineBadges", "UNEXPECTED_LIST", true)
                    return@hookBefore
                }
                val before = icons.size
                val removed = try {
                    filterMineBadges(icons, hideVip, hideMedal) { icon ->
                        when {
                            medal?.invoke(icon) == true -> MEDAL
                            vip?.invoke(icon) == true -> VIP
                            else -> null
                        }
                    }
                } catch (e: Exception) {
                    ModuleDiagnostics.result("mineBadges", "CLASSIFY_FAILED", true)
                    return@hookBefore
                }
                ModuleDiagnostics.result("mineBadges", if (removed == 0) "NO_MATCH" else "FILTERED")
                if (ModuleDiagnostics.isRecording()) {
                    ModuleDiagnostics.changed("mineBadges",
                        "layout=$target vip=$hideVip medal=$hideMedal before=$before removed=$removed remaining=${icons.size}")
                }
            }
        }
        if (installed > 0) {
            if (vip != null) supported.add(VIP)
            if (medal != null) supported.add(MEDAL)
        }
        return installed
    }
}

// 先判定全部元素，避免分类中断时只过滤了半行。保留未知类型和原始相对顺序。
internal inline fun filterMineBadges(
    icons: ArrayList<*>, hideVip: Boolean, hideMedal: Boolean, classify: (Any) -> String?,
): Int {
    if ((!hideVip && !hideMedal) || icons.isEmpty()) return 0
    val remove = BooleanArray(icons.size)
    for (i in icons.indices) {
        remove[i] = when (classify(icons[i] ?: continue)) {
            MineBadges.VIP -> hideVip
            MineBadges.MEDAL -> hideMedal
            else -> false
        }
    }
    val before = icons.size
    for (i in remove.indices.reversed()) if (remove[i]) icons.removeAt(i)
    return before - icons.size
}
