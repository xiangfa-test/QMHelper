package me.kofua.qmhelper

import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Hook 安装状态的归集逻辑（`hook/HookResult.kt`）。
 *
 * 这段是「宿主升级后能不能一眼看出哪个适配点失效」的关键，所以单独钉死。
 */
class HookResultTest {

    @Before
    fun setUp() {
        HookReporter.remember(emptyList())
    }

    @After
    fun tearDown() {
        HookReporter.remember(emptyList())
    }

    @Test
    fun `没装任何 hook 也没报缺失 → SKIPPED`() {
        val result = HookReporter.run("EmptyFeature") { /* 功能没开启 */ }
        assertEquals(HookStatus.SKIPPED, result.status)
        assertEquals(0, result.installed)
        assertTrue(result.ok)
    }

    @Test
    fun `装上了 hook → SUCCESS`() {
        val result = HookReporter.run("SomeFeature") {
            HookReporter.noteInstalled()
            HookReporter.noteInstalled()
        }
        assertEquals(HookStatus.SUCCESS, result.status)
        assertEquals(2, result.installed)
    }

    @Test
    fun `一个都没装上且报了方法缺失 → METHOD_NOT_FOUND`() {
        val result = HookReporter.run("AdsFeature") {
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "com.x.Foo#bar(int)")
        }
        assertEquals(HookStatus.METHOD_NOT_FOUND, result.status)
        assertEquals("com.x.Foo#bar(int)", result.locator)
    }

    @Test
    fun `类缺失 → TARGET_NOT_FOUND`() {
        val result = HookReporter.run("LockFeature") {
            HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "com.x.Missing")
        }
        assertEquals(HookStatus.TARGET_NOT_FOUND, result.status)
    }

    @Test
    fun `字段缺失 → FIELD_NOT_FOUND`() {
        val result = HookReporter.run("FieldFeature") {
            HookReporter.noteMiss(HookStatus.FIELD_NOT_FOUND, "com.x.Foo#field")
        }
        assertEquals(HookStatus.FIELD_NOT_FOUND, result.status)
    }

    @Test
    fun `部分成功单独计数并保留失败点`() {
        val result = HookReporter.run("MixedFeature") {
            HookReporter.noteInstalled()
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "com.x.Foo#baz()")
        }
        assertEquals(HookStatus.PARTIAL, result.status)
        assertTrue(result.ok)
        assertTrue(result.toLogLine(7808, 7758).contains("status=PARTIAL"))
        assertEquals(1, result.misses.size)
        assertEquals("com.x.Foo#baz()", result.locator)
    }

    @Test
    fun `抛异常 → EXCEPTION，且不影响其它功能`() {
        val failing = HookReporter.run("BrokenFeature") {
            HookReporter.noteInstalled()
            throw IllegalStateException("boom")
        }
        assertEquals(HookStatus.EXCEPTION, failing.status)
        assertTrue(failing.detail.contains("boom"))

        val fine = HookReporter.run("HealthyFeature") { HookReporter.noteInstalled() }
        assertEquals(HookStatus.SUCCESS, fine.status)
    }

    @Test
    fun `日志行包含 feature、status、版本和定位点`() {
        val result = HookReporter.run("AdsFeature") {
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "com.x.Foo#bar(int)")
        }
        val line = result.toLogLine(hostVersion = 7755, targetVersion = 7755)
        assertTrue(line.contains("feature=AdsFeature"))
        assertTrue(line.contains("status=METHOD_NOT_FOUND"))
        assertTrue(line.contains("hostVersion=7755"))
        assertTrue(line.contains("locator=com.x.Foo#bar(int)"))
    }

    @Test
    fun `重复的失败点只记一次`() {
        val result = HookReporter.run("DupFeature") {
            repeat(5) { HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "com.x.Same") }
        }
        assertEquals(1, result.misses.size)
    }

    @Test
    fun `汇总文本能列出各功能状态`() {
        val results = listOf(
            HookReporter.run("A") { HookReporter.noteInstalled() },
            HookReporter.run("B") { HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "com.x#y") },
            HookReporter.run("C") { },
        )
        HookReporter.remember(results)
        val summary = HookReporter.summary()
        assertTrue(summary.contains("成功 1"))
        assertTrue(summary.contains("A：SUCCESS"))
        assertTrue(summary.contains("B：METHOD_NOT_FOUND"))
        assertTrue(summary.contains("C：SKIPPED"))
    }

    @Test
    fun exceptionAfterPartialInstallKeepsCountAndFirstMiss() {
        val result = HookReporter.run("partial") {
            HookReporter.noteInstalled()
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "optional")
            HookReporter.noteException(IllegalStateException("broken"))
        }
        assertEquals(HookStatus.EXCEPTION, result.status)
        assertEquals(1, result.installed)
        assertEquals("optional", result.misses.single().locator)
        assertTrue(result.detail.contains("broken"))
    }

    @Test
    fun childProcessReportDoesNotReplaceMainSummary() {
        val main = HookReporter.run("main") { HookReporter.noteInstalled() }
        HookReporter.remember(listOf(main))
        val child = HookReporter.run("child") { }
        assertEquals(HookStatus.SKIPPED, child.status)
        assertEquals(listOf(main), HookReporter.lastResults)
    }

    @Test
    fun optionalMissKeepsItsAnchorWithoutDegradingSuccess() {
        val result = HookReporter.run("fallback") {
            HookReporter.probe { HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "old") }
            HookReporter.noteInstalled()
        }
        assertEquals(HookStatus.SUCCESS, result.status)
        assertEquals("", result.locator)
        assertTrue(result.misses.single().optional)
        assertEquals("old", result.misses.single().locator)
    }

    @Test
    fun requiredMissOverridesAnEarlierProbeOfTheSameTarget() {
        val result = HookReporter.run("missing") {
            HookReporter.probe { HookReporter.noteMiss(HookStatus.FIELD_NOT_FOUND, "field") }
            HookReporter.noteMiss(HookStatus.FIELD_NOT_FOUND, "field")
        }
        assertEquals(HookStatus.FIELD_NOT_FOUND, result.status)
        assertEquals(false, result.misses.single().optional)
    }

    @Test
    fun probesCannotCrowdOutRequiredFailures() {
        val result = HookReporter.run("many") {
            HookReporter.probe {
                repeat(40) { HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "candidate$it") }
            }
            HookReporter.noteInstalled()
            HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "required")
        }
        assertEquals("required", result.locator)
        assertEquals(HookStatus.PARTIAL, result.status)
        assertEquals(32, result.misses.size)
    }

    @Test
    fun probeRestoresScopeEvenOnException() {
        val result = HookReporter.run("nested") {
            runCatching { HookReporter.probe { error("invalid candidate") } }
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "final")
            HookReporter.noteInstalled()
        }
        assertEquals(HookStatus.PARTIAL, result.status)
        assertEquals("final", result.locator)
    }

    @Test
    fun summarySeparatesAllFourOutcomes() {
        val results = listOf(
            HookReporter.run("complete") { HookReporter.noteInstalled() },
            HookReporter.run("partial") {
                HookReporter.noteInstalled()
                HookReporter.noteMiss(HookStatus.FIELD_NOT_FOUND, "anchor")
            },
            HookReporter.run("failed") { error("boom") },
            HookReporter.run("off") {},
        )
        HookReporter.remember(results)
        val summary = HookReporter.summary()
        assertTrue(summary.contains("成功 1 / 部分成功 1 / 失败 1 / 跳过 1"))
        assertTrue(summary.contains("partial：PARTIAL（installed=1） anchor"))
        assertTrue(summary.contains("boom"))
    }
}
