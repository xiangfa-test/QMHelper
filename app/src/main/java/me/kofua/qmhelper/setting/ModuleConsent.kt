package me.kofua.qmhelper.setting

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.res.Configuration
import android.os.Process
import android.widget.Toast
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.R
import me.kofua.qmhelper.utils.HookEnv
import me.kofua.qmhelper.utils.string
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Per-installation confirmation, kept outside preferences and Android backup. */
internal object ModuleConsent {
    private const val MARKER = "no_backup/qmhelper_consent_v1"
    // 旧标记只对应引入正文校验时的协议，后续修改正文无需手动调整。
    private const val LEGACY_REVISION = "93c9c1d269ea803bce1fb4f31e834a78c01e39a0970a883023263136afdddd99"

    internal fun matches(value: String, revision: String): Boolean =
        value == revision || (value == "1" && revision == LEGACY_REVISION)

    fun needsRenewal(dataDir: String) = File(dataDir, MARKER).isFile && !isAccepted(dataDir)

    fun isAccepted(dataDir: String?): Boolean {
        if (dataDir.isNullOrBlank()) return false
        val marker = File(dataDir, MARKER)
        return try {
            marker.isFile && marker.length() in 1L..64L && matches(marker.readText(), BuildConfig.CONSENT_REVISION)
        } catch (_: IOException) {
            false
        }
    }

    fun accept(dataDir: String) {
        if (isAccepted(dataDir)) return
        val marker = File(dataDir, MARKER)
        val directory = Files.createDirectories(marker.toPath().parent)
        val pending = Files.createTempFile(directory, "qmhelper_consent.", ".tmp")
        try {
            pending.toFile().outputStream().use {
                it.write(BuildConfig.CONSENT_REVISION.toByteArray(Charsets.US_ASCII))
                it.fd.sync()
            }
            Files.move(pending, marker.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(pending)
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
