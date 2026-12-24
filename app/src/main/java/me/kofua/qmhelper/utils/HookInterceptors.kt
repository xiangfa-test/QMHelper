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

    // args is a private copy. Compare only when a callback actually read it.
    private fun changedIndices(copy: Array<Any?>): List<Int> {
        val original = chain.args
        var changed: MutableList<Int>? = null
        for (i in copy.indices) if (copy[i] !== original[i]) {
            if (changed == null) changed = ArrayList()
            changed.add(i)
        }
        return changed ?: emptyList()
    }

    internal fun changedArguments() = argumentCopy?.let(::changedIndices) ?: emptyList()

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

internal fun beforeInterceptor(feature: String = HookReporter.installingFeature(), callback: HookCallback) = XposedInterface.Hooker { chain ->
    val call = HookCall(chain)
    if (!call.tryDispatch(feature, "before", callback)) return@Hooker chain.proceed()
    if (call.hasReplacement) call.result else call.proceed()
}

internal fun afterInterceptor(feature: String = HookReporter.installingFeature(), callback: HookCallback) = XposedInterface.Hooker { chain ->
    val original = chain.proceed()
    val call = HookCall(chain, original)
    if (call.tryDispatch(feature, "after", callback)) call.result else original
}

// Never retry the host or catch its exceptions. Discard tentative argument/result edits on callback failure.
private fun HookCall.tryDispatch(feature: String, phase: String, callback: HookCallback): Boolean = try {
    dispatch(feature, phase, callback)
    true
} catch (error: Throwable) {
    if (error is VirtualMachineError || error is ThreadDeath || error is java.util.concurrent.CancellationException) throw error
    CrashReport.recovered(feature, phase, error)
    false
}

private fun HookCall.dispatch(feature: String, phase: String, callback: HookCallback) {
    if (!ModuleDiagnostics.isRecording()) {
        callback(this)
        return
    }
    val started = SystemClock.elapsedRealtimeNanos()
    var failure: String? = null
    try {
        callback(this)
    } catch (error: Throwable) {
        failure = error.javaClass.name
        throw error
    } finally {
        val changed = changedArguments()
        val timing = (SystemClock.elapsedRealtimeNanos() - started) / 1000
        val outcome = failure ?: "ok"
        if (failure != null) ModuleDiagnostics.result("callback:${ModuleDiagnostics.target(executable)}", outcome, true)
        val resultChange = when {
            !hasReplacement -> "unchanged"
            phase == "before" -> "skipOriginal"
            else -> "replaced"
        }
        ModuleDiagnostics.hookEvent(
            "hookCallback", "$feature $phase callback ${ModuleDiagnostics.target(executable)}",
            if (changed.isEmpty() && !hasReplacement && failure == null) "argsChanged=[] result=unchanged outcome=ok"
            else "argsChanged=$changed result=$resultChange outcome=$outcome", failure != null, timing,
            hasReplacement, changed.isNotEmpty(),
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
    val feature = HookReporter.installingFeature()
    val startup = StartupDiagnostics.wrapHook(this, interceptor)
    val traced = XposedInterface.Hooker { chain ->
        if (phase != "updateEntry" && me.kofua.qmhelper.setting.HotfixGate.blocked) {
            return@Hooker chain.proceed()
        }
        if (!ModuleDiagnostics.isRecording()) {
            startup.intercept(chain)
        } else {
            val target = ModuleDiagnostics.target(executable)
            ModuleDiagnostics.hookEvent("hookCall", "$feature $phase enter $target", "enter", false, 0)
            val started = SystemClock.elapsedRealtimeNanos()
            var outcome = "ok"
            try {
                startup.intercept(chain)
            } catch (error: Throwable) {
                outcome = error.javaClass.name
                ModuleDiagnostics.incident("$feature $phase $target", "THROWN", error)
                ModuleDiagnostics.result("interceptor:$target", outcome, true)
                throw error
            } finally {
                ModuleDiagnostics.hookEvent(
                    "hookCall", "$feature $phase exit $target", "outcome=$outcome", outcome != "ok",
                    (SystemClock.elapsedRealtimeNanos() - started) / 1000,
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
    installInterceptor("before", beforeInterceptor(callback = callback))

fun Executable.hookAfter(callback: HookCallback): XposedInterface.HookHandle? =
    installInterceptor("after", afterInterceptor(callback = callback))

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
    installInterceptor("updateEntry", afterInterceptor(callback = callback))
