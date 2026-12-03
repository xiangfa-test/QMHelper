package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** Delay ThumbPlayer initialization until an on-demand host path needs it. */
object VideoPreloadHook : HostFeatureHook("VideoPreloadHook") {
    const val PREF_SKIP_VIDEO_PRELOAD = "skip_startup_video_preload"

    fun isSupported() = HostProfile.hostVersionCode == QmLocators.VIDEO_PRELOAD_HOST_VERSION

    override fun install(host: HostApi): AdapterResult {
        if (!isSupported() || !sPrefs.getBoolean(PREF_SKIP_VIDEO_PRELOAD, false)) {
            return AdapterResult.skipped()
        }

        val initializer = host.method(QmLocators.thumbPlayerInit) ?: return AdapterResult.ok(0)
        val startup = host.method(QmLocators.thumbPlayerPreloadCaller) ?: return AdapterResult.ok(0)
        if (initializer.returnType != Void.TYPE) {
            HookReporter.noteMiss(HookStatus.METHOD_NOT_FOUND, QmLocators.thumbPlayerInit.describe())
            return AdapterResult.ok(0)
        }

        val startupClass = startup.declaringClass.name
        val startupMethod = startup.name
        val logged = AtomicBoolean(false)
        val installed = host.hookBefore(initializer) { param ->
            // The same initializer is called on demand by video and download paths.
            val fromStartup = Throwable().stackTrace.any { frame ->
                frame.className == startupClass && frame.methodName == startupMethod
            }
            if (fromStartup) {
                param.result = null
                if (logged.compareAndSet(false, true)) Log.i("视频预加载：已跳过启动任务")
            }
        }
        return AdapterResult.ok(if (installed) 1 else 0)
    }
}
