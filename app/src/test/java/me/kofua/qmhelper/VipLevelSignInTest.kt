package me.kofua.qmhelper

import me.kofua.qmhelper.hook.VipLevelSignIn
import org.junit.Assert.*
import org.junit.Test

class VipLevelSignInTest {
    private fun verify(expected: Boolean, commands: String, vararg replies: Int?) {
        val seen = mutableListOf<String>()
        val result = VipLevelSignIn.checkToday({ true }) { command ->
            seen.add(command)
            replies[seen.lastIndex]
        }
        assertEquals(commands, seen.joinToString(" "))
        assertEquals(expected, result)
    }

    @Test fun signedAndMissingQueryNeverClaim() {
        verify(true, "qry", 20019)
        verify(false, "qry", null)
    }

    @Test fun claimAndVerify() {
        verify(true, "qry get qry", 0, 0, 20019)
        verify(false, "qry get qry", 0, 0, null)
        verify(false, "qry get", 0, -1)
        verify(true, "qry get", 0, 20019)
    }

    @Test fun changedAccountOrDisabledSettingStopsClaim() {
        var allowed = true
        assertFalse(VipLevelSignIn.checkToday({ allowed }) { command ->
            assertEquals("qry", command)
            allowed = false
            0
        })
    }
}
