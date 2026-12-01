package me.kofua.qmhelper.host

import me.kofua.qmhelper.hook.BaseHook
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookResult
import me.kofua.qmhelper.hook.HookStatus
import me.kofua.qmhelper.utils.Hooker
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.Replacer
import me.kofua.qmhelper.utils.hookAllConstructors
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

    /** 前置 hook；成功返回 true。 */
    fun hookBefore(locator: MethodLocator, hooker: Hooker): Boolean {
        val method = method(locator) ?: return false
        return runCatching { method.hookBefore(hooker) != null }
            .onFailure { Log.w("HostApi：hookBefore ${locator.describe()} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 后置 hook；成功返回 true。 */
    fun hookAfter(locator: MethodLocator, hooker: Hooker): Boolean {
        val method = method(locator) ?: return false
        return runCatching { method.hookAfter(hooker) != null }
            .onFailure { Log.w("HostApi：hookAfter ${locator.describe()} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 直接替换方法返回值；成功返回 true。 */
    fun replace(locator: MethodLocator, replacer: Replacer): Boolean {
        val method = method(locator) ?: return false
        return runCatching { method.replace(replacer) != null }
            .onFailure { Log.w("HostApi：replace ${locator.describe()} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 给某个类的所有构造器装前置 hook；返回装上的数量。 */
    fun hookAllConstructors(locator: ClassLocator, hooker: Hooker): Int {
        val owner = clazz(locator) ?: return 0
        return runCatching {
            owner.hookAllConstructors(hooker).count { it != null }
        }.onFailure {
            Log.w("HostApi：hookAllConstructors ${locator.anchor} 失败  ${it.message}")
        }.getOrDefault(0)
    }

    // ------------------------------------------------------------------ 直接给 Method / Class

    /** 前置 hook（已经拿到 Method 的场合，比如 DexKit 解析出来的）。 */
    fun hookBefore(method: Method?, hooker: Hooker): Boolean {
        if (method == null) return false
        return runCatching { method.hookBefore(hooker) != null }
            .onFailure { Log.w("HostApi：hookBefore ${method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 后置 hook。 */
    fun hookAfter(method: Method?, hooker: Hooker): Boolean {
        if (method == null) return false
        return runCatching { method.hookAfter(hooker) != null }
            .onFailure { Log.w("HostApi：hookAfter ${method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 直接替换返回值。 */
    fun replace(method: Method?, replacer: Replacer): Boolean {
        if (method == null) return false
        return runCatching { method.replace(replacer) != null }
            .onFailure { Log.w("HostApi：replace ${method.name} 失败 ${it.message}") }
            .getOrDefault(false)
    }

    /** 按条件批量挂前置 hook（如「所有返回 SplashShowType 的方法」）；返回装上的数量。 */
    fun hookBeforeAll(owner: Class<*>?, filter: (Method) -> Boolean, hooker: Hooker): Int {
        if (owner == null) return 0
        var installed = 0
        for (method in owner.declaredMethods) {
            if (!filter(method)) continue
            if (hookBefore(method, hooker)) installed++
        }
        return installed
    }

    /** 给指定签名的构造器挂后置 hook（带回调）。 */
    fun hookAfterConstructor(
        owner: Class<*>?,
        paramTypes: Array<out Any?>,
        hooker: Hooker,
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

/** 只负责「定位 + 适配」，不掺业务逻辑。 */
interface HostAdapter {
    val name: String
    fun attach(host: HostApi): AdapterResult
}

/** 只负责功能本身，通过 [HostApi] 跟宿主打交道。 */
interface Feature {
    val name: String
    fun install(host: HostApi): AdapterResult
}

/**
 * 把 [Feature] 接进现有 BaseHook 体系：一个功能一个 object，`install(host)` 里只写业务。
 *
 * 这样老 hook 可以逐个迁过来，迁移期间两套写法并存、互不影响。
 */
abstract class HostFeatureHook(final override val feature: String) : BaseHook, Feature {

    final override val name: String get() = feature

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

/** 内部工具：把 [HookResult] 的状态转成一句人话。 */
internal fun HookResult.describe(): String =
    "$feature=${status.name}(installed=$installed)"