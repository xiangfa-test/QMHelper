package me.kofua.qmhelper.setting

import android.app.Activity
import me.kofua.qmhelper.ui.MusicDialog
import android.content.Intent
import kotlinx.coroutines.launch
import me.kofua.qmhelper.utils.DiagnosticSessionLog
import me.kofua.qmhelper.utils.currentContext
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.mainScope
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.utils.AdCgiDump
import me.kofua.qmhelper.utils.WebTraffic
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.FileLog
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.StartupDiagnostics
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import me.kofua.qmhelper.utils.showMessageDialog
import me.kofua.qmhelper.utils.toUri
import java.io.File

internal class SettingsDiagnostics(private val currentActivity: () -> Activity?) {
    private val activity get() = currentActivity()

    fun liteSettings(names: Map<String, String>) = listOf(
        Setting.category(R.string.prefs_section_diagnostics),
        Setting.button(string(R.string.prefs_hook_status_title), HookReporter.counts()) { showHookStatus(names) },
        Setting.switch(ModuleDiagnostics.KEY, R.string.prefs_module_diagnostics_title,
            R.string.prefs_module_diagnostics_summary) { ModuleDiagnostics.setEnabled(currentContext, it) },
        Setting.button("查看模块详细日志") { showLiteDiagnostics() },
    )

    // 小米音乐不使用独立 QQ 音乐的 FileProvider。仅在本地展示可选取的日志。
    private fun showLiteDiagnostics() {
        val host = activity ?: return
        mainScope.launch {
            val text = runCatching {
                val file = ModuleDiagnostics.fileForSharing(host)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { file?.readText()?.takeLast(60_000) }
            }.getOrNull()
            if (host.isDestroyed || host.isFinishing || !me.kofua.qmhelper.hook.MiMusicHost.active()) return@launch
            MusicDialog(host, "模块详细日志（最近 6 万字）").apply {
                message(text ?: string(R.string.module_diagnostics_not_found), selectable = true)
                action(host.getText(android.R.string.ok), primary = true)
                show()
            }
        }
    }

    fun settings() = buildList {
        val status = if (HookReporter.lastResults.isEmpty()) null else HookReporter.counts()
        add(Setting.button(string(R.string.prefs_hook_status_title), status) { showHookStatus() })
        add(Setting.category(R.string.prefs_section_diagnostics))
        add(Setting.switch(StartupDiagnostics.KEY, R.string.prefs_startup_diagnostics_title,
            R.string.prefs_startup_diagnostics_summary))
        add(Setting.button(R.string.prefs_share_startup_diagnostics_title) { shareStartupDiagnostics() })
        add(Setting.switch(ModuleDiagnostics.KEY, R.string.prefs_module_diagnostics_title,
            R.string.prefs_module_diagnostics_summary) { ModuleDiagnostics.setEnabled(currentContext, it) })
        add(Setting.button(R.string.prefs_share_module_diagnostics_title) { shareModuleDiagnostics() })
        add(Setting.button("深度诊断（60 秒）", "需开启详细日志，再次点击可提前结束。") {
            if (!ModuleDiagnostics.isRecording()) BannerTips.error("请先开启记录模块详细日志")
            else BannerTips.success(if (ModuleDiagnostics.toggleDeep()) "深度诊断已开启，60 秒后自动结束" else "已结束深度诊断")
        })
        add(Setting.category(R.string.prefs_section_logging))
        add(Setting.button(string(R.string.prefs_log_level_title),
            rightDesc = Log.levelName()) { showLogLevel() })
        add(Setting.switch(Log.KEY_TO_XPOSED, R.string.prefs_log_to_xposed_title, defValue = true) { Log.refresh() })

        add(Setting.switch(
            string(R.string.prefs_save_log_title),
            FileLog.currentFile.absolutePath,
            isSwitchOn = { FileLog.isEnabled },
            onSwitchChanged = FileLog::updateEnabled,
        ))
        for (fatal in listOf(true, false)) {
            val report = me.kofua.qmhelper.utils.CrashReport.report(currentContext, fatal)
            if (report.isFile) add(Setting.button(if (fatal) "分享最近一次崩溃日志" else "分享近期模块异常日志") {
                val host = activity ?: return@button
                shareDiagnosticFile(host, report, report.name, "text/plain", R.string.prefs_share_log_title, R.string.log_share_failed)
            })
        }
        add(Setting.button(R.string.prefs_share_log_title) { shareLog() })

        add(Setting.category(R.string.prefs_section_network))
        add(recordingSwitch(AdCgiDump.KEY, AdCgiDump.log, R.string.prefs_dump_ad_cgi_title,
            null, R.string.ad_cgi_recording_started, R.string.ad_cgi_recording_stopped))
        add(shareSession(AdCgiDump.log, "ad_cgi.txt", R.string.prefs_share_ad_cgi_title,
            R.string.ad_cgi_not_found, R.string.ad_cgi_share_failed))
        add(recordingSwitch(WebTraffic.KEY, WebTraffic.log, R.string.prefs_dump_web_traffic_title,
            R.string.prefs_dump_web_traffic_summary, R.string.web_traffic_recording_started, R.string.web_traffic_recording_stopped))
        add(shareSession(WebTraffic.log, "web_traffic.txt", R.string.prefs_share_web_traffic_title,
            R.string.web_traffic_not_found, R.string.web_traffic_share_failed))
    }

