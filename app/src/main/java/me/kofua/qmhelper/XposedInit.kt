package me.kofua.qmhelper

import android.app.Application
import android.app.Instrumentation
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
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

/** libxposed API 102 模块入口。 */
class XposedInit : XposedModule() {

    private var tinkerApplicationClass: Class<*>? = null
    private val initialized = AtomicBoolean()
    private var moduleLoadedAt = 0L
    private var packageLoadedAt = 0L
    private var packageLoadedDuration = 0L
    private var packageReadyAt = 0L
    private var packageReadyDuration = 0L

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        moduleLoadedAt = SystemClock.elapsedRealtime()
        HookEnv.attach(this, param.processName)
        Log.done("模块已加载：process=${param.processName} api=$apiVersion framework=$frameworkName $frameworkVersion")
        Log.step("模块路径：${HookEnv.moduleApkPath}")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (param.packageName != TARGET_PACKAGE) return
        packageLoadedAt = SystemClock.elapsedRealtime()
        disableTinker(param.defaultClassLoader)
        packageLoadedDuration = SystemClock.elapsedRealtime() - packageLoadedAt
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        packageReadyAt = SystemClock.elapsedRealtime()
        HookEnv.classLoader = param.classLoader
        disableTinker(param.classLoader)
        installActivityTracker()
        installApplicationHook(param.packageName)
        packageReadyDuration = SystemClock.elapsedRealtime() - packageReadyAt
    }

    /** 在宿主 Application.onCreate 前获取 Context 并安装对应进程的 Hook。 */
    private fun installApplicationHook(packageName: String) = try {
        Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate", Application::class.java)
            .hookAround { chain ->
                val application = chain.args.getOrNull(0) as? Application
                if (application?.packageName != packageName || !initialized.compareAndSet(false, true)) {
                    return@hookAround chain.proceed()
                }
                initializeApplication(application, packageName)
                StartupDiagnostics.measure("调用宿主", "Application.onCreate", logcat = true) { chain.proceed() }
            }
        Log.step("已挂 Instrumentation#callApplicationOnCreate")
    } catch (t: Throwable) {
        Log.e("挂 callApplicationOnCreate 失败")
        Log.e(t)
    }

    private fun initializeApplication(application: Application, packageName: String) {
        val moduleStart = SystemClock.elapsedRealtime()
        HookEnv.appContext = application
        val isMainProcess = !HookEnv.processName.contains(":")
        if (sPrefs.getBoolean(ModuleDiagnostics.KEY, false)) {
            ModuleDiagnostics.setEnabled(application, true)
            ModuleDiagnostics.event("startup", "process=${HookEnv.processName} moduleLoadedAt=$moduleLoadedAt " +
                "packageLoadedMs=$packageLoadedDuration packageReadyMs=$packageReadyDuration")
        }
        if (isMainProcess) {
            startDiagnostics(application, moduleStart)
            if (FileLog.isEnabled) FileLog.setEnabled(true)
        }
        StartupDiagnostics.measure("读取", "模块日志设置") { Log.refresh() }
        StartupDiagnostics.measure("加载", "QMHelper APK 资源") {
            HookEnv.loadModuleResources(application)?.let { HookEnv.moduleResources = it }
        }

        if (isMainProcess) {
            // 广告 CGI 记录只在主进程开一份会话文件，子进程不重复建
            AdCgiDump.startIfEnabled()
            // 网页抓包同理
            WebTraffic.startIfEnabled()

            @Suppress("DEPRECATION")
            val hostInfo = StartupDiagnostics.measure("读取", "QQ 音乐版本信息") {
                runCatching { application.packageManager.getPackageInfo(packageName, 0) }.getOrNull()
            }
            @Suppress("DEPRECATION")
            val hostVersionCode = hostInfo?.versionCode ?: -1
            val hostVersionName = hostInfo?.versionName ?: "(unknown)"
            HostProfile.hostVersionCode = hostVersionCode
            HostProfile.hostVersionName = hostVersionName

            Log.step("QQMusic process launched ...")
            Log.done("QMHelper version: ${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) from ${HookEnv.moduleApkPath}")
            if (Log.level >= Log.LEVEL_FULL) {
                runCatching {
                    val apk = java.io.File(HookEnv.moduleApkPath)
                    Log.step("模块 APK：${apk.length()} 字节，mtime=${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(apk.lastModified()))}")
                }
                Log.step("QQMusic version: $packageName@$hostVersionName($hostVersionCode) (${if (is64) "64" else "32"}bit)")
                Log.step("SDK: ${Build.VERSION.RELEASE}(${Build.VERSION.SDK_INT}); Phone: ${Build.BRAND} ${Build.MODEL}")
                Log.step("Config: ${sPrefs.all}")
            }

            val hookStart = SystemClock.elapsedRealtime()
            StartupDiagnostics.measure("初始化", "定位和安装 Hook", logcat = true) { startHook(allHooks()) }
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

    private fun startDiagnostics(application: Application, preferencesStarted: Long) {
        if (!sPrefs.getBoolean(StartupDiagnostics.KEY, false)) return
        val preferencesDuration = SystemClock.elapsedRealtime() - preferencesStarted
        StartupDiagnostics.start(application)
        StartupDiagnostics.event("生命周期", "LSPosed 加载模块", moduleLoadedAt)
        if (packageLoadedAt != 0L) {
            StartupDiagnostics.event("初始化", "LSPosed onPackageLoaded", packageLoadedAt, packageLoadedDuration)
        }
        StartupDiagnostics.event("初始化", "LSPosed onPackageReady", packageReadyAt, packageReadyDuration)
        StartupDiagnostics.event("读取", "QMHelper 启动偏好", preferencesStarted, preferencesDuration)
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
                val activity = param.thisObject as? android.app.Activity ?: return@hookAfter
                if (activity.packageName != TARGET_PACKAGE) return@hookAfter
                HookEnv.recordActivity(activity)
                StartupDiagnostics.activityResumed(activity)
                if (HookEnv.appContext != null && !HookEnv.processName.contains(":")) CoverSweeper.onHostResumed()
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
        val normalHooks = listOf(
            SettingsHook,
            SplashHook,
            VideoPreloadHook,
            WebViewPreloadHook,
            LockScreenHook,
            EKeyHook,
            HomeTopTabHook,
            HomePageHook,
            LiquidGlassHook,
            HomeFeedRefreshHook,
            MusicPetHook,
            PlayerTopEntrancesHook,
            AdPageHook,
            VipPromoHook,
            CoinSignInPopupHook,
            CgiHook,
            SearchPageHook,
            CopyHook,
            MiscHook,
            CommonAdsHook,
            PushNotificationHook,
            WebViewHook,
            WebTrafficHook,
            JceHook,
        )
        return buildList {
            addAll(debugHooks)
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
        val results = hooks.map { hook ->
            StartupDiagnostics.measure("安装功能", hook.feature) { hook.hook() }
        }
        HookReporter.remember(results)

        val ok = results.count { it.status == HookStatus.SUCCESS }
        val skipped = results.count { it.status == HookStatus.SKIPPED }
        val failed = results.filter { !it.ok }
        Log.done(
            "钩子汇总：成功 $ok / 失败 ${failed.size} / 跳过 $skipped" +
                "（host=${HostProfile.describe()}，历史验证=${HostProfile.verifiedVersionCodes.joinToString("/")}）"
        )
        for (r in results) {
            val line = r.toLogLine(HostProfile.hostVersionCode, HostProfile.targetVersionCode)
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event(
                "hookPlan", "feature=${r.feature} status=${r.status} installed=${r.installed} host=${HostProfile.hostVersionCode}",
            )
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

    /** 在创建 Application 前禁用 Tinker 补丁 Dex，确保定位使用宿主 APK 的代码。 */
    private fun disableTinker(loader: ClassLoader) {
        runCatching {
            val type = "com.tencent.tinker.loader.app.TinkerApplication".from(loader)
                ?: return
            if (type === tinkerApplicationClass) return
            val handles = type.hookBeforeAllConstructors { call ->
                if (call.args.isNotEmpty()) call.args[0] = 0
            }
            if (handles.isNotEmpty()) tinkerApplicationClass = type
        }.onFailure {
            Log.step("禁用 Tinker 失败：${it.message}")
        }
    }

    companion object {
        /** 宿主的 classloader。 */
        val classLoader: ClassLoader get() = HookEnv.classLoader
            ?: throw IllegalStateException("宿主 classloader 尚未就绪")
    }
}