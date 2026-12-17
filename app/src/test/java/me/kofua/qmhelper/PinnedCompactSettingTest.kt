package me.kofua.qmhelper

import me.kofua.qmhelper.setting.Setting
import org.junit.Assert.*
import org.junit.Test

class PinnedCompactSettingTest {
    @Test fun pinnedBlocksChangesAndPreservesIdlePreference() {
        var pinned = false
        var idle = true
        val pin = Setting.switch("pin", isSwitchOn = { pinned }, onSwitchChanged = { pinned = it })
        val auto = Setting.switch("idle", isSwitchOn = { idle }, onSwitchChanged = { idle = it })
        auto.disabledBy = pin
        val states = mutableListOf<Boolean>()
        pin.refreshDependents = { states.add(auto.enabled) }
        pin.changeSwitch(true)
        auto.changeSwitch(false)
        assertTrue(idle)
        pin.changeSwitch(false)
        assertEquals(listOf(false, true), states)
        auto.changeSwitch(false)
        assertFalse(idle)
    }
}
