package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.HookInfo
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal class HookInfoCache(private val file: File) {

    fun read(): HookInfo? {
        if (!file.isFile) return null
        return file.inputStream().buffered().use { input ->
            ObjectInputStream(input).use { it.readObject() as? HookInfo }
        }
    }

    fun write(info: HookInfo) {
        // 每次写入使用独立的临时文件，多个宿主进程也不会共用半成品。
        val temporary = File.createTempFile("${file.name}.", ".tmp", file.absoluteFile.parentFile)
        try {
            FileOutputStream(temporary).use { stream ->
                ObjectOutputStream(stream.buffered()).use { output ->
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
}
