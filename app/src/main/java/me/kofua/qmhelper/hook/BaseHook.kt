package me.kofua.qmhelper.hook

import me.kofua.qmhelper.XposedInit
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.StartupDiagnostics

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

    // 未开诊断时直接执行，不为每个子项构造计时回调。
    internal inline fun <T> section(name: String, crossinline install: () -> T): T {
        if (!StartupDiagnostics.isRecording && !ModuleDiagnostics.isRecording()) return install()
        return StartupDiagnostics.measure(feature, name) { install() }
    }

    protected fun failed(reason: String) {
        HookReporter.noteMiss(HookStatus.EXCEPTION, reason)
    }
}
