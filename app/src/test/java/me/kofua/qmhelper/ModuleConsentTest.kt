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
    fun preferencesAndOtherInstallationsCannotGrantConsent() {
        val host = folder.newFolder("host")
        val prefs = host.resolve("shared_prefs").apply { mkdir() }.resolve("qmhelper.xml")
        prefs.writeText("enabled preferences")

        assertFalse(ModuleConsent.isAccepted(null))
        assertFalse(ModuleConsent.isAccepted(host.path))
        ModuleConsent.accept(host.path)
        ModuleConsent.accept(host.path)
        assertTrue(ModuleConsent.isAccepted(host.path))
        assertFalse(ModuleConsent.isAccepted(folder.newFolder("other-user").path))
    }
}
