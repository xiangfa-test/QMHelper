@file:Suppress("UNUSED", "UNCHECKED_CAST")

package me.kofua.qmhelper.utils

import io.github.libxposed.api.XposedInterface
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import java.lang.reflect.Executable
import java.lang.reflect.Member

/**
 * 现代（libxposed API 102）上的兼容层。
 *
 * 老模块写的是 `de.robv.android.xposed` 那套：`XC_MethodHook` + `XposedHelpers` +
 * `XposedBridge`。API 101/102 把整套换成了"链式拦截"模型：
 *
 * ```kotlin
 * module.hook(method)
 *     .setExceptionMode(PROTECTIVE)
 *     .intercept { chain ->           // 取代 before / after 两个回调
 *         val args = chain.args       // 只读 List
 *         chain.proceed(newArgs)      // 继续（也就是调用原方法）
 *         // 直接 return 一个值 = 跳过原方法
 *     }
 * ```
 *
 * 为了让上游（zjns/QMHelper）那 1 万多行 hook 代码一行不改地继续跑，这个文件把老 DSL
 * 原样重建了一遍，底下全部走新 API：
 *
 *  - [MethodHookParam] —— 老 `XC_MethodHook.MethodHookParam` 的等价物：
 *    `args` 可改、`result` 可读可写、`thisObject` / `method` 都在。
 *  - `hookBefore` / `hookAfter` / `replace` —— 老语义：before 里给 `result` 赋值就跳过原方法；
 *    after 里给 `result` 赋值就替换返回值。
 *  - `hookAllMethods` / `hookAllConstructors` —— 同名方法/构造器全挂。
 *  - 成员查找与调用由 Reflection.kt 提供。
 *
 * 关键差异（踩过）：
 *  1. 新 API 的 `chain.args` 是**只读 List**，要改参数得 `proceed(改好的数组)`。
 *     所以 [MethodHookParam.args] 是一份可变拷贝，拦截时把它传回 `proceed`。
 *  2. 新 API 里 hook 抛异常默认会**穿透**到宿主（DEFAULT）。这里统一设成 PROTECTIVE：
 *     模块自己的 bug 只记日志、放行原调用，绝不让 Q音 崩。
 *  3. `XposedInterface.PRIORITY_*` 是 int 常量（不再是老 API 的 `XC_MethodHook.PRIORITY_*`）。
 */

// ---------------------------------------------------------------------------
// hook 参数
// ---------------------------------------------------------------------------

typealias Replacer = (param: MethodHookParam) -> Any?
typealias Hooker = (param: MethodHookParam) -> Unit

/**
 * 装一条 hook。
 *
 * [before] 决定 hooker 跑在原方法之前还是之后；两条路都是同一条链，所以 before / after
 * 可以共存（上游很多地方就是同一个方法既挂 before 又挂 after）。
 */
@PublishedApi
internal fun installHook(
    member: Member,
    before: Boolean,
    priority: Int = XposedInterface.PRIORITY_DEFAULT,
    hooker: (MethodHookParam) -> Unit,
): XposedInterface.HookHandle? {
    if (member !is Executable) {
        Log.e("不是可 hook 的可执行体: $member")
        HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, member.toString())
        return null
    }
    val module = HookEnv.module ?: run {
        Log.e("XposedModule 尚未挂载，忽略 hook ${member.declaringClass?.name}#${member.name}")
        return null
    }
    return try {
        val handle = module.hook(member)
            .setPriority(priority)
            // PROTECTIVE：hooker 抛异常时只记录并放行原调用，绝不让宿主崩。
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val param = MethodHookParam(chain, before)
                    return if (before) {
                        hooker(param)
                        when {
                            param.isOverridden -> param.result
                            param.hasProceeded() -> param.proceededResult
                            else -> chain.proceed(param.args)
                        }
                    } else {
                        val original = chain.proceed(param.args)
                        param.seedResult(original)
                        hooker(param)
                        if (param.isOverridden) param.result else original
                    }
                }
            })
        HookReporter.noteInstalled()
        handle
    } catch (t: Throwable) {
        Log.e("hook ${member.declaringClass?.name}#${member.name} 失败")
        Log.e(t)
        HookReporter.noteMiss(HookStatus.EXCEPTION, "${member.declaringClass?.name}#${member.name}")
        HookReporter.noteException(t)
        null
    }
}

