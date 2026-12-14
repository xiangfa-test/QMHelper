package me.kofua.qmhelper

import android.os.Bundle
import me.kofua.qmhelper.setting.openLocalSettingsPage
import me.kofua.qmhelper.hook.windowCallback
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsWindowTest {
    open class Host {
        val pages = mutableListOf<Class<*>>()

        fun navigate(page: Class<*>, args: Bundle?, local: Boolean) {
            check(local && args == null)
            pages.add(page)
        }

        fun navigate(page: Class<*>, args: Bundle?) {
            error("Unexpected external navigation: $page $args")
        }
    }

    class ChildHost : Host()

    @Test
    fun firstClickAndSubpageBothStayInCurrentHost() {
        val host = ChildHost()
        val pages = listOf(Host::class.java, ChildHost::class.java)
        pages.forEach { openLocalSettingsPage(host, "navigate", it) }
        assertEquals(pages, host.pages)
    }

    @Test(expected = NoSuchMethodException::class)
    fun missingLocalRouteSignalsDialogFallback() {
        openLocalSettingsPage(Host(), "unknown", Host::class.java)
    }

    open class ResultHost {
        protected open fun result(code: Int) = Unit
    }
    class Tablet : ResultHost()
    class Phone : ResultHost() {
        override fun result(code: Int) = super.result(code)
    }

    @Test
    fun resultBelongsToNearestWindowImplementation() {
        fun owner(type: Class<*>) = windowCallback(type, "result", arrayOf(Integer.TYPE))?.declaringClass
        assertEquals(ResultHost::class.java, owner(Tablet::class.java))
        assertEquals(Phone::class.java, owner(Phone::class.java))
        assertEquals(null, owner(Host::class.java))
    }
}
