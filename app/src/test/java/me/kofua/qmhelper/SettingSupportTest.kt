package me.kofua.qmhelper

import me.kofua.qmhelper.data.FeatureMethod.AUDIO_MAX_PRELOAD
import me.kofua.qmhelper.data.FeatureMethod.AUDIO_NEXT_NEXT
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.hook.AudioPreloadHook
import me.kofua.qmhelper.hook.CopyHook
import me.kofua.qmhelper.hook.LockScreenHook
import me.kofua.qmhelper.hook.SplashHook
import me.kofua.qmhelper.host.HostApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingSupportTest {
    private val host = HostApi(javaClass.classLoader)

    private class Player {
        fun count() = 2
        fun preload() = Unit
        fun invalid() = true
    }

    private fun method(name: String) = LocatedHostMethod(Player::class.java.name, name, emptyList())

    @Test
    fun audioPreloadRequiresBothMatchingTargets() {
        val methods = mapOf(AUDIO_MAX_PRELOAD to method("count"), AUDIO_NEXT_NEXT to method("preload"))
        assertTrue(AudioPreloadHook.isSupported(host, 7855, methods))
        assertFalse(AudioPreloadHook.isSupported(host, 7855, methods - AUDIO_NEXT_NEXT))
        assertFalse(AudioPreloadHook.isSupported(host, 7855, methods - AUDIO_MAX_PRELOAD))
        for (key in methods.keys) {
            assertFalse(AudioPreloadHook.isSupported(host, 7855, methods + (key to method("invalid"))))
        }
    }

    @Test
    fun sharedKeysStayCompatibleWithExistingBackups() {
        assertEquals("purify_splash", SplashHook.PREF_ENABLED)
        assertEquals("copy_enhance", CopyHook.PREF_ENABLED)
        assertEquals("disable_lock_screen", LockScreenHook.PREF_ENABLED)
    }
}
