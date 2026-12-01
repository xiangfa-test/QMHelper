package me.kofua.qmhelper

import me.kofua.qmhelper.utils.AdCgiDump
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 广告 CGI 记录的行格式（写文件的部分依赖 Context，纯 JVM 只测格式化）。
 */
class AdCgiDumpTest {

    @Test
    fun `一行包含时间、路径和响应体`() {
        val line = AdCgiDump.format("music.x.Y.get", """{"a":1}""", "2026-12-01 13:00:00.000")
        assertTrue(line.startsWith("2026-12-01 13:00:00.000"))
        assertTrue(line.contains("music.x.Y.get"))
        assertTrue(line.contains("""{"a":1}"""))
    }

    @Test
    fun `超长响应被截断并标注原长度`() {
        val payload = "x".repeat(5000)
        val line = AdCgiDump.format("p", payload, "t")
        assertTrue(line.contains("字)"))
        // 截断后总长度明显小于原始响应
        assertTrue(line.length < payload.length)
    }

    @Test
    fun `空响应只留时间与路径`() {
        val line = AdCgiDump.format("music.empty", "", "t")
        assertTrue(line.endsWith("music.empty"))
    }
}