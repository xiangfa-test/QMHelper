package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.hook.BaseHook
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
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

    /** 前置 hook；成功返回 true。 */
    fun hookBefore(locator: MethodLocator, hooker: HookCallback): Boolean {
        val method = method(locator) ?: return false
        return runCatching { method.hookBefore(hooker) != null }
            .onFailure { Log.w("HostApi：hookBefore ${locator.describe()} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 后置 hook；成功返回 true。 */
    fun hookAfter(locator: MethodLocator, hooker: HookCallback): Boolean {
        val method = method(locator) ?: return false
        return runCatching { method.hookAfter(hooker) != null }
            .onFailure { Log.w("HostApi：hookAfter ${locator.describe()} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 直接替换方法返回值；成功返回 true。 */
    fun replace(locator: MethodLocator, replacer: ResultReplacement): Boolean {
        val method = method(locator) ?: return false
        return runCatching { method.replace(replacer) != null }
            .onFailure { Log.w("HostApi：replace ${locator.describe()} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 给某个类的所有构造器装前置 hook；返回装上的数量。 */
    fun hookAllConstructors(locator: ClassLocator, hooker: HookCallback): Int {
        val owner = clazz(locator) ?: return 0
        return runCatching {
            owner.hookBeforeAllConstructors(hooker).size
        }.onFailure {
            Log.w("HostApi：hookAllConstructors ${locator.anchor} 失败  ${it.message}")
        }.getOrDefault(0)
    }

    // ------------------------------------------------------------------ 直接给 Method / Class

    /** 前置 hook（已经拿到 Method 的场合，比如 DexKit 解析出来的）。 */
    fun hookBefore(method: Method?, hooker: HookCallback): Boolean {
        if (method == null) return false
        return runCatching { method.hookBefore(hooker) != null }
            .onFailure { Log.w("HostApi：hookBefore ${method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 后置 hook。 */
    fun hookAfter(method: Method?, hooker: HookCallback): Boolean {
        if (method == null) return false
        return runCatching { method.hookAfter(hooker) != null }
            .onFailure { Log.w("HostApi：hookAfter ${method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 直接替换返回值。 */
    fun replace(method: Method?, replacer: ResultReplacement): Boolean {
        if (method == null) return false
        return runCatching { method.replace(replacer) != null }
            .onFailure { Log.w("HostApi：replace ${method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 给指定签名的构造器挂后置 hook（带回调）。 */
    fun hookAfterConstructor(
        owner: Class<*>?,
        paramTypes: Array<out Any?>,
        hooker: HookCallback,
    ): Boolean {
        if (owner == null) return false
        val ctor = runCatching {
            me.kofua.qmhelper.utils.findConstructorOrNull(owner, *paramTypes)
        }.getOrNull()
        if (ctor == null) {
            HookReporter.noteMiss(
                HookStatus.METHOD_NOT_FOUND,
                "${owner.name}#<init>(${paramTypes.joinToString(", ")})",
            )
            return false
        }
        return runCatching { ctor.hookAfter(hooker) != null }
            .onFailure { Log.w("HostApi：hookAfterConstructor ${owner.simpleName} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 用 DexKit 解析好的 [me.kofua.qmhelper.data.Method] 描述去找方法。
     *
     * 找不到时按「类可能变、方法签名可能变」记 METHOD_NOT_FOUND，锚点带上名字和参数个数。
     */
    fun methodOf(owner: Class<*>?, spec: me.kofua.qmhelper.data.Method): Method? {
        if (owner == null) return null
        val found = me.kofua.qmhelper.utils.findMethodExactOrNull(owner, spec.name, *spec.paramTypes)
        if (found == null) {
            HookReporter.noteMiss(
                HookStatus.METHOD_NOT_FOUND,
                "${owner.name}#${spec.name}(${spec.paramTypes.joinToString(", ")})",
            )
        }
        return found
    }
}

/**
 * 一次功能安装的结果（业务层视角）。
 *
 * @param installed 装上的 hook 数量
 * @param skipped   功能开关没开、主动跳过
 * @param notes     失败点说明（会并进 HookResult.detail）
 */
data class AdapterResult(
    val installed: Int,
    val skipped: Boolean = false,
    val notes: List<String> = emptyList(),
) {
    companion object {
        fun ok(installed: Int) = AdapterResult(installed)
        fun skipped() = AdapterResult(0, skipped = true)
        fun failed(note: String) = AdapterResult(0, notes = listOf(note))
    }
}

/**
 * 把宿主功能接进 BaseHook 体系：一个功能一个 object，`install(host)` 里只写业务。
 *
 * 这样老 hook 可以逐个迁过来，迁移期间两套写法并存、互不影响。
 */
abstract class HostFeatureHook(final override val feature: String) : BaseHook {

    abstract fun install(host: HostApi): AdapterResult

    final override fun install() {
        val host = HostApi(classLoader)
        val result = runCatching { install(host) }
            .onFailure { Log.e("${feature}：安装异常 ${it.message}") }
            .getOrElse {
                HookReporter.noteException(it)
                return
            }
        if (result.skipped) return
        if (result.notes.isNotEmpty() && result.installed == 0) {
            HookReporter.noteMiss(HookStatus.EXCEPTION, result.notes.first())
        }
    }
}
