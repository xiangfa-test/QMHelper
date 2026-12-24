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

// ---------------------------------------------------------------------------
// 查找：类
// ---------------------------------------------------------------------------

infix fun String.on(classLoader: ClassLoader?): Class<*> =
    Class.forName(this, false, classLoader)

/** 仅供存在回退路径的候选类探测使用，实际安装失败仍由调用方报告。 */
internal fun String.probeClass(loader: ClassLoader?): Class<*>? =
    HookReporter.probe { from(loader) }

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

/** 参数匹配：支持 `Class<*>` 或类名字符串。 */
private fun matchesParameter(paramType: Class<*>, spec: Any?): Boolean = when (spec) {
    is Class<*> -> spec == paramType
    is String -> paramType.name == spec || paramType.canonicalName == spec ||
            (spec == "int" && paramType == Int::class.javaPrimitiveType) ||
            (spec == "long" && paramType == Long::class.javaPrimitiveType) ||
            (spec == "boolean" && paramType == Boolean::class.javaPrimitiveType) ||
            (spec == "void" && paramType == Void.TYPE)
    else -> true
}

private fun java.lang.reflect.Executable.matchesSignature(specs: Array<out Any?>): Boolean {
    if (parameterCount != specs.size) return false
    val types = parameterTypes
    return types.indices.all { matchesParameter(types[it], specs[it]) }
}

fun findMethodExactOrNull(clazz: Class<*>, name: String?, vararg args: Any?): Method? {
    if (name == null) return null
    return clazz.lookupExactMethod(name, args) ?: run {
        HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, "${clazz.name}#$name(${args.joinToString(", ")})")
        null
    }
}

// Raw lookup: callers with a richer diagnostic anchor report their own miss.
internal fun Class<*>.lookupExactMethod(name: String, specs: Array<out Any?>): Method? {
    // 已知签名直接查询，避免枚举宿主类的所有方法。继承、通配和规范名仍由原逻辑匹配。
    val direct = runCatching {
        val types = Array<Class<*>>(specs.size) { index ->
            when (val spec = specs[index]) {
                is Class<*> -> spec
                "int" -> Integer.TYPE
                "long" -> java.lang.Long.TYPE
                "boolean" -> java.lang.Boolean.TYPE
                "float" -> java.lang.Float.TYPE
                "double" -> java.lang.Double.TYPE
                "byte" -> java.lang.Byte.TYPE
                "short" -> java.lang.Short.TYPE
                "char" -> Character.TYPE
                is String -> Class.forName(spec, false, classLoader)
                else -> return@runCatching null
            }
        }
        getDeclaredMethod(name, *types).apply { isAccessible = true }
    }.getOrNull()
    return direct ?: findMethod { it.name == name && it.matchesSignature(specs) }
}

@PublishedApi
internal fun findConstructorOrNull(clazz: Class<*>, vararg args: Any?): Constructor<*>? {
    val found = clazz.declaredConstructors.firstOrNull { c ->
        c.matchesSignature(args)
    }?.also { it.isAccessible = true }
    if (found == null) {
        HookReporter.noteMiss(
            HookStatus.METHOD_NOT_FOUND,
            "${clazz.name}#<init>(${args.joinToString(", ")})",
        )
    }
    return found
}

fun Class<*>.findField(field: String?): Field = findFieldInHierarchy(this, field)

fun Class<*>.findFieldOrNull(field: String?): Field? = runCatchingOrNull { findFieldInHierarchy(this, field) }

internal fun Class<*>.lookupField(name: String): Field? {
    var current: Class<*>? = this
    while (current != null) {
        current.declaredFields.firstOrNull { it.name == name }?.let {
            it.isAccessible = true
            return it
        }
        current = current.superclass
    }
    return null
}

private fun findFieldInHierarchy(clazz: Class<*>, name: String?): Field {
    requireNotNull(name) { "字段名不能为空" }
    clazz.lookupField(name)?.let { return it }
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

/** 按参数类型自动匹配构造器。 */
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
// 反射读写与调用
// ---------------------------------------------------------------------------

fun Any.getObjectField(field: String?): Any? {
    val target = findFieldInHierarchy(javaClass, field)
    val value = target.get(this)
    if (ModuleDiagnostics.isRecording()) {
        ModuleDiagnostics.event("fieldRead", "${target.declaringClass.name}#${target.name}")
    }
    return value
}

fun Any.getObjectFieldOrNull(field: String?): Any? = runCatchingOrNull { getObjectField(field) }

fun Any.getIntField(field: String?): Int = getObjectField(field) as Int

fun <T> T.setObjectField(field: String?, value: Any?): T = apply {
    findFieldInHierarchy(this!!.javaClass, field).writeModuleField(this, value)
}

private fun java.lang.reflect.Field.writeModuleField(target: Any?, value: Any?) {
    set(target, value)
    if (ModuleDiagnostics.isRecording()) {
        ModuleDiagnostics.event("fieldWrite", "${declaringClass.name}#$name type=${value?.javaClass?.name ?: "null"}")
    }
}

private fun findCompatibleMethod(clazz: Class<*>, name: String, args: Array<out Any?>, static: Boolean): Method? =
    clazz.findMethod { m ->
        m.name == name && Modifier.isStatic(m.modifiers) == static && m.parameterCount == args.size &&
            m.parameterTypes.withIndex().all { (i, type) -> isCompatible(type, args[i]) }
    }

internal fun invokeReflectively(receiver: Any?, method: Method, args: Array<out Any?>): Any? = try {
    if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("reflectCall", ModuleDiagnostics.target(method))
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

fun Any.getFirstFieldByExactType(type: Class<*>): Any? =
    javaClass.findFirstFieldByExactType(type).get(this)

inline fun <reified T : Any> Any.getFirstFieldByExactType(): T? =
    getFirstFieldByExactType(T::class.java) as? T

fun Any.getFirstFieldByExactTypeOrNull(type: Class<*>?): Any? =
    runCatchingOrNull { getFirstFieldByExactType(type!!) }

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
