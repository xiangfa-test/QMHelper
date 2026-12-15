// copy from android.os.FileUtils.java
package me.kofua.qmhelper.utils

import androidx.annotation.IntRange

private fun Char.isValidFatFilenameChar(): Boolean {
    return if (code in 0x00..0x1F) {
        false
    } else when (this) {
        '"', '*', '/', ':', '<', '>', '?', '\\', '|' -> false
        else -> code != 0x7F
    }
}

private fun Char.isValidExtFilenameChar(): Boolean {
    return when (this) {
        '\u0000', '/' -> false
        else -> true
    }
}

private fun trimFilename(str: String, maxBytes: Int): String {
    val res = StringBuilder(str)
    trimFilename(res, maxBytes)
    return res.toString()
}

private fun trimFilename(res: StringBuilder, maxBytes: Int) {
    var max = maxBytes
    var raw = res.toString().toByteArray()
    if (raw.size > max) {
        max -= 3
        while (raw.size > max) {
            res.deleteCharAt(res.length / 2)
            raw = res.toString().toByteArray()
        }
        res.insert(res.length / 2, "...")
    }
}

/** Make filename valid for a FAT filesystem, replacing invalid characters with "_". */
fun String?.toValidFatFilename(@IntRange(1, 255) maxBytes: Int = 255): String {
    require(maxBytes <= 255) { "maxBytes must not greater than 255." }
    if (isNullOrEmpty() || "." == this || ".." == this)
        return "(invalid)"
    return buildString(length) {
        for (c in this@toValidFatFilename) {
            if (c.isValidFatFilenameChar()) append(c)
            else append('_')
        }
        // vfat allows 255 UCS-2 chars, but ext4 via FUSE may be the target; use that limit.
        trimFilename(this, maxBytes)
    }
}

/** Make filename valid for an ext4 filesystem, replacing invalid characters with "_". */
fun String?.toValidExtFilename(@IntRange(1, 255) maxBytes: Int = 255): String {
    require(maxBytes <= 255) { "maxBytes must not greater than 255." }
    if (isNullOrEmpty() || "." == this || ".." == this)
        return "(invalid)"
    return buildString(length) {
        for (c in this@toValidExtFilename) {
            if (c.isValidExtFilenameChar()) append(c)
            else append('_')
        }
        trimFilename(this, maxBytes)
    }
}

/** Check if given filename is valid for a FAT filesystem. */
fun String?.isValidFatFilename() = this != null && this == toValidFatFilename()

/** Check if given filename is valid for an ext4 filesystem. */
fun String?.isValidExtFilename() = this != null && this == toValidExtFilename()
