package me.kofua.qmhelper.setting

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import me.kofua.qmhelper.utils.showHostMessageDialog
import android.content.Intent
import android.os.FileObserver
import android.widget.Toast
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.toUri
import java.io.File
import java.lang.ref.WeakReference
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object HotfixGate {
    private const val FILE = "qmhelper_required_hotfix"
    private var marker: File? = null
    private var watcher: FileObserver? = null
    @Volatile private var required: String? = null
    private var shown = WeakReference<Dialog>(null)
    private val current get() = BuildConfig.MODULE_VERSION_NAME
    val blocked get() = required != null

    @Suppress("DEPRECATION")
    fun load(dataDir: String?): Boolean {
        if (dataDir.isNullOrBlank()) return false
        val directory = File(dataDir, "no_backup")
        val file = File(directory, FILE)
        marker = file
        fun refresh() {
            runCatching {
                if (file.isFile && file.length() in 1L..64L) {
                    val version = file.readText()
                    if (requiresHotfix(current, version)) required = version
                }
            }.onFailure { Log.w("读取强制更新状态失败：${it.message}") }
        }
        // 同步已启动的播放等子进程，避免每次 Hook 都访问磁盘。
        runCatching {
            watcher = object : FileObserver(directory.path, FileObserver.MOVED_TO) {
                override fun onEvent(event: Int, path: String?) {
                    if (path == FILE) refresh()
                }
            }.also { it.startWatching() }
        }.onFailure { Log.w("监听强制更新状态失败：${it.message}") }
        refresh()
        return blocked
    }

    fun requireUpdate(version: String) {
        if (!requiresHotfix(current, version)) return
        required = version
        Log.w("检测到正式 Hotfix $version，暂停模块功能")
        runCatching {
            val file = checkNotNull(marker)
            val tmp = Files.createTempFile(file.toPath().parent, FILE, ".tmp")
            try {
                Files.write(tmp, version.toByteArray())
                Files.move(tmp, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(tmp)
            }
        }.onFailure { Log.w("保存强制更新状态失败：${it.message}") }
    }

    fun show(activity: Activity) {
        val version = required ?: return
        if (activity.isFinishing || activity.isDestroyed || shown.get()?.isShowing == true) return
        val url = "https://github.com/xiangfa-test/QMHelper/releases/tag/v$version"
        val title = "Q 音助手需要更新"
        val message = "已暂停模块功能。请覆盖安装 $version 或更高版本并重启 QQ 音乐。"
        val update = "前往更新"
        val skip = "仅使用 QQ 音乐"
        fun open() {
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                .onFailure { Toast.makeText(activity, url, Toast.LENGTH_LONG).show() }
        }
        // 暂停期间无需启动业务定位，直接复用常规更新提示的宿主调用。
        val native = activity.showHostMessageDialog(
            "showMessageDialog", title, message, update, skip, { open() }, null,
        )
        runCatching {
            val dialog = native ?: AlertDialog.Builder(activity)
                .setTitle(title).setMessage(message)
                .setNegativeButton(skip, null)
                .setPositiveButton(update) { _, _ -> open() }
                .create()
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
            if (!dialog.isShowing) dialog.show()
            shown = WeakReference(dialog)
            Log.i("强制更新提示：${dialog.javaClass.name}")
        }.onFailure { Log.w("显示强制更新提示失败：${it.message}") }
    }
}
