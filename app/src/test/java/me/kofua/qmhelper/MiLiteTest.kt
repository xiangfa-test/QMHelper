package me.kofua.qmhelper

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.hook.LiteSection
import me.kofua.qmhelper.hook.liteCallback
import me.kofua.qmhelper.hook.isLiteClient
import me.kofua.qmhelper.hook.isLiteSettingsPageCall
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
        assertEquals(expected.toSet(), liteLocators.map { it.id }.toSet())
        assertEquals(expected.size, liteLocators.size)
        assertTrue(liteLocators.all { it.owner.startsWith("com.tencent.qqmusiclite.") })
        assertEquals(listOf(LITE_SETTINGS, LITE_PAUSE), liteTargets.filter { it.title.isBlank() }.map { it.id })
        assertEquals(33, litePreferenceKeys.size)
        assertEquals(liteTargets.size, liteTargets.map { it.feature }.distinct().size)
        assertEquals(setOf(LITE_SPLASH, LITE_HOT_SPLASH, LITE_PRELOAD, LITE_BELT, LITE_FAVOR_AD, LITE_PLAYER_AD),
            liteTargets.filter { it.enabledByDefault }.map { it.id }.toSet())
        assertEquals(LITE_WIDGET, liteTargets.single { it.method.isEmpty() && it.action != LiteAction.VIEW }.id)
    }

    @Test fun generalSettingsEntryUsesTheHostsOwnRowWithoutHookingTheSharedRenderer() {
        val target = liteTargets.single { it.id == LITE_SETTINGS }
        assertEquals(LiteAction.SETTINGS, target.action)
        val composer = "androidx.compose.runtime.Composer"
        val signature = listOf("java.lang.String", composer, "int")
        val owner = "com.tencent.qqmusiclite.ui.settings.NormalSettingFragment"
        assertTrue(target.accepts(LocatedHostMethod(owner, "SettingTitleBar", signature)))
        assertFalse(target.accepts(LocatedHostMethod(owner, "SettingTitleBarPreview", signature)))
        assertFalse(target.accepts(LocatedHostMethod("com.miui.player.NormalSettingFragment", target.method, signature)))
        assertFalse(liteSettingsRow in liteTargets)
        val rowSignature = listOf("java.lang.String", "java.lang.String", "java.lang.Integer",
            "kotlin.jvm.functions.Function0", composer, "int", "int")
        assertTrue(liteSettingsRow.accepts(LocatedHostMethod("com.tencent.qqmusiclite.ui.settings.SettingComposeBaseKt",
            "SettingItemWithTextArrow", rowSignature)))
        assertFalse(liteSettingsRow.accepts(LocatedHostMethod(liteSettingsRow.owner, liteSettingsRow.method, rowSignature.dropLast(1))))
        assertFalse(BackupPreferences.accepts(target.key, true))
        assertFalse(BackupPreferences.accepts(liteSettingsRow.key, true))
    }

    @Test fun nativeSectionsCoverEveryExistingPreferenceExactlyOnce() {
        val sections = LiteSection.entries
        val keys = sections.flatMap { it.targets() }.map { it.key }
        assertEquals(litePreferenceKeys, keys.toSet())
        assertEquals(keys.size, keys.distinct().size)
        assertTrue(LiteSection.ROOT.targets().isEmpty())
        assertTrue(LiteSection.DIAGNOSTICS.targets().isEmpty())
        assertEquals(listOf(LITE_PLAYLIST), LiteSection.EXPERIMENT.targets().map { it.id })
    }

    @Test fun pageMethodsAreValidatedSeparatelyFromTheEntry() {
        assertEquals(6, litePageMethods.size)
        assertEquals("android.view.View", litePageMethods.single { it.id == LITE_SETTINGS_VIEW }.returnType)
        for (target in litePageMethods) {
            assertFalse(target in liteTargets)
            assertFalse(target.key in litePreferenceKeys)
            assertTrue(target.accepts(LocatedHostMethod(target.owner, target.method, target.parameters)))
            assertFalse(target.accepts(LocatedHostMethod(target.owner, target.method, target.parameters.dropLast(1))))
        }
    }

    @Test fun composeCallbacksReturnTheHostsUnitAndForwardCheckedValues() {
        val unit = Any()
        val values = mutableListOf<Any?>()
        val click = liteCallback(Function0::class.java, unit) { values.add(it) } as Function0<*>
        @Suppress("UNCHECKED_CAST")
        val toggle = liteCallback(Function1::class.java, unit) { values.add(it) } as (Boolean) -> Any
        assertSame(unit, click.invoke())
        assertSame(unit, toggle(true))
        assertSame(unit, toggle(false))
        assertEquals(listOf(null, true, false), values)
        assertEquals(click, click)
        assertNotEquals(click, toggle)
    }

    @Test fun skipsTitleOnlyRecompositionAndPreview() {
        assertTrue(isLiteSettingsPageCall(0))
        for (mask in listOf(null, 1, 6, 7, 0x16, 0x36, 0x76, false, "0")) {
            assertFalse(isLiteSettingsPageCall(mask))
        }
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
            for (target in liteLocators) {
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
