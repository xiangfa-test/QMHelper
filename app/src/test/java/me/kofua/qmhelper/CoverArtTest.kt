package me.kofua.qmhelper

import me.kofua.qmhelper.utils.CoverArt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoverArtTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun mismatchedHeadersAreReportedWithoutChangingFiles() {
        val file = folder.newFile("private.flac")
        val bytes = "ID3 invalid audio".toByteArray()
        file.writeBytes(bytes)
        val reasons = mutableListOf<String>()
        val result = CoverArt.attachResult(file, file.path, "flac", true) { reasons.add(it) }
        org.junit.Assert.assertEquals(CoverArt.Result.UNSUPPORTED, result)
        org.junit.Assert.assertEquals(listOf("FLAC 后缀但文件头为 ID3"), reasons)
        org.junit.Assert.assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun findsPicturesInId3v22() {
        val picture = "PIC".toByteArray() + byteArrayOf(0, 0, 1, 42)
        assertTrue(CoverArt.hasCover(mp3(2, picture), "mp3"))
    }

    @Test
    fun findsPictureAfterLargeId3v24Frame() {
        val text = "TIT2".toByteArray() + syncSafe(180) + ByteArray(2) + ByteArray(180)
        val picture = "APIC".toByteArray() + syncSafe(180) + ByteArray(2) + ByteArray(180)
        assertTrue(CoverArt.hasCover(mp3(4, text + picture), "mp3"))
    }

    @Test
    fun ignoresPictureIdInsideAnId3v23TextFrame() {
        val text = "TIT2".toByteArray() + byteArrayOf(0, 0, 0, 4, 0, 0) + "APIC".toByteArray()
        assertFalse(CoverArt.hasCover(mp3(3, text), "mp3"))
    }

    @Test
    fun rejectsFlacPictureBlockBeyondEndOfFile() {
        val signature = "fLaC".toByteArray()
        val valid = folder.newFile().apply { writeBytes(signature + byteArrayOf(0x86.toByte(), 0, 0, 1, 42)) }
        val invalid = folder.newFile().apply { writeBytes(signature + byteArrayOf(0x86.toByte(), 0, 0, 10, 42)) }
        assertTrue(CoverArt.hasCover(valid, "flac"))
        assertFalse(CoverArt.hasCover(invalid, "flac"))
    }

    @Test fun actuallyEmbedsSidecarAndKeepsAudioForManualAndDownloadPaths() {
        val png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j6uoAAAAASUVORK5CYII=")
        val audio = ByteArray(2048) { it.toByte() }
        for (ext in listOf("flac", "mp3")) {
            val file = folder.newFile("track-$ext.$ext")
            val header = if (ext == "flac") "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + ByteArray(34)
                else "ID3".toByteArray() + byteArrayOf(3, 0, 0) + syncSafe(0)
            file.writeBytes(header + audio)
            folder.newFile("track-$ext.png").writeBytes(png)
            org.junit.Assert.assertEquals(CoverArt.Result.ADDED, CoverArt.attachResult(file, file.path, ext, true))
            val tagged = file.readBytes()
            assertTrue(CoverArt.hasCover(file, ext))
            assertTrue(tagged.toList().windowed(png.size).any { it == png.toList() })
            org.junit.Assert.assertArrayEquals(audio, tagged.copyOfRange(tagged.size - audio.size, tagged.size))
            org.junit.Assert.assertEquals(CoverArt.Result.COVERED, CoverArt.attachResult(file, file.path, ext, true))
            org.junit.Assert.assertArrayEquals(tagged, file.readBytes())
        }
    }

    @Test fun mediaOnlyDirectoryFallsBackToMatchingAudioSuffix() {
        for (ext in listOf("mp3", "flac")) {
            val temp = CoverArt.createCoverTemp(folder.root, ext) { prefix, suffix, dir ->
                if (suffix == ".tmp") throw java.io.IOException("Operation not permitted")
                java.io.File.createTempFile(prefix, suffix, dir)
            }
            assertTrue(temp.parentFile == folder.root && temp.extension == ext)
            assertTrue(CoverArt.isCoverTemp(temp))
        }
    }

    @Test fun writeFailureKeepsOriginalAndRemovesTemporaryFile() {
        val track = folder.newFile("original.mp3").apply { writeText("original audio") }
        val error = runCatching {
            CoverArt.writeWithCover(track, 0, "mp3") {
                it.write(42)
                throw java.io.IOException("Operation not permitted")
            }
        }.exceptionOrNull()
        org.junit.Assert.assertEquals("写入临时文件", error?.message)
        org.junit.Assert.assertEquals("original audio", track.readText())
        org.junit.Assert.assertEquals(track, folder.root.listFiles()!!.single())
    }

    @Test fun existingCoverDoesNotNeedWriteAccess() {
        val file = folder.newFile("covered.flac")
        file.writeBytes("fLaC".toByteArray() + byteArrayOf(0x86.toByte(), 0, 0, 2, 42, 43))
        val readOnly = object : java.io.File(file.path) {
            override fun canWrite() = false
        }
        org.junit.Assert.assertEquals(CoverArt.Result.COVERED,
            CoverArt.attachResult(readOnly, file.path, "flac", true))
    }

    @Test fun deniedTrackWithImageIsReportedWithoutChangingAudio() {
        val file = folder.newFile("denied.mp3")
        val original = "ID3".toByteArray() + byteArrayOf(3, 0, 0) + syncSafe(0) + ByteArray(1024)
        file.writeBytes(original)
        folder.newFile("denied.png").writeBytes(java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j6uoAAAAASUVORK5CYII="))
        val readOnly = object : java.io.File(file.path) {
            override fun canWrite() = false
        }
        val reports = mutableListOf<String>()
        org.junit.Assert.assertEquals(CoverArt.Result.NOT_WRITABLE,
            CoverArt.attachResult(readOnly, file.path, "mp3", true) { reports.add(it) })
        org.junit.Assert.assertEquals(listOf("原曲不可写"), reports)
        org.junit.Assert.assertArrayEquals(original, file.readBytes())
        org.junit.Assert.assertEquals(CoverArt.Result.ADDED,
            CoverArt.attachResult(readOnly, file.path, "mp3", true, mediaWritable = true))
        assertTrue(CoverArt.hasCover(file, "mp3"))
    }

    private fun mp3(version: Int, body: ByteArray) = folder.newFile().apply {
        writeBytes("ID3".toByteArray() + byteArrayOf(version.toByte(), 0, 0) + syncSafe(body.size) + body)
    }

    private fun syncSafe(size: Int) = ByteArray(4) { ((size ushr (21 - it * 7)) and 0x7F).toByte() }
}
