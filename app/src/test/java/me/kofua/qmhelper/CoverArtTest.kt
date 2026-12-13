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

    private fun mp3(version: Int, body: ByteArray) = folder.newFile().apply {
        writeBytes("ID3".toByteArray() + byteArrayOf(version.toByte(), 0, 0) + syncSafe(body.size) + body)
    }

    private fun syncSafe(size: Int) = ByteArray(4) { ((size ushr (21 - it * 7)) and 0x7F).toByte() }
}
