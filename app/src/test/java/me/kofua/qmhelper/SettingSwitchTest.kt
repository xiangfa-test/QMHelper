package me.kofua.qmhelper

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import me.kofua.qmhelper.setting.Setting
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingSwitchTest {
    @Test fun readsDefaultAndAppliesBeforeCallback() {
        val events = mutableListOf<String>()
        val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
            when (method.name) {
                "putBoolean" -> { events += "write ${args!![0]} ${args[1]}"; self }
                "apply" -> { events += "apply"; null }
                else -> error(method.name)
            }
        }
        val prefs = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getBoolean" -> args!![1]
                "edit" -> editor
                else -> error(method.name)
            }
        } as SharedPreferences
        val row = Setting.switch("opt", "Option", defValue = true, prefs = prefs) { events += "callback $it" }
        assertEquals(true, row.isSwitchOn?.invoke())
        row.onSwitchChanged?.invoke(false)
        assertEquals(listOf("write opt false", "apply", "callback false"), events)
    }
}
