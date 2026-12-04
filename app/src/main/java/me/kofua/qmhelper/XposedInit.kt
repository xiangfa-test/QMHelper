package me.kofua.qmhelper

import android.app.Application
import android.app.Instrumentation
import android.content.res.Resources
import android.os.Build
import android.os.SystemClock
import io.github.libxposed.api.XposedModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import me.kofua.qmhelper.hook.*
import me.kofua.qmhelper.hook.HookStatus
import me.kofua.qmhelper.utils.*
import java.util.concurrent.atomic.AtomicBoolean

const val TARGET_PACKAGE = "com.tencent.qqmusic"

val classLoader get() = XposedInit.classLoader

/**
 * 模块入口（现代 libxposed，API 102）。
 *
 * 与上游 1.1.4 那版（`de.robv.android.xposed`）的对应关系：
 *
 * | 老 API                                   | 现在                                        |
 * | ---------------------------------------- | ------------------------------------------- |
 * | `assets/xposed_init` 里写入口类          | `META-INF/xposed/java_init.list`            |
 * | `IXposedHookZygoteInit#initZygote`       | **没有了**（zygote 注入已取消）             |
 * | `IXposedHookLoadPackage#handleLoadPackage` | `onPackageLoaded` / `onPackageReady`      |
 * | `XModuleResources.createInstance`        | 自己用 `AssetManager#addAssetPath` 拼       |
 * | `AndroidAppHelper.currentApplication()`  | `HookEnv.appContext`（在 onCreate 前拿到）  |
 *
 * 注入时机没变：仍然是"Application 即将创建"这一步落 hook，所以宿主侧的行为、初始化
 * 顺序都和以前一致（对 Q音 这种带 Tinker + Cyclone 的重型 App 很重要 —— 太早 hook 会把
 * 它的初始化顺序打乱，启动直接崩）。
 */
class XposedInit : XposedModule() {

