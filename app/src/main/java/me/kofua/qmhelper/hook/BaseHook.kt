package me.kofua.qmhelper.hook

import me.kofua.qmhelper.XposedInit
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log

abstract class BaseHook(val feature: String) {
    val classLoader: ClassLoader get() = XposedInit.classLoader

    abstract fun install(host: HostApi)

    fun hook(): HookResult = HookReporter.run(feature) { install() }

    fun install() {
        val host = HostApi(classLoader)
        try {
            install(host)
        } catch (t: Throwable) {
            Log.e("$feature：安装异常 ${t.message}")
            HookReporter.noteException(t)
        }
    }

    protected fun failed(reason: String) {
        HookReporter.noteMiss(HookStatus.EXCEPTION, reason)
    }
}
