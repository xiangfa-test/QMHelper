package me.kofua.qmhelper.host

import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import me.kofua.qmhelper.utils.findFieldOrNull
import me.kofua.qmhelper.utils.findMethodExactOrNull
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 定位一个类。
 *
 * @param anchor 宿主类名（`com.x.Foo` 或 `com.x.Foo$Inner`）
 * @param note   人话说明，排错时看这个
 */
data class ClassLocator(
    val anchor: String,
    val note: String = "",
)

/**
 * 定位一个方法。
 *
 * @param owner         宿主类名
 * @param methodName    方法名；为 null 时只定位类
 * @param parameterTypes 参数类型，可写 `Class` 或类名字符串（`"int"` / `"java.lang.String"`）
 */
data class MethodLocator(
    val owner: String,
    val methodName: String? = null,
    val parameterTypes: List<Any> = emptyList(),
    val note: String = "",
) {
    fun describe(): String = buildString {
        append(owner)
        if (methodName != null) {
            append('#').append(methodName)
            append('(').append(parameterTypes.joinToString(", ") { it.toString() }).append(')')
        }
        if (note.isNotEmpty()) append("  // ").append(note)
    }
}

/**
 * 宿主定位器：把「类名 / 方法签名」变成反射对象，失败时**带上定位锚点**上报给 [HookReporter]。
 *
 * 这样业务代码里不再出现裸的 `clazz.hookAfterMethod("某方法")`，锚点集中到 locator 配置里。
 */
class HostLocator(private val classLoader: ClassLoader?) {

    /** 定位类；找不到记 TARGET_NOT_FOUND。 */
    fun clazz(locator: ClassLocator): Class<*>? {
        val found = runCatching { Class.forName(locator.anchor, false, classLoader) }.getOrNull()
        if (found == null) {
            HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, locator.anchor)
        }
        return found
    }

    /** 只按类名定位（给框架类用，走宿主 classloader 的父委派即可）。 */
    fun clazz(anchor: String): Class<*>? = clazz(ClassLocator(anchor))

    /** 定位方法；找不到记 METHOD_NOT_FOUND。 */
    fun method(locator: MethodLocator): Method? {
        val owner = clazz(locator.owner) ?: return null
        if (locator.methodName == null) return null
        val found = findMethodExactOrNull(owner, locator.methodName, *locator.parameterTypes.toTypedArray())
        if (found == null) {
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, locator.describe())
        }
        return found
    }

    /** 定位字段；找不到记 FIELD_NOT_FOUND。 */
    fun field(owner: Class<*>?, name: String): Field? {
        if (owner == null) return null
        val found = owner.findFieldOrNull(name)
        if (found == null) {
            HookReporter.noteMiss(HookStatus.FIELD_NOT_FOUND, "${owner.name}#$name")
        }
        return found
    }
}