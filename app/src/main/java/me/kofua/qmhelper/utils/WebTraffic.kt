package me.kofua.qmhelper.utils

object WebTraffic {
    const val KEY = "dump_web_traffic"
    private val log = DiagnosticSessionLog("web", "网页抓包", ::dir, ::diagnosticHeader)
    val recording get() = log.recording
    val sessionFile get() = log.sessionFile
    val lines get() = log.lines
    fun startIfEnabled() { if (sPrefs.getBoolean(KEY, false)) setRecording(true) }
    fun setRecording(enabled: Boolean) = log.setRecording(enabled)
    fun latestSession() = log.latestSession()
    fun dir() = diagnosticDir("web")

    fun page(url: String?, from: String? = null) {
        if (!recording || url.isNullOrBlank()) return
        val origin = when (from) { "loadUrl", "onPageStarted" -> "  ← $from"; null -> ""; else -> "  ← ${DiagnosticPrivacy.url(from)}" }
        record("页面  ${DiagnosticPrivacy.url(url)}$origin")
    }
    fun request(url: String?, method: String?, headers: Map<String, String>? = null) {
        if (!recording || url.isNullOrBlank()) return
        val verb = method?.takeIf { it in setOf("GET", "POST", "HEAD", "PUT", "DELETE", "OPTIONS", "PATCH") } ?: "?"
        val keys = headers.orEmpty().keys.filter { it.lowercase() in setOf("cookie", "user-agent", "referer", "content-type", "authorization", "x-requested-with") }
        record("请求  $verb  ${DiagnosticPrivacy.url(url)}  ${keys.joinToString("  ") { "$it=***" }}")
    }
    fun response(url: String?, body: String?, note: String? = null) {
        if (!recording || url.isNullOrBlank()) return
        val status = note?.substringBefore(' ', "")?.takeIf { it == "HTTP" }?.let {
            note.substringAfter("HTTP ").take(3).takeIf { code -> code.length == 3 && code.all(Char::isDigit) }
        }.orEmpty()
        record("响应  ${DiagnosticPrivacy.url(url)}  $status  ${DiagnosticPrivacy.body(body.orEmpty(), 4000)}")
    }
    fun note(text: String) {
        if (recording && text.isNotEmpty()) record("说明  网页诊断事件（省略原文）")
    }
    private fun record(text: String) = log.record("${DiagnosticPrivacy.now()}  $text")
}
