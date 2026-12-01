package me.kofua.qmhelper

import me.kofua.qmhelper.setting.PreferenceBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.kxml2.io.KXmlParser
import org.kxml2.io.KXmlSerializer
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlSerializer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * 配置导入导出（`setting/PreferenceBackup.kt`）。
 *
 * 只用纯 JVM 的 kxml2 顶替 android.util.Xml，所以这里测的是解析/写入逻辑本身。
 */
class PreferenceBackupTest {

    private class FakePrefs(private val commitResult: Boolean = true) : android.content.SharedPreferences {
        val values = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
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

    @Test
    fun `多种类型可以往返`() {
        val source = FakePrefs()
        source.values["flag"] = true
        source.values["count"] = 42
        source.values["total"] = 9_000_000_000L
        source.values["ratio"] = 1.5f
        source.values["name"] = "存分"
        source.values["tags"] = setOf("a", "b")

        val xml = export(source)
        val restored = FakePrefs()
        PreferenceBackup.restore(restored, ByteArrayInputStream(xml.toByteArray()))

        assertEquals(true, restored.values["flag"])
        assertEquals(42, restored.values["count"])
        assertEquals(9_000_000_000L, restored.values["total"])
        assertEquals(1.5f, restored.values["ratio"])
        assertEquals("存分", restored.values["name"])
        assertEquals(setOf("a", "b"), restored.values["tags"])
    }

    @Test
    fun `导入会删掉备份里没有的键`() {
        val source = FakePrefs()
        source.values["keep"] = 1
        val xml = export(source)

        val target = FakePrefs()
        target.values["keep"] = 999
        target.values["stale"] = "还是删掉吧"

        PreferenceBackup.restore(target, ByteArrayInputStream(xml.toByteArray()))

        assertEquals(1, target.values["keep"])
        assertNull(target.values["stale"])
    }

    @Test(expected = IllegalStateException::class)
    fun `重复键会报错`() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <int name="dup" value="1" />
                <int name="dup" value="2" />
            </map>
        """.trimIndent()
        PreferenceBackup.restore(FakePrefs(), ByteArrayInputStream(xml.toByteArray()))
    }

    @Test(expected = Exception::class)
    fun `损坏的 XML 会报错`() {
        val broken = "<map><int name=\"a\" value=\"1\"></map>"
        PreferenceBackup.restore(FakePrefs(), ByteArrayInputStream(broken.toByteArray()))
    }

    @Test(expected = IllegalStateException::class)
    fun `提交失败会报错`() {
        val source = FakePrefs()
        source.values["a"] = 1
        val xml = export(source)
        PreferenceBackup.restore(FakePrefs(commitResult = false), ByteArrayInputStream(xml.toByteArray()))
    }

    @Test
    fun `空偏好导出再导入仍是空`() {
        val xml = export(FakePrefs())
        val restored = FakePrefs()
        restored.values["ghost"] = 1
        PreferenceBackup.restore(restored, ByteArrayInputStream(xml.toByteArray()))
        assertTrue(restored.values.isEmpty())
    }

    @Test
    fun `不支持的偏好类型导出会失败`() {
        val prefs = FakePrefs()
        prefs.values["weird"] = listOf("x")
        var failed = false
        try {
            export(prefs)
        } catch (e: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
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