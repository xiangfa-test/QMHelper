package me.kofua.qmhelper.utils

/** Only fixed rule names, method signatures and reason codes belong here. */
internal class DiagnosticResults {
    private class Bucket {
        val counts = linkedMapOf<String, Int>()
        var firstFailure: String? = null
        var lastFailure: String? = null
        var latest = ""
    }

    private val buckets = linkedMapOf<String, Bucket>()
    private var overflow = 0

    fun add(target: String, reason: String, failed: Boolean, time: Long) {
        if (target !in buckets && buckets.size >= 96) {
            overflow++
            return
        }
        val bucket = buckets.getOrPut(target) { Bucket() }
        val key = if (bucket.counts.size < 24 || reason in bucket.counts) reason else "OTHER"
        bucket.counts[key] = (bucket.counts[key] ?: 0) + 1
        bucket.latest = "+${time}ms $reason"
        if (failed) {
            if (bucket.firstFailure == null) bucket.firstFailure = bucket.latest
            bucket.lastFailure = bucket.latest
        }
    }

    fun snapshot() = DiagnosticResults().also { copy ->
        copy.overflow = overflow
        buckets.forEach { (key, value) ->
            copy.buckets[key] = Bucket().apply {
                counts.putAll(value.counts)
                firstFailure = value.firstFailure
                lastFailure = value.lastFailure
                latest = value.latest
            }
        }
    }

    fun writeTo(out: StringBuilder, heading: String = "Business results") {
        out.appendLine("$heading (overflow=$overflow)")
        for ((key, value) in buckets) {
            out.append("$key counts=${value.counts} latest=${value.latest}")
            value.firstFailure?.let { out.append(" firstFailure=$it") }
            value.lastFailure?.let { out.append(" lastFailure=$it") }
            out.appendLine()
        }
    }
}

// 只接受经过审核的完整模板，不尝试用黑名单清洗任意正文或异常消息。
private val safeMessages = setOf(
    "模块设置面板打开失败", "模块设置：原生页打开失败", "自由复制：页面窗口不可用",
    "补封面：已挂下载完成回调", "补封面：下载回调不可用，返回前台时补扫",
    "补封面：打开 QQ 音乐的所有文件访问权限设置",
    "自动签到：登录状态尚未就绪，稍后再检查一次", "自动签到：暂未登录，返回 QQ 音乐时会再检查",
    "推广：已屏蔽评论列表广告素材", "推广：已屏蔽首页推荐流广告", "推广：已禁用云端弹窗响应",
    "金币弹窗：已屏蔽启动签到推送", "金币弹窗：已屏蔽每日签到金币弹窗",
    "DexKit 初始化失败", "DexKit 查询失败", "首页：无法复制推荐横排模型",
)
private val safePatterns = listOf(
    Regex("""模块启动：准备 [0-9]{1,8} ms，定位和安装 Hook [0-9]{1,8} ms"""),
    Regex("""(启动|按需)定位：Dex 缓存命中，指纹 [0-9]{1,8} ms，读取 [0-9]{1,8} ms"""),
    Regex("""(金币中心|会员星动福利站|会员等级)：(今日已完成，跳过|上次结果未确认，暂缓重试|开始检查今日签到)"""),
    Regex("""(推广|长按复制|首页净化)：已接管 [0-9]{1,4} 处"""),
    Regex("""原生设置页：已构建 [0-9]{1,4} 条设置项"""),
)

internal fun safeLogSummary(value: Any?): String =
    if (value is String && value.length <= 128 && (value in safeMessages || safePatterns.any { it.matches(value) }))
        value else "[omitted]"

/** 保存完整的起止对，独立于高频回调环形缓冲。调用方只传固定任务名和原因码。 */
internal enum class DiagnosticStep {
    SELECTED, CANCELLED, READ, PREVIEW, CONFIRMED, WRITE, MANUAL, GRANTED, FILES, FORMAT, CHANGED, MISSING_IMAGE,
    READ_FAILED, WRITE_FAILED, DENIED, ADDED, COVERED, RETRY, DISABLED, ENABLED, FALLBACK
}

internal class DiagnosticOperations {
    private class Task(val name: String, val start: Long) {
        val steps = ArrayDeque<String>()
        fun describe() = if (steps.isEmpty()) "" else steps.joinToString(" > ", " steps=[", "]")
    }
    private val running = linkedMapOf<Long, Task>()
    private val completed = ArrayDeque<String>()
    private var next = 0L
    private var dropped = 0

    @Synchronized fun start(name: String, at: Long): Long {
        if (running.size == 32) {
            running.remove(running.keys.first())
            dropped++
        }
        next++
        running[next] = Task(name, at)
        return next
    }

    @Synchronized fun step(id: Long, stage: DiagnosticStep, count: Int?, at: Long) {
        val task = running[id] ?: return
        if (task.steps.size == 20) task.steps.removeFirst()
        task.steps.addLast("+${at - task.start}ms $stage" + if (count == null) "" else "=$count")
    }

