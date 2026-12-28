package me.kofua.qmhelper

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.data.clazz
import me.kofua.qmhelper.host.HookInfoCache
import me.kofua.qmhelper.host.apkDexFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InvalidClassException
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HookInfoCacheTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun `publishes a complete replacement and checks the cache key`() {
        val cache = HookInfoCache(directory.root.resolve("hookinfo.dat"))
        assertNull(cache.read("locator:apk"))

        cache.write("locator:apk", info("OldSettings"))
        assertEquals("OldSettings", cache.read("locator:apk")?.setting?.clazz?.name)
        assertNull(cache.read("newLocator:apk"))
        assertNull(cache.read("locator:newApk"))

        cache.write("locator:newApk", info("NewSettings"))
        assertEquals("NewSettings", cache.read("locator:newApk")?.setting?.clazz?.name)
        assertNull(cache.read("locator:apk"))
        assertEquals(listOf("hookinfo.dat"), directory.root.list()?.toList())
    }

    @Test
    fun `keeps dynamic feature locations and fields in the disk cache`() {
        val cache = HookInfoCache(directory.root.resolve("hookinfo.dat"))
        val locations = HookInfo().apply {
            featureMethods[FeatureMethod.SEARCH_YUANBAO] = LocatedHostMethod("SearchFragment", "initEntry", emptyList())
            settingsBadgeFields[FeatureMethod.MESSAGE_BADGE_BIND] = listOf("dot", "count")
            networkReminderPrefs = "store"
            featureMethods[FeatureMethod.NETWORK_NEVER_REMIND_CLICK] =
                LocatedHostMethod("Reminder", "onClick", listOf("android.view.View"))
            featureMethods[FeatureMethod.NETWORK_PREFS_INSTANCE] = LocatedHostMethod("Prefs", "instance", emptyList())
            featureMethods[FeatureMethod.NETWORK_REMIND_OFF] = LocatedHostMethod("Prefs", "isOff", emptyList())
            searchYuanbaoView = "entryView"
        }
        cache.write("locator:apk", locations)
        val stored = requireNotNull(cache.read("locator:apk"))
        val method = requireNotNull(stored.featureMethods[FeatureMethod.SEARCH_YUANBAO])
        assertEquals("SearchFragment", method.owner)
        assertEquals("initEntry", method.name)
        assertEquals(emptyList<String>(), method.parameters)
        assertEquals("store", stored.networkReminderPrefs)
        for ((key, expected) in locations.featureMethods) {
            val actual = stored.featureMethods.getValue(key)
            assertEquals(expected.owner, actual.owner)
            assertEquals(expected.name, actual.name)
            assertEquals(expected.parameters, actual.parameters)
        }
        assertEquals("entryView", stored.searchYuanbaoView)
        assertEquals(listOf("dot", "count"), stored.settingsBadgeFields[FeatureMethod.MESSAGE_BADGE_BIND])
    }

    @Test
    fun `resource-only changes and APK paths do not change the Dex fingerprint`() {
        val base = apk("base.apk", "classes.dex" to "a", "classes2.dex" to "b", "res/image" to "v1")
        val sameDex = apk("other/base.apk", "classes.dex" to "a", "classes2.dex" to "b", "res/image" to "v2")
        val changedDex = apk("changed.apk", "classes.dex" to "a", "classes2.dex" to "c")
        val split = apk("split.apk", "classes.dex" to "split")
        val changedSplit = apk("changed-split.apk", "classes.dex" to "alter")
        // 旧版缓存键，包含多 Dex 和分包边界。
        assertEquals("ff0886ae1fd654bfccd9a442a2fbedc2dac3b07cf8f4308ca7fb943b06e9dec0", apkDexFingerprint(listOf(base, split)))
        assertEquals(apkDexFingerprint(listOf(base, split)), apkDexFingerprint(listOf(sameDex, split)))
        assertNotEquals(apkDexFingerprint(listOf(base, split)), apkDexFingerprint(listOf(changedDex, split)))
        assertNotEquals(apkDexFingerprint(listOf(base, split)), apkDexFingerprint(listOf(base, changedSplit)))
    }

    @Test
    fun `a truncated cache can be replaced`() {
        val file = directory.newFile("hookinfo.dat")
        val cache = HookInfoCache(file)
        cache.write("locator:apk", info("OldSettings"))
        file.writeBytes(file.readBytes().copyOf(20))
        assertThrows(IOException::class.java) { cache.read("locator:apk") }

        cache.write("locator:apk", info("NewSettings"))
        assertEquals("NewSettings", cache.read("locator:apk")?.setting?.clazz?.name)
    }

    @Test
    fun `a failed replacement leaves its destination intact and removes the temporary file`() {
        val destination = directory.newFolder("hookinfo.dat")
        val marker = destination.resolve("marker").apply { writeText("existing") }
        val cache = HookInfoCache(destination)

        assertThrows(IOException::class.java) { cache.write("locator:apk", HookInfo()) }
        assertEquals("existing", marker.readText())
        assertEquals(listOf("hookinfo.dat"), directory.root.list()?.toList())
    }

    @Test
    fun `empty Kotlin lists are stored without Kotlin class descriptors`() {
        val file = directory.newFile("hookinfo.dat")
        val cache = HookInfoCache(file)
        cache.write("locator:apk", info("Settings"))
        val wire = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(wire.contains("kotlin.collections.EmptyList"))
        assertEquals(emptyList<Any>(), cache.read("locator:apk")?.adResponseData?.item)
    }

    @Test
    fun `compiler-generated serial UID changes do not invalidate identical fields`() {
        val file = directory.newFile("hookinfo.dat")
        val cache = HookInfoCache(file)
        cache.write("locator:apk", info("Settings"))
        val bytes = file.readBytes()
        val className = "me.kofua.qmhelper.data.ClassInfo"
        val uidStart = bytes.findAscii(className) + className.length
        val uid = ByteBuffer.wrap(bytes)
        uid.putLong(uidStart, uid.getLong(uidStart) xor 1L)
        file.writeBytes(bytes)
        assertEquals("Settings", cache.read("locator:apk")?.setting?.clazz?.name)

        val fieldStart = bytes.findAscii("clazz", uidStart + Long.SIZE_BYTES)
        bytes[fieldStart] = 'x'.code.toByte()
        file.writeBytes(bytes)
        assertThrows(InvalidClassException::class.java) { cache.read("locator:apk") }
    }

    private fun ByteArray.findAscii(text: String, start: Int = 0): Int {
        val pattern = text.toByteArray(Charsets.US_ASCII)
        return (start..size - pattern.size).first { offset ->
            pattern.indices.all { this[offset + it] == pattern[it] }
        }
    }

    private fun info(settingsName: String) = HookInfo().apply {
        setting.clazz = clazz { name = settingsName }
    }

    private fun apk(name: String, vararg entries: Pair<String, String>): File =
        directory.root.resolve(name).also { apk ->
            apk.parentFile?.mkdirs()
            ZipOutputStream(apk.outputStream()).use { zip ->
                for ((entry, text) in entries) {
                    zip.putNextEntry(ZipEntry(entry))
                    zip.write(text.toByteArray())
                    zip.closeEntry()
                }
            }
        }
}
