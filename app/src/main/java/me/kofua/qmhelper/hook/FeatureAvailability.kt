package me.kofua.qmhelper.hook

/** 把 [HookReporter] 的安装结果翻译成功能是否可用；只读 [HookReporter.lastResults]，无记录时视为可用。 */
object FeatureAvailability {

    fun resultOf(feature: String): HookResult? =
        HookReporter.lastResults.firstOrNull { it.feature == feature }

    /** 仅用于同一安装结果能覆盖整个判断的功能。可选探测未命中不影响已确认的成功。 */
    internal fun supports(feature: String, probe: () -> Boolean): Boolean {
        val result = resultOf(feature) ?: return probe()
        return when (result.status) {
            HookStatus.SKIPPED, HookStatus.PARTIAL -> probe()
            HookStatus.SUCCESS -> true
            else -> false
        }
    }

    /** 未安装或主动跳过时不禁用入口。 */
    fun isHealthy(feature: String): Boolean {
        val result = resultOf(feature) ?: return true
        return result.ok
    }

    /** 设置项摘要后的补充说明：可用时为空串，失效时形如「（本机未生效：METHOD_NOT_FOUND）」。 */
    fun note(feature: String): String {
        val result = resultOf(feature) ?: return ""
        if (result.status == HookStatus.PARTIAL) {
            return "（部分挂钩未安装，详见功能加载状态）"
        }
        if (result.ok) return ""
        val reason = if (result.detail.isNotEmpty()) {
            result.detail
        } else if (result.locator.isNotEmpty()) {
            result.locator
        } else {
            result.status.name
        }
        return "（本机未生效：${result.status.name}｜$reason）"
    }

    fun appendNote(summary: String?, feature: String): String? {
        val note = note(feature)
        if (note.isEmpty()) return summary
        return (summary?.takeIf { it.isNotEmpty() }?.plus(" ") ?: "") + note
    }
}