inline fun MethodHookParam.callHooker(crossinline hooker: Hooker) = try {
    hooker(this)
} catch (t: Throwable) {
    Log.e("Error occurred calling hooker on ${method}")
    Log.e(t)
}

inline fun MethodHookParam.callReplacer(crossinline replacer: Replacer) = try {
    replacer(this)
} catch (t: Throwable) {
    Log.e("Error occurred calling replacer on ${method}")
    Log.e(t)
    null
}

/** 直接在成员上装一条 hook（[callback] 自己决定干什么）。 */
fun Member.hook(callback: (MethodHookParam) -> Unit): XposedInterface.HookHandle? =
    installHook(this, before = true, hooker = callback)

inline fun Member.replace(crossinline replacer: Replacer): XposedInterface.HookHandle? =
    installHook(this, before = true) { param -> param.result = param.callReplacer(replacer) }

inline fun Member.hookAfter(crossinline hooker: Hooker): XposedInterface.HookHandle? =
    installHook(this, before = false) { param -> param.callHooker(hooker) }

inline fun Member.hookBefore(crossinline hooker: Hooker): XposedInterface.HookHandle? =
    installHook(this, before = true) { param -> param.callHooker(hooker) }

// ---------------------------------------------------------------------------
// 按类 / 方法名装 hook
// ---------------------------------------------------------------------------

/**
 * 找方法并按老 API 的参数写法匹配：`hookBeforeMethod("foo", Int::class.java, String::class.java)`，
 * 也接受**类名字符串**（`"int"` / `"java.lang.String"`），因为混淆后的代码里经常只有名字。
 */
fun Class<*>.hookMethod(method: String?, vararg args: Any?): XposedInterface.HookHandle? =
    try {
        findMethodExactOrNull(this, method, *args)?.let { installHook(it, before = true) {} }
    } catch (t: Throwable) {
        Log.e(t)
        null
    }

