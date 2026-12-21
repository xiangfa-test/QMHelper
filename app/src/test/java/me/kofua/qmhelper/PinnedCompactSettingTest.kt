package me.kofua.qmhelper

import me.kofua.qmhelper.setting.Setting
import org.junit.Assert.*
import org.junit.Test

class PinnedCompactSettingTest {
    @Test fun hiddenRequiresConfirmationAndRestoresSwipe() {
        var hidden = false
        var swipe = false
        var accept: (() -> Unit)? = null
        val hide = Setting.switch("hide", isSwitchOn = { hidden }, onSwitchChanged = { hidden = it })
        hide.confirmEnable = { accept = it }
        val page = Setting.switch("swipe", isSwitchOn = { swipe }, onSwitchChanged = { swipe = it }).forceOnWhen(hide)
        hide.changeSwitch(true)
        assertFalse(hidden)
        assertTrue(page.enabled)
        accept!!.invoke()
        assertTrue(page.isSwitchOn!!())
        assertFalse(page.enabled)
        page.changeSwitch(true)
        assertFalse(swipe)
        hide.changeSwitch(false)
        assertFalse(hidden)
        assertTrue(page.enabled)
        assertFalse(page.isSwitchOn!!())
    }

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
