package me.kofua.qmhelper.utils

import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.AtomicFile
import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import java.io.File
import java.io.FileNotFoundException
import java.lang.reflect.Method
import java.nio.file.Files
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** 给明文音乐（flac/mp3）补专辑封面；加密文件跳过，下载完成后批量处理并限频补扫下载目录。 */
object CoverSweeper {

    internal const val KEY_SWITCH = "auto_cover_download"

    private val supportedExts = setOf("flac", "mp3")
    private const val SETTLE_MS = 5_000L
    private const val RESUME_INTERVAL_MS = 60_000L
    private const val MAX_DONE = 3000

    private val worker = ScheduledThreadPoolExecutor(1) { work ->
        Thread(work, "QMHelper-CoverSweeper").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }
    private val pendingDownloads = LinkedHashSet<File>()
    private var pendingDownloadJob: ScheduledFuture<*>? = null
    private var downloadGeneration = 0L
    private var fallbackPending = false
    private var nextFallbackAt = 0L
    private var hooked: Boolean? = null
    private var manualScanRunning = false

    data class ScanResult(val added: Int, val alreadyCovered: Int, val unsupported: Int, val changed: Int, val readFailed: Int,
        val noImage: Int, val writeFailed: Int, val denied: Int,
        val requests: Map<Uri, File>) {
        val skipped get() = noImage + writeFailed + unsupported + changed + readFailed
    }

    /** 在同一工作线程执行，避免与自动补封面同时改写同一文件。 */
    @Synchronized
    fun scanLocalMusic(retry: Map<Uri, File>? = null, onComplete: (ScanResult?) -> Unit): Boolean {
        if (manualScanRunning) return false
        manualScanRunning = true
        worker.execute {
            var result: ScanResult? = null
            try {
                result = if (retry == null) sweep("手动扫描", manual = true)
                else {
                    val verified = retry.filter { (uri, file) -> mediaUri(file) == uri }
                    Log.i("补封面：授权后核对媒体记录 ${verified.size}/${retry.size} 首")
                    if (verified.isEmpty()) return@execute
                    sweep("授权重试", manual = true, downloads = verified.values.toList(), grants = verified.entries.associate { it.value to it.key })
                }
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
            if (hooked == true) {
                Log.done("补封面：已挂下载完成回调")
            } else {
                Log.w("补封面：下载回调不可用，返回前台时补扫")
            }
            scheduleFallback(SETTLE_MS)
        } else if (SystemClock.elapsedRealtime() >= nextFallbackAt) {
            scheduleFallback(0)
        }
    }

    private fun onDownloadFinished(task: Any?, pathGetter: Method?) {
        if (!sPrefs.getBoolean(KEY_SWITCH, false)) return
        val file = runCatching { pathGetter?.invoke(task) as? String }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)?.takeIf { it.isAbsolute }
        when {
            file == null -> scheduleFallback(SETTLE_MS)
            extOf(file) != null -> scheduleDownload(file)
            else -> scheduleFallback(SETTLE_MS) // callbacks can report a temporary filename
        }
    }

    @Synchronized
    private fun scheduleDownload(file: File) {
        pendingDownloads.add(file)
        val generation = ++downloadGeneration
        pendingDownloadJob?.cancel(false)
        pendingDownloadJob = worker.schedule({ sweepDownloads(generation) }, SETTLE_MS, TimeUnit.MILLISECONDS)
    }

