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
        assertEquals(BuildConfig.CONSENT_REVISION, marker.readText())
        assertTrue(ModuleConsent.isAccepted(host.path))
        assertFalse(ModuleConsent.isAccepted(folder.newFolder("other-user").path))
    }

    @Test
    fun changedTermsInvalidateBothLegacyAndHashedConsent() {
        val old = "93c9c1d269ea803bce1fb4f31e834a78c01e39a0970a883023263136afdddd99"
        val next = "b".repeat(64)
        assertTrue(ModuleConsent.matches("1", old))
        assertFalse(ModuleConsent.matches("1", next))
        assertFalse(ModuleConsent.matches(old, next))
        assertTrue(ModuleConsent.matches(next, next))
        val host = folder.newFolder("renewal")
        assertFalse(ModuleConsent.needsRenewal(host.path))
        host.resolve("no_backup").apply { mkdir() }.resolve("qmhelper_consent_v1").writeText("a".repeat(64))
        assertTrue(ModuleConsent.needsRenewal(host.path))
        ModuleConsent.accept(host.path)
        assertFalse(ModuleConsent.needsRenewal(host.path))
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
        assertEquals(BuildConfig.CONSENT_REVISION, marker.readText())
        assertTrue(ModuleConsent.isAccepted(host.path))
    }
}
