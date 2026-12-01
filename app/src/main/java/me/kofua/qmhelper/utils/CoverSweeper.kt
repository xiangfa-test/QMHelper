package me.kofua.qmhelper.utils

import me.kofua.qmhelper.classLoader
import java.io.File
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import android.os.SystemClock

/**
 * 给没有加密的音乐文件补专辑封面。
 *
 * 只处理明文文件（flac / mp3），加密文件跳过。
 * 下载完成后合并扫描。没有下载回调的版本在返回前台时补扫。
 */
object CoverSweeper {

    private const val KEY_SWITCH = "auto_cover_download"

    private val supportedExts = setOf("flac", "mp3")
    private const val SETTLE_MS = 5_000L
    private const val RESUME_INTERVAL_MS = 60_000L
    private const val MAX_DONE = 3000

    private val worker = ScheduledThreadPoolExecutor(1) { work ->
        Thread(work, "QMHelper-CoverSweeper").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }
    private var pending: ScheduledFuture<*>? = null
    private var hooked: Boolean? = null
    private var lastResumeScan: Long? = null

    // 仅在 worker 上访问。
    private val done = LinkedHashSet<String>()
    private var loaded = false
    private var dirty = false

    @Synchronized
    fun onHostResumed() {
        if (!sPrefs.getBoolean(KEY_SWITCH, false)) return
        if (hooked == null) {
            hooked = installDownloadHooks()
            if (hooked == true) Log.done("补封面：已挂下载完成回调")
            else Log.w("补封面：下载回调不可用，返回前台时补扫")
            lastResumeScan = SystemClock.elapsedRealtime()
            schedule(SETTLE_MS, "启动扫描")
        } else if (hooked == false) {
            val now = SystemClock.elapsedRealtime()
            if (now - (lastResumeScan ?: now) < RESUME_INTERVAL_MS) return
            lastResumeScan = now
            schedule(0, "返回前台")
        }
    }

    private fun onDownloadFinished() {
        if (sPrefs.getBoolean(KEY_SWITCH, false)) schedule(SETTLE_MS, "下载完成")
    }

    @Synchronized
    private fun schedule(delay: Long, reason: String) {
        pending?.cancel(false)
        pending = worker.schedule({ sweep(reason) }, delay, TimeUnit.MILLISECONDS)
    }

    private fun installDownloadHooks(): Boolean {
        var hooked = false
        runCatching {
            val listener = "com.tencent.qqmusic.business.musicdownload.u".from(classLoader)
            if (listener != null) {
                hooked = listener.hookAfterMethod("onFinish", Any::class.java) {
                    onDownloadFinished()
                } != null
            }
        }.onFailure { Log.w("补封面：挂 onFinish 失败 ${it.message}") }
        runCatching {
            val manager = "com.tencent.qqmusic.business.musicdownload.t".from(classLoader)
            val taskClass = "com.tencent.qqmusic.business.musicdownload.DownloadSongTask".from(classLoader)
            if (manager != null && taskClass != null) {
                val handle = manager.hookAfterMethod("M0", taskClass) { onDownloadFinished() }
                hooked = hooked || handle != null
            }
        }.onFailure { Log.w("补封面：挂 M0 失败 ${it.message}") }
        return hooked
    }

    private fun sweep(reason: String) {
        if (!sPrefs.getBoolean(KEY_SWITCH, false)) return
        try {
            if (!loaded) {
                loadDone()
                loaded = true
            }
            var handled = 0
            for (file in plainSongs()) {
                if (!sPrefs.getBoolean(KEY_SWITCH, false)) break
                if (attach(file)) handled++
            }
            if (handled > 0) Log.done("补封面（$reason）：处理了 $handled 个文件")
        } catch (t: Throwable) {
            Log.w("补封面（$reason）异常：${t.message}")
        } finally {
            if (dirty) saveDone()
        }
    }

    /** 扫描目录里的明文音频。 */
    private fun plainSongs(): Sequence<File> = Decryptor.songDirs().asSequence()
        .flatMap { dir -> dir.listFiles()?.asSequence() ?: emptySequence() }
        .filter { extOf(it) != null && it.isFile }

    private fun attach(file: File): Boolean {
        val ext = extOf(file) ?: return false
        val fingerprint = "${file.absolutePath}|${file.length()}|${file.lastModified()}"
        if (fingerprint in done) return false
        // 还在写：最近几秒内被改过就先跳过
        if (System.currentTimeMillis() - file.lastModified() < SETTLE_MS) return false
        if (CoverArt.hasCover(file, ext)) {
            remember(fingerprint)
            return false
        }
        if (!CoverArt.attach(file, file.absolutePath, ext)) {
            remember(fingerprint) // 查不到封面就别每轮重试
            return false
        }
        remember("${file.absolutePath}|${file.length()}|${file.lastModified()}")
        Log.done("补封面：已写入 ${file.name}")
        return true
    }

    private fun extOf(file: File): String? {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        return ext.takeIf { it in supportedExts }
    }

    private fun remember(fingerprint: String) {
        if (!done.add(fingerprint)) return
        if (done.size > MAX_DONE) done.remove(done.first())
        dirty = true
    }

    private fun storeFile(): File? = runCatching {
        val base = currentContext.getExternalFilesDir(null) ?: currentContext.filesDir
        File(File(base, "qmhelper"), "cover_done.tsv").also { it.parentFile?.mkdirs() }
    }.getOrNull()

    private fun loadDone() {
        val file = storeFile() ?: return
        if (!file.isFile) return
        runCatching {
            file.forEachLine { line ->
                if (line.isNotBlank() && !line.startsWith("#")) {
                    done.add(line)
                    if (done.size > MAX_DONE) done.remove(done.first())
                }
            }
        }.onFailure { Log.w("补封面：读取处理记录失败 ${it.message}") }
    }

    private fun saveDone() {
        val file = storeFile() ?: return
        runCatching {
            file.bufferedWriter().use { writer ->
                writer.write("# path|size|mtime\n")
                done.forEach { writer.write("$it\n") }
            }
            dirty = false
        }.onFailure { Log.w("补封面：保存处理记录失败 ${it.message}") }
    }
}
