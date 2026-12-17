package me.kofua.qmhelper

import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import me.kofua.qmhelper.hook.reportSettingsBadgeCoverage
import me.kofua.qmhelper.utils.probeClass
import me.kofua.qmhelper.utils.from
import org.junit.Assert.*
import org.junit.Test

class SettingsBadgeTest {
    private val loader = javaClass.classLoader!!
    private val legacy = "com.tencent.qqmusic.fragment.morefeatures.settings.view.PersonalCenterEntryView"

    @Test
    fun optionalLegacyLookupDoesNotChangeColdStartStatus() {
        for (cold in listOf(true, false)) {
            val result = HookReporter.run("SettingsHook") {
                if (cold) assertNull(legacy.probeClass(loader))
                HookReporter.noteInstalled()
                reportSettingsBadgeCoverage(1)
            }
            assertEquals(HookStatus.SUCCESS, result.status)
            if (cold) assertTrue(result.misses.single().optional)
        }
    }

    @Test
    fun requiredLookupAfterOptionalLookupStillFails() {
        val result = HookReporter.run("SettingsHook") {
            legacy.probeClass(loader)
            legacy.from(loader)
            HookReporter.noteInstalled()
        }
        assertEquals(HookStatus.PARTIAL, result.status)
        assertFalse(result.misses.single().optional)
    }

    @Test
    fun missingAllSettingsRoutesIsStillReported() {
        val result = HookReporter.run("SettingsHook") {
            legacy.probeClass(loader)
            HookReporter.noteInstalled()
            reportSettingsBadgeCoverage(0)
        }
        assertEquals(HookStatus.PARTIAL, result.status)
        assertTrue(result.locator.contains("SettingView"))
    }

    @Test
    fun actualFailureAfterLegacyProbeIsNotIgnored() {
        val result = HookReporter.run("SettingsHook") {
            legacy.probeClass(loader)
            HookReporter.noteInstalled()
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "SettingView#setSetting")
            reportSettingsBadgeCoverage(1)
        }
        assertEquals(HookStatus.PARTIAL, result.status)
        assertEquals("SettingView#setSetting", result.locator)
    }
}
