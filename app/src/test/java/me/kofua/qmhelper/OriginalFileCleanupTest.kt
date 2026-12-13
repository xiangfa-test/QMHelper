package me.kofua.qmhelper

import java.io.File
import me.kofua.qmhelper.utils.OriginalFileCleanup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OriginalFileCleanupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun countsFailuresAndContinuesWithoutRemovingDirectories() {
        val dir = tmp.newFolder()
        val denied = object : File("denied") {
            override fun isFile() = true
            override fun delete(): Boolean = throw SecurityException()
        }
        val refused = object : File("refused") {
            override fun isFile() = true
            override fun delete() = false
        }
        val ok = tmp.newFile()
        val result = OriginalFileCleanup.delete(listOf(dir, File(dir, "missing"), denied, refused, ok))
        assertEquals(OriginalFileCleanup.Result(1, 4), result)
        assertTrue(dir.exists()); assertFalse(ok.exists())
    }
    @Test fun emptyInputDoesNothing() = assertEquals(OriginalFileCleanup.Result(0, 0), OriginalFileCleanup.delete(emptyList()))
}
