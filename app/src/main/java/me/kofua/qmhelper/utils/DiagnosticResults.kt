package me.kofua.qmhelper.utils

/** Only fixed rule names, method signatures and reason codes belong here. */
internal class DiagnosticResults {
    private class Bucket {
        val counts = linkedMapOf<String, Int>()
        var firstFailure: String? = null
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
        if (failed && bucket.firstFailure == null) bucket.firstFailure = bucket.latest
    }

    fun writeTo(out: StringBuilder) {
        out.appendLine("Business results (overflow=$overflow)")
        for ((key, value) in buckets) {
            out.append("$key counts=${value.counts} latest=${value.latest}")
            value.firstFailure?.let { out.append(" firstFailure=$it") }
            out.appendLine()
        }
    }
}

internal fun recordingId(header: String): String? =
    header.lineSequence().take(4).firstOrNull { it.startsWith("recordingId=") }
        ?.substringAfter('=')?.substringBefore(' ')?.takeIf { it.isNotBlank() }

internal fun sameRecording(id: String?, child: String): Boolean =
    id != null && id == recordingId(child)
