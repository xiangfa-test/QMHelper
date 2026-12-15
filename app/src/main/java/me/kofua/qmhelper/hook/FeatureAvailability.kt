package me.kofua.qmhelper.hook

/**
 * 功能可用性：把 [HookReporter] 的安装结果翻译成「这个功能在本机上到底能不能用」。
 *
 * 用途有两个：
 *  1. 设置页给失效的条目加一句「本机未生效（原因）」，而不是让用户点进去什么都不发生；
 *  2. 需要在运行时提前拦的判断（比如解密前先看 eKey 采集是否可用）。
 *
 * 只读 [HookReporter.lastResults] ——没有记录（比如刚装还没重启宿主）时一律当作可用，
 * 避免误伤。
 */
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

    /**
     * 设置项摘要后面的补充说明。
     *
     * @return 可用时为空串；失效时形如「（本机未生效：METHOD_NOT_FOUND）」
     */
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

    /** 把补充说明贴到已有摘要后面。 */
    fun appendNote(summary: String?, feature: String): String? {
        val note = note(feature)
        if (note.isEmpty()) return summary
        return (summary?.takeIf { it.isNotEmpty() }?.plus(" ") ?: "") + note
    }
}