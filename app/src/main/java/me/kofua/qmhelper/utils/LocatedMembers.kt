@file:Suppress("UNUSED", "UNCHECKED_CAST")

package me.kofua.qmhelper.utils

import me.kofua.qmhelper.data.Field
import me.kofua.qmhelper.data.Method

/** 按已解析的宿主成员描述读写或调用对象。 */
fun Any.getObjectField(field: Field): Any? = getObjectField(field.name)

fun Any.getObjectFieldOrNull(field: Field): Any? = runCatchingOrNull { getObjectField(field) }

fun Any.getIntField(field: Field): Int = getIntField(field.name)

fun <T> T.setObjectField(field: Field, value: Any?): T = setObjectField(field.name, value)

// ---------------------------------------------------------------------------
// Method 重载
// ---------------------------------------------------------------------------

fun Any.callMethod(method: Method, vararg args: Any?): Any? = callMethod(method.name, *args)

fun Any.callMethodOrNull(method: Method, vararg args: Any?): Any? = runCatchingOrNull {
    callMethod(method, *args)
}

fun <T> Any.callMethodAs(method: Method, vararg args: Any?): T = callMethod(method, *args) as T

fun <T> Any.callMethodOrNullAs(method: Method, vararg args: Any?): T? =
    runCatchingOrNull { callMethod(method, *args) as T }

fun Class<*>.callStaticMethod(method: Method, vararg args: Any?): Any? = callStaticMethod(method.name, *args)

fun Class<*>.callStaticMethodOrNull(method: Method, vararg args: Any?): Any? =
    runCatchingOrNull { callStaticMethod(method, *args) }

fun <T> Class<*>.callStaticMethodAs(method: Method, vararg args: Any?): T =
    callStaticMethod(method, *args) as T

fun <T> Class<*>.callStaticMethodOrNullAs(method: Method, vararg args: Any?): T? =
    runCatchingOrNull { callStaticMethod(method, *args) as T }

// ---------------------------------------------------------------------------
// 静态字段重载
// ---------------------------------------------------------------------------

fun Class<*>.getStaticObjectField(field: Field): Any? = getStaticObjectField(field.name)

fun Class<*>.getStaticObjectFieldOrNull(field: Field): Any? =
    runCatchingOrNull { getStaticObjectField(field) }
