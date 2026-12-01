package me.kofua.qmhelper.host

import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.callMethodOrNull
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * 统一的安全反射层。
 *
 * 宿主里很多字段/方法「某些版本有、某些版本没有」，直接点号调用一抛异常就会把整条 hook 打断。
 * 这里把所有读写都包成「失败返回默认值 + 记一条 step 日志」，业务代码不再各自 try/catch。
 */
object RobustReflection {

    /** 取字段（含父类）；找不到返回 null。 */
    fun fieldOrNull(target: Any?, name: String): Field? {
        if (target == null || name.isEmpty()) return null
        var current: Class<*>? = target.javaClass
        while (current != null) {
            current.declaredFields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        return null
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
        return target.callMethodOrNull(name, *args)
            ?: run {
                Log.step("RobustReflection：调 ${target.javaClass.simpleName}#$name 失败")
                null
            }
    }

    /** 调静态方法；失败返回 null。 */
    fun callStatic(owner: Class<*>?, name: String, vararg args: Any?): Any? {
        if (owner == null) return null
        val method = owner.declaredMethods.firstOrNull {
            it.name == name && it.parameterCount == args.size &&
                Modifier.isStatic(it.modifiers)
        } ?: run {
            Log.step("RobustReflection：没有静态方法 ${owner.simpleName}#$name/${args.size}")
            return null
        }
        return runCatching {
            method.isAccessible = true
            method.invoke(null, *args)
        }.onFailure { Log.step("RobustReflection：调静态方法 $name 失败 ${it.message}") }.getOrNull()
    }

    /** 把常见类型差异抹平（Int/Long/String 之间互转）。 */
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

    /** 便捷：读字段再按类型取值。 */
    inline fun <reified T> typed(target: Any?, name: String): T? =
        get(target, name) as? T

    /** 兼容旧代码的读取入口（等价于 [get]）。 */
    fun objectField(target: Any?, name: String): Any? =
        target?.getObjectFieldOrNull(name)
}