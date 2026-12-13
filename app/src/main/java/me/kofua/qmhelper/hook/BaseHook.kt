package me.kofua.qmhelper.hook

import me.kofua.qmhelper.XposedInit
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log

abstract class BaseHook(val feature: String) {
    val classLoader: ClassLoader get() = XposedInit.classLoader

    abstract fun install(host: HostApi): AdapterResult

    fun hook(): HookResult = HookReporter.run(feature) { install() }

    fun install() {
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