    private fun sweepDownloads(generation: Long) {
        val files = synchronized(this) {
            if (generation != downloadGeneration) return
            pendingDownloadJob = null
            pendingDownloads.toList().also { pendingDownloads.clear() }
        }
        if (!sPrefs.getBoolean(KEY_SWITCH, false)) return
        val existing = files.filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }
        val now = System.currentTimeMillis()
        val (ready, settling) = existing.partition { now - it.lastModified() >= SETTLE_MS }
        if (ready.isNotEmpty()) sweep("下载完成", downloads = ready)
        if (settling.isNotEmpty()) {
            worker.schedule({ sweep("下载完成", downloads = settling) }, SETTLE_MS, TimeUnit.MILLISECONDS)
        }
        if (files.any { !it.isFile }) scheduleFallback(SETTLE_MS)
    }

    @Synchronized
    private fun scheduleFallback(delay: Long) {
        if (fallbackPending) return
        fallbackPending = true
        val due = maxOf(delay, nextFallbackAt - SystemClock.elapsedRealtime())
        worker.schedule({
            synchronized(this) {
                fallbackPending = false
                nextFallbackAt = SystemClock.elapsedRealtime() + RESUME_INTERVAL_MS
            }
            sweep("目录补扫")
        }, due, TimeUnit.MILLISECONDS)
    }

    private fun installDownloadHooks(): Boolean {
        val discovered = hookInfo.downloadHooks
        val taskClass = discovered.task.from(classLoader)
        val pathGetter = taskClass?.let {
            findMethodExactOrNull(it, discovered.pathGetter.name,
                *discovered.pathGetter.paramTypes.mapNotNull { type -> type.from(classLoader) }.toTypedArray())
        }?.takeIf { it.returnType == String::class.java }
        var hooked = false
        runCatching {
            val listener = discovered.listener.from(classLoader)
            if (listener != null && discovered.listenerFinish.name.isNotEmpty()) {
                val parameterTypes = discovered.listenerFinish.paramTypes.mapNotNull { it.from(classLoader) }
                hooked = listener.hookAfterMethod(discovered.listenerFinish.name, *parameterTypes.toTypedArray()) { param ->
                    onDownloadFinished(param.args.firstOrNull(), pathGetter)
                } != null
            }
        }.onFailure { Log.w("补封面：挂 onFinish 失败 ${it.message}") }
        runCatching {
            val manager = discovered.manager.from(classLoader)
            if (manager != null && taskClass != null && discovered.managerHandle.name.isNotEmpty()) {
                val handle = manager.hookAfterMethod(discovered.managerHandle.name, taskClass) { param ->
                    onDownloadFinished(param.args.firstOrNull(), pathGetter)
                }
                hooked = hooked || handle != null
            }
        }.onFailure { Log.w("补封面：挂 M0 失败 ${it.message}") }
        return hooked
    }

    private fun sweep(reason: String, manual: Boolean = false, downloads: List<File>? = null, grants: Map<File, Uri> = emptyMap()): ScanResult? {
        if (!manual && !sPrefs.getBoolean(KEY_SWITCH, false)) return null
        val operation = ModuleDiagnostics.begin("cover:$reason")
        operation?.step(if (manual) DiagnosticStep.MANUAL else DiagnosticStep.ENABLED)
        operation?.step(DiagnosticStep.GRANTED, grants.size)
        try {
            if (!loaded) {
                loadDone()
                loaded = true
            }
            var added = 0
            var alreadyCovered = 0
            var readFailed = 0
            var noImage = 0
            var writeFailed = 0
            val failures = mutableMapOf<String, Int>()
            val report: (String) -> Unit = { failures[it] = (failures[it] ?: 0) + 1 }
            var denied = 0
            var unsupported = 0
            var changed = 0
            val requests = linkedMapOf<Uri, File>()
            val songs = downloads?.asSequence() ?: if (manual) localSongs() else downloadSongs()
            for (file in songs) {
                if (!manual && !sPrefs.getBoolean(KEY_SWITCH, false)) break
                when (attach(file, manual, report, grants[file])) {
                    CoverArt.Result.ADDED -> added++
                    CoverArt.Result.COVERED -> alreadyCovered++
                    CoverArt.Result.NO_IMAGE -> { noImage++ }
                    CoverArt.Result.NOT_WRITABLE -> {
                        denied++
                        if (manual && downloads == null && requests.size < 200 && Build.VERSION.SDK_INT >= 30) {
                            mediaUri(file)?.let { requests[it] = file }
                        }
                    }
                    CoverArt.Result.WRITE_FAILED -> { writeFailed++ }
                    CoverArt.Result.UNSUPPORTED -> { unsupported++ }
                    CoverArt.Result.READ_FAILED -> readFailed++
                    CoverArt.Result.CHANGED -> { changed++ }
                }
            }
            val result = ScanResult(added, alreadyCovered, unsupported, changed, readFailed, noImage,
                writeFailed + denied, denied, requests)
            val skipped = result.skipped
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.result("coverScan:$reason",
                    "added=$added covered=$alreadyCovered skipped=$skipped noImage=$noImage denied=$denied " +
                        "writeFailed=$writeFailed unsupported=$unsupported changed=$changed readFailed=$readFailed",
                    skipped > 0)
                failures.forEach { (stage, count) ->
                    ModuleDiagnostics.result("coverDetail:$reason", "$stage ×$count", true)
                }
            }
            if (writeFailed + denied > 0 || failures.isNotEmpty()) {
                val details = failures.entries.joinToString { "${it.key} ×${it.value}" }
                Log.w("补封面（$reason）：权限受限 $denied，写入失败 $writeFailed，可申请 ${requests.size} $details".trim())
            }
            if (manual || added > 0) Log.done("补封面（$reason）：已添加 $added，已有封面 $alreadyCovered，未添加 $skipped，缺图 $noImage，格式不支持 $unsupported，文件变化 $changed，读取失败 $readFailed")
            if (operation != null) {
                operation.step(DiagnosticStep.FILES, added + alreadyCovered + skipped)
                operation.step(DiagnosticStep.ADDED, added)
                operation.step(DiagnosticStep.COVERED, alreadyCovered)
                operation.step(DiagnosticStep.FORMAT, unsupported)
                operation.step(DiagnosticStep.CHANGED, changed)
                operation.step(DiagnosticStep.MISSING_IMAGE, noImage)
                operation.step(DiagnosticStep.READ_FAILED, readFailed)
                operation.step(DiagnosticStep.WRITE_FAILED, writeFailed)
                operation.step(DiagnosticStep.DENIED, denied)
            }
            operation?.end("added=$added covered=$alreadyCovered skipped=$skipped")
            return result
        } catch (e: Exception) {
            operation?.end(e.javaClass.simpleName)
            ModuleDiagnostics.result("coverScan:$reason", e.javaClass.simpleName, true)
            Log.w("补封面（$reason）异常：${e.message}")
            return null
        } finally {
            if (dirty) saveDone()
        }
    }

    // Ask for the exact audio row only. Recheck its identity after the system dialog.
    @Suppress("DEPRECATION")
    private fun mediaUri(file: File): Uri? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            currentContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.MediaColumns.VOLUME_NAME),
                "${MediaStore.MediaColumns.DATA} = ?", arrayOf(file.absolutePath), null,
            )?.use { cursor ->
                if (cursor.count != 1 || !cursor.moveToFirst()) return@use null
                val collection = MediaStore.Audio.Media.getContentUri(cursor.getString(1))
                ContentUris.withAppendedId(collection, cursor.getLong(0))
            }
        }.getOrNull()
    }

    private fun downloadSongs(): Sequence<File> = Decryptor.songDirs().asSequence()
        .flatMap { dir -> dir.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }.asSequence() }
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

    private fun attach(file: File, manual: Boolean, report: (String) -> Unit, grant: Uri?): CoverArt.Result {
        val ext = extOf(file) ?: return CoverArt.Result.UNSUPPORTED
        if (!file.isFile || Files.isSymbolicLink(file.toPath())) return CoverArt.Result.UNSUPPORTED
        val fingerprint = fingerprint(file)
        if (!manual && fingerprint in done) return CoverArt.Result.COVERED
        val age = System.currentTimeMillis() - file.lastModified()
        if (age < SETTLE_MS) {
            report(if (age < 0) "修改时间晚于系统时间" else "最近 5 秒内修改")
            return CoverArt.Result.CHANGED
        }
        // Probe the granted URI without truncating. Still commit via a same-directory atomic move.
        val granted = grant != null && runCatching {
            currentContext.contentResolver.openFileDescriptor(grant, "rw")?.use { true } == true
        }.getOrDefault(false)
        val result = CoverArt.attachResult(file, file.absolutePath, ext, strictMatch = true,
            mediaWritable = granted, report = report)
        if (result == CoverArt.Result.ADDED || result == CoverArt.Result.COVERED) remember(fingerprint(file))
        if (result == CoverArt.Result.ADDED) {
            runCatching { MediaScannerConnection.scanFile(currentContext, arrayOf(file.absolutePath), null, null) }
                .onFailure { Log.w("补封面：媒体库刷新失败 ${it.message}") }
            Log.done("补封面：已写入 ${file.name}")
        }
        return result
    }

    private fun fingerprint(file: File) = "${file.absolutePath}|${file.length()}|${file.lastModified()}"

    private fun extOf(file: File): String? {
        if (CoverArt.isCoverTemp(file)) return null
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
        File(File(base, "qmhelper"), "cover_verified_v2.tsv").also { it.parentFile?.mkdirs() }
    }.getOrNull()

    private fun loadDone() {
        val file = storeFile() ?: return
        runCatching {
            AtomicFile(file).openRead().bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
                    done.add(line)
                    if (done.size > MAX_DONE) done.remove(done.first())
                }
            }
        }.onFailure {
            if (it !is FileNotFoundException) Log.w("补封面：读取处理记录失败 " + it.message)
        }
    }

    private fun saveDone() {
        val file = storeFile() ?: return
        runCatching {
            val atomic = AtomicFile(file)
            val output = atomic.startWrite()
            try {
                val writer = output.bufferedWriter()
                writer.write("# path|size|mtime\n")
                done.forEach { writer.write("$it\n") }
                writer.flush()
                atomic.finishWrite(output)
            } catch (failure: Throwable) {
                atomic.failWrite(output)
                throw failure
            }
            dirty = false
        }.onFailure { Log.w("补封面：保存处理记录失败 ${it.message}") }
    }
}
