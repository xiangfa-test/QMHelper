package me.kofua.qmhelper

import me.kofua.qmhelper.setting.ModuleConsent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModuleConsentTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun settingsAndCachesDoNotGrantConsent() {
        val host = folder.newFolder("host")
        val prefs = host.resolve("shared_prefs").apply { mkdir() }
        prefs.resolve("qmhelper.xml").writeText("<map />")
        prefs.resolve("qmhelper_cache.xml").writeText("<map />")
        host.resolve("no_backup").apply { mkdir() }.resolve("qmhelper_hookinfo.dat").createNewFile()

        assertFalse(ModuleConsent.isAccepted(null))
        assertFalse(ModuleConsent.isAccepted(host.path))
    }

    @Test
    fun consentIsRecordedOnlyForTheInstallationThatAccepted() {
        val host = folder.newFolder("host")
        val marker = host.resolve("no_backup/qmhelper_consent_v1")
        ModuleConsent.accept(host.path)
        ModuleConsent.accept(host.path)
        assertEquals("1", marker.readText())
        assertTrue(ModuleConsent.isAccepted(host.path))
        assertFalse(ModuleConsent.isAccepted(folder.newFolder("other-user").path))
    }

    @Test
    fun emptyOrInvalidMarkersRequireConsent() {
        val host = folder.newFolder("host")
        val marker = host.resolve("no_backup").apply { mkdir() }.resolve("qmhelper_consent_v1")
        for (value in listOf("", "0", "11")) {
            marker.writeText(value)
            assertFalse(ModuleConsent.isAccepted(host.path))
        }

        ModuleConsent.accept(host.path)
        assertEquals("1", marker.readText())
        assertTrue(ModuleConsent.isAccepted(host.path))
    }
}
