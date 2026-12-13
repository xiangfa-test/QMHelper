package me.kofua.qmhelper

import me.kofua.qmhelper.setting.ModuleConsent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModuleConsentTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun newInstallationRequiresItsOwnConfirmation() {
        val host = folder.newFolder("host")
        val prefs = host.resolve("shared_prefs").apply { mkdir() }
        prefs.resolve("qqmusic.xml").writeText("<map />")

        assertFalse(ModuleConsent.canEnableFeatures(null))
        assertFalse(ModuleConsent.canEnableFeatures(host.path))
        ModuleConsent.accept(host.path)
        ModuleConsent.accept(host.path)
        assertTrue(ModuleConsent.isAccepted(host.path))
        assertTrue(ModuleConsent.canEnableFeatures(host.path))
        assertFalse(ModuleConsent.canEnableFeatures(folder.newFolder("other-user").path))
    }

    @Test
    fun existingSettingsOrLocatorCacheIdentifyAnUpgradeWithoutRecordingConsent() {
        val configured = folder.newFolder("configured")
        configured.resolve("shared_prefs").apply { mkdir() }.resolve("qmhelper.xml").writeText("<map />")
        val defaultSettings = folder.newFolder("default-settings")
        defaultSettings.resolve("no_backup").apply { mkdir() }.resolve("qmhelper_hookinfo.dat").createNewFile()

        for (host in listOf(configured, defaultSettings)) {
            assertTrue(ModuleConsent.canEnableFeatures(host.path))
            assertFalse(ModuleConsent.isAccepted(host.path))
        }
    }
}
