@file:Suppress("UNUSED", "UNCHECKED_CAST")

package me.kofua.qmhelper.utils

import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Enumeration

// ---------------------------------------------------------------------------
// 查找：类
// ---------------------------------------------------------------------------

infix fun String.on(classLoader: ClassLoader?): Class<*> =
    Class.forName(this, false, classLoader)

infix fun String.from(classLoader: ClassLoader?): Class<*>? =
    runCatchingOrNull { Class.forName(this, false, classLoader) }
        ?: run {
            HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, this)
            null
        }

fun Class<*>.findMethod(deep: Boolean = false, condition: (Method) -> Boolean): Method? {
    var c: Class<*>? = this
    while (c != null) {
        (c.declaredMethods.find(condition) ?: if (deep) c.interfaces
            .flatMap { it.declaredMethods.toList() }
            .find(condition) else null)?.also {
            it.isAccessible = true
            return it
        } ?: run { c = c?.superclass }
    }
    return null
}

@PublishedApi
internal fun Class<*>.methodsNamed(name: String?): List<Method> {
    if (name == null) return emptyList()
    val found = LinkedHashMap<String, Method>()
    var current: Class<*>? = this
    while (current != null && current != Any::class.java) {
        for (method in current.declaredMethods) {
            if (method.name != name) continue
            val key = method.name + method.parameterTypes.joinToString(",", "(", ")") { it.name }
            if (found.containsKey(key)) continue
            method.isAccessible = true
            found[key] = method
        }
        current = current.superclass
    }
    return found.values.toList()
}

/**
 * 参数匹配：既支持 `Class<*>`，也支持类名字符串（`"int"`、`"[B"`、`"java.lang.String"`），
 * 这正是老 `XposedHelpers.findAndHookMethod` 的行为。
 */
private fun matchesParameter(paramType: Class<*>, spec: Any?): Boolean = when (spec) {
    is Class<*> -> spec == paramType
    is String -> paramType.name == spec || paramType.canonicalName == spec ||
            (spec == "int" && paramType == Int::class.javaPrimitiveType) ||
            (spec == "long" && paramType == Long::class.javaPrimitiveType) ||
            (spec == "boolean" && paramType == Boolean::class.javaPrimitiveType) ||
            (spec == "void" && paramType == Void.TYPE)
    else -> true
}

fun findMethodExactOrNull(clazz: Class<*>, name: String?, vararg args: Any?): Method? {
    if (name == null) return null
    val specs = args.toList()
    var current: Class<*>? = clazz
    while (current != null) {
        current.declaredMethods.firstOrNull { m ->
            m.name == name && m.parameterCount == specs.size &&
                    m.parameterTypes.indices.all { matchesParameter(m.parameterTypes[it], specs[it]) }
        }?.let { return it.also { m -> m.isAccessible = true } }
        current = current.superclass
    }
    HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "${clazz.name}#$name(${specs.joinToString(", ")})")
    return null
}

@PublishedApi
internal fun findConstructorOrNull(clazz: Class<*>, vararg args: Any?): Constructor<*>? {
    val specs = args.toList()
    val found = clazz.declaredConstructors.firstOrNull { c ->
        c.parameterCount == specs.size &&
                c.parameterTypes.indices.all { matchesParameter(c.parameterTypes[it], specs[it]) }
    }?.also { it.isAccessible = true }
    if (found == null) {
        HookReporter.noteMiss(
            HookStatus.METHOD_NOT_FOUND,
            "${clazz.name}#<init>(${specs.joinToString(", ")})",
        )
    }
    return found
}

fun Class<*>.findField(field: String?): Field = findFieldInHierarchy(this, field)

fun Class<*>.findFieldOrNull(field: String?): Field? = runCatchingOrNull { findFieldInHierarchy(this, field) }

