package me.kofua.qmhelper.hook

import me.kofua.qmhelper.QMPackage
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.currentContext
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** Keep the immediate next-track warm-up and skip lookahead beyond it. */
object AudioPreloadHook : HostFeatureHook("AudioPreloadHook") {
    const val PREF_LIMIT_AUDIO_PRELOAD = "limit_audio_preload"

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(PREF_LIMIT_AUDIO_PRELOAD, false)) return AdapterResult.skipped()

        val context = currentContext
        @Suppress("DEPRECATION")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        val located = QMPackage.readCachedFeatureMethods()
        val legacy = version == QmLocators.AUDIO_PRELOAD_HOST_VERSION
        val maxCount = host.featureMethod(FeatureMethod.AUDIO_MAX_PRELOAD, located)
            ?: if (legacy) host.method(QmLocators.nextSongPreloadCount) else null
        val nextNext = host.featureMethod(FeatureMethod.AUDIO_NEXT_NEXT, located)
            ?: if (legacy) host.method(QmLocators.preloadNextNextSong) else null
        if (maxCount == null || nextNext == null) return AdapterResult.skipped()
        if (maxCount.returnType != Int::class.javaPrimitiveType || nextNext.returnType != Void.TYPE) {
            return AdapterResult.failed("歌曲预取方法签名不匹配")
        }

        val limited = AtomicBoolean(false)
        val skipped = AtomicBoolean(false)
        var installed = 0
        if (host.hookAfter(maxCount) { param ->
                val count = param.result as? Int ?: return@hookAfter
                if (count > 1) {
                    param.result = 1
                    if (limited.compareAndSet(false, true)) Log.i("歌曲预取：上限由 $count 首降至 1 首")
                }
            }
        ) installed++
        if (host.hookBefore(nextNext) { param ->
                param.result = null
                if (skipped.compareAndSet(false, true)) Log.i("歌曲预取：已跳过下下首的独立预取任务")
            }
        ) installed++
        return AdapterResult.ok(installed)
    }
}