    private val prepared = AtomicBoolean(false)

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        HookEnv.attach(this, param.processName)
        Log.done("模块已加载：process=${param.processName} api=$apiVersion framework=$frameworkName $frameworkVersion")
        Log.step("模块路径：${HookEnv.moduleApkPath}")
    }

    /** 包的默认 classloader 出现时触发（老 Android 上先于 onPackageReady）。 */
    // libxposed 的 PackageLoadedParam#defaultClassLoader 被 lint 误判成 SDK 29 的 API，这里显式放行
    @android.annotation.SuppressLint("NewApi")
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (param.packageName != TARGET_PACKAGE) return
        HookEnv.attach(this, HookEnv.processName)
        prepare(param.defaultClassLoader, param.packageName)
    }

    /** 真正可以工作的时间点：classloader 就绪、Application 还没创建。 */
    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        HookEnv.attach(this, HookEnv.processName)
        prepare(param.classLoader, param.packageName)
    }

    private fun prepare(packageClassLoader: ClassLoader, packageName: String) {
        if (!prepared.compareAndSet(false, true)) return
        HookEnv.classLoader = packageClassLoader
        disableTinker()
        installActivityTracker()
        installApplicationHook(packageName)
    }

    /**
     * 挂在 `Instrumentation#callApplicationOnCreate` 上 —— 等价于老 API 的
     * "handleLoadPackage 之后、Application.onCreate 之前"。
     *
     * 这里只捕获 Context / 载资源 / 装 hook，**不动任何 Q音 的类**（除了 Tinker 那个必须
     * 提前关掉的开关），避免把宿主的初始化顺序打乱。
     */
    private fun installApplicationHook(packageName: String) = try {
        Instrumentation::class.java.hookBeforeMethod(
            "callApplicationOnCreate",
            Application::class.java,
        ) { param ->
            val application = param.args.getOrNull(0) as? Application ?: return@hookBeforeMethod
            val moduleStart = SystemClock.elapsedRealtime()
            HookEnv.appContext = application
            val isMainProcess = !HookEnv.processName.contains(":")
            if (isMainProcess && FileLog.isEnabled) FileLog.setEnabled(true)
            Log.refresh()
            HookEnv.loadModuleResources(application)?.let { HookEnv.moduleResources = it }

            if (isMainProcess) {
                // 广告 CGI 记录只在主进程开一份会话文件，子进程不重复建
                AdCgiDump.startIfEnabled()

                @Suppress("DEPRECATION")
                val hostInfo = runCatching { application.packageManager.getPackageInfo(packageName, 0) }.getOrNull()
                @Suppress("DEPRECATION")
                val hostVersionCode = hostInfo?.versionCode ?: -1
                val hostVersionName = hostInfo?.versionName ?: "(unknown)"
                HostProfile.hostVersionCode = hostVersionCode
                HostProfile.hostVersionName = hostVersionName

                Log.step("QQMusic process launched ...")
                Log.done("QMHelper version: ${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) from ${HookEnv.moduleApkPath}${if (isBuiltIn) " (BuiltIn)" else ""}")
                if (Log.level >= Log.LEVEL_FULL) {
                    runCatching {
                        val apk = java.io.File(HookEnv.moduleApkPath)
                        Log.step("模块 APK：${apk.length()} 字节，mtime=${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(apk.lastModified()))}")
                    }
                    Log.step("QQMusic version: $packageName@$hostVersionName($hostVersionCode) (${if (is64) "64" else "32"}bit)")
                    Log.step("SDK: ${Build.VERSION.RELEASE}(${Build.VERSION.SDK_INT}); Phone: ${Build.BRAND} ${Build.MODEL}")
                    Log.step("Config: ${sPrefs.all}")
                }

                if (!HostProfile.isSupported()) {
                    Log.w("宿主版本 ${HostProfile.hostVersionCode} 不在适配列表 ${HostProfile.supportedVersionCodes.joinToString("/")}，失效的适配点会标记为 VERSION_INCOMPATIBLE")
                }
                val hookStart = SystemClock.elapsedRealtime()
                startHook(allHooks())
                val hookTime = SystemClock.elapsedRealtime() - hookStart
                Log.i("模块启动：准备 ${hookStart - moduleStart} ms，定位和安装 Hook $hookTime ms")
                if (sPrefs.getBoolean("daily_sign_in", false)) {
                    handler.post(8000L) { mainScope.launch(Dispatchers.IO) { CoinCenterSignIn.run() } }
                }
            } else {
                // 子进程：锁屏、eKey 和播放队列各自在宿主对应进程处理。
                if (HookEnv.processName == "$TARGET_PACKAGE:QQPlayerService") {
                    AudioPreloadHook.hook()
                }
                try {
                    LockScreenHook.hookInChildProcess()
                } catch (t: Throwable) {
                    Log.w("子进程装锁屏 hook 失败：${t.message}")
                }
                try {
                    EKeyHook.install()
                } catch (t: Throwable) {
                    Log.w("子进程装 eKey 采集失败：${t.message}")
                }
            }
        }
        Log.step("已挂 Instrumentation#callApplicationOnCreate")
    } catch (t: Throwable) {
        Log.e("挂 callApplicationOnCreate 失败")
        Log.e(t)
    }

    /**
     * 记录宿主当前前台 Activity。
     *
     * 模块自己的设置面板是弹在宿主窗口上的 Dialog，需要"此刻正在看的那个 Activity"。
     * 挂 `Activity#onResume` 最省：每个 Activity 只触发一次，也不用反射 ActivityThread 的私有表。
     */
    private fun installActivityTracker() = runCatching {
        android.app.Activity::class.java
            .getDeclaredMethod("onResume")
            .apply { isAccessible = true }
            .hookAfter { param ->
                (param.thisObject as? android.app.Activity)?.let(HookEnv::recordActivity)
                if (!HookEnv.processName.contains(":")) CoverSweeper.onHostResumed()
            }
        Log.step("已挂 Activity#onResume（用于定位模块设置面板的宿主窗口）")
    }.onFailure { Log.w("挂 Activity#onResume 失败：${it.message}") }

    private fun allHooks(): List<BaseHook> {
        // SSLHook 全局劫持系统 TrustManagerFactory / SSLContext —— 21.x 播放页起播后
        // 后台 TLS 线程会抛未捕获异常直接杀进程（debug 包踩过）。DebugHook 全局替换
        // MLog 且跳过原方法体，同样危险。两者改为显式开关，默认关闭。
        val debugHooks = if (BuildConfig.DEBUG && sPrefs.getBoolean("enable_debug_hooks", false)) {
            listOf(SSLHook, DebugHook)
        } else listOf()
        val buildInHooks = if (isBuiltIn) {
            listOf(WebLoginHook)
        } else listOf()
        val normalHooks = listOf(
            SettingsHook,
            SplashHook,
            VideoPreloadHook,
            WebViewPreloadHook,
            LockScreenHook,
            EKeyHook,
            HomeTopTabHook,
            HomePageHook,
            HomeFeedRefreshHook,
            MusicPetHook,
            PlayerTopEntrancesHook,
            AdPageHook,
            VipPromoHook,
            CgiHook,
            SearchPageHook,
            CopyHook,
            MiscHook,
            CommonAdsHook,
            PushNotificationHook,
            WebViewHook,
            JceHook,
        )
        return buildList {
            addAll(debugHooks)
            addAll(buildInHooks)
            addAll(normalHooks)
        }
    }

    /**
     * 逐个安装 Hook，并把每个功能的结果汇总成一份报告。
     *
     * 单个功能失败不影响其它功能（每个 `hook()` 自己兜异常），最后统一打日志：
     *
     * ```
     * feature=CommonAdsHook status=METHOD_NOT_FOUND installed=0 hostVersion=7755 targetVersion=7755 locator=...
     * ```
     */
    private fun startHook(hooks: List<BaseHook>) {
        val results = hooks.map { it.hook() }
        HookReporter.remember(results)

        val ok = results.count { it.status == HookStatus.SUCCESS }
        val skipped = results.count { it.status == HookStatus.SKIPPED }
        val failed = results.filter { !it.ok }
        Log.done(
            "钩子汇总：成功 $ok / 失败 ${failed.size} / 跳过 $skipped" +
                "（host=${HostProfile.describe()}，支持=${HostProfile.supportedVersionCodes.joinToString("/")}）"
        )
        for (r in results) {
            val line = r.toLogLine(HostProfile.hostVersionCode, HostProfile.targetVersionCode)
            when {
                r.status == HookStatus.SUCCESS -> Log.step(line)
                r.status == HookStatus.SKIPPED -> Log.step(line)
                else -> Log.w(line)
            }
        }
        if (failed.isNotEmpty()) {
            BannerTips.error(string(R.string.hook_error, failed.first().toLogLine(HostProfile.hostVersionCode, HostProfile.targetVersionCode)))
        }
    }

    /**
     * 关掉 Tinker 的热修复加载器。
     *
     * `TinkerApplication#<init>(int tinkerFlags, ...)`：把第一个参数（tinkerFlags）改成 0，
     * Tinker 就不再尝试加载 patch dex —— 否则我们 hook 到的类可能是补丁里的，行为不可预期。
     * 这段和上游一致，只是老 API 的 `hookAllConstructors` 换成了新 shim 的同名函数。
     */
    private fun disableTinker() {
        runCatching {
            "com.tencent.tinker.loader.app.TinkerApplication".from(classLoader)
                ?.hookBeforeAllConstructors { param ->
                    if (param.args.isNotEmpty()) param.args[0] = 0
                }
        }.onFailure {
            Log.step("禁用 Tinker 失败（可能没有 Tinker）：${it.message}")
        }
    }

    companion object {
        /** 本模块 APK 的路径（老的 `modulePath`）。 */
        val modulePath: String get() = HookEnv.moduleApkPath

        /** 本模块 APK 的 Resources（老的 `moduleRes`）。 */
        val moduleRes: Resources get() = HookEnv.moduleResources
            ?: throw IllegalStateException("模块资源尚未载入")

        /** 宿主的 classloader。 */
        val classLoader: ClassLoader get() = HookEnv.classLoader
            ?: throw IllegalStateException("宿主 classloader 尚未就绪")
    }
}