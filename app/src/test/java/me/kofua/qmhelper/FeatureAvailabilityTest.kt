package me.kofua.qmhelper

import me.kofua.qmhelper.hook.FeatureAvailability
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 功能降级：安装结果 → 「这个功能在本机能不能用」。
 */
class FeatureAvailabilityTest {

    @Before
    fun setUp() {
        HookReporter.remember(emptyList())
    }

    @After
    fun tearDown() {
        HookReporter.remember(emptyList())
    }

    private fun remember(feature: String, status: HookStatus, locator: String = "") {
        val result = HookReporter.run(feature) {
            when (status) {
                HookStatus.SUCCESS -> HookReporter.noteInstalled()
                HookStatus.SKIPPED -> Unit
                HookStatus.EXCEPTION -> throw IllegalStateException("boom")
                else -> HookReporter.noteMiss(status, locator)
            }
        }
        HookReporter.remember(HookReporter.lastResults + result)
    }

    @Test
    fun `没有安装记录时按可用处理`() {
        assertTrue(FeatureAvailability.isHealthy("NeverInstalled"))
        assertNull(FeatureAvailability.resultOf("NeverInstalled"))
        assertEquals("", FeatureAvailability.note("NeverInstalled"))
    }

    @Test
    fun `装成功时没有补充说明`() {
        remember("GoodFeature", HookStatus.SUCCESS)
        assertTrue(FeatureAvailability.isHealthy("GoodFeature"))
        assertEquals("", FeatureAvailability.note("GoodFeature"))
    }

    @Test
    fun `跳过也算可用`() {
        remember("DisabledFeature", HookStatus.SKIPPED)
        assertTrue(FeatureAvailability.isHealthy("DisabledFeature"))
        assertEquals("", FeatureAvailability.note("DisabledFeature"))
    }

    @Test
    fun `方法缺失时给出状态与锚点`() {
        remember("BrokenFeature", HookStatus.METHOD_NOT_FOUND, "com.x.Foo#bar(int)")
        assertFalse(FeatureAvailability.isHealthy("BrokenFeature"))
        val note = FeatureAvailability.note("BrokenFeature")
        assertTrue(note.contains("METHOD_NOT_FOUND"))
        assertTrue(note.contains("com.x.Foo#bar(int)"))
    }

    @Test
    fun `类缺失时给出状态`() {
        remember("GoneFeature", HookStatus.TARGET_NOT_FOUND, "com.x.Missing")
        val note = FeatureAvailability.note("GoneFeature")
        assertTrue(note.contains("TARGET_NOT_FOUND"))
        assertTrue(note.contains("com.x.Missing"))
    }

    @Test
    fun `异常时带上异常信息`() {
        remember("CrashFeature", HookStatus.EXCEPTION)
        val note = FeatureAvailability.note("CrashFeature")
        assertTrue(note.contains("EXCEPTION"))
        assertTrue(note.contains("boom"))
    }

    @Test
    fun `appendNote 拼接摘要`() {
        remember("BrokenFeature", HookStatus.METHOD_NOT_FOUND, "com.x.Foo#bar(int)")
        val combined = FeatureAvailability.appendNote("原始摘要", "BrokenFeature")
        assertTrue(combined!!.startsWith("原始摘要"))
        assertTrue(combined.contains("METHOD_NOT_FOUND"))

        val untouched = FeatureAvailability.appendNote("原始摘要", "NeverInstalled")
        assertEquals("原始摘要", untouched)

        val onlyNote = FeatureAvailability.appendNote(null, "BrokenFeature")
        assertTrue(onlyNote!!.contains("METHOD_NOT_FOUND"))
    }

    @Test
    fun probeOnlyWhenInstallationIsInconclusive() {
        assertFalse(FeatureAvailability.supports("unknown") { false })
        remember("off", HookStatus.SKIPPED)
        assertTrue(FeatureAvailability.supports("off") { true })
        assertFalse(FeatureAvailability.supports("off") { false })
        remember("ok", HookStatus.SUCCESS)
        assertTrue(FeatureAvailability.supports("ok") { error("unexpected lookup") })
        remember("broken", HookStatus.EXCEPTION)
        assertFalse(FeatureAvailability.supports("broken") { error("unexpected lookup") })
        val partial = HookReporter.run("partial") {
            HookReporter.noteInstalled()
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "alternative")
        }
        HookReporter.remember(listOf(partial))
        assertTrue(FeatureAvailability.isHealthy("partial"))
        assertTrue(FeatureAvailability.note("partial").contains("部分"))
        assertTrue(FeatureAvailability.supports("partial") { true })
        assertFalse(FeatureAvailability.supports("partial") { false })
    }

    @Test
    fun successfulFallbackDoesNotRepeatOptionalLookupWhenOpeningSettings() {
        val result = HookReporter.run("compat") {
            HookReporter.probe { HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "old") }
            HookReporter.noteInstalled()
        }
        HookReporter.remember(listOf(result))
        assertTrue(FeatureAvailability.supports("compat") { error("already installed") })
        assertTrue(result.misses.single().optional)
    }
}