    // The recorder can stop at its size limit while the saved preference stays on.
    private fun recordingSwitch(
        key: String, log: DiagnosticSessionLog, title: Int, summary: Int?, started: Int, stopped: Int,
    ) = Setting.switch(title, summary, isSwitchOn = { log.recording }) { enabled ->
        sPrefs.edit { putBoolean(key, enabled) }
        log.setRecording(enabled)
        BannerTips.success(if (enabled) string(started, log.sessionFile?.absolutePath.orEmpty())
            else string(stopped, log.lines))
    }.requiresHost(SettingCompatibility.switch(key))

    private fun shareSession(
        log: DiagnosticSessionLog, name: String, title: Int, missing: Int, failure: Int,
    ) = Setting.button(title) {
        val host = activity ?: return@button
        val file = log.latestSession()
        if (file == null || !file.isFile || file.length() == 0L) BannerTips.failed(missing)
        else shareDiagnosticFile(host, file, name, "text/plain", title, failure)
    }

    private fun showHookStatus(names: Map<String, String> = emptyMap()) {
        val host = activity ?: return
        MusicDialog(host, string(R.string.prefs_hook_status_title)).apply {
            message(HookReporter.summary(names))
            action(host.getText(android.R.string.ok), primary = true)
            show()
        }
    }

    private fun showLogLevel() {
        val levels = arrayOf(Log.LEVEL_WARN, Log.LEVEL_NORMAL, Log.LEVEL_FULL)
        val labels = levels.map { Log.levelName(it) }
        val current = levels.indexOf(sPrefs.getInt("log_level", Log.LEVEL_NORMAL)).coerceAtLeast(0)
        val host = activity ?: return
        MusicDialog(host, string(R.string.prefs_log_level_title)).apply {
            choices(labels, current) { which ->
                sPrefs.edit { putInt("log_level", levels[which]) }
                Log.refresh()
            }
            action(host.getText(android.R.string.cancel))
            show()
        }
    }

    private fun shareStartupDiagnostics() {
        val host = activity ?: return
        val file = StartupDiagnostics.file(host)
        if (!file.isFile || file.length() == 0L) {
            BannerTips.failed(R.string.startup_diagnostics_not_found)
            return
        }
        shareDiagnosticFile(
            host, file, file.name, "text/plain",
            R.string.prefs_share_startup_diagnostics_title, R.string.log_share_failed,
        )
    }

    private fun shareModuleDiagnostics() {
        val host = activity ?: return
        mainScope.launch {
            runCatching {
                val file = ModuleDiagnostics.fileForSharing(host)
                if (file == null) {
                    BannerTips.failed(R.string.module_diagnostics_not_found)
                } else {
                    shareDiagnosticFile(
                        host, file, ModuleDiagnostics.FILE_NAME, "text/plain",
                        R.string.prefs_share_module_diagnostics_title, R.string.log_share_failed,
                    )
                }
            }.onFailure {
                Log.e("读取底栏诊断失败：${it.message}")
                BannerTips.failed(R.string.log_share_failed)
            }
        }
    }

    private fun shareLog() {
        val host = activity ?: return
        val current = FileLog.currentFile
        val previous = FileLog.previousFile
        if (!current.isFile && !previous.isFile) {
            BannerTips.failed(R.string.not_found_log_file)
            return
        }

        MusicDialog(host, string(R.string.prefs_share_log_title)).apply {
            choices(listOf(current.name, string(R.string.old_log_item, previous.name))) { which ->
                val selected = if (which == 0) current else previous
                if (!selected.isFile) {
                    BannerTips.failed(R.string.log_file_not_exist)
                    return@choices
                }
                shareDiagnosticFile(
                    host, selected, current.name, "text/plain",
                    R.string.prefs_share_log_title, R.string.log_share_failed,
                )
            }
            action(host.getText(android.R.string.cancel))
            show()
        }
    }

    private fun shareDiagnosticFile(
        host: Activity,
        source: File,
        fileName: String,
        mimeType: String,
        title: Int,
        failure: Int,
    ) {
        host.showMessageDialog(
            title = string(title),
            message = string(R.string.diagnostic_share_privacy),
            posText = host.getString(android.R.string.ok),
            negText = host.getString(android.R.string.cancel),
        ) { shareConfirmed(host, source, fileName, mimeType, title, failure) }
    }

    private fun shareConfirmed(host: Activity, source: File, fileName: String, mimeType: String, title: Int, failure: Int) {
        runCatching {
            // QQ 音乐的 FileProvider 用此路径映射自己的广告 SDK 缓存目录。
            val target = File(host.cacheDir, "com_qq_e_download/$fileName")
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
            val uri = "content://${host.packageName}.fileprovider/gdt_sdk_download_path2/$fileName".toUri()
            val intent = Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                setDataAndType(uri, mimeType)
            }
            host.startActivity(Intent.createChooser(intent, string(title)))
        }.onFailure {
            Log.e("分享诊断文件失败：${it.message}")
            BannerTips.failed(failure)
        }
    }
}
