package me.kofua.qmhelper.utils

import android.media.MediaScannerConnection
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import me.kofua.qmhelper.classLoader
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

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
    private var manualScanRunning = false

    data class ScanResult(val added: Int, val alreadyCovered: Int, val skipped: Int)
    private enum class Outcome { ADDED, COVERED, SKIPPED }

    /** 在同一工作线程执行，避免与自动补封面同时改写同一文件。 */
    @Synchronized
    fun scanLocalMusic(onComplete: (ScanResult?) -> Unit): Boolean {
        if (manualScanRunning) return false
        manualScanRunning = true
        worker.execute {
            var result: ScanResult? = null
            try {
                result = sweep("手动扫描", manual = true)
            } finally {
                synchronized(this) { manualScanRunning = false }
                handler.post { onComplete(result) }
            }
        }
        return true
    }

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

    private fun sweep(reason: String, manual: Boolean = false): ScanResult? {
        if (!manual && !sPrefs.getBoolean(KEY_SWITCH, false)) return null
        try {
            if (!loaded) {
                loadDone()
                loaded = true
            }
            var added = 0
            var alreadyCovered = 0
            var skipped = 0
            val songs = if (manual) localSongs() else downloadSongs()
            for (file in songs) {
                if (!manual && !sPrefs.getBoolean(KEY_SWITCH, false)) break
                when (attach(file, manual)) {
                    Outcome.ADDED -> added++
                    Outcome.COVERED -> alreadyCovered++
                    Outcome.SKIPPED -> skipped++
                }
            }
            if (manual || added > 0) Log.done("补封面（$reason）：已添加 $added，已有封面 $alreadyCovered，未添加 $skipped")
            return ScanResult(added, alreadyCovered, skipped)
        } catch (e: Exception) {
            Log.w("补封面（$reason）异常：${e.message}")
            return null
        } finally {
            if (dirty) saveDone()
        }
    }

    private fun downloadSongs(): Sequence<File> = Decryptor.songDirs().asSequence()
        .flatMap { dir -> dir.listFiles()?.asSequence().orEmpty() }
        .filter { extOf(it) != null && it.isFile }

    @Suppress("DEPRECATION")
    private fun localSongs(): Sequence<File> = sequence {
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val musicFiles = musicDir.walkTopDown().onEnter { dir ->
            !Files.isSymbolicLink(dir.toPath())
        }.filter { it.isFile && extOf(it) != null }
        yieldAll(downloadSongs())
        yieldAll(musicFiles)

        val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val pathColumn = MediaStore.Audio.Media.DATA
        val indexed = runCatching {
            currentContext.contentResolver.query(audio, arrayOf(pathColumn), null, null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val file = cursor.getString(0)?.let(::File) ?: continue
                        if (extOf(file) != null && file.isFile) add(file)
                    }
                }
            }.orEmpty()
        }.onFailure { Log.w("补封面：读取系统音乐库失败 ${it.message}") }.getOrDefault(emptyList())
        yieldAll(indexed)
    }.filterNot { Files.isSymbolicLink(it.toPath()) }
        .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

    private fun attach(file: File, manual: Boolean): Outcome {
        val ext = extOf(file) ?: return Outcome.SKIPPED
        val fingerprint = fingerprint(file)
        if (!manual && fingerprint in done) return Outcome.SKIPPED
        // 文件可能还在下载或被其他应用写入。
        if (System.currentTimeMillis() - file.lastModified() < SETTLE_MS) return Outcome.SKIPPED
        if (CoverArt.hasCover(file, ext)) {
            remember(fingerprint)
            return Outcome.COVERED
        }
        if (!CoverArt.attach(file, file.absolutePath, ext, strictMatch = manual)) {
            remember(fingerprint)
            return Outcome.SKIPPED
        }
        remember(fingerprint(file))
        if (manual) {
            runCatching { MediaScannerConnection.scanFile(currentContext, arrayOf(file.absolutePath), null, null) }
                .onFailure { Log.w("补封面：媒体库刷新失败 ${it.message}") }
        }
        Log.done("补封面：已写入 ${file.name}")
        return Outcome.ADDED
    }

    private fun fingerprint(file: File) = "${file.absolutePath}|${file.length()}|${file.lastModified()}"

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
