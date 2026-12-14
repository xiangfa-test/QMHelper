package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.utils.findMethodExactOrNull
import me.kofua.qmhelper.utils.hookAfterConstructor
import me.kofua.qmhelper.utils.HookCallback
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ResultReplacement
import me.kofua.qmhelper.utils.hookBeforeAllConstructors
import me.kofua.qmhelper.utils.hookBefore
import me.kofua.qmhelper.utils.hookAfter
import me.kofua.qmhelper.utils.replace
import java.lang.reflect.Method

/**
 * 业务功能能看到的宿主能力。
 *
 * 业务代码只跟「locator + hook 动作」打交道，不直接写宿主类名，也不直接 try/catch：
 * 定位失败会被记成 TARGET/METHOD_NOT_FOUND，安装动作失败会记成 EXCEPTION。
 */
class HostApi(val classLoader: ClassLoader?) {

    val locator = HostLocator(classLoader)

    fun clazz(locator: ClassLocator): Class<*>? = this.locator.clazz(locator)

    fun method(locator: MethodLocator): Method? = this.locator.method(locator)

    fun featureMethod(
        target: FeatureMethod,
        methods: Map<FeatureMethod, LocatedHostMethod> = hookInfo.featureMethods,
    ): Method? {
        val spec = methods[target] ?: return null
        return method(MethodLocator(spec.owner, spec.name, spec.parameters))
    }

    fun hookBefore(locator: MethodLocator, hooker: HookCallback): Boolean =
        install(method(locator), "hookBefore", locator) { it.hookBefore(hooker) != null }

    fun hookAfter(locator: MethodLocator, hooker: HookCallback): Boolean =
        install(method(locator), "hookAfter", locator) { it.hookAfter(hooker) != null }

    fun replace(locator: MethodLocator, replacer: ResultReplacement): Boolean =
        install(method(locator), "replace", locator) { it.replace(replacer) != null }

    // HookInterceptors reports installation failures. Keep setup errors local to this method.
    private inline fun install(
        method: Method?, action: String, locator: MethodLocator? = null, run: (Method) -> Boolean,
    ): Boolean {
        if (method == null) return false
        return runCatching { run(method) }
            .onFailure { Log.w("HostApi：$action ${locator?.describe() ?: method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    fun hookBefore(method: Method?, hooker: HookCallback): Boolean =
        install(method, "hookBefore") { it.hookBefore(hooker) != null }

    fun hookAfter(method: Method?, hooker: HookCallback): Boolean =
        install(method, "hookAfter") { it.hookAfter(hooker) != null }

    fun replace(method: Method?, replacer: ResultReplacement): Boolean =
        install(method, "replace") { it.replace(replacer) != null }

    fun hookAllConstructors(locator: ClassLocator, hooker: HookCallback): Int {
        val owner = clazz(locator) ?: return 0
        return runCatching { owner.hookBeforeAllConstructors(hooker).size }
            .onFailure { Log.w("HostApi：hookAllConstructors ${locator.anchor} 失败 ${it.message}") }
            .getOrDefault(0)
    }

    fun hookAfterConstructor(owner: Class<*>?, paramTypes: Array<out Any?>, hooker: HookCallback): Boolean =
        owner?.hookAfterConstructor(*paramTypes, hooker = hooker) != null

    fun methodOf(owner: Class<*>?, spec: me.kofua.qmhelper.data.Method): Method? =
        owner?.let { findMethodExactOrNull(it, spec.name, *spec.paramTypes) }
}
