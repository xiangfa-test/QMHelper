package me.kofua.qmhelper.utils

object WebTraffic {
    const val KEY = "dump_web_traffic"
    internal val log = DiagnosticSessionLog("web", "网页抓包", ::dir, ::diagnosticHeader)
    val recording get() = log.recording
    fun startIfEnabled() { if (sPrefs.getBoolean(KEY, false)) log.setRecording(true) }
    fun dir() = diagnosticDir("web")

    fun page(url: String?, from: String? = null) {
        if (!recording || url.isNullOrBlank()) return
        val origin = when (from) { "loadUrl", "onPageStarted" -> "  ← $from"; null -> ""; else -> "  ← ${DiagnosticPrivacy.url(from)}" }
        record("页面  ${DiagnosticPrivacy.webRequestUrl(url)}$origin")
    }
    fun request(url: String?, method: String?, headers: Map<String, String>? = null) {
        if (!recording || url.isNullOrBlank()) return
        record(formatRequest(url, method, headers.orEmpty()))
    }

    internal fun formatRequest(url: String, method: String?, headers: Map<String, String>): String {
        val verb = method?.takeIf { it.matches(Regex("[A-Z]{1,32}")) } ?: "?"
        val headerText = headers.entries.filter { it.key.matches(Regex("[A-Za-z0-9_-]+")) }
            .joinToString("  ") { (key, value) ->
                val detail = when (key.lowercase(java.util.Locale.ROOT)) {
                    "referer", "origin" -> DiagnosticPrivacy.webRequestUrl(value)
                    "content-type", "content-length", "accept", "accept-encoding", "user-agent",
                    "sec-fetch-mode", "sec-fetch-site", "sec-fetch-dest" -> value.replace('\n', ' ').replace('\r', ' ')
                    else -> "***"
                }
                "$key=$detail"
            }
        return "请求  $verb  ${DiagnosticPrivacy.webRequestUrl(url)}${if (headerText.isNotEmpty()) "  $headerText" else ""}"
    }
    private fun record(text: String) = log.record("${DiagnosticPrivacy.now()}  $text")
}
