package me.kofua.qmhelper.utils

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sanitize before truncating: a truncated document cannot reliably be parsed or redacted. */
internal object DiagnosticPrivacy {
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    fun now(): String = synchronized(clock) { clock.format(Date()) }
    private val secret = Regex("token|secret|passw(?:or)?d|cookie|authorization|signature|session|openid|unionid|credential|ticket|(?:^|_)uin|key$|sign$|g_tk|phone|mobile|email", RegexOption.IGNORE_CASE)
    private val endpoint = Regex("[A-Za-z0-9_.:/-]{1,250}")
    private const val MASK = "***"

    fun url(raw: String): String = runCatching {
        val uri = URI(raw)
        val scheme = uri.scheme ?: return MASK
        val host = uri.host ?: return MASK
        // Query values and fragments can contain nested URLs, signed blobs and identifiers.
        "$scheme://$host" + (if (uri.port >= 0) ":${uri.port}" else "") + uri.rawPath.orEmpty() +
            (if (uri.rawQuery != null) "?***" else "")
    }.getOrDefault(MASK)

    fun path(raw: String): String = if (raw.contains("://")) url(raw) else raw.substringBefore('?')
        .substringBefore('#').takeIf(endpoint::matches) ?: MASK

    private val webField = Regex("[A-Za-z0-9_.-]{1,120}")
    private val webProtocolFields = setOf("module", "service", "method", "action", "cmd", "format")

    fun webRequestUrl(raw: String): String = runCatching {
        val uri = URI(raw)
        val base = url(raw).substringBefore('?')
        if (base == MASK) return MASK
        val query = uri.rawQuery ?: return base
        val params = query.split('&').joinToString("&") { part ->
            val key = java.net.URLDecoder.decode(part.substringBefore('='), "UTF-8")
            if (!webField.matches(key)) return@joinToString MASK
            val value = part.substringAfter('=', "")
            if (key.lowercase(Locale.ROOT) in webProtocolFields && webField.matches(value)) "$key=$value"
            else "$key=$MASK"
        }
        "$base?$params"
    }.getOrDefault(url(raw))

    fun body(raw: String, limit: Int): String {
        if (raw.isEmpty()) return ""
        fun omitted() = "[省略正文]…(${raw.length} 字)"
        if (raw.length > 65536) return omitted()
        fun clean(value: Any, depth: Int): Any {
            if (depth > 16) return MASK
            return when (value) {
                is JSONObject -> JSONObject().also { out ->
                    for (k in value.keys()) out.put(k, if (secret.containsMatchIn(k)) MASK else clean(value.get(k), depth + 1))
                }
                is JSONArray -> JSONArray().also { out -> for (i in 0 until value.length()) out.put(clean(value.get(i), depth + 1)) }
                // Arbitrary string values can embed HTML, JSON or credentials under unrelated keys.
                is String -> if (value.startsWith("https://") || value.startsWith("http://")) url(value) else MASK
                else -> value
            }
        }
        val text = try {
            val input = raw.trimStart()
            // Bound nesting before handing untrusted JSON to the platform's recursive parser.
            var depth = 0; var quoted = false; var escaped = false
            for (c in input) {
                if (quoted) { if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false }
                else when (c) { '"' -> quoted = true; '{', '[' -> if (++depth > 24) return omitted(); '}', ']' -> depth-- }
            }
            val parsed = when (input.firstOrNull()) { '{' -> JSONObject(input); '[' -> JSONArray(input); else -> return omitted() }
            clean(parsed, 0).toString()
        } catch (_: Exception) { return omitted() }
        return if (text.length > limit) "${text.take(limit)}…(${raw.length} 字)" else text
    }
}
