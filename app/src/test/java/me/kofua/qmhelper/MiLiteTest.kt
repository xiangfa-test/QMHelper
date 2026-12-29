package me.kofua.qmhelper

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.hook.isLiteClient
import me.kofua.qmhelper.hook.liteSettingsIndex
import me.kofua.qmhelper.hook.playlistRate
import me.kofua.qmhelper.host.*
import me.kofua.qmhelper.setting.BackupPreferences
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class MiLiteTest {
    @Test fun requiresTheExactCurrentClient() {
        assertTrue(isLiteClient("com.tencent.qqmusiclite.api.QQMusicClient"))
        for (name in listOf(null, "", "com.miui.player.client.MiMusicClient",
            "com.tencent.qqmusiclite.api.QQMusicClientProxy", "other.QQMusicClient")) {
            assertFalse(isLiteClient(name))
        }
    }

    @Test fun targetsAreExclusiveToLiteAndHaveIndividualDiagnostics() {
        val expected = FeatureMethod.entries.filter { it.name.startsWith("LITE_") }
        assertEquals(expected.toSet(), liteTargets.map { it.id }.toSet())
        assertEquals(expected.size, liteTargets.size)
        assertTrue(liteTargets.all { it.owner.startsWith("com.tencent.qqmusiclite.") })
        assertEquals(listOf(LITE_SETTINGS, LITE_PAUSE), liteTargets.filter { it.title.isBlank() }.map { it.id })
        assertEquals(33, litePreferenceKeys.size)
        assertEquals(liteTargets.size, liteTargets.map { it.feature }.distinct().size)
        assertEquals(setOf(LITE_SPLASH, LITE_HOT_SPLASH, LITE_PRELOAD, LITE_BELT, LITE_FAVOR_AD, LITE_PLAYER_AD),
            liteTargets.filter { it.enabledByDefault }.map { it.id }.toSet())
        assertEquals(LITE_WIDGET, liteTargets.single { it.method.isEmpty() && it.action != LiteAction.VIEW }.id)
    }

    @Test fun generalSettingsEntryRequiresTheExactLiteBridge() {
        val target = liteTargets.single { it.id == LITE_SETTINGS }
        assertEquals(LiteAction.SETTINGS, target.action)
        assertEquals("android.view.View", target.returnType)
        val signature = listOf("boolean", "android.content.Context", "androidx.fragment.app.FragmentManager")
        val owner = "com.tencent.qqmusiclite.api.ManufacturerSpecImpl"
        assertTrue(target.accepts(LocatedHostMethod(owner, "getMiSettingItemView", signature)))
        assertFalse(target.accepts(LocatedHostMethod(owner, "getMiSettingItemView", signature.drop(1))))
        assertFalse(target.accepts(LocatedHostMethod(owner, "getBaseModeMiSettingItemsView", signature)))
        assertFalse(target.accepts(LocatedHostMethod("com.miui.player.MusicContext", target.method, signature)))
        assertFalse(BackupPreferences.accepts(target.key, true))
    }

    @Test fun requiresBothSettingsAnchorsOnceAndInOrder() {
        assertEquals(1, liteSettingsIndex(listOf(null, "other_page", null, "switch_client")))
        assertEquals(0, liteSettingsIndex(listOf("other_page", "switch_client")))
        assertNull(liteSettingsIndex(listOf("switch_client", "other_page")))
        assertNull(liteSettingsIndex(listOf("other_page")))
        assertNull(liteSettingsIndex(listOf("switch_client")))
        assertNull(liteSettingsIndex(listOf("other_page", "other_page", "switch_client")))
        assertNull(liteSettingsIndex(listOf("other_page", "switch_client", "switch_client")))
    }

    @Test fun onlyKnownBooleanSwitchesCanBeRestored() {
        for (key in litePreferenceKeys) {
            assertTrue(key.startsWith("mi_lite_"))
            assertTrue(BackupPreferences.accepts(key, true))
            assertFalse(BackupPreferences.accepts(key, "true"))
        }
        assertFalse(BackupPreferences.accepts("mi_lite_pause", true))
        assertFalse(BackupPreferences.accepts("mi_lite_unknown", true))
    }

    @Test fun respectsWindowPreferencesAndPowerPolicy() {
        val supported = listOf(60f, 90f, 120f, 144f, Float.NaN)
        assertNull(playlistRate(supported, 0f, 0, false, 144f))
        assertNull(playlistRate(supported, 0f, 0, false, 119.98f))
        assertEquals(120f, playlistRate(supported, 0f, 0, false, 60f))
        assertEquals(90f, playlistRate(listOf(60f, 90f), 0f, 0, false, 60f))
        assertNull(playlistRate(listOf(60f), 0f, 0, false, 60f))
        assertNull(playlistRate(supported, 0f, 0, true, 60f))
        assertNull(playlistRate(supported, 90f, 0, false, 60f))
        assertNull(playlistRate(supported, 0f, 2, false, 60f))
    }

    @Test fun wrongOwnerOrSignatureCannotRedirectAHook() {
        val target = liteTargets.single { it.id == LITE_SPLASH }
        assertTrue(target.accepts(LocatedHostMethod(target.owner, target.method, target.parameters)))
        assertFalse(target.accepts(LocatedHostMethod("com.miui.player.client.MiMusicClient", target.method, target.parameters)))
        assertFalse(target.accepts(LocatedHostMethod(target.owner, "other", target.parameters)))
        assertFalse(target.accepts(LocatedHostMethod(target.owner, target.method, emptyList())))
        val widget = liteTargets.single { it.id == LITE_WIDGET }
        assertTrue(widget.accepts(LocatedHostMethod(widget.owner, "b", widget.parameters)))
        assertFalse(widget.accepts(LocatedHostMethod(widget.owner, "b", listOf("boolean"))))
    }

    @Test fun cachePreservesBothKindsOfTargetAndRejectsAnotherApk() {
        val file = Files.createTempFile("qmhelper_lite", ".dat").toFile()
        try {
            val cache = HookInfoCache(file)
            val info = HookInfo()
            for (target in liteTargets) {
                if (target.action == LiteAction.VIEW) info.liteViews[target.id] = target.owner
                else info.featureMethods[target.id] = LocatedHostMethod(target.owner, target.method.ifEmpty { "b" }, target.parameters)
            }
            cache.write("4510001", info)
            assertNull(cache.read("other"))
            val cached = checkNotNull(cache.read("4510001"))
            assertEquals(info.liteViews, cached.liteViews)
            assertEquals(info.featureMethods.keys, cached.featureMethods.keys)
            for ((id, method) in info.featureMethods) {
                val read = cached.featureMethods.getValue(id)
                assertEquals(method.owner, read.owner)
                assertEquals(method.name, read.name)
                assertEquals(method.parameters, read.parameters)
            }
        } finally {
            file.delete()
        }
    }
}
