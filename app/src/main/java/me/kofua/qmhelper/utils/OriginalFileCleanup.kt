package me.kofua.qmhelper.utils

import java.io.File

internal object OriginalFileCleanup {
    data class Result(val deleted: Int, val failed: Int)

    fun delete(files: List<File>): Result {
        val deleted = files.count { file ->
            try { file.isFile && file.delete() } catch (_: SecurityException) { false }
        }
        return Result(deleted, files.size - deleted)
    }
}
