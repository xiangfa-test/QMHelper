package me.kofua.qmhelper.setting

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Process
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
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
        private const val CODE_COVER_WRITE = 2337
        private const val CODE_EXPORT = 2333
        private const val CODE_IMPORT = 2334
        private const val CODE_STORAGE = 2335
        private const val CODE_CHOOSE_DECRYPT_DIR = 2336
    }

    private var pendingCovers: CoverReturn? = null

    @Suppress("DEPRECATION")
    fun scanLocalCovers() {
        if (pendingCovers != null) return BannerTips.error("请先完成系统授权")
        val host = activity ?: return ModuleDiagnostics.result("coverPermission", "NO_ACTIVITY", true)
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            val declared = runCatching {
                host.packageManager.getPackageInfo(host.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
                    .requestedPermissions?.contains("android.permission.MANAGE_EXTERNAL_STORAGE") == true
            }.getOrDefault(false)
            if (declared) {
                Log.i("补封面：打开 QQ 音乐的所有文件访问权限设置")
                BannerTips.success("开启后返回自动扫描，也可不开启并按歌曲授权")
                val pending = CoverReturn(host, null)
                try {
                    ModuleDiagnostics.result("coverPermission", "OPEN_SETTINGS")
                    pending.watch()
                    host.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.fromParts("package", host.packageName, null)))
                    return
                } catch (e: Exception) {
                    ModuleDiagnostics.result("coverPermission", "SETTINGS_UNAVAILABLE", true)
                    pending.clear()
                    Log.w("补封面：系统设置不可用，改用媒体授权 ${e.javaClass.simpleName}")
                }
            } else Log.i("补封面：宿主未声明所有文件访问权限，改用媒体授权")
        }
        scanCovers(null)
    }

    // The initiating Activity may not be the host's launcher. Listen only for this trip.
    @androidx.annotation.RequiresApi(30)
    private inner class CoverReturn(
        val host: Activity,
        val files: Map<Uri, File>?,
    ) : Application.ActivityLifecycleCallbacks {
        fun watch() {
            host.registerActivityLifecycleCallbacks(this)
            pendingCovers = this
        }

        fun clear() {
            if (pendingCovers === this) pendingCovers = null
            host.unregisterActivityLifecycleCallbacks(this)
        }

        fun finish(result: Int?) {
            if (pendingCovers !== this) return
            clear()
            if (files == null) {
                ModuleDiagnostics.result("coverPermission", if (Environment.isExternalStorageManager()) "GRANTED" else "FALLBACK")
                Log.i("补封面：从设置返回，所有文件访问=${Environment.isExternalStorageManager()}")
                scanCovers(null)
                return
            }
            if (result != null && result != Activity.RESULT_OK) {
                ModuleDiagnostics.result("coverPermission", "CANCELLED")
                BannerTips.error("已取消，未重试受限歌曲")
                return
            }
            val allowed = if (result == Activity.RESULT_OK) files else files.filterKeys { uri ->
                runCatching {
                    host.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PERMISSION_GRANTED
                }.getOrDefault(false)
            }
            Log.i("补封面：授权返回 result=$result，重试 ${allowed.size}/${files.size} 首")
            ModuleDiagnostics.result("coverPermission", if (allowed.isEmpty()) "DENIED" else "RETRY", allowed.isEmpty())
            if (allowed.isEmpty()) BannerTips.error("未检测到歌曲写入权限，未修改原曲")
            else scanCovers(allowed)
        }

        override fun onActivityResumed(activity: Activity) {
            if (activity === host) handler.postDelayed({ finish(null) }, 350L)
        }
        override fun onActivityDestroyed(activity: Activity) {
            if (activity === host) clear()
        }
        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    }

    private fun scanCovers(retry: Map<Uri, File>?) {
        if (pendingCovers != null) return BannerTips.error("请先完成系统授权")
        val started = CoverSweeper.scanLocalMusic(retry) { result ->
            if (result == null) BannerTips.error(R.string.prefs_scan_local_covers_failed)
            else BannerTips.success(string(
                R.string.prefs_scan_local_covers_result,
                result.added,
                result.alreadyCovered,
                result.skipped,
                buildList {
                    if (result.noImage > 0) add("缺图 ${result.noImage}")
                    if (result.readFailed > 0) add("读取失败 ${result.readFailed}")
                    if (result.writeFailed > 0) add("无法写入 ${result.writeFailed}")
                    if (result.unsupported > 0) add("格式或标签不支持 ${result.unsupported}")
                    if (result.changed > 0) add("文件变化 ${result.changed}")
                }.let { if (it.isEmpty()) "" else it.joinToString("，", "（", "）") },
            ))
            if (result != null && result.denied > 0) {
                if (retry == null && result.requests.isNotEmpty()) requestCovers(result.requests)
                else explainStorageLimit(result.denied)
            }
        }
        ModuleDiagnostics.result("coverRequest", if (started) "QUEUED" else "BUSY")
        BannerTips.success(
            if (started) R.string.prefs_scan_local_covers_started else R.string.prefs_scan_local_covers_running,
        )
    }

    private fun requestCovers(files: Map<Uri, File>) {
        val host = activity ?: return
        if (Build.VERSION.SDK_INT < 30) return
        host.showMessageDialog(
            "允许补写封面？",
            "已找到封面，但需要系统允许 QQ 音乐修改这批 ${files.size} 首歌曲。确认后只重试本批，其他歌曲可稍后重新扫描。",
            "申请授权", "取消",
        ) {
            if (pendingCovers == null && activity === host) {
                runCatching {
                    val request = MediaStore.createWriteRequest(host.contentResolver, files.keys)
                    CoverReturn(host, files).watch()
                    host.startIntentSenderForResult(request.intentSender, CODE_COVER_WRITE, null, 0, 0, 0)
                }.onFailure {
                    pendingCovers?.clear()
                    Log.w("补封面：无法发起媒体授权 ${it.javaClass.simpleName}")
                    explainStorageLimit(files.size)
                }
            }
        }
    }

    private fun explainStorageLimit(count: Int) {
        BannerTips.error("仍有 $count 首受存储权限限制，未覆盖原曲。可将歌曲复制到 QQ 音乐可写的目录后重试。")
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            CODE_COVER_WRITE -> if (Build.VERSION.SDK_INT >= 30) {
                pendingCovers?.takeIf { it.files != null }?.finish(resultCode)
            }
            CODE_EXPORT, CODE_IMPORT -> {
                val uri = data?.data
                if (requestCode == CODE_IMPORT) {
                    ModuleDiagnostics.event("importResult", "code=$resultCode hasUri=" + (uri != null))
                }
                val target = if (requestCode == CODE_IMPORT) "importPicker" else "exportPicker"
                if (resultCode != Activity.RESULT_OK) return ModuleDiagnostics.result(target, "CANCELLED")
                if (uri == null) return ModuleDiagnostics.result(target, "NO_URI", true)
                ModuleDiagnostics.result(target, "SELECTED")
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
        val trace = ModuleDiagnostics.begin("import")
        trace?.step(DiagnosticStep.SELECTED)
        mainScope.launch {
            trace?.step(DiagnosticStep.READ)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(currentContext.contentResolver.openInputStream(uri))
                        .use(PreferenceBackup::read)
                }
            }
            result.onSuccess { backup ->
                trace?.step(DiagnosticStep.PREVIEW, backup.count)
                ModuleDiagnostics.event("importPreview", "count=" + backup.count + " skipped=" + backup.skipped)
                if (backup.skipped > 0) Log.w("配置导入：跳过 ${backup.skipped} 个无效或不支持的设置项")
                if (backup.count == 0) {
                    trace?.end("EMPTY")
                    BannerTips.error(R.string.prefs_import_empty)
                    return@onSuccess
                }
                val dialog = activity?.showMessageDialog(
                    string(R.string.prefs_import_title),
                    string(R.string.prefs_import_confirm, backup.count, backup.skipped),
                    string(R.string.prefs_import_title),
                    string(R.string.no),
                    negClick = { trace?.end("CANCELLED") },
                ) { applyImport(backup, trace) }
                if (dialog == null) trace?.end("NO_DIALOG")
            }.onFailure { trace?.end(it.javaClass.simpleName); showImportError(it) }
        }
    }

    private fun applyImport(backup: PreferenceBackup.Import, trace: ModuleDiagnostics.Operation?) {
        trace?.step(DiagnosticStep.CONFIRMED)
        mainScope.launch {
            val result = withContext(Dispatchers.IO) {
                trace?.step(DiagnosticStep.WRITE, backup.count)
                runCatching { backup.applyTo(sPrefs) }
            }
            result.onSuccess {
                trace?.end("APPLIED")
                ModuleDiagnostics.result("import", "APPLIED")
                ModuleDiagnostics.event("importEnd", "applied=" + backup.count)
                Log.i("配置导入：已写入 ${backup.count} 个设置项")
                activity?.showMessageDialog(
                    R.string.tips_title,
                    R.string.pls_reboot_host,
                    R.string.yes,
                    R.string.no,
                ) { activity?.let(restart) }
            }.onFailure { trace?.end(it.javaClass.simpleName); showImportError(it) }
        }
    }

    private fun showImportError(error: Throwable) {
        // A backup can contain private or untrusted text. Keep it out of diagnostics.
        ModuleDiagnostics.incident("import", "FAILED", error)
        ModuleDiagnostics.result("import", error.javaClass.simpleName, true)
        ModuleDiagnostics.event("importEnd", "failed=" + error.javaClass.simpleName)
        Log.w("配置导入失败（${error.javaClass.simpleName}）")
        BannerTips.error(R.string.prefs_import_failed)
    }

    private fun exportPreferences(uri: Uri) {
        mainScope.launch {
            val operation = ModuleDiagnostics.begin("export")
            operation?.step(DiagnosticStep.SELECTED)
            operation?.step(DiagnosticStep.WRITE)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(currentContext.contentResolver.openOutputStream(uri, "wt"))
                        .use { PreferenceBackup.export(sPrefs, it) }
                }
            }
            operation?.end(result.exceptionOrNull()?.javaClass?.simpleName ?: "WRITTEN")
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
        ModuleDiagnostics.event("importStart", "activity=" + activity?.javaClass?.name)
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

        // eKey 采集不可用时解密必然失败，只提醒不拦截（旧记录可能仍有效）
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
        if (successOrigSongs.isEmpty()) {
            activity?.showMessageDialog(
                R.string.decrypt_completed_title,
                if (total == 0) R.string.decrypt_completed_summary_none else R.string.decrypt_all_failed,
                android.R.string.ok
            )
            return@launch
        }
        val message = if (failed == 0) string(R.string.decrypt_completed_summary_all, total)
            else string(R.string.decrypt_completed_summary, total, success, failed)
        if (activity?.showMessageDialogX(string(R.string.decrypt_completed_title), message,
                string(R.string.yes), string(R.string.no)) != true) return@launch
        val result = withContext(Dispatchers.IO) { OriginalFileCleanup.delete(successOrigSongs) }
        val summary = string(R.string.original_cleanup_result, result.deleted, result.failed)
        if (result.failed > 0) BannerTips.failed(summary) else BannerTips.success(summary)
    }
}
