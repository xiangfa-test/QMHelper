package me.kofua.qmhelper.setting

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import kotlinx.coroutines.launch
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
import me.kofua.qmhelper.utils.themeIdForDialog
import me.kofua.qmhelper.utils.toUri
import java.io.File

internal class SettingsDiagnostics(private val currentActivity: () -> Activity?) {
    private val activity get() = currentActivity()

    fun showHookStatus() {
        AlertDialog.Builder(activity, themeIdForDialog)
            .setTitle(string(R.string.prefs_hook_status_title))
            .setMessage(HookReporter.summary())
            .setPositiveButton(android.R.string.ok) { _, _ -> }
            .show()
    }

    fun showLogLevel() {
        val levels = arrayOf(Log.LEVEL_WARN, Log.LEVEL_NORMAL, Log.LEVEL_FULL)
        val labels = levels.map { Log.levelName(it) }.toTypedArray()
        val current = levels.indexOf(sPrefs.getInt("log_level", Log.LEVEL_NORMAL)).coerceAtLeast(0)
        AlertDialog.Builder(activity, themeIdForDialog)
            .setTitle(string(R.string.prefs_log_level_title))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                sPrefs.edit { putInt("log_level", levels[which]) }
                Log.refresh()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun shareAdCgi() {
        val host = activity ?: return
        val file = AdCgiDump.latestSession()
        if (file == null || !file.isFile || file.length() == 0L) {
            BannerTips.failed(R.string.ad_cgi_not_found)
            return
        }
        shareDiagnosticFile(
            host, file, "ad_cgi.txt", "text/plain",
            R.string.prefs_share_ad_cgi_title, R.string.ad_cgi_share_failed,
        )
    }

    fun shareWebTraffic() {
        val host = activity ?: return
        val file = WebTraffic.latestSession()
        if (file == null || !file.isFile || file.length() == 0L) {
            BannerTips.failed(R.string.web_traffic_not_found)
            return
        }
        shareDiagnosticFile(
            host, file, "web_traffic.txt", "text/plain",
            R.string.prefs_share_web_traffic_title, R.string.web_traffic_share_failed,
        )
    }

    fun shareStartupDiagnostics() {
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

    fun shareModuleDiagnostics() {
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

    fun shareLog() {
        val host = activity ?: return
        val current = FileLog.currentFile
        val previous = FileLog.previousFile
        if (!current.isFile && !previous.isFile) {
            BannerTips.failed(R.string.not_found_log_file)
            return
        }

        AlertDialog.Builder(host, themeIdForDialog)
            .setTitle(string(R.string.prefs_share_log_title))
            .setItems(arrayOf(current.name, string(R.string.old_log_item, previous.name))) { _, which ->
                val selected = if (which == 0) current else previous
                if (!selected.isFile) {
                    BannerTips.failed(R.string.log_file_not_exist)
                    return@setItems
                }
                shareDiagnosticFile(
                    host, selected, current.name, "text/plain",
                    R.string.prefs_share_log_title, R.string.log_share_failed,
                )
            }
            .show()
    }

    private fun shareDiagnosticFile(
        host: Activity,
        source: File,
        fileName: String,
        mimeType: String,
        title: Int,
        failure: Int,
    ) {
        AlertDialog.Builder(host, themeIdForDialog)
            .setTitle(string(title))
            .setMessage(string(R.string.diagnostic_share_privacy))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> shareConfirmed(host, source, fileName, mimeType, title, failure) }
            .show()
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
