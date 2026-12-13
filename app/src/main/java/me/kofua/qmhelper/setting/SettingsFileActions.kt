package me.kofua.qmhelper.setting

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.FeatureAvailability
import me.kofua.qmhelper.utils.*
import java.io.File

/** File pickers and their asynchronous results, shared by both settings interfaces. */
internal class SettingsFileActions(
    private val activityProvider: () -> Activity?,
    private val restart: (Activity) -> Unit,
) {
    private val activity: Activity?
        get() = activityProvider()?.takeUnless { it.isFinishing || it.isDestroyed }

    private companion object {
        private const val CODE_EXPORT = 2333
        private const val CODE_IMPORT = 2334
        private const val CODE_STORAGE = 2335
        private const val CODE_CHOOSE_DECRYPT_DIR = 2336
    }

    fun scanLocalCovers() {
        val started = CoverSweeper.scanLocalMusic { result ->
            if (result == null) BannerTips.error(R.string.prefs_scan_local_covers_failed)
            else BannerTips.success(string(
                R.string.prefs_scan_local_covers_result,
                result.added,
                result.alreadyCovered,
                result.skipped,
            ))
        }
        BannerTips.success(
            if (started) R.string.prefs_scan_local_covers_started else R.string.prefs_scan_local_covers_running,
        )
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            CODE_EXPORT, CODE_IMPORT -> {
                val uri = data?.data
                if (uri == null || resultCode != Activity.RESULT_OK) return
                if (requestCode == CODE_IMPORT) previewImport(uri) else exportPreferences(uri)
            }

            CODE_CHOOSE_DECRYPT_DIR -> {
                val uri = data?.data
                if (uri == null || resultCode != Activity.RESULT_OK) return
                val saveDir = uri.realDirPath()?.let { File(it) }
                    ?: run { BannerTips.failed(R.string.invalid_storage_path); return }
                decryptSongs(saveDir)
            }
        }
    }

    private fun previewImport(uri: Uri) {
        mainScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(currentContext.contentResolver.openInputStream(uri))
                        .use(PreferenceBackup::read)
                }
            }
            result.onSuccess { backup ->
                if (backup.skipped > 0) Log.w("配置导入：跳过 ${backup.skipped} 个无效或不支持的设置项")
                if (backup.count == 0) {
                    BannerTips.error(R.string.prefs_import_empty)
                    return@onSuccess
                }
                activity?.showMessageDialog(
                    string(R.string.prefs_import_title),
                    string(R.string.prefs_import_confirm, backup.count, backup.skipped),
                    string(R.string.prefs_import_title),
                    string(R.string.no),
                ) { applyImport(backup) }
            }.onFailure(::showImportError)
        }
    }

    private fun applyImport(backup: PreferenceBackup.Import) {
        mainScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { backup.applyTo(sPrefs) }
            }
            result.onSuccess {
                Log.i("配置导入：已写入 ${backup.count} 个设置项")
                activity?.showMessageDialog(
                    R.string.tips_title,
                    R.string.pls_reboot_host,
                    R.string.yes,
                    R.string.no,
                ) { activity?.let(restart) }
            }.onFailure(::showImportError)
        }
    }

    private fun showImportError(error: Throwable) {
        // A backup can contain private or untrusted text. Keep it out of diagnostics.
        Log.w("配置导入失败（${error.javaClass.simpleName}）")
        BannerTips.error(R.string.prefs_import_failed)
    }

    private fun exportPreferences(uri: Uri) {
        mainScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(currentContext.contentResolver.openOutputStream(uri, "wt"))
                        .use { PreferenceBackup.export(sPrefs, it) }
                }
            }
            result.onSuccess {
                BannerTips.success(R.string.prefs_export_success)
            }.onFailure {
                Log.e(it)
                BannerTips.error(R.string.prefs_export_failed)
            }
        }
    }

    fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        if (requestCode == CODE_STORAGE) {
            val activity = activity ?: return
            val storagePerm = Manifest.permission.WRITE_EXTERNAL_STORAGE
            if (grantResults.getOrNull(permissions.indexOf(storagePerm)) == PERMISSION_GRANTED) {
                chooseDecryptSaveDir()
            } else {
                if (activity.shouldShowRequestPermissionRationale(storagePerm)) {
                    activity.showMessageDialog(
                        R.string.tips_title,
                        R.string.need_to_request_storage_perm,
                        android.R.string.ok,
                        android.R.string.cancel
                    ) {
                        activity.requestPermissions(arrayOf(storagePerm), CODE_STORAGE)
                    }
                } else {
                    BannerTips.failed(R.string.storage_perm_grant_failed)
                }
            }
        }
    }

    fun onExportClicked() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "text/xml"
            putExtra(Intent.EXTRA_TITLE, "qmhelper.xml")
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            activity?.startActivityForResult(
                Intent.createChooser(
                    intent,
                    string(R.string.save_prefs_file)
                ), CODE_EXPORT
            )
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.open_file_manager_failed)
        }
    }

    fun onImportClicked() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "text/xml"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            activity?.startActivityForResult(
                Intent.createChooser(
                    intent,
                    string(R.string.choose_prefs_file)
                ), CODE_IMPORT
            )
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.open_file_manager_failed)
        }
    }

    fun onDecryptButtonClicked() {
        val activity = activity ?: return

        // eKey 采集没装上时，解密会全部因为「没有 eKey」失败——先提醒，但不拦（旧记录可能还有效）
        if (!FeatureAvailability.isHealthy("EKeyHook")) {
            Log.w("解密：eKey 采集不可用 ${FeatureAvailability.note("EKeyHook")}")
            BannerTips.failed(
                string(R.string.prefs_decrypt_downloads_title) + FeatureAvailability.note("EKeyHook")
            )
        }

        val storagePerm = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (activity.checkSelfPermission(storagePerm) == PERMISSION_GRANTED) {
            chooseDecryptSaveDir()
        } else {
            activity.requestPermissions(arrayOf(storagePerm), CODE_STORAGE)
        }
    }

    @SuppressLint("InlinedApi")
    private fun chooseDecryptSaveDir() {
        val initialUri = "content://com.android.externalstorage.documents/document/primary:Music"
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri.toUri())
        }
        try {
            BannerTips.success(R.string.pls_choose_save_dir)
            activity?.startActivityForResult(intent, CODE_CHOOSE_DECRYPT_DIR)
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.open_file_manager_failed)
        }
    }

    private fun decryptSongs(saveDir: File) = mainScope.launch {
        val (total, success, successOrigSongs) = withContext(Dispatchers.IO) {
            Decryptor.batchDecrypt(saveDir) { srcFile, current, total, success ->
                val name = srcFile.name
                if (success) {
                    BannerTips.success(
                        string(R.string.single_decrypt_success, current, total, name)
                    )
                } else {
                    BannerTips.failed(
                        string(R.string.single_decrypt_failed, current, total, name)
                    )
                }
            }
        }
        if (total != 0) delay(3000)
        val failed = total - success
        if (total == 0)
            activity?.showMessageDialog(
                R.string.decrypt_completed_title,
                R.string.decrypt_completed_summary_none,
                android.R.string.ok
            )
        else if (failed == 0)
            activity?.showMessageDialogX(
                string(R.string.decrypt_completed_title),
                string(R.string.decrypt_completed_summary_all, total),
                string(R.string.yes),
                string(R.string.no)
            )?.let {
                if (it) withContext(Dispatchers.IO) {
                    Decryptor.deleteOrigSongs(successOrigSongs)
                }
            }
        else
            activity?.showMessageDialogX(
                string(R.string.decrypt_completed_title),
                string(R.string.decrypt_completed_summary, total, success, failed),
                string(R.string.yes),
                string(R.string.no)
            )?.let {
                if (it) withContext(Dispatchers.IO) {
                    Decryptor.deleteOrigSongs(successOrigSongs)
                }
            }
    }
}