    @Synchronized fun end(id: Long, code: String, at: Long) {
        val task = running.remove(id) ?: return
        val start = task.start
        if (completed.size == 64) {
            completed.removeFirst()
            dropped++
        }
        completed.addLast("#$id ${task.name} start=+${start}ms end=+${at}ms durationMs=${at - start} result=$code${task.describe()}")
    }

    @Synchronized fun writeTo(out: StringBuilder) {
        out.appendLine("Operations (discarded=$dropped)")
        completed.forEach { out.appendLine(it) }
        running.forEach { (id, task) -> out.appendLine("#$id ${task.name} start=+${task.start}ms PENDING${task.describe()}") }
    }
}

/** 同一入口独立采样，保留状态变化、异常和周期样本。 */
internal enum class RuntimeState { DISABLED, APPLIED, VERIFIED, REVERTED, UNEXPECTED, DETACHED }

internal fun visibilityResult(attached: Boolean, hidden: Boolean) = when {
    !attached -> RuntimeState.DETACHED
    hidden -> RuntimeState.VERIFIED
    else -> RuntimeState.REVERTED
}

internal class DiagnosticCalls {
    private data class Stats(
        var count: Long = 0L,
        var failures: Long = 0L,
        var sampled: Long = 0L,
        var maxUs: Long = 0L,
        var last: String = "",
        var lastAt: Long = 0L,
        var replaced: Long = 0L,
        var edited: Long = 0L,
    )

    private val calls = linkedMapOf<String, Stats>()
    private var overflow = 0L

    fun record(key: String, outcome: String, failed: Boolean, durationUs: Long, at: Long,
               replaced: Boolean = false, edited: Boolean = false, deep: Boolean = false): Boolean {
        if (calls.size >= 1024 && key !in calls) {
            overflow++
            return failed || overflow % 64 == 1L
        }
        val stat = calls.getOrPut(key) { Stats() }
        stat.count++
        if (failed) stat.failures++
        if (replaced) stat.replaced++
        if (edited) stat.edited++
        val keep = deep || failed || stat.count <= 3 || stat.last != outcome || stat.count % 64 == 0L
        if (keep) stat.sampled++
        stat.maxUs = maxOf(stat.maxUs, durationUs)
        stat.last = outcome
        stat.lastAt = at
        return keep
    }

    fun snapshot() = DiagnosticCalls().also { copy ->
        copy.overflow = overflow
        calls.forEach { (key, value) -> copy.calls[key] = value.copy() }
    }

    // 只在导出时汇总。一次调用分别产生 enter、callback、exit，不能把三者相加。
    fun writeFeatures(out: StringBuilder, installed: Map<String, String>) {
        class Counts(var entered: Long = 0, var exited: Long = 0, var failures: Long = 0,
                     var replaced: Long = 0, var edited: Long = 0)
        val rows = linkedMapOf<String, Counts>()
        installed.keys.forEach { rows[it] = Counts() }
        for ((key, stats) in calls) {
            val parts = key.split(' ', limit = 4)
            if (parts.size != 4) continue
            val row = rows.getOrPut(parts[0]) { Counts() }
            when (parts[2]) {
                "enter" -> row.entered += stats.count
                "exit" -> {
                    row.exited += stats.count
                    row.failures += stats.failures
                }
                "callback" -> {
                    row.replaced += stats.replaced
                    row.edited += stats.edited
                }
            }
        }
        out.appendLine("Feature runtime")
        for ((name, row) in rows) {
            val status = when {
                row.failures > 0 -> "ERROR"
                row.replaced + row.edited > 0 -> "APPLIED"
                row.entered > 0 -> "TRIGGERED"
                else -> "NO_EVIDENCE"
            }
            out.appendLine("$name install=${installed[name] ?: "UNKNOWN"} runtime=$status " +
                "entered=${row.entered} exited=${row.exited} errors=${row.failures} replaced=${row.replaced} argsEdited=${row.edited}")
        }
    }

    fun writeTo(out: StringBuilder) {
        out.appendLine("Hook activity (overflow=$overflow)")
        for ((key, s) in calls) {
            out.appendLine("$key calls=${s.count} failures=${s.failures} sampled=${s.sampled} " +
                "replaced=${s.replaced} argsEdited=${s.edited} maxUs=${s.maxUs} latest=+${s.lastAt}ms ${s.last}")
        }
    }
}

internal fun recordingId(header: String): String? =
    header.lineSequence().take(4).firstOrNull { it.startsWith("recordingId=") }
        ?.substringAfter('=')?.substringBefore(' ')?.takeIf { it.isNotBlank() }

internal fun sameRecording(id: String?, child: String): Boolean =
    id != null && id == recordingId(child)
