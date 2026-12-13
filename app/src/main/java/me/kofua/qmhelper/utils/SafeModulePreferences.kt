package me.kofua.qmhelper.utils

import android.content.SharedPreferences

/** Legacy imports could store the wrong type. Fall back without changing the stored data. */
internal class SafeModulePreferences(val source: SharedPreferences) : SharedPreferences by source {
    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        readOrDefault(defValue) { source.getBoolean(key, defValue) }

    override fun getInt(key: String?, defValue: Int): Int =
        readOrDefault(defValue) { source.getInt(key, defValue) }

    override fun getLong(key: String?, defValue: Long): Long =
        readOrDefault(defValue) { source.getLong(key, defValue) }

    override fun getFloat(key: String?, defValue: Float): Float =
        readOrDefault(defValue) { source.getFloat(key, defValue) }

    override fun getString(key: String?, defValue: String?): String? =
        readOrDefault(defValue) { source.getString(key, defValue) }

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        readOrDefault(defValues) { source.getStringSet(key, defValues) }

    private inline fun <T> readOrDefault(default: T, read: () -> T): T = try {
        read()
    } catch (_: ClassCastException) {
        default
    }
}