inline fun Class<*>.hookBeforeMethod(
    method: String?,
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    findMethodExactOrNull(this, method, *args)?.hookBefore(hooker)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun Class<*>.hookAfterMethod(
    method: String?,
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    findMethodExactOrNull(this, method, *args)?.hookAfter(hooker)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun Class<*>.hookAfterMethodWithPriority(
    method: String?,
    priority: Int,
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    findMethodExactOrNull(this, method, *args)
        ?.let { installHook(it, before = false, priority = priority) { p -> p.callHooker(hooker) } }
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun Class<*>.replaceMethod(
    method: String?,
    vararg args: Any?,
    crossinline replacer: Replacer,
): XposedInterface.HookHandle? = try {
    findMethodExactOrNull(this, method, *args)
        ?.let { installHook(it, before = true) { p -> p.result = p.callReplacer(replacer) } }
} catch (t: Throwable) {
    Log.e(t)
    null
}

fun Class<*>.hookAllMethods(
    methodName: String?,
    hooker: (MethodHookParam) -> Unit,
): List<XposedInterface.HookHandle?> =
    try {
        methodsNamed(methodName).map { installHook(it, before = true, hooker = hooker) }
    } catch (t: Throwable) {
        Log.e(t)
        emptyList()
    }

inline fun Class<*>.hookBeforeAllMethods(
    methodName: String?,
    crossinline hooker: Hooker,
): List<XposedInterface.HookHandle?> = hookAllMethods(methodName) { p -> p.callHooker(hooker) }

inline fun Class<*>.hookAfterAllMethods(
    methodName: String?,
    crossinline hooker: Hooker,
): List<XposedInterface.HookHandle?> = try {
    methodsNamed(methodName).map { installHook(it, before = false) { p -> p.callHooker(hooker) } }
} catch (t: Throwable) {
    Log.e(t)
    emptyList()
}

inline fun Class<*>.replaceAllMethods(
    methodName: String?,
    crossinline replacer: Replacer,
): List<XposedInterface.HookHandle?> = try {
    methodsNamed(methodName).map { installHook(it, before = true) { p -> p.result = p.callReplacer(replacer) } }
} catch (t: Throwable) {
    Log.e(t)
    emptyList()
}

fun Class<*>.hookConstructor(vararg args: Any?): XposedInterface.HookHandle? = try {
    findConstructorOrNull(this, *args)?.let { installHook(it, before = true) {} }
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun Class<*>.hookBeforeConstructor(
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    findConstructorOrNull(this, *args)?.hookBefore(hooker)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun Class<*>.hookAfterConstructor(
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    findConstructorOrNull(this, *args)?.hookAfter(hooker)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun Class<*>.replaceConstructor(
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    findConstructorOrNull(this, *args)
        ?.let { installHook(it, before = true) { p -> p.callHooker(hooker); if (!p.isOverridden) p.result = null } }
} catch (t: Throwable) {
    Log.e(t)
    null
}

fun Class<*>.hookAllConstructors(hooker: (MethodHookParam) -> Unit): List<XposedInterface.HookHandle?> =
    try {
        declaredConstructors.map { installHook(it, before = true, hooker = hooker) }
    } catch (t: Throwable) {
        Log.e(t)
        emptyList()
    }

inline fun Class<*>.hookAfterAllConstructors(crossinline hooker: Hooker): List<XposedInterface.HookHandle?> =
    try {
        declaredConstructors.map { installHook(it, before = false) { p -> p.callHooker(hooker) } }
    } catch (t: Throwable) {
        Log.e(t)
        emptyList()
    }

inline fun Class<*>.hookBeforeAllConstructors(crossinline hooker: Hooker): List<XposedInterface.HookHandle?> =
    try {
        declaredConstructors.map { installHook(it, before = true) { p -> p.callHooker(hooker) } }
    } catch (t: Throwable) {
        Log.e(t)
        emptyList()
    }

inline fun Class<*>.replaceAllConstructors(crossinline hooker: Hooker): List<XposedInterface.HookHandle?> =
    try {
        declaredConstructors.map { installHook(it, before = true) { p -> p.callHooker(hooker); if (!p.isOverridden) p.result = null } }
    } catch (t: Throwable) {
        Log.e(t)
        emptyList()
    }

// ---------------------------------------------------------------------------
// 按类名字符串装 hook
// ---------------------------------------------------------------------------

fun String.hookMethod(classLoader: ClassLoader, method: String?, vararg args: Any?) = try {
    on(classLoader).hookMethod(method, *args)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun String.hookBeforeMethod(
    classLoader: ClassLoader,
    method: String?,
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    on(classLoader).hookBeforeMethod(method, *args, hooker = hooker)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun String.hookAfterMethod(
    classLoader: ClassLoader,
    method: String?,
    vararg args: Any?,
    crossinline hooker: Hooker,
): XposedInterface.HookHandle? = try {
    on(classLoader).hookAfterMethod(method, *args, hooker = hooker)
} catch (t: Throwable) {
    Log.e(t)
    null
}

inline fun String.replaceMethod(
    classLoader: ClassLoader,
    method: String?,
    vararg args: Any?,
    crossinline replacer: Replacer,
): XposedInterface.HookHandle? = try {
    on(classLoader).replaceMethod(method, *args, replacer = replacer)
} catch (t: Throwable) {
    Log.e(t)
    null
}
