package me.kofua.qmhelper.utils

/** 只接收内部事件标识和类型，不保存异常正文、实参、View 或 Throwable。 */
internal class DiagnosticIncidents {
    private class Incident(val summary: String, val before: List<String>) {
        val after = mutableListOf<String>()
    }

    private val recent = ArrayDeque<String>()
    private val first = linkedMapOf<String, Incident>()
    private val latest = linkedMapOf<String, Incident>()
    private var overflow = 0

    @Synchronized fun note(at: Long, label: String) {
        val line = "+${at}ms ${label.take(180)}"
        if (recent.size == 5) recent.removeFirst()
        recent.addLast(line)
        for (item in first.values) if (item.after.size < 3) item.after.add(line)
        for (item in latest.values) if (item.after.size < 3) item.after.add(line)
    }

    @Synchronized fun capture(at: Long, target: String, code: String, activity: String?, error: Throwable?) {
        if (target !in first && first.size >= 24) {
            overflow++
            return
        }
        val summary = buildString {
            append("+${at}ms target=${target.take(240)} reason=${code.take(100)} activity=${activity ?: "unknown"}")
            if (error != null) {
                append(" exception=${error.javaClass.name}")
                // 保留有限的调用位置，避免再依赖一个额外的“深度诊断”开关。
                error.stackTrace.take(6).forEach {
                    append("\n    at ${it.className}#${it.methodName}:${it.lineNumber}")
                }
            }
        }
        val item = Incident(summary, recent.toList())
        if (target !in first) first[target] = item else latest[target] = item
    }

    @Synchronized fun writeTo(out: StringBuilder) {
        out.appendLine("Incident snapshots (overflow=$overflow)")
        fun emit(kind: String, item: Incident) {
            out.appendLine("$kind ${item.summary}")
            item.before.forEach { out.appendLine("  before $it") }
            item.after.forEach { out.appendLine("  after $it") }
        }
        first.forEach { (target, item) ->
            emit("first", item)
            latest[target]?.let { emit("latest", it) }
        }
    }
}
