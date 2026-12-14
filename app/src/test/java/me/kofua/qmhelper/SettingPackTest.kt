package me.kofua.qmhelper

import android.app.Activity
import me.kofua.qmhelper.setting.SettingPack
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class SettingPackTest {
    @Test fun settingsAndCallbacksShareOnlyTheSameHost() {
        val first = Activity()
        val second = Activity()
        val original = SettingPack.forActivity(first)
        assertNotSame(original, SettingPack.forActivity(second))
        assertSame(original, SettingPack.forActivity(first))
    }
}
