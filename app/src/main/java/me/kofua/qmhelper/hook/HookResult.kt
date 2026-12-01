package me.kofua.qmhelper.hook

/**
 * 一次 Hook 安装的结果。
 *
 * 宿主升级后最怕的是「某个适配点悄悄失效」，所以安装过程不再只靠抛异常，
 * 而是把「类没找到 / 方法没找到 / 字段没找到 / 版本不认识 / 抛异常 / 主动跳过」分门别类记下来。
 */
enum class HookStatus {
    SUCCESS,
    TARGET_NOT_FOUND,
    METHOD_NOT_FOUND,
    FIELD_NOT_FOUND,
    VERSION_INCOMPATIBLE,
    EXCEPTION,
    SKIPPED,
}

/** 一次定位失败：哪个状态 + 定位锚点（类#方法签名）。 */
data class HookMiss(val status: HookStatus, val locator: String)

/**
 * 单个功能的安装结果。
 *
 * @param installed 成功装上的 hook 数量
 * @param locator   首个失败点的锚点（成功时为空）
 * @param misses    全部失败点
 */
data class HookResult(
    val feature: String,
    val status: HookStatus,
    val installed: Int = 0,
    val locator: String = "",
    val detail: String = "",
    val misses: List<HookMiss> = emptyList(),
) {
    val ok: Boolean get() = status == HookStatus.SUCCESS || status == HookStatus.SKIPPED

    /** 一行式日志：`feature=X status=Y installed=N locator=...`。 */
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

/** 宿主版本信息（用于状态汇总，也方便测试里替换）。 */
object HostProfile {

    /** 适配目标版本与已验证版本都来自 [HostAnchors]，只改那一处。 */
    val supportedVersionCodes: IntArray
        get() = HostAnchors.verified.keys.toIntArray()

    @Volatile
    var hostVersionCode: Int = 0

    @Volatile
    var hostVersionName: String = ""

    @Volatile
    var targetVersionCode: Int = HostAnchors.TARGET_VERSION_CODE

    fun isSupported(code: Int = hostVersionCode): Boolean =
        HostAnchors.isTolerated(code)

    fun describe(): String = "$hostVersionName($hostVersionCode) → 目标 $targetVersionCode"
}

/**
 * 安装过程的记录器。
 *
 * 各 hook 在 [hook] 里正常运行，定位/安装的成败由底层（`utils/xposed.kt`）上报到这里，
 * 最后聚合成 [HookResult]。这样不用在每个 hook 里手写一串 if 判断。
 */
object HookReporter {

    private const val MAX_MISSES = 32

    private class Trace {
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

    fun summary(): String = buildString {
        appendLine("宿主：${HostProfile.describe()}")
        if (lastResults.isEmpty()) {
            appendLine("还没有安装记录（重启客户端后可查看）")
            return@buildString
        }
        val ok = lastResults.count { it.status == HookStatus.SUCCESS }
        val skipped = lastResults.count { it.status == HookStatus.SKIPPED }
        val bad = lastResults.size - ok - skipped
        appendLine("成功 $ok / 异常 $bad / 跳过 $skipped")
        for (r in lastResults) {
            appendLine("${r.feature}：${r.status.name}（installed=${r.installed}）" +
                if (r.locator.isNotEmpty()) " ${r.locator}" else "")
        }
    }

    internal fun run(feature: String, block: () -> Unit): HookResult {
        val trace = Trace()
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

    internal fun noteInstalled() {
        current.get()?.let { it.installed++ }
    }

    internal fun noteMiss(status: HookStatus, locator: String) {
        val trace = current.get() ?: return
        if (trace.misses.size >= MAX_MISSES) return
        if (trace.misses.any { it.locator == locator }) return
        trace.misses.add(HookMiss(status, locator))
    }

    internal fun noteException(t: Throwable) {
        val trace = current.get() ?: return
        if (trace.thrown == null) trace.thrown = t
    }

    private fun Trace.toResult(feature: String): HookResult {
        thrown?.let {
            return HookResult(
                feature = feature,
                status = HookStatus.EXCEPTION,
                installed = installed,
                locator = misses.firstOrNull()?.locator ?: "",
                detail = "${it.javaClass.simpleName}: ${it.message}",
                misses = misses.toList(),
            )
        }
        if (installed > 0) {
            return HookResult(
                feature = feature,
                status = HookStatus.SUCCESS,
                installed = installed,
                locator = misses.firstOrNull()?.locator ?: "",
                misses = misses.toList(),
            )
        }
        if (misses.isEmpty()) {
            return HookResult(feature = feature, status = HookStatus.SKIPPED)
        }
        val unsupported = !HostProfile.isSupported()
        return HookResult(
            feature = feature,
            status = if (unsupported) HookStatus.VERSION_INCOMPATIBLE else misses.first().status,
            installed = 0,
            locator = misses.first().locator,
            detail = if (unsupported) "宿主版本 ${HostProfile.hostVersionCode} 不在适配列表" else "",
            misses = misses.toList(),
        )
    }
}