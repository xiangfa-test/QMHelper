package me.kofua.qmhelper.utils

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 从宿主曲库查专辑封面并写入音频：FLAC 写 PICTURE 块，MP3 写 ID3v2 APIC 帧，其它容器跳过。 */
object CoverArt {

    private const val MAX_TAG_SIZE = 16 shl 20

    private val MID_SUFFIX = Regex("_\\d+$")

    private val COVER_URLS = listOf(
        "https://y.gtimg.cn/music/photo_new/T002R500x500M000%s.jpg",
        "https://y.gtimg.cn/music/photo_new/T002R300x300M000%s.jpg",
        "https://y.gtimg.cn/music/photo_new/T002R150x150M000%s.jpg",
    )

    private data class Tags(val title: String, val artist: String, val album: String)

    private data class Id3Tag(val version: Int, val flags: Int, val body: ByteArray)

    /** 文件里是否已有封面。 */
    fun hasCover(target: File, ext: String): Boolean = runCatching {
        when (ext) {
            "flac" -> fileHasFlacPicture(target)
            "mp3" -> RandomAccessFile(target, "r").use { readId3(it)?.let(::hasPictureFrame) == true }
            else -> false
        }
    }.getOrDefault(false)

    private fun fileHasFlacPicture(file: File): Boolean {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.readInt() != 0x664C6143) return false // fLaC
            while (raf.filePointer + 4 <= raf.length()) {
                val header = raf.readInt()
                val length = header and 0xFFFFFF
                val type = (header ushr 24) and 0x7F
                if (raf.filePointer + length > raf.length()) return false
                if (type == 6) return true
                if (header < 0) return false // 最后一个元数据块
                raf.seek(raf.filePointer + length)
            }
        }
        return false
    }

    private fun readId3(file: RandomAccessFile): Id3Tag? {
        val header = ByteArray(10)
        file.readFully(header)
        if (String(header, 0, 3, Charsets.US_ASCII) != "ID3") return null
        val size = syncSafeInt(header, 6)
        require(size in 0..MAX_TAG_SIZE && size <= file.length() - 10)
        val body = ByteArray(size)
        file.readFully(body)
        return Id3Tag(header[3].toInt(), header[5].toInt() and 0xFF, body)
    }

    private fun hasPictureFrame(tag: Id3Tag): Boolean {
        val body = tag.body
        val offset = frameOffset(tag) ?: return false
        val pictureId = if (tag.version == 2) "PIC" else "APIC"
        return parseFrames(body, tag.version, offset)?.second?.contains(pictureId) == true
    }

    private fun frameOffset(tag: Id3Tag): Int? {
        if (tag.version !in 2..4) return null
        val body = tag.body
        val offset = when {
            tag.flags and 0x40 == 0 -> 0
            body.size < 4 -> return null
            tag.version == 3 -> body.u32be(0).let { if (it in 0..(body.size - 4)) it + 4 else return null }
            tag.version == 4 -> syncSafeInt(body, 0).takeIf { it >= 6 } ?: return null
            else -> return null
        }
        return offset.takeIf { it in 0..body.size }
    }

    /** 从宿主曲库匹配专辑并写入封面。 */
    internal enum class Result { ADDED, COVERED, NO_IMAGE, NOT_WRITABLE, UNSUPPORTED, CHANGED, WRITE_FAILED, READ_FAILED }

    fun attach(target: File, sourcePath: String, ext: String, strictMatch: Boolean = false): Boolean =
        attachResult(target, sourcePath, ext, strictMatch) == Result.ADDED

    internal fun attachResult(target: File, sourcePath: String, ext: String, strictMatch: Boolean,
        mediaWritable: Boolean = false,
        report: (String) -> Unit = { Log.w("封面：写入失败 $it") },
    ): Result {
        if (!target.isFile) return Result.CHANGED
        if (ext != "flac" && ext != "mp3") return Result.UNSUPPORTED
        if (target.length() < 10) {
            report("文件过短")
            return Result.UNSUPPORTED
        }
        val header = head(target, 4)
        if (header == null) {
            report("无法读取文件头")
            return Result.READ_FAILED
        }
        val flac = header.contentEquals("fLaC".toByteArray())
        val id3 = String(header, 0, 3, Charsets.US_ASCII) == "ID3"
        val frame = header[0] == 0xff.toByte() && (header[1].toInt() and 0xe0) == 0xe0 &&
            (header[1].toInt() and 6) != 0
        if (if (ext == "flac") !flac else !id3 && !frame) {
            report(when {
                flac -> "MP3 后缀但文件头为 FLAC"
                id3 -> "FLAC 后缀但文件头为 ID3"
                else -> "$ext 文件头不匹配"
            })
            return Result.UNSUPPORTED
        }
        val originalSize = target.length()
        val originalModified = target.lastModified()
        if (hasCover(target, ext)) return Result.COVERED
        val fromName = tagsFromFileName(target)
        val raw = readTags(target)
        val tags = Tags(raw?.title.orEmpty().ifBlank { fromName.title },
            raw?.artist.orEmpty().ifBlank { fromName.artist }, raw?.album.orEmpty())
        val cover = sidecar(target) ?: resolveCover(sourcePath, tags, strictMatch) ?: return Result.NO_IMAGE
        if (target.length() != originalSize || target.lastModified() != originalModified) return Result.CHANGED
        if (!mediaWritable && !target.canWrite()) {
            report("原曲不可写")
            return Result.NOT_WRITABLE
        }
        return try {
            val written = if (ext == "flac") embedFlac(target, cover.first, cover.second)
                else embedMp3(target, cover.first, cover.second, tags)
            when {
                !written -> {
                    report("标签格式不支持或音频不完整")
                    Result.UNSUPPORTED
                }
                hasCover(target, ext) -> Result.ADDED
                else -> {
                    report("写后封面校验失败")
                    Result.WRITE_FAILED
                }
            }
        } catch (e: Exception) {
            if (e is SourceChanged) return Result.CHANGED
            val cause = e.cause ?: e
            val stage = (e as? WriteFailure)?.stage ?: "读取标签或校验"
            val code = generateSequence<Throwable>(e) { it.cause }.mapNotNull {
                when {
                    it is SecurityException || it is java.nio.file.AccessDeniedException -> "拒绝访问"
                    it.message?.contains("Operation not permitted", true) == true -> "EPERM"
                    it.message?.contains("Permission denied", true) == true -> "EACCES"
                    it.message?.contains("No space left", true) == true -> "ENOSPC"
                    else -> null
                }
            }.firstOrNull().orEmpty()
            report("$stage ${cause.javaClass.simpleName} $code".trim())
            if (code in setOf("EPERM", "EACCES", "拒绝访问")) Result.NOT_WRITABLE else Result.WRITE_FAILED
        }
    }

    // Only a track-specific image: a shared download folder may contain many albums.
    private fun sidecar(target: File): Pair<ByteArray, String>? {
        for (ext in listOf("jpg", "jpeg", "png", "JPG", "JPEG", "PNG")) {
            val f = File(target.parentFile, "${target.nameWithoutExtension}.$ext")
            if (!f.isFile || Files.isSymbolicLink(f.toPath()) || f.length() !in 8L..(8L shl 20)) continue
            val bytes = runCatching { f.inputStream().use(::readImageBytes) }.getOrNull() ?: continue
            mimeOf(bytes)?.let { return bytes to it }
        }
        return null
    }

    // ------------------------------------------------------------------ 找图

    private fun resolveCover(sourcePath: String, tags: Tags, strictMatch: Boolean): Pair<ByteArray, String>? {
        val mid = queryAlbumMid(sourcePath, tags, strictMatch) ?: return null
        val key = MID_SUFFIX.replace(mid.trim(), "")
        if (!key.matches(Regex("[A-Za-z0-9]{1,64}")) || key == "null") return null
        cachedCover(key)?.let { return it }

        for (pattern in COVER_URLS) {
            val bytes = download(pattern.format(key)) ?: continue
            val mime = mimeOf(bytes) ?: continue
            cacheCover(key, bytes)
            return bytes to mime
        }
        return null
    }

    private fun queryAlbumMid(sourcePath: String, tags: Tags, strictMatch: Boolean): String? {
        val dbFile = runCatching { currentContext.getDatabasePath("QQMusic") }.getOrNull() ?: return null
        if (!dbFile.isFile) return null
        val db = runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
        }.getOrNull() ?: return null
        try {
            val columns = columnNames(db, "Song_table")
            if (columns.isEmpty()) return null
            val midColumns = listOf("album_p_mid", "album_mid", "albummid", "albumMid")
                .filter { it in columns }
            if (midColumns.isEmpty()) return null
            val mid = midColumns.joinToString(", ") { "NULLIF($it, '')" }.let {
                if (midColumns.size == 1) it else "COALESCE($it)"
            }
            val fileColumn = listOf("file", "file_path", "path").firstOrNull { it in columns }
            val nameColumn = listOf("name", "song_name").firstOrNull { it in columns }
            val singerColumn = listOf("singername", "singer_name").firstOrNull { it in columns }

            fun midOf(where: String, args: Array<String>, unique: Boolean = strictMatch): String? = runCatching {
                val limit = if (unique) 2 else 1
                db.rawQuery(
                    "SELECT DISTINCT $mid FROM Song_table WHERE $where AND $mid IS NOT NULL LIMIT $limit",
                    args,
                ).use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val match = cursor.getString(0)
                    match.takeUnless { unique && cursor.moveToNext() }
                }
            }.getOrNull()

            if (fileColumn != null) {
                midOf("$fileColumn = ?", arrayOf(sourcePath))?.let { return it }
            }
            if (nameColumn != null && singerColumn != null && tags.title.isNotBlank() && tags.artist.isNotBlank()) {
                val albumColumn = listOf("albumname", "album_name").firstOrNull { it in columns }
                if (strictMatch && albumColumn != null && tags.album.isNotBlank()) {
                    midOf("$nameColumn = ? AND $singerColumn = ? AND $albumColumn = ?",
                        arrayOf(tags.title, tags.artist, tags.album))?.let { return it }
                }
                midOf("$nameColumn = ? AND $singerColumn = ?", arrayOf(tags.title, tags.artist))?.let { return it }
                // Another track on the same album can supply an unambiguous cover.
                if (albumColumn != null && tags.album.isNotBlank()) {
                    midOf("$singerColumn = ? AND $albumColumn = ?", arrayOf(tags.artist, tags.album), unique = true)?.let { return it }
                }
            }
            if (!strictMatch && nameColumn != null && tags.title.isNotBlank()) {
                return midOf("$nameColumn = ?", arrayOf(tags.title))
            }
            return null
        } catch (t: Throwable) {
            Log.w("封面：读宿主数据库失败 ${t.message}")
            return null
        } finally {
            runCatching { db.close() }
        }
    }

    private fun columnNames(db: SQLiteDatabase, table: String): List<String> = runCatching {
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            buildList {
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) add(cursor.getString(nameIndex))
            }
        }
    }.getOrDefault(emptyList())

    private fun download(url: String): ByteArray? = try {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000
            readTimeout = 8000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try { connection.inputStream.use(::readImageBytes) } finally { connection.disconnect() }
    } catch (t: Throwable) {
        Log.w("封面：下载失败 ${t.message}")
        null
    }

    private fun readImageBytes(input: java.io.InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > (8 shl 20)) return null
            out.write(buf, 0, n)
        }
    }

    private fun mimeOf(bytes: ByteArray): String? = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "image/png"
        else -> null
    }

    private fun coverDir(): File? {
        return try {
            val base = currentContext.getExternalFilesDir(null) ?: currentContext.filesDir
            File(File(base, "qmhelper"), "covers").apply { mkdirs() }
        } catch (t: Throwable) {
            null
        }
    }

    private fun cachedCover(mid: String): Pair<ByteArray, String>? {
        val dir = coverDir() ?: return null
        val file = File(dir, "$mid.img")
        if (!file.isFile || file.length() < 1024) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val mime = mimeOf(bytes) ?: return null
        return bytes to mime
    }

    private fun cacheCover(mid: String, bytes: ByteArray) {
        val dir = coverDir() ?: return
        runCatching { File(dir, "$mid.img").writeBytes(bytes) }
    }

    // ------------------------------------------------------------------ 读标签

    private fun readTags(file: File): Tags? = when {
        isFlac(file) -> readFlacTags(file)
        isMp3(file) -> readMp3Tag(file)
        else -> null
    }

    private fun isFlac(file: File): Boolean = head(file, 4)?.let { String(it) == "fLaC" } ?: false

    private fun isMp3(file: File): Boolean = head(file, 3)?.let { String(it) == "ID3" } ?: false

    private fun head(file: File, count: Int): ByteArray? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(count)
            raf.readFully(buffer)
            buffer
        }
    }.getOrNull()

    private fun readFlacTags(file: File): Tags? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(4)
            while (true) {
                val header = raf.read()
                if (header < 0) return@use null
                val type = header and 0x7F
                val last = header and 0x80 != 0
                val length = (raf.read() shl 16) or (raf.read() shl 8) or raf.read()
                if (type == 4) {
                    val body = ByteArray(length)
                    raf.readFully(body)
                    return@use parseVorbisComment(body)
                }
                raf.seek(raf.filePointer + length)
                if (last) break
            }
            null
        }
    }.getOrNull()

    private fun parseVorbisComment(body: ByteArray): Tags {
        var pos = 0
        val vendorLen = body.u32le(pos); pos += 4
        pos += vendorLen
        val count = body.u32le(pos); pos += 4
        var title = ""
        var artist = ""
        var album = ""
        repeat(count) {
            if (pos + 4 > body.size) return@repeat
            val len = body.u32le(pos); pos += 4
            if (pos + len > body.size) return@repeat
            val text = String(body, pos, len, Charsets.UTF_8)
            pos += len
            val key = text.substringBefore('=').uppercase()
            val value = text.substringAfter('=', "")
            when (key) {
                "TITLE" -> title = value
                "ARTIST" -> artist = value
                "ALBUM" -> album = value
            }
        }
        return Tags(title, artist, album)
    }

    private fun readMp3Tag(file: File): Tags? = runCatching {
        val tag = RandomAccessFile(file, "r").use(::readId3) ?: return@runCatching null
        val offset = frameOffset(tag) ?: return@runCatching null
        var title = ""
        var artist = ""
        var album = ""
        parseFrames(tag.body, tag.version, offset) { id, start, end ->
            when (id) {
                "TIT2", "TT2" -> title = decodeId3Text(tag.body.copyOfRange(start, end))
                "TPE1", "TP1" -> artist = decodeId3Text(tag.body.copyOfRange(start, end))
                "TALB", "TAL" -> album = decodeId3Text(tag.body.copyOfRange(start, end))
            }
        } ?: return@runCatching null
        Tags(title, artist, album).takeIf { it.title.isNotBlank() }
    }.getOrNull()

    private fun decodeId3Text(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val encoding = payload[0].toInt()
        val data = payload.copyOfRange(1, payload.size)
        return when (encoding) {
            0 -> String(data, Charsets.ISO_8859_1)
            1 -> String(data, Charsets.UTF_16)
            2 -> String(data, Charsets.UTF_16BE)
            else -> String(data, Charsets.UTF_8)
        }.trim('\u0000', ' ')
    }

    private fun tagsFromFileName(file: File): Tags {
        // QQ Music appends download quality to the display title; leave suffixes like (Live) intact.
        val base = file.nameWithoutExtension.replace(Regex("(?i)\\s*\\[(?:mqms\\d*|hq|sq|lq)\\](?:\\.(?:mflac\\d*|mgg\\d*|qmc\\w*))?$"), "").trim()
        val parts = base.split(" - ", limit = 2)
        return if (parts.size == 2) Tags(parts[1].trim(), parts[0].trim(), "")
        else Tags(base.trim(), "", "")
    }

    // ------------------------------------------------------------------ 写 FLAC

    private fun embedFlac(file: File, cover: ByteArray, mime: String): Boolean {
        val blocks = mutableListOf<Pair<Int, ByteArray>>()
        var audioStart = 0L
        RandomAccessFile(file, "r").use { raf ->
            if (raf.readInt() != 0x664C6143) return false
            while (true) {
                val header = raf.read()
                if (header < 0) return false
                val type = header and 0x7F
                val last = header and 0x80 != 0
                val length = (raf.read() shl 16) or (raf.read() shl 8) or raf.read()
                val blockEnd = raf.filePointer + length
                if (type == 6 || length < 0 || blockEnd > raf.length() || blockEnd > MAX_TAG_SIZE) return false
                val body = ByteArray(length)
                raf.readFully(body)
                blocks.add(type to body)
                if (last) {
                    audioStart = raf.filePointer
                    break
                }
            }
        }

        return writeWithCover(file, audioStart, "flac") { out ->
            out.write("fLaC".toByteArray())
            blocks.forEach { (type, body) ->
                out.write(type and 0x7F)
                out.write((body.size shr 16) and 0xFF)
                out.write((body.size shr 8) and 0xFF)
                out.write(body.size and 0xFF)
                out.write(body)
            }
            val picture = buildFlacPicture(cover, mime)
            out.write(0x80 or 6)
            out.write((picture.size shr 16) and 0xFF)
            out.write((picture.size shr 8) and 0xFF)
            out.write(picture.size and 0xFF)
            out.write(picture)
        }
    }

    private fun buildFlacPicture(cover: ByteArray, mime: String): ByteArray {
        val mimeBytes = mime.toByteArray(Charsets.US_ASCII)
        val size = 4 + 4 + mimeBytes.size + 4 + 16 + 4 + cover.size
        val out = ByteArray(size)
        var pos = 0
        fun putInt(value: Int) {
            out[pos++] = (value ushr 24).toByte()
            out[pos++] = (value ushr 16).toByte()
            out[pos++] = (value ushr 8).toByte()
            out[pos++] = value.toByte()
        }
        putInt(3) // front cover
        putInt(mimeBytes.size)
        mimeBytes.copyInto(out, pos); pos += mimeBytes.size
        putInt(0) // description
        putInt(0) // width
        putInt(0) // height
        putInt(0) // depth
        putInt(0) // colors
        putInt(cover.size)
        cover.copyInto(out, pos)
        return out
    }

    // ------------------------------------------------------------------ 写 MP3

    private fun embedMp3(
        file: File,
        cover: ByteArray,
        mime: String,
        tags: Tags,
    ): Boolean {
        val tag = RandomAccessFile(file, "r").use(::readId3)
        val version = tag?.version ?: 3
        // 保留原标签格式。带扩展头、全局反同步等特殊标签交给支持该格式的编辑器。
        if (version !in 3..4 || tag?.flags?.let { it != 0 } == true) return false
        val frames = tag?.body ?: ByteArray(0)
        val (frameEnd, ids) = parseFrames(frames, version, 0) ?: return false
        if ("APIC" in ids) return false
        val audioStart = if (tag == null) 0L else 10L + frames.size
        val apic = buildApicFrame(cover, mime, version)
        val textFrames = buildList {
            if ("TIT2" !in ids && tags.title.isNotBlank()) add(buildTextFrame("TIT2", tags.title, version))
            if ("TPE1" !in ids && tags.artist.isNotBlank()) add(buildTextFrame("TPE1", tags.artist, version))
            if ("TALB" !in ids && tags.album.isNotBlank()) add(buildTextFrame("TALB", tags.album, version))
        }
        val padding = ByteArray(512)
        val size = frameEnd + textFrames.sumOf { it.size } + apic.size + padding.size
        return writeWithCover(file, audioStart, "mp3") { out ->
            out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), version.toByte(), 0, 0))
            out.write(syncSafeBytes(size))
            out.write(frames, 0, frameEnd)
            textFrames.forEach { out.write(it) }
            out.write(apic)
            out.write(padding)
        }
    }

    /** 读取帧边界和帧 ID，拒绝不完整的元数据。 */
    private fun parseFrames(
        frames: ByteArray,
        version: Int,
        offset: Int,
        onFrame: ((String, Int, Int) -> Unit)? = null,
    ): Pair<Int, Set<String>>? {
        var pos = offset
        val idLength = if (version == 2) 3 else 4
        val headerLength = if (version == 2) 6 else 10
        val ids = mutableSetOf<String>()
        while (pos < frames.size && frames[pos] != 0.toByte()) {
            if (frames.size - pos < headerLength) return null
            val id = String(frames, pos, idLength, Charsets.US_ASCII)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) return null
            val size = when (version) {
                2 -> ((frames[pos + 3].toInt() and 0xFF) shl 16) or
                    ((frames[pos + 4].toInt() and 0xFF) shl 8) or (frames[pos + 5].toInt() and 0xFF)
                4 -> syncSafeInt(frames, pos + 4)
                else -> frames.u32be(pos + 4)
            }
            if (size < 0 || size > frames.size - pos - headerLength) return null
            ids.add(id)
            val dataStart = pos + headerLength
            pos = dataStart + size
            onFrame?.invoke(id, dataStart, pos)
        }
        if ((pos until frames.size).any { frames[it] != 0.toByte() }) return null
        return pos to ids
    }

    private fun syncSafeInt(bytes: ByteArray, offset: Int): Int {
        var value = 0
        for (i in offset until offset + 4) {
            val next = bytes[i].toInt()
            if (next < 0) return -1
            value = (value shl 7) or next
        }
        return value
    }

    private fun syncSafeBytes(size: Int) = ByteArray(4) { i -> ((size ushr (21 - i * 7)) and 0x7F).toByte() }

    private fun buildTextFrame(id: String, text: String, version: Int): ByteArray =
        frame(id, byteArrayOf(1) + text.toByteArray(Charsets.UTF_16), version)

    private fun buildApicFrame(cover: ByteArray, mime: String, version: Int): ByteArray {
        val mimeBytes = mime.toByteArray(Charsets.ISO_8859_1)
        val payload = ByteArray(mimeBytes.size + 4 + cover.size)
        // 文字编码、MIME（含终止符）、封面类型、空描述（含终止符）。
        mimeBytes.copyInto(payload, 1)
        payload[mimeBytes.size + 2] = 3
        cover.copyInto(payload, mimeBytes.size + 4)
        return frame("APIC", payload, version)
    }

    private fun frame(id: String, payload: ByteArray, version: Int): ByteArray {
        val out = ByteArray(10 + payload.size)
        id.toByteArray(Charsets.US_ASCII).copyInto(out)
        val size = payload.size
        val sizeBytes = if (version == 4) syncSafeBytes(size) else ByteArray(4) { i ->
            (size ushr (24 - i * 8)).toByte()
        }
        sizeBytes.copyInto(out, 4)
        payload.copyInto(out, 10)
        return out
    }

    // ------------------------------------------------------------------ 工具

    private fun ByteArray.u32be(offset: Int): Int =
        ((this[offset].toInt() and 0xFF) shl 24) or ((this[offset + 1].toInt() and 0xFF) shl 16) or
            ((this[offset + 2].toInt() and 0xFF) shl 8) or (this[offset + 3].toInt() and 0xFF)

    private fun ByteArray.u32le(offset: Int): Int =
        (this[offset].toInt() and 0xFF) or
            ((this[offset + 1].toInt() and 0xFF) shl 8) or
            ((this[offset + 2].toInt() and 0xFF) shl 16) or
            ((this[offset + 3].toInt() and 0xFF) shl 24)

    private class SourceChanged : IOException()

    private class WriteFailure(val stage: String, cause: Exception) : IOException(stage, cause)

    private inline fun <T> atStage(stage: String, action: () -> T): T = try {
        action()
    } catch (e: WriteFailure) {
        throw e
    } catch (e: Exception) {
        throw WriteFailure(stage, e)
    }

    private const val AUDIO_TEMP_PREFIX = "qmhelper-cover-work-"

    internal fun isCoverTemp(file: File) = file.name.startsWith(AUDIO_TEMP_PREFIX) &&
        file.nameWithoutExtension.removePrefix(AUDIO_TEMP_PREFIX).toULongOrNull() != null

    // Some music directories reject non-media entries even when the track is writable.
    internal fun createCoverTemp(dir: File, ext: String,
        create: (String, String, File) -> File = File::createTempFile,
    ): File {
        require(ext == "flac" || ext == "mp3")
        return try {
            create(".qm-cover-", ".tmp", dir)
        } catch (e: IOException) {
            create(AUDIO_TEMP_PREFIX, ".$ext", dir)
        }
    }

    internal fun writeWithCover(target: File, audioStart: Long, ext: String, writeTags: (FileOutputStream) -> Unit): Boolean {
        val size = target.length()
        val modified = target.lastModified()
        if (audioStart !in 0 until size) return false
        val temp = atStage("创建同目录临时文件") { createCoverTemp(target.absoluteFile.parentFile!!, ext) }
        try {
            atStage("写入临时文件") {
                FileOutputStream(temp).use { out ->
                    writeTags(out)
                    atStage("复制音频") {
                        target.inputStream().use { input ->
                            input.channel.position(audioStart)
                            if (input.copyTo(out) != size - audioStart) throw IOException("short copy")
                        }
                    }
                    atStage("同步临时文件") { out.fd.sync() }
                }
            }
            if (target.length() != size || target.lastModified() != modified) throw SourceChanged()
            atStage("原子替换原曲") {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            return true
        } finally {
            temp.delete()
        }
    }
}
