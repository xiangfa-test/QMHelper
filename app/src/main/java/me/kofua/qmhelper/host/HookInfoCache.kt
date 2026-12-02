package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.HookInfo
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InvalidClassException
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.ObjectStreamClass
import java.io.OutputStream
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
            HookInfoInput(input).use { it.readObject() as? HookInfo }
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
                HookInfoOutput(buffer).use { output ->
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
        const val FORMAT = 2
    }
}

/** Write cache lists as platform types so their names are stable across R8 builds. */
private class HookInfoOutput(output: OutputStream) : ObjectOutputStream(output) {
    init {
        enableReplaceObject(true)
    }

    override fun replaceObject(value: Any?): Any? =
        if (value is List<*> && value.javaClass != ArrayList::class.java) ArrayList(value) else value
}

/**
 * R8 can change inferred serialVersionUID values while keeping the serialized fields identical.
 * The caller already checked the locator revision. Only replace a module DTO descriptor when
 * its wire fields still match the current class exactly.
 */
private class HookInfoInput(input: InputStream) : ObjectInputStream(input) {
    override fun readClassDescriptor(): ObjectStreamClass {
        val stored = super.readClassDescriptor()
        if (!stored.name.startsWith("me.kofua.qmhelper.data.")) return stored
        val type = Class.forName(stored.name, false, HookInfo::class.java.classLoader)
        val current = ObjectStreamClass.lookup(type) ?: return stored
        if (stored.serialVersionUID == current.serialVersionUID) return stored

        val oldFields = stored.fields
        val newFields = current.fields
        if (oldFields.size != newFields.size || oldFields.indices.any { i ->
                val old = oldFields[i]
                val new = newFields[i]
                old.name != new.name || old.typeCode != new.typeCode || old.typeString != new.typeString
            }
        ) throw InvalidClassException(stored.name, "定位缓存字段结构已变化")
        return current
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
