package me.kofua.qmhelper

import me.kofua.qmhelper.utils.DiagnosticSessionLog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

class DiagnosticSessionLogTest {
    @get:Rule val temp = TemporaryFolder()
    private val time = 1710000000000L
    private fun log() = DiagnosticSessionLog("web", "测试", { temp.root }, { "# 额外信息" }, { time })

    private fun await(predicate: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!predicate()) {
            if (System.nanoTime() >= end) fail("writer timed out")
            Thread.sleep(1)
        }
    }

    @Test fun `close and reopen isolate pending work and share persisted data`() {
        val log = log()
        log.setRecording(true)
        val first = log.sessionFile!!
        log.setRecording(true)
        assertEquals(first, log.sessionFile)
        repeat(1000) { log.record("old $it") }
        log.setRecording(false)
        val closed = first.readBytes()
        log.record("disabled")
        log.setRecording(true)
        val second = log.sessionFile!!
        assertNotEquals(first, second)
        log.record("new\nsecond physical line")
        await { log.lines == 1 }
        assertTrue(log.latestSession()!!.readText().contains("new\nsecond physical line\n"))
        log.setRecording(false)
        assertNull(log.sessionFile)
        assertArrayEquals(closed, first.readBytes())
        val text = second.readText()
        assertTrue(text.startsWith("# 测试\n# 额外信息\n# 开始："))
        assertFalse(text.contains("old"))
        assertFalse(text.contains("disabled"))
        assertTrue(text.endsWith("共 1 条\n"))
        assertEquals(second, log().latestSession())
    }

    @Test fun `same millisecond keeps latest five without touching neighbours`() {
        val other = listOf("ad_cgi_20200101-000000-000.txt", "web_notes.txt", "web_20200101-000000-000.txt.bak").map {
            temp.newFile(it).apply { writeText("other") }
        }
        val nested = temp.newFolder("web_20200101-000000-000.txt").resolve("child").apply { writeText("child") }
        val files = (1..9).map {
            val log = log()
            log.setRecording(true)
            val file = log.sessionFile!!
            log.setRecording(false)
            file
        }
        assertEquals(9, files.distinct().size)
        assertEquals(files.takeLast(5), files.filter { it.exists() })
        assertEquals(files.last(), log().latestSession())
        assertTrue(other.all { it.readText() == "other" })
        assertEquals("child", nested.readText())
    }

    @Test fun `oversized historical sessions are pruned by aggregate budget`() {
        val old = (1..3).map {
            temp.newFile("web_2020010$it-000000-000.txt").apply {
                RandomAccessFile(this, "rw").use { f -> f.setLength(2L * 1024 * 1024) }
            }
        }
        val log = log()
        log.setRecording(true)
        assertTrue(log.recording)
        log.setRecording(false)
        assertEquals(old.drop(1), old.filter(File::exists))
    }

    @Test fun `UTF8 byte limit honors exact fit and rejects whole overflowing record`() {
        val max = 1024 * 1024
        val log = log()
        for (overflow in listOf(false, true)) {
            log.setRecording(true)
            val file = log.sessionFile!!
            val room = max - file.length().toInt() - 1
            val line = "界".repeat(room / 3) + "a".repeat(room % 3 + if (overflow) 1 else 0)
            log.record(line)
            await { !log.recording }
            assertEquals(file, log.latestSession()) // also waits for close to finish
            if (overflow) {
                assertEquals(0, log.lines)
                assertFalse(file.readText().contains('界'))
            } else {
                assertEquals(1, log.lines)
                assertEquals(max.toLong(), file.length())
                assertTrue(file.readText().endsWith("$line\n"))
            }
        }
    }

    @Test fun `two thousand logical records stop the session`() {
        val log = log()
        log.setRecording(true)
        // Keep each batch below queue capacity so this checks the line cap, not overload loss.
        repeat(20) { batch ->
            repeat(100) { log.record("line\ncontinuation") }
            await { log.lines == (batch + 1) * 100 }
        }
        await { !log.recording }
        assertTrue(log.latestSession()!!.readText().endsWith("共 2000 条\n"))
    }

    @Test fun `bad directory or header fails closed and later start can recover`() {
        var dir: File? = null
        var broken = true
        val log = DiagnosticSessionLog("web", "测试", { dir }, { if (broken) error("unavailable") else "" })
        for (bad in listOf(null, temp.newFile("not-a-directory"), temp.root)) {
            dir = bad
            log.setRecording(true)
            assertFalse(log.recording)
            assertNull(log.latestSession())
        }
        broken = false
        log.setRecording(true)
        assertTrue(log.recording)
        log.setRecording(false)
    }
}
