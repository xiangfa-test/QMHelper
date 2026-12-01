package me.kofua.qmhelper.hook

import me.kofua.qmhelper.XposedInit

interface BaseHook {
    val classLoader: ClassLoader
        get() = XposedInit.classLoader

    /** 状态汇总里用的功能名。 */
    val feature: String
        get() = this::class.java.simpleName

    /** 实际安装逻辑（定位宿主类/方法、装 hook）。 */
    fun install()

    /**
     * 安装并返回状态。
     *
     * 定位失败、抛异常都不会漏掉：底层 `utils/xposed.kt` 会把「类/方法/字段没找到」上报给
     * [HookReporter]，这里只负责归集。
     */
    fun hook(): HookResult = HookReporter.run(feature) { install() }
}