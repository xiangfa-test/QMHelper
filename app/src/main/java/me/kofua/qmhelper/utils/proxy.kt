package me.kofua.qmhelper.utils

import android.content.Context
import com.android.dx.stock.ProxyBuilder
import me.kofua.qmhelper.classLoader
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method

/** dexmaker 动态子类，用于宿主设置页的原生 UI 框架（`settings.base.*`）。 */
fun Class<*>.proxy(
    vararg onlyMethods: String,
    markerInterface: Class<*>? = null,
): Class<*> = ProxyBuilder.forClass(this)
    .parentClassLoader(classLoader)
    .dexCache(currentContext.getDir("qmhelper_dx", Context.MODE_PRIVATE))
    .apply {
        markerInterface?.let { implementing(it) }
        if (onlyMethods.isNotEmpty())
            onlyMethods(onlyMethods.map { m ->
                this@proxy.findMethod(deep = true) { it.name == m }
            }.toTypedArray())
    }.buildProxyClass()

fun Any.invocationHandler(handler: InvocationHandler) =
    ProxyBuilder.setInvocationHandler(this, handler)

fun Any.callSuper(m: Method, vararg args: Any?): Any? = ProxyBuilder.callSuper(this, m, *args)
