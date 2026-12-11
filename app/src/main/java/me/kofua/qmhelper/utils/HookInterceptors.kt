package me.kofua.qmhelper.utils

import io.github.libxposed.api.XposedInterface
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import java.lang.reflect.Executable

typealias HookCallback = (HookCall) -> Unit
typealias ResultReplacement = (HookCall) -> Any?

/** 业务回调读写本次调用，只有拦截器负责推进 libxposed 调用链。 */
class HookCall internal constructor(chain: XposedInterface.Chain, originalResult: Any? = null) {
    val executable: Executable = chain.executable
    val thisObject: Any? = chain.thisObject
    val args: Array<Any?> = chain.args.toTypedArray()

    internal var hasReplacement = false
        private set

    /** 前置赋值会结束调用链，后置赋值会替换结果。null 也是有效结果。 */
    var result: Any? = originalResult
        set(value) {
            field = value
            hasReplacement = true
        }
}

internal fun beforeInterceptor(callback: HookCallback) = XposedInterface.Hooker { chain ->
    val call = HookCall(chain)
    callback(call)
    if (call.hasReplacement) call.result else chain.proceed(call.args)
}

internal fun afterInterceptor(callback: HookCallback) = XposedInterface.Hooker { chain ->
    val call = HookCall(chain, chain.proceed())
    callback(call)
    call.result
}

private fun Executable.installInterceptor(interceptor: XposedInterface.Hooker): XposedInterface.HookHandle? {
    val module = HookEnv.module ?: run {
        Log.e("模块尚未挂载，无法拦截 ${declaringClass.name}#$name")
        return null
    }
    return runCatching {
        module.hook(this)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(StartupDiagnostics.wrapHook(this, interceptor))
            .also { HookReporter.noteInstalled() }
    }.onFailure {
        Log.e("安装 Hook 失败：${declaringClass.name}#$name")
        Log.e(it)
        HookReporter.noteMiss(HookStatus.EXCEPTION, "${declaringClass.name}#$name")
        HookReporter.noteException(it)
    }.getOrNull()
}

internal fun Executable.hookAround(interceptor: XposedInterface.Hooker): XposedInterface.HookHandle? =
    installInterceptor(interceptor)

fun Executable.hookBefore(callback: HookCallback): XposedInterface.HookHandle? =
    installInterceptor(beforeInterceptor(callback))

fun Executable.hookAfter(callback: HookCallback): XposedInterface.HookHandle? =
    installInterceptor(afterInterceptor(callback))

fun Executable.replace(replacement: ResultReplacement): XposedInterface.HookHandle? =
    hookBefore { it.result = replacement(it) }

fun Class<*>.hookBeforeMethod(
    method: String?,
    vararg args: Any?,
    hooker: HookCallback,
): XposedInterface.HookHandle? = runCatching {
    findMethodExactOrNull(this, method, *args)?.hookBefore(hooker)
}.onFailure { Log.e(it) }.getOrNull()

fun Class<*>.hookAfterMethod(
    method: String?,
    vararg args: Any?,
    hooker: HookCallback,
): XposedInterface.HookHandle? = runCatching {
    findMethodExactOrNull(this, method, *args)?.hookAfter(hooker)
}.onFailure { Log.e(it) }.getOrNull()

fun Class<*>.hookAfterConstructor(
    vararg args: Any?,
    hooker: HookCallback,
): XposedInterface.HookHandle? = runCatching {
    findConstructorOrNull(this, *args)?.hookAfter(hooker)
}.onFailure { Log.e(it) }.getOrNull()

fun Class<*>.hookBeforeAllConstructors(hooker: HookCallback): List<XposedInterface.HookHandle> =
    declaredConstructors.mapNotNull { it.hookBefore(hooker) }

fun Class<*>.hookAfterAllConstructors(hooker: HookCallback): List<XposedInterface.HookHandle> =
    declaredConstructors.mapNotNull { it.hookAfter(hooker) }

fun String.hookBeforeMethod(
    loader: ClassLoader,
    method: String?,
    vararg args: Any?,
    hooker: HookCallback,
): XposedInterface.HookHandle? = from(loader)?.hookBeforeMethod(method, *args, hooker = hooker)

fun String.hookAfterMethod(
    loader: ClassLoader,
    method: String?,
    vararg args: Any?,
    hooker: HookCallback,
): XposedInterface.HookHandle? = from(loader)?.hookAfterMethod(method, *args, hooker = hooker)
