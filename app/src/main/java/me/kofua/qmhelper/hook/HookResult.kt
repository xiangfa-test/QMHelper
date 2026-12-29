package me.kofua.qmhelper.hook

/** 一次 Hook 安装的结果：状态 + 装上的数量 + 首个失败锚点。 */
enum class HookStatus {
    SUCCESS,
    PARTIAL,
    METADATA_INCOMPLETE,
    TARGET_NOT_FOUND,
    METHOD_NOT_FOUND,
    FIELD_NOT_FOUND,
    EXCEPTION,
    SKIPPED,
}

/** 一次定位失败：哪个状态 + 定位锚点（类#方法签名）。 */
data class HookMiss(val status: HookStatus, val locator: String, val optional: Boolean = false)

/** 单个功能的安装结果：已安装数、首个失败锚点与去重后的失败记录（最多 32 条）。 */
data class HookResult(
    val feature: String,
    val status: HookStatus,
    val installed: Int = 0,
    val locator: String = "",
    val detail: String = "",
    val misses: List<HookMiss> = emptyList(),
) {
    val ok: Boolean get() = status == HookStatus.SUCCESS || status == HookStatus.PARTIAL || status == HookStatus.SKIPPED

    fun toLogLine(hostVersion: Int, targetVersion: Int): String = buildString {
        append("feature=").append(feature)
        append(" status=").append(status.name)
        append(" installed=").append(installed)
        append(" hostVersion=").append(hostVersion)
        append(" targetVersion=").append(targetVersion)
        if (locator.isNotEmpty()) append(" locator=").append(locator)
        if (detail.isNotEmpty()) append(" detail=").append(detail)
    }
}

object HostProfile {

    /** 适配目标版本与已验证版本都来自 [HostAnchors]，只改那一处。 */
    val verifiedVersionCodes: IntArray
        get() = HostAnchors.verified.keys.toIntArray()

    @Volatile
    var hostVersionCode: Int = 0

    @Volatile
    var hostVersionName: String = ""

    @Volatile
    var targetVersionCode: Int = HostAnchors.TARGET_VERSION_CODE

    fun describe(): String = "$hostVersionName($hostVersionCode) → 目标 $targetVersionCode"
}

/** 记录当前线程内各 hook 的定位/安装成败，最后聚合成 [HookResult]。 */
object HookReporter {

    private const val MAX_MISSES = 32

    private class Trace(val feature: String) {
        var probing = false
        var installed: Int = 0
        var thrown: Throwable? = null
        val misses = ArrayList<HookMiss>()
    }

    private val current = ThreadLocal<Trace?>()

    /** 最近一次全量安装的结果，供设置页展示。 */
    @Volatile
    var lastResults: List<HookResult> = emptyList()
        private set

    fun remember(results: List<HookResult>) {
        lastResults = results
    }

    internal fun counts(results: List<HookResult> = lastResults): String {
        val success = results.count { it.status == HookStatus.SUCCESS }
        val partial = results.count { it.status == HookStatus.PARTIAL }
        val skipped = results.count { it.status == HookStatus.SKIPPED }
        val failed = results.size - success - partial - skipped
        return "成功 $success / 部分成功 $partial / 失败 $failed / 跳过 $skipped"
    }

    fun summary(names: Map<String, String> = emptyMap()): String = buildString {
        val results = lastResults
        appendLine("宿主：${HostProfile.describe()}")
        if (results.isEmpty()) {
            appendLine("还没有安装记录（重启客户端后可查看）")
            return@buildString
        }
        appendLine(counts(results))
        for (r in results) {
            append("${names[r.feature] ?: r.feature}：${r.status.name}（installed=${r.installed}）")
            if (r.locator.isNotEmpty()) append(" ${r.locator}")
            if (r.detail.isNotEmpty()) append(" ${r.detail}")
            appendLine()
        }
    }

    internal fun run(feature: String, block: () -> Unit): HookResult {
        val trace = Trace(feature)
        current.set(trace)
        try {
            block()
        } catch (t: Throwable) {
            trace.thrown = t
        } finally {
            current.remove()
        }
        return trace.toResult(feature)
    }

    internal fun installingFeature(): String = current.get()?.feature ?: "runtime"

    internal fun noteInstalled() {
        current.get()?.let { it.installed++ }
    }

    /** 仅包围可选签名查找。最终候选和实际安装仍按必需目标报告。 */
    internal fun <T> probe(lookup: () -> T): T {
        val trace = current.get() ?: return lookup()
        val previous = trace.probing
        trace.probing = true
        return try {
            lookup()
        } finally {
            trace.probing = previous
        }
    }

    internal fun noteMiss(status: HookStatus, locator: String) {
        val trace = current.get()
        val optional = trace?.probing == true && status != HookStatus.EXCEPTION
        if (me.kofua.qmhelper.utils.ModuleDiagnostics.isRecording()) {
            me.kofua.qmhelper.utils.ModuleDiagnostics.changed("hookMiss", "status=$status locator=$locator optional=$optional")
        }
        val misses = trace?.misses ?: return
        val previous = misses.firstOrNull { it.locator == locator }
        if (previous != null) {
            if (optional || !previous.optional) return
            misses.remove(previous)
        }
        // 兼容性探测不能占满记录，挤掉真实失败点。
        if (misses.size >= MAX_MISSES) {
            if (optional) return
            misses.remove(misses.lastOrNull { it.optional } ?: return)
        }
        misses.add(HookMiss(status, locator, optional))
    }

    internal fun noteException(t: Throwable) {
        val trace = current.get() ?: return
        if (trace.thrown == null) trace.thrown = t
    }

    private fun Trace.toResult(feature: String): HookResult {
        val failure = misses.firstOrNull { !it.optional }
        val status = when {
            thrown != null -> HookStatus.EXCEPTION
            installed > 0 && failure != null -> HookStatus.PARTIAL
            installed > 0 -> HookStatus.SUCCESS
            else -> failure?.status ?: HookStatus.SKIPPED
        }
        return HookResult(
            feature = feature,
            status = status,
            installed = installed,
            locator = failure?.locator.orEmpty(),
            detail = thrown?.let { "${it.javaClass.simpleName}: ${it.message}" }.orEmpty(),
            misses = misses.toList(),
        )
    }
}
