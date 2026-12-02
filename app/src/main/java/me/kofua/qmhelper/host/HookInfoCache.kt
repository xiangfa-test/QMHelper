package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.HookInfo
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

internal class HookInfoCache(private val file: File) {

    fun read(key: String): HookInfo? {
        if (!file.isFile) return null
        return file.inputStream().buffered().use { input ->
            val header = DataInputStream(input)
            if (header.readInt() != FORMAT || header.readUTF() != key) return null
            ObjectInputStream(input).use { it.readObject() as? HookInfo }
        }
    }

    fun write(key: String, info: HookInfo) {
        // 每次写入使用独立的临时文件，多个宿主进程也不会共用半成品。
        val temporary = File.createTempFile("${file.name}.", ".tmp", file.absoluteFile.parentFile)
        try {
            FileOutputStream(temporary).use { stream ->
                val buffer = stream.buffered()
                DataOutputStream(buffer).apply {
                    writeInt(FORMAT)
                    writeUTF(key)
                }
                ObjectOutputStream(buffer).use { output ->
                    output.writeObject(info)
                    output.flush()
                    stream.fd.sync()
                }
            }
            Files.move(
                temporary.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        const val FORMAT = 1
    }
}

/** Installed APKs are read in class-loader order. ZIP metadata avoids reading full Dex entries. */
internal fun apkDexFingerprint(apks: List<File>): String {
    require(apks.isNotEmpty())
    val digest = MessageDigest.getInstance("SHA-256")
    var foundDex = false
    for (apk in apks) {
        ZipFile(apk).use { zip ->
            var index = 1
            while (true) {
                val name = if (index == 1) "classes.dex" else "classes$index.dex"
                val entry = zip.getEntry(name) ?: break
                check(entry.crc >= 0 && entry.size >= 0)
                digest.update("$name:${entry.size}:${entry.crc}\n".toByteArray())
                foundDex = true
                index++
            }
            digest.update(0.toByte())
        }
    }
    check(foundDex) { "宿主 APK 没有可识别的 Dex" }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