private fun findFieldInHierarchy(clazz: Class<*>, name: String?): Field {
    requireNotNull(name) { "字段名不能为空" }
    var current: Class<*>? = clazz
    while (current != null) {
        current.declaredFields.firstOrNull { it.name == name }?.let {
            it.isAccessible = true
            return it
        }
        current = current.superclass
    }
    HookReporter.noteMiss(HookStatus.FIELD_NOT_FOUND, "${clazz.name}#$name")
    throw NoSuchFieldError("${clazz.name}#$name")
}

fun Class<*>.findFirstFieldByExactType(type: Class<*>): Field {
    var current: Class<*>? = this
    while (current != null) {
        current.declaredFields.firstOrNull { it.type == type }?.let {
            it.isAccessible = true
            return it
        }
        current = current.superclass
    }
    throw NoSuchFieldError("$name: 没有类型为 ${type.name} 的字段")
}

fun Class<*>.findFirstFieldByExactTypeOrNull(type: Class<*>?): Field? =
    runCatchingOrNull { findFirstFieldByExactType(type!!) }

inline fun <reified T> Class<*>.findFieldByExactType(): Field? =
    findFirstFieldByExactTypeOrNull(T::class.java)

fun Class<*>.findFieldByExactType(type: Class<*>): Field? = findFirstFieldByExactTypeOrNull(type)

/** 老 API 的 `Class.newInstance(clazz, *args)`：按参数类型自动挑构造器。 */
fun Class<*>.new(vararg args: Any?): Any = newInstance(arrayOf(), *args)

/** 显式指定构造器参数类型创建实例。 */
fun Class<*>.new(parameterTypes: Array<Class<*>>, vararg args: Any?): Any =
    newInstance(parameterTypes, *args)

fun Class<*>.newInstance(vararg args: Any?): Any = newInstance(arrayOf(), *args)

fun Class<*>.newInstance(parameterTypes: Array<Class<*>>, vararg args: Any?): Any {
    val constructor = if (parameterTypes.isNotEmpty())
        getDeclaredConstructor(*parameterTypes)
    else declaredConstructors.firstOrNull {
        it.parameterCount == args.size &&
                it.parameterTypes.indices.all { i -> isCompatible(it.parameterTypes[i], args[i]) }
    } ?: declaredConstructors.firstOrNull { it.parameterCount == args.size }
    ?: throw NoSuchMethodError("$name: 没有 ${args.size} 个参数的构造器")
    constructor.isAccessible = true
    return try {
        constructor.newInstance(*args) as Any
    } catch (e: InvocationTargetException) {
        throw e.targetException ?: e
    }
}

private fun isCompatible(type: Class<*>, value: Any?): Boolean = when {
    value == null -> !type.isPrimitive
    type.isPrimitive -> when (type) {
        java.lang.Boolean.TYPE -> value is Boolean
        java.lang.Byte.TYPE -> value is Byte
        java.lang.Character.TYPE -> value is Char
        java.lang.Short.TYPE -> value is Short
        Integer.TYPE -> value is Int
        java.lang.Long.TYPE -> value is Long
        java.lang.Float.TYPE -> value is Float
        java.lang.Double.TYPE -> value is Double
        else -> false
    }
    else -> type.isInstance(value)
}

// ---------------------------------------------------------------------------
// 反射工具（老 XposedHelpers 的等价物）
// ---------------------------------------------------------------------------

fun Any.getObjectField(field: String?): Any? = findFieldInHierarchy(javaClass, field).get(this)

fun Any.getObjectFieldOrNull(field: String?): Any? = runCatchingOrNull { getObjectField(field) }

fun <T> Any.getObjectFieldAs(field: String?): T = getObjectField(field) as T

fun <T> Any.getObjectFieldOrNullAs(field: String?): T? = runCatchingOrNull { getObjectField(field) as T }

fun Any.getIntField(field: String?): Int = getObjectField(field) as Int

fun Any.getIntFieldOrNull(field: String?): Int? = runCatchingOrNull { getIntField(field) }

fun Any.getLongField(field: String?): Long = getObjectField(field) as Long

fun Any.getLongFieldOrNull(field: String?): Long? = runCatchingOrNull { getLongField(field) }

fun Any.getBooleanField(field: String?): Boolean = getObjectField(field) as Boolean

