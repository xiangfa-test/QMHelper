package me.kofua.qmhelper.utils

import android.os.SystemClock
import io.github.libxposed.api.XposedInterface
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import java.lang.reflect.Executable

typealias HookCallback = (HookCall) -> Unit
typealias ResultReplacement = (HookCall) -> Any?

/** 业务回调读写本次调用，只有拦截器负责推进 libxposed 调用链。 */
class HookCall internal constructor(private val chain: XposedInterface.Chain, originalResult: Any? = null) {
    val executable: Executable = chain.executable
    val thisObject: Any? = chain.thisObject
    private var argumentCopy: Array<Any?>? = null
    val args: Array<Any?>
        get() = argumentCopy ?: chain.args.toTypedArray().also { argumentCopy = it }

    internal fun proceed(): Any? {
        val edited = argumentCopy ?: return chain.proceed()
        return chain.proceed(edited)
    }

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
    call.dispatch("before", callback)
    if (call.hasReplacement) call.result else call.proceed()
}

internal fun afterInterceptor(callback: HookCallback) = XposedInterface.Hooker { chain ->
    val call = HookCall(chain, chain.proceed())
    call.dispatch("after", callback)
    call.result
}

private fun HookCall.dispatch(phase: String, callback: HookCallback) {
    if (!ModuleDiagnostics.isRecording()) {
        callback(this)
        return
    }
    val initial = args.copyOf()
    val started = SystemClock.elapsedRealtimeNanos()
    var failure: String? = null
    try {
        callback(this)
    } catch (error: Throwable) {
        failure = error.javaClass.name
        throw error
    } finally {
        val changed = args.indices.filter { args[it] !== initial[it] }
        val timing = (SystemClock.elapsedRealtimeNanos() - started) / 1000
        val outcome = failure ?: "ok"
        if (failure != null) ModuleDiagnostics.result("callback:${ModuleDiagnostics.target(executable)}", outcome, true)
        val resultChange = when {
            !hasReplacement -> "unchanged"
            phase == "before" -> "skipOriginal"
            else -> "replaced"
        }
        ModuleDiagnostics.event(
            "hookCallback",
            "$phase ${ModuleDiagnostics.target(executable)} argsChanged=$changed result=$resultChange " +
                "durationUs=$timing outcome=$outcome",
        )
    }
}

private fun Executable.installInterceptor(
    phase: String,
    interceptor: XposedInterface.Hooker,
): XposedInterface.HookHandle? {
    val module = HookEnv.module ?: run {
        Log.e("模块尚未挂载，无法拦截 ${declaringClass.name}#$name")
        return null
    }
    val executable = this
    val startup = StartupDiagnostics.wrapHook(this, interceptor)
    val traced = XposedInterface.Hooker { chain ->
        if (phase != "updateEntry" && me.kofua.qmhelper.setting.HotfixGate.blocked) {
            return@Hooker chain.proceed()
        }
        if (!ModuleDiagnostics.isRecording()) {
            startup.intercept(chain)
        } else {
            val target = ModuleDiagnostics.target(executable)
            ModuleDiagnostics.event("hookCall", "$phase enter $target")
            val started = SystemClock.elapsedRealtimeNanos()
            var outcome = "ok"
            try {
                startup.intercept(chain)
            } catch (error: Throwable) {
                outcome = error.javaClass.name
                ModuleDiagnostics.result("interceptor:$target", outcome, true)
                throw error
            } finally {
                ModuleDiagnostics.event(
                    "hookCall",
                    "$phase exit $target durationUs=${(SystemClock.elapsedRealtimeNanos() - started) / 1000} outcome=$outcome",
                )
            }
        }
    }
    return runCatching {
        module.hook(this)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(traced)
            .also {
                HookReporter.noteInstalled()
                if (ModuleDiagnostics.isRecording()) {
                    ModuleDiagnostics.event("hookInstall", "$phase ${ModuleDiagnostics.target(this)} status=ok")
                }
            }
    }.onFailure {
        if (ModuleDiagnostics.isRecording()) {
            ModuleDiagnostics.event(
                "hookInstall", "$phase ${ModuleDiagnostics.target(this)} error=${it.javaClass.name}",
            )
        }
        Log.e("安装 Hook 失败：${declaringClass.name}#$name")
        Log.e(it)
        HookReporter.noteMiss(HookStatus.EXCEPTION, "${declaringClass.name}#$name")
        HookReporter.noteException(it)
    }.getOrNull()
}

internal fun Executable.hookAround(interceptor: XposedInterface.Hooker): XposedInterface.HookHandle? =
    installInterceptor("around", interceptor)

fun Executable.hookBefore(callback: HookCallback): XposedInterface.HookHandle? =
    installInterceptor("before", beforeInterceptor(callback))

fun Executable.hookAfter(callback: HookCallback): XposedInterface.HookHandle? =
    installInterceptor("after", afterInterceptor(callback))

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

internal fun Executable.hookUpdateEntry(callback: HookCallback) =
    installInterceptor("updateEntry", afterInterceptor(callback))
