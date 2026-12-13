package me.kofua.qmhelper.setting

import android.content.SharedPreferences
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlSerializer
import java.io.InputStream
import java.io.OutputStream

/** Reads and writes the Android preferences XML format independently of the storage backend. */
internal object PreferenceBackup {

    /** XML 工厂；单元测试里替换成 kxml2 实现，避免依赖 android.util.Xml。 */
    internal var serializerFactory: () -> XmlSerializer = { Xml.newSerializer() }
    internal var parserFactory: () -> XmlPullParser = { Xml.newPullParser() }

    fun export(prefs: SharedPreferences, output: OutputStream) {
        val xml = serializerFactory()
        xml.setOutput(output, "UTF-8")
        xml.startDocument("UTF-8", true)
        xml.startTag(null, "map")
        for ((key, value) in prefs.all.toSortedMap()) {
            val tag = when (value) {
                is Boolean -> "boolean"
                is Int -> "int"
                is Long -> "long"
                is Float -> "float"
                is String -> "string"
                is Set<*> -> "set"
                else -> error("Unsupported preference type for $key")
            }
            xml.startTag(null, tag).attribute(null, "name", key)
            when (value) {
                is Set<*> -> value.forEach { xml.writeString(it as String) }
                is String -> xml.text(value)
                else -> xml.attribute(null, "value", value.toString())
            }
            xml.endTag(null, tag)
        }
        xml.endTag(null, "map")
        xml.endDocument()
    }

    class Import internal constructor(private val values: Map<String, Any>, val skipped: Int) {
        val count: Int get() = values.size

        fun applyTo(prefs: SharedPreferences) {
            if (values.isEmpty()) return
            val editor = prefs.edit()
            for ((key, value) in values) {
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is String -> editor.putString(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                    else -> error("Unsupported validated preference type")
                }
            }
            check(editor.commit()) { "Preferences could not be saved" }
        }
    }

    fun read(input: InputStream): Import {
        val xml = parserFactory()
        if (xml.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        }
        xml.setInput(input, null)
        xml.nextTag()
        xml.require(XmlPullParser.START_TAG, null, "map")
        val values = linkedMapOf<String, Any>()
        val seen = mutableSetOf<String>()
        var skipped = 0
        while (xml.nextTag() == XmlPullParser.START_TAG) {
            val key = checkNotNull(xml.getAttributeValue(null, "name"))
            check(seen.add(key)) { "Duplicate preference key" }
            val tag = xml.name
            val value = when (tag) {
                "string" -> xml.nextText()
                "set" -> buildSet {
                    while (xml.nextTag() == XmlPullParser.START_TAG) {
                        xml.require(XmlPullParser.START_TAG, null, "string")
                        add(xml.nextText())
                    }
                }
                else -> {
                    val attribute = xml.getAttributeValue(null, "value")
                    val parsed = when (tag) {
                        "boolean" -> attribute?.toBooleanStrictOrNull()
                        "int" -> attribute?.toIntOrNull()
                        "long", "float" -> null
                        else -> error("Unsupported preference type")
                    }
                    xml.nextTag()
                    parsed
                }
            }
            xml.require(XmlPullParser.END_TAG, null, tag)
            if (value != null && BackupPreferences.accepts(key, value)) {
                values[key] = value
            } else {
                skipped++
            }
        }
        xml.require(XmlPullParser.END_TAG, null, "map")
        check(xml.next() == XmlPullParser.END_DOCUMENT)
        return Import(values, skipped)
    }

    private fun XmlSerializer.writeString(value: String) {
        startTag(null, "string").text(value).endTag(null, "string")
    }
}
