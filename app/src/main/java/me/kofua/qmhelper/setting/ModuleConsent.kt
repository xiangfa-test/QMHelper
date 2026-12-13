package me.kofua.qmhelper.setting

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.res.Configuration
import android.os.Process
import android.widget.Toast
import me.kofua.qmhelper.R
import me.kofua.qmhelper.utils.HookEnv
import me.kofua.qmhelper.utils.string
import java.io.File

/** Per-installation confirmation, kept outside preferences and Android backup. */
internal object ModuleConsent {
    private const val MARKER = "no_backup/qmhelper_consent_v1"

    fun isAccepted(dataDir: String?): Boolean =
        !dataDir.isNullOrBlank() && File(dataDir, MARKER).isFile

    private val legacyStateFiles = listOf(
        "shared_prefs/qmhelper.xml",
        "shared_prefs/qmhelper.xml.bak",
        "shared_prefs/qmhelper_cache.xml",
        "shared_prefs/qmhelper_cache.xml.bak",
        "no_backup/qmhelper_hookinfo.dat",
        "no_backup/qmhelper_hookinfo_on_demand.dat",
    )

    fun canEnableFeatures(dataDir: String?): Boolean {
        if (dataDir.isNullOrBlank()) return false
        return isAccepted(dataDir) || legacyStateFiles.any { File(dataDir, it).isFile }
    }

    fun accept(dataDir: String) {
        val marker = File(dataDir, MARKER)
        if (!marker.isFile) {
            marker.parentFile?.mkdirs()
            check(marker.createNewFile() || marker.isFile)
        }
    }

    fun showRequired(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dataDir = activity.applicationInfo.dataDir
        val accepted = isAccepted(dataDir)
        val cancelText = if (accepted) activity.getText(android.R.string.cancel) else string(R.string.consent_decline)
        val confirmText = string(if (accepted) R.string.reboot_host else R.string.consent_agree)
        dialog(activity)
            .setMessage(if (accepted) string(R.string.consent_restart_pending) else disclaimerText())
            .setNegativeButton(cancelText, null)
            .setPositiveButton(confirmText) { _, _ ->
                runCatching {
                    accept(dataDir)
                    stopHostChildProcesses(activity)
                    SettingPack.restartApplication(activity)
                }.onFailure {
                    Toast.makeText(activity, string(R.string.consent_save_failed), Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    fun showAbout(activity: Activity) {
        if (!activity.isFinishing && !activity.isDestroyed) {
            dialog(activity).setMessage(disclaimerText())
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }

    private fun stopHostChildProcesses(activity: Activity) {
        val activityManager = activity.getSystemService(ActivityManager::class.java) ?: return
        val prefix = activity.packageName + ":"
        val uid = Process.myUid()
        activityManager.runningAppProcesses.orEmpty()
            .filter { it.uid == uid && it.pid > 0 && it.processName.startsWith(prefix) }
            .forEach { Process.killProcess(it.pid) }
    }

    private fun disclaimerText(): String =
        checkNotNull(HookEnv.moduleResources).openRawResource(R.raw.disclaimer_zh_cn)
            .bufferedReader().use { reader ->
                reader.lineSequence().drop(2).joinToString("\n") { line ->
                    val text = line.removePrefix("## ").replace("**", "")
                    if (text.startsWith("- ")) "• ${text.substring(2)}" else text
                }
            }

    private fun dialog(activity: Activity): AlertDialog.Builder {
        val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val theme = if (dark) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert
        return AlertDialog.Builder(activity, theme).setTitle(string(R.string.consent_title))
    }
}
