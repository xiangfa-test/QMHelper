package me.kofua.qmhelper.hook

import me.kofua.qmhelper.QMPackage
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.MethodLocator
import java.lang.reflect.Method
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.currentContext
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** Keep the immediate next-track warm-up and skip lookahead beyond it. */
object AudioPreloadHook : BaseHook("AudioPreloadHook") {
    const val PREF_LIMIT_AUDIO_PRELOAD = "limit_audio_preload"

    override fun install(host: HostApi) {
        if (!sPrefs.getBoolean(PREF_LIMIT_AUDIO_PRELOAD, false)) return ModuleDiagnostics.result("audioPreload", "DISABLED")

        val context = currentContext
        @Suppress("DEPRECATION")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        val (maxCount, nextNext) = targets(host, version, QMPackage.readCachedFeatureMethods(), trace = true) ?: return
        if (!valid(maxCount, nextNext)) {
            ModuleDiagnostics.result("audioPreload", "BAD_SIGNATURE", true)
            return failed("歌曲预取方法签名不匹配")
        }

        val limited = AtomicBoolean(false)
        val skipped = AtomicBoolean(false)
        host.hookAfter(maxCount) { param ->
            val count = param.result as? Int ?: return@hookAfter ModuleDiagnostics.result("audioLimit", "BAD_RESULT", true)
            ModuleDiagnostics.result("audioLimit", if (count > 1) "LIMITED" else "WITHIN_LIMIT")
            if (count > 1) {
                param.result = 1
                if (limited.compareAndSet(false, true)) Log.i("歌曲预取：上限由 $count 首降至 1 首")
            }
        }
        host.hookBefore(nextNext) { param ->
            param.result = null
            ModuleDiagnostics.result("audioNext", "SKIPPED")
            if (skipped.compareAndSet(false, true)) Log.i("歌曲预取：已跳过下下首的独立预取任务")
        }
    }

    // 设置页使用主进程已定位的方法，播放进程独立启动时只读缓存。
    internal fun isSupported(host: HostApi, version: Int, located: Map<FeatureMethod, LocatedHostMethod>) =
        targets(host, version, located)?.let { (count, next) -> valid(count, next) } == true

    private fun valid(count: Method, next: Method) =
        count.returnType == Integer.TYPE && next.returnType == Void.TYPE

    private fun targets(host: HostApi, version: Int, located: Map<FeatureMethod, LocatedHostMethod>, trace: Boolean = false): Pair<Method, Method>? {
        val legacy = version == QmLocators.AUDIO_PRELOAD_HOST_VERSION
        fun resolve(key: FeatureMethod, fallback: MethodLocator) =
            if (legacy) HookReporter.probe { host.featureMethod(key, located) } ?: host.method(fallback)
            else host.featureMethod(key, located)
        val maxCount = resolve(FeatureMethod.AUDIO_MAX_PRELOAD, QmLocators.nextSongPreloadCount)
        val nextNext = resolve(FeatureMethod.AUDIO_NEXT_NEXT, QmLocators.preloadNextNextSong)
        if (trace) {
            ModuleDiagnostics.result("audioLimit", if (maxCount == null) "MISSING" else "FOUND", maxCount == null)
            ModuleDiagnostics.result("audioNext", if (nextNext == null) "MISSING" else "FOUND", nextNext == null)
        }
        return if (maxCount != null && nextNext != null) maxCount to nextNext else null
    }
}
