package me.kofua.qmhelper.host

import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.callMethod
import me.kofua.qmhelper.utils.lookupField
import java.lang.reflect.Field

/**
 * 安全反射工具：字段读写、静态成员、方法调用；失败返回默认值并记一条 step 日志。
 */
object RobustReflection {

    /** 取字段（含父类）；找不到返回 null。 */
    private fun fieldOrNull(target: Any?, name: String): Field? {
        if (target == null || name.isEmpty()) return null
        return runCatching { target.javaClass.lookupField(name) }.getOrNull()
    }

    /** 读实例字段；失败返回 null。 */
    fun get(target: Any?, name: String): Any? {
        val field = fieldOrNull(target, name) ?: run {
            Log.step("RobustReflection：没有字段 ${target?.javaClass?.simpleName}#$name")
            return null
        }
        return runCatching { field.get(target) }
            .onFailure { Log.step("RobustReflection：读 ${field.name} 失败 ${it.message}") }
            .getOrNull()
    }

    fun getString(target: Any?, name: String, default: String = ""): String =
        (get(target, name) as? String) ?: default

    fun getInt(target: Any?, name: String, default: Int = 0): Int =
        (get(target, name) as? Number)?.toInt() ?: default

    fun getBoolean(target: Any?, name: String, default: Boolean = false): Boolean =
        (get(target, name) as? Boolean) ?: default

    /** 写实例字段；返回是否写成功。 */
    fun set(target: Any?, name: String, value: Any?): Boolean {
        val field = fieldOrNull(target, name) ?: run {
            Log.step("RobustReflection：没有字段 ${target?.javaClass?.simpleName}#$name")
            return false
        }
        return runCatching {
            field.set(target, coerce(field.type, value))
            true
        }.onFailure {
            Log.step("RobustReflection：写 ${field.name} 失败 ${it.message}")
        }.getOrDefault(false)
    }

    /** 读静态字段；失败返回 null。 */
    fun staticField(owner: Class<*>?, name: String): Any? {
        if (owner == null) return null
        val field = owner.declaredFields.firstOrNull { it.name == name } ?: run {
            Log.step("RobustReflection：没有静态字段 ${owner.simpleName}#$name")
            return null
        }
        return runCatching {
            field.isAccessible = true
            field.get(null)
        }.onFailure { Log.step("RobustReflection：读静态字段 $name 失败 ${it.message}") }.getOrNull()
    }

    /** 调实例方法；失败返回 null。 */
    fun call(target: Any?, name: String, vararg args: Any?): Any? {
        if (target == null) return null
        return runCatching { target.callMethod(name, *args) }
            .onFailure { Log.step("RobustReflection：调 ${target.javaClass.simpleName}#$name 失败") }
            .getOrNull()
    }

    private fun coerce(type: Class<*>, value: Any?): Any? = when {
        value == null -> null
        type.isInstance(value) -> value
        type == Int::class.javaPrimitiveType || type == Integer::class.java ->
            (value as? Number)?.toInt()
        type == Long::class.javaPrimitiveType || type == java.lang.Long::class.java ->
            (value as? Number)?.toLong()
        type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java ->
            value as? Boolean ?: (value as? String)?.toBooleanStrictOrNull()
        type == String::class.java -> value.toString()
        else -> value
    }
}
