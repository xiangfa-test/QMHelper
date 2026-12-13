package me.kofua.qmhelper.utils

import java.io.File

object AdCgiDump {
    const val KEY = "dump_ad_cgi"
    private val log = DiagnosticSessionLog("ad_cgi", "广告 CGI 记录", ::dir, ::diagnosticHeader)
    val recording get() = log.recording
    val sessionFile get() = log.sessionFile
    val lines get() = log.lines
    fun startIfEnabled() { if (sPrefs.getBoolean(KEY, false)) setRecording(true) }
    fun setRecording(enabled: Boolean) = log.setRecording(enabled)
    fun latestSession() = log.latestSession()
    fun dir() = diagnosticDir("cgi")
    fun record(path: String?, payload: String?) {
        if (recording && path != null) log.record(format(path, payload.orEmpty()))
    }
    internal fun format(path: String, payload: String, time: String = DiagnosticPrivacy.now()): String =
        "$time  ${DiagnosticPrivacy.path(path)}" + if (payload.isEmpty()) "" else "  ${DiagnosticPrivacy.body(payload, 1600)}"
}

internal fun diagnosticDir(name: String): File? = runCatching {
    val base = currentContext.getExternalFilesDir(null) ?: currentContext.filesDir
    File(File(base, "qmhelper"), name).apply { mkdirs() }
}.getOrNull()

internal fun diagnosticHeader() = "# 宿主：${getPackageVersion(hostPackageName)}\n# 进程：${HookEnv.processName}\n"
