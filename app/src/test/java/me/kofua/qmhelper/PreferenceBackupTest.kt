package me.kofua.qmhelper

import me.kofua.qmhelper.setting.PreferenceBackup
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.SafeModulePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.kxml2.io.KXmlParser
import org.kxml2.io.KXmlSerializer
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlSerializer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * 配置导入导出（`setting/PreferenceBackup.kt`）。
 *
 * 只用纯 JVM 的 kxml2 顶替 android.util.Xml，所以这里测的是解析/写入逻辑本身。
 */
class PreferenceBackupTest {

    private class FakePrefs(private val commitResult: Boolean = true) : android.content.SharedPreferences {
        val values = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = getOrDefault(key, defValue)
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as Set<String>?)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = getOrDefault(key, defValue)
        override fun getLong(key: String?, defValue: Long): Long = getOrDefault(key, defValue)
        override fun getFloat(key: String?, defValue: Float): Float = getOrDefault(key, defValue)
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = getOrDefault(key, defValue)

        private inline fun <reified T> getOrDefault(key: String?, default: T): T =
            values[key]?.let { it as T } ?: default
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(
            listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removed = linkedSetOf<String>()

            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) =
                apply { pending[key] = values?.toSet() }

            override fun putInt(key: String, value: Int) = apply { pending[key] = value }
            override fun putLong(key: String, value: Long) = apply { pending[key] = value }
            override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
            override fun remove(key: String) = apply { removed += key }
            override fun clear() = apply { removed += values.keys }

            override fun commit(): Boolean {
                if (!commitResult) return false
                removed.forEach { values.remove(it) }
                pending.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }

    @Before
    fun setUp() {
        PreferenceBackup.serializerFactory = { KXmlSerializer() }
        PreferenceBackup.parserFactory = { KXmlParser() }
    }

    private fun export(prefs: FakePrefs): String {
        val out = ByteArrayOutputStream()
        PreferenceBackup.export(prefs, out)
        return out.toString("UTF-8")
    }

    private fun read(xml: String) = PreferenceBackup.read(ByteArrayInputStream(xml.toByteArray()))

    @Test
    fun `已知开关整数和多选项可以往返`() {
        val source = FakePrefs()
        source.values["copy_enhance"] = true
        source.values["log_level"] = 2
        source.values["purify_search"] = setOf("scroll", "recommend")
        val restored = FakePrefs()
        val backup = read(export(source))
        assertEquals(3, backup.count)
        assertEquals(0, backup.skipped)
        backup.applyTo(restored)
        assertEquals(source.values, restored.values)
    }

    @Test
    fun `只覆盖有效设置并保留未出现的键`() {
        val target = FakePrefs()
        target.values["copy_enhance"] = false
        target.values["block_live"] = true
        target.values["purify_splash"] = true
        target.values["purify_search"] = setOf("scroll")
        target.values["log_level"] = 1
        target.values["persisted_unknown"] = "旧数据"
        val backup = read("""
            <map>
                <boolean name="copy_enhance" value="true" />
                <string name="purify_splash">false</string>
                <boolean name="purify_search" value="false" />
                <int name="log_level" value="99" />
                <boolean name="auto_cover_download" value="1" />
                <boolean name="future_switch" value="true" />
                <boolean name="qmhelper_consent_v1" value="true" />
                <boolean name="enable_debug_hooks" value="true" />
            </map>
        """.trimIndent())
        assertEquals(1, backup.count)
        assertEquals(7, backup.skipped)
        assertFalse(target.getBoolean("copy_enhance", true))
        backup.applyTo(target)
        assertTrue(target.getBoolean("copy_enhance", false))
        assertTrue(target.getBoolean("block_live", false))
        assertTrue(target.getBoolean("purify_splash", false))
        assertEquals(setOf("scroll"), target.getStringSet("purify_search", null))
        assertEquals(1, target.getInt("log_level", 0))
        assertEquals("旧数据", target.getString("persisted_unknown", null))
        assertFalse(target.contains("auto_cover_download"))
        assertFalse(target.contains("future_switch"))
        assertFalse(target.contains("qmhelper_consent_v1"))
        assertFalse(target.contains("enable_debug_hooks"))
    }

    @Test
    fun `旧配置的错误类型读取时回退而不是崩溃`() {
        val target = FakePrefs()
        target.values["copy_enhance"] = "true"
        target.values["log_level"] = true
        target.values["purify_search"] = false
        target.values["block_live"] = true

        assertThrows(ClassCastException::class.java) { target.getBoolean("copy_enhance", false) }
        val guarded = SafeModulePreferences(target)
        assertFalse(guarded.getBoolean("copy_enhance", false))
        assertEquals(1, guarded.getInt("log_level", 1))
        assertEquals(setOf("scroll"), guarded.getStringSet("purify_search", mutableSetOf("scroll")))
        assertTrue(guarded.getBoolean("block_live", false))
        assertEquals("true", target.values["copy_enhance"])
    }

    @Test
    fun `选中框内容颜色可以随备份导入并显式恢复默认`() {
        val key = GlassSelectionColorPreference.KEY
        val source = FakePrefs()
        source.values[key] = "#F5EAD7"
        val target = FakePrefs()
        read(export(source)).applyTo(target)
        assertEquals("#F5EAD7", target.getString(key, null))

        source.values[key] = "wrong"
        val invalid = read(export(source))
        assertEquals(1, invalid.skipped)
        invalid.applyTo(target)
        assertEquals("#F5EAD7", target.getString(key, null))

        source.values[key] = ""
        read(export(source)).applyTo(target)
        assertEquals("", target.getString(key, null))
    }

    @Test(expected = IllegalStateException::class)
    fun `重复键会报错`() {
        read("""
            <map>
                <int name="log_level" value="1" />
                <int name="log_level" value="2" />
            </map>
        """.trimIndent())
    }

    @Test(expected = Exception::class)
    fun `损坏的 XML 会报错`() {
        read("<map><int name='log_level' value='1'></map>")
    }

    @Test(expected = IllegalStateException::class)
    fun `提交失败会报错`() {
        val source = FakePrefs()
        source.values["log_level"] = 1
        read(export(source)).applyTo(FakePrefs(commitResult = false))
    }

    @Test
    fun `空备份和全部无效的备份不会写入设置`() {
        val target = FakePrefs(commitResult = false)
        target.values["copy_enhance"] = true
        for (xml in listOf("<map />", "<map><string name='copy_enhance'>false</string></map>")) {
            val backup = read(xml)
            assertEquals(0, backup.count)
            backup.applyTo(target)
            assertTrue(target.getBoolean("copy_enhance", false))
        }
    }

    @Test
    fun `显式的空多选项会清空对应选择`() {
        val target = FakePrefs()
        target.values["purify_search"] = setOf("scroll")
        read("<map><set name='purify_search' /></map>").applyTo(target)
        assertEquals(emptySet<String>(), target.getStringSet("purify_search", null))
    }

    @Test(expected = IllegalStateException::class)
    fun `不支持的偏好类型导出会失败`() {
        val prefs = FakePrefs()
        prefs.values["weird"] = listOf("x")
        export(prefs)
    }

    @Test
    fun `导出内容包含全部键`() {
        val prefs = FakePrefs()
        prefs.values["a"] = 1
        prefs.values["b"] = "two"
        val xml = export(prefs)
        assertTrue(xml.contains("name=\"a\""))
        assertTrue(xml.contains("name=\"b\""))
        assertFalse(xml.contains("name=\"c\""))
    }
}
