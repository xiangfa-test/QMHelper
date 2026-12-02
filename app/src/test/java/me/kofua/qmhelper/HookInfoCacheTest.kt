package me.kofua.qmhelper

import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.host.HookInfoCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class HookInfoCacheTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun `publishes a complete replacement`() {
        val cache = HookInfoCache(directory.root.resolve("hookinfo.dat"))
        assertNull(cache.read())

        cache.write(HookInfo().apply { clientVersionCode = 7755 })
        assertEquals(7755, cache.read()?.clientVersionCode)

        cache.write(HookInfo().apply { clientVersionCode = 7758 })
        assertEquals(7758, cache.read()?.clientVersionCode)
        assertEquals(listOf("hookinfo.dat"), directory.root.list()?.toList())
    }

    @Test
    fun `a failed replacement leaves its destination intact and removes the temporary file`() {
        val destination = directory.newFolder("hookinfo.dat")
        val marker = destination.resolve("marker").apply { writeText("existing") }
        val cache = HookInfoCache(destination)

        assertThrows(IOException::class.java) { cache.write(HookInfo()) }
        assertEquals("existing", marker.readText())
        assertEquals(listOf("hookinfo.dat"), directory.root.list()?.toList())
    }
}