fun Any.getBooleanFieldOrNull(field: String?): Boolean? = runCatchingOrNull { getBooleanField(field) }

fun <T> T.setIntField(field: String?, value: Int): T = apply {
    findFieldInHierarchy(this!!.javaClass, field).set(this, value)
}

fun <T> T.setLongField(field: String?, value: Long): T = apply {
    findFieldInHierarchy(this!!.javaClass, field).set(this, value)
}

fun <T> T.setObjectField(field: String?, value: Any?): T = apply {
    findFieldInHierarchy(this!!.javaClass, field).set(this, value)
}

fun <T> T.setBooleanField(field: String?, value: Boolean): T = apply {
    findFieldInHierarchy(this!!.javaClass, field).set(this, value)
}

private fun findCompatibleMethod(clazz: Class<*>, name: String, args: Array<out Any?>, static: Boolean): Method? {
    var current: Class<*>? = clazz
    while (current != null) {
        current.declaredMethods.firstOrNull { m ->
            m.name == name &&
                    Modifier.isStatic(m.modifiers) == static &&
                    m.parameterCount == args.size &&
                    m.parameterTypes.indices.all { isCompatible(m.parameterTypes[it], args[it]) }
        }?.let { return it.also { m -> m.isAccessible = true } }
        current = current.superclass
    }
    return null
}

private fun invokeReflectively(receiver: Any?, method: Method, args: Array<out Any?>): Any? = try {
    method.invoke(receiver, *args)
} catch (e: InvocationTargetException) {
    throw e.targetException ?: e
}

fun Any.callMethod(methodName: String?, vararg args: Any?): Any? {
    requireNotNull(methodName) { "方法名不能为空" }
    val method = findCompatibleMethod(javaClass, methodName, args, static = false)
        ?: throw NoSuchMethodError("${javaClass.name}#$methodName")
    return invokeReflectively(this, method, args)
}

fun Any.callMethodOrNull(methodName: String?, vararg args: Any?): Any? =
    runCatchingOrNull { callMethod(methodName, *args) }

fun <T> Any.callMethodAs(methodName: String?, vararg args: Any?): T =
    callMethod(methodName, *args) as T

fun <T> Any.callMethodOrNullAs(methodName: String?, vararg args: Any?): T? =
    runCatchingOrNull { callMethod(methodName, *args) as T }

fun Any.callMethod(methodName: String?, parameterTypes: Array<Class<*>>, vararg args: Any?): Any? {
    requireNotNull(methodName) { "方法名不能为空" }
    val method = javaClass.getDeclaredMethod(methodName, *parameterTypes).apply { isAccessible = true }
    return invokeReflectively(this, method, args)
}

fun Any.callMethodOrNull(methodName: String?, parameterTypes: Array<Class<*>>, vararg args: Any?): Any? =
    runCatchingOrNull { callMethod(methodName, parameterTypes, *args) }

fun Class<*>.callStaticMethod(methodName: String?, vararg args: Any?): Any? {
    requireNotNull(methodName) { "方法名不能为空" }
    val method = findCompatibleMethod(this, methodName, args, static = true)
        ?: throw NoSuchMethodError("$name#$methodName")
    return invokeReflectively(null, method, args)
}

fun Class<*>.callStaticMethodOrNull(methodName: String?, vararg args: Any?): Any? =
    runCatchingOrNull { callStaticMethod(methodName, *args) }

fun <T> Class<*>.callStaticMethodAs(methodName: String?, vararg args: Any?): T =
    callStaticMethod(methodName, *args) as T

fun <T> Class<*>.callStaticMethodOrNullAs(methodName: String?, vararg args: Any?): T? =
    runCatchingOrNull { callStaticMethod(methodName, *args) as T }

fun Class<*>.callStaticMethod(methodName: String?, parameterTypes: Array<Class<*>>, vararg args: Any?): Any? {
    requireNotNull(methodName) { "方法名不能为空" }
    val method = getDeclaredMethod(methodName, *parameterTypes).apply { isAccessible = true }
    return invokeReflectively(null, method, args)
}

fun Class<*>.callStaticMethodOrNull(
    methodName: String?,
    parameterTypes: Array<Class<*>>,
    vararg args: Any?,
): Any? = runCatchingOrNull { callStaticMethod(methodName, parameterTypes, *args) }

fun Class<*>.getStaticObjectField(field: String?): Any? = findFieldInHierarchy(this, field).get(null)

fun Class<*>.getStaticObjectFieldOrNull(field: String?): Any? =
    runCatchingOrNull { getStaticObjectField(field) }

fun <T> Class<*>.getStaticObjectFieldAs(field: String?): T = getStaticObjectField(field) as T

fun <T> Class<*>.getStaticObjectFieldOrNullAs(field: String?): T? =
    runCatchingOrNull { getStaticObjectField(field) as T }

fun Class<*>.setStaticObjectField(field: String?, obj: Any?) = apply {
    findFieldInHierarchy(this, field).set(null, obj)
}

fun Class<*>.setStaticObjectFieldIfExist(field: String?, obj: Any?) = apply {
    runCatching { findFieldInHierarchy(this, field).set(null, obj) }
}

fun Any.getFirstFieldByExactType(type: Class<*>): Any? =
    javaClass.findFirstFieldByExactType(type).get(this)

fun <T> Any.getFirstFieldByExactTypeAs(type: Class<*>): T? =
    getFirstFieldByExactType(type) as? T

inline fun <reified T : Any> Any.getFirstFieldByExactType(): T? =
    getFirstFieldByExactType(T::class.java) as? T

fun Any.getFirstFieldByExactTypeOrNull(type: Class<*>?): Any? =
    runCatchingOrNull { getFirstFieldByExactType(type!!) }

fun <T> Any.getFirstFieldByExactTypeOrNullAs(type: Class<*>?): T? =
    getFirstFieldByExactTypeOrNull(type) as? T

inline fun <reified T> Any.getFirstFieldByExactTypeOrNull(): T? =
    getFirstFieldByExactTypeOrNull(T::class.java) as? T

// ---------------------------------------------------------------------------
// classloader 相关
// ---------------------------------------------------------------------------

inline fun ClassLoader.findDexClassLoader(
    crossinline delegator: (dalvik.system.BaseDexClassLoader) -> dalvik.system.BaseDexClassLoader =
        { x -> x },
): dalvik.system.BaseDexClassLoader? {
    var classLoader = this
    while (classLoader !is dalvik.system.BaseDexClassLoader) {
        if (classLoader.parent != null) classLoader = classLoader.parent!!
        else return null
    }
    return delegator(classLoader as dalvik.system.BaseDexClassLoader)
}

inline fun ClassLoader.allClassesList(
    crossinline delegator: (dalvik.system.BaseDexClassLoader) -> dalvik.system.BaseDexClassLoader =
        { x -> x },
): List<String> = runCatchingOrNull {
    findDexClassLoader(delegator)?.getObjectField("pathList")
        ?.getObjectFieldAs<Array<Any>>("dexElements")
        ?.flatMap { element ->
            element.getObjectField("dexFile")
                ?.callMethodAs<Enumeration<String>>("entries")
                ?.toList().orEmpty()
        }.orEmpty()
}.orEmpty()

// ---------------------------------------------------------------------------
// 修饰符便捷判断
// ---------------------------------------------------------------------------

val Member.isStatic: Boolean inline get() = Modifier.isStatic(modifiers)
val Member.isFinal: Boolean inline get() = Modifier.isFinal(modifiers)
val Member.isPublic: Boolean inline get() = Modifier.isPublic(modifiers)
val Member.isNotStatic: Boolean inline get() = !isStatic
val Member.isAbstract: Boolean inline get() = Modifier.isAbstract(modifiers)
val Member.isPrivate: Boolean inline get() = Modifier.isPrivate(modifiers)
val Class<*>.isAbstract: Boolean inline get() = !isPrimitive && Modifier.isAbstract(modifiers)
