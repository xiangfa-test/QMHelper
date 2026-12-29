package me.kofua.qmhelper

import android.app.Application
import android.app.Instrumentation
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import me.kofua.qmhelper.hook.*
import me.kofua.qmhelper.hook.HookStatus
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.setting.HotfixGate
import me.kofua.qmhelper.setting.ModuleConsent
import me.kofua.qmhelper.utils.*
import java.util.concurrent.atomic.AtomicBoolean

const val TARGET_PACKAGE = "com.tencent.qqmusic"

val classLoader get() = XposedInit.classLoader

/** libxposed API 102 模块入口。 */
class XposedInit : XposedModule() {

    private var tinkerApplicationClass: Class<*>? = null
    private val initialized = AtomicBoolean()
    private var consentAtLoad: Boolean? = null
    private var moduleLoadedAt = 0L
    private var packageLoadedAt = 0L
    private var packageLoadedDuration = 0L
    private var packageReadyAt = 0L
    private var packageReadyDuration = 0L

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        moduleLoadedAt = SystemClock.elapsedRealtime()
        HookEnv.attach(this, param.processName)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (param.packageName != TARGET_PACKAGE) return
        packageLoadedAt = SystemClock.elapsedRealtime()
        if (featuresEnabled(param.applicationInfo.dataDir)) disableTinker(param.defaultClassLoader)
        packageLoadedDuration = SystemClock.elapsedRealtime() - packageLoadedAt
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName == MiMusicHost.PACKAGE) {
            if (HookEnv.processName == MiMusicHost.PACKAGE) {
                HookEnv.classLoader = param.classLoader
                runCatching { MiMusicHost.attach(HostApi(param.classLoader)) }
                    .onFailure { Log.w("小米音乐：设置入口不可用 ${it.javaClass.simpleName}") }
            }
            return
        }
        if (param.packageName != TARGET_PACKAGE) return
        packageReadyAt = SystemClock.elapsedRealtime()
        HookEnv.classLoader = param.classLoader
        val enabled = featuresEnabled(param.applicationInfo.dataDir)
        val mainProcess = !HookEnv.processName.contains(":")
        if (HotfixGate.blocked) {
            if (mainProcess) {
                installActivityTracker()
            }
            return
        }
        if (enabled) {
            Log.done("模块已加载：process=${HookEnv.processName} api=$apiVersion framework=$frameworkName $frameworkVersion")
            Log.step("模块路径：${HookEnv.moduleApkPath}")
            disableTinker(param.classLoader)
            if (mainProcess) installActivityTracker()
        }
        if (enabled || mainProcess) installApplicationHook(param.packageName, enabled)
        packageReadyDuration = SystemClock.elapsedRealtime() - packageReadyAt
    }

    private fun featuresEnabled(dataDir: String?): Boolean =
        consentAtLoad ?: (ModuleConsent.isAccepted(dataDir) && !HotfixGate.load(dataDir)).also { enabled ->
            Log.consentEntryOnly = !enabled
            consentAtLoad = enabled
        }

    /** 在宿主 Application.onCreate 前获取 Context 并安装对应进程的 Hook。 */
    private fun installApplicationHook(packageName: String, enabled: Boolean) = try {
        Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate", Application::class.java)
            .hookAround { chain ->
                val application = chain.args.getOrNull(0) as? Application
                if (application?.packageName != packageName || !initialized.compareAndSet(false, true)) {
                    return@hookAround chain.proceed()
                }
                if (enabled) {
                    initializeApplication(application, packageName)
                    StartupDiagnostics.measure("调用宿主", "Application.onCreate", logcat = true) { chain.proceed() }
                } else {
                    initializeConsentEntry(application)
                    chain.proceed()
                }
            }
        Log.step("已挂 Instrumentation#callApplicationOnCreate")
    } catch (t: Throwable) {
        Log.e("挂 callApplicationOnCreate 失败")
        Log.e(t)
    }

    private fun initializeConsentEntry(application: Application) {
        HookEnv.appContext = application
        HookEnv.moduleResources = HookEnv.loadModuleResources(application) ?: return
        if (ModuleConsent.needsRenewal(application.applicationInfo.dataDir)) {
            var prompted = false
            android.app.Activity::class.java.getDeclaredMethod("onResume").hookAfter { call ->
                val activity = call.thisObject as? android.app.Activity ?: return@hookAfter
                if (prompted || activity.packageName != TARGET_PACKAGE || activity.isFinishing) return@hookAfter
                activity.window.decorView.post {
                    if (!prompted && !activity.isFinishing && !activity.isDestroyed) {
                        runCatching { ModuleConsent.showRequired(activity) }
                            .onSuccess { prompted = true }
                            .onFailure { Log.w("提示协议变更失败：" + it.message) }
                    }
                }
            }
        }
        runCatching {
            val loader = application.classLoader
            val installed = SettingsHook.installConsentEntry(HostApi(loader), locateSettingsEntry(loader))
            Log.i("Q 音助手：等待使用确认，更多入口已安装 $installed 处")
        }.onFailure { Log.w("Q 音助手：设置入口安装失败（${it.javaClass.simpleName}）") }
    }

    private fun initializeApplication(application: Application, packageName: String) {
        val moduleStart = SystemClock.elapsedRealtime()
        HookEnv.appContext = application
        val isMainProcess = !HookEnv.processName.contains(":")
        if (isMainProcess) runCatching { CrashReport.install(application) }.onFailure { Log.e(it) }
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
        if (isMainProcess) {
            StartupDiagnostics.measure("加载", "QMHelper APK 资源") {
                HookEnv.loadModuleResources(application)?.let { HookEnv.moduleResources = it }
            }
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
            Log.done("QMHelper version: ${BuildConfig.MODULE_VERSION_NAME}(${BuildConfig.MODULE_VERSION_CODE}) from ${HookEnv.moduleApkPath}")
            if (Log.level >= Log.LEVEL_FULL) {
                runCatching {
                    val apk = java.io.File(HookEnv.moduleApkPath)
                    Log.step("模块 APK：${apk.length()} 字节，mtime=${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(apk.lastModified()))}")
                }
                Log.step("QQMusic version: $packageName@$hostVersionName($hostVersionCode) (${if (is64) "64" else "32"}bit)")
                Log.step("SDK: ${Build.VERSION.RELEASE}(${Build.VERSION.SDK_INT}); Phone: ${Build.BRAND} ${Build.MODEL}")
                Log.step("Config: ${sPrefs.all.mapValues { (_, v) -> if (v is Boolean) v else v?.javaClass?.simpleName }}")
            }

            val hookStart = SystemClock.elapsedRealtime()
            StartupDiagnostics.measure("初始化", "定位和安装 Hook", logcat = true) { startHook(allHooks()) }
            val hookTime = SystemClock.elapsedRealtime() - hookStart
            Log.i("模块启动：准备 ${hookStart - moduleStart} ms，定位和安装 Hook $hookTime ms")
            DailySignIn.schedule()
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

    /** 记录宿主前台 Activity：设置面板是宿主窗口上的 Dialog，挂 Activity#onResume 最省。 */
    private fun installActivityTracker() = runCatching {
        android.app.Activity::class.java
            .getDeclaredMethod("onResume")
            .apply { isAccessible = true }
            .hookUpdateEntry { param ->
                val activity = param.thisObject as? android.app.Activity ?: return@hookUpdateEntry
                if (activity.packageName != TARGET_PACKAGE) return@hookUpdateEntry
                if (HotfixGate.blocked) {
                    // Activity.onResume 的基类回调早于宿主页面完成初始化。
                    activity.window.decorView.postDelayed({ HotfixGate.show(activity) }, 800L)
                    return@hookUpdateEntry
                }
                HookEnv.recordActivity(activity)
                StartupDiagnostics.activityResumed(activity)
                if (HookEnv.appContext != null) {
                    PlayerOverlayTrace.onResume(activity)
                    CoverSweeper.onHostResumed()
                    DailySignIn.schedule()
                }
            }
        Log.step("已挂 Activity#onResume（用于定位模块设置面板的宿主窗口）")
    }.onFailure { Log.w("挂 Activity#onResume 失败：${it.message}") }

    private fun allHooks(): List<BaseHook> {
        val debugHooks = buildVariantHooks()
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
            NetworkReminderHook,
            MiscHook,
            SingerPromotionHook,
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

    /** 逐个安装 Hook 并汇总报告；单个功能失败不影响其它功能。 */
    private fun startHook(hooks: List<BaseHook>) {
        val results = hooks.map { hook ->
            StartupDiagnostics.measure("安装功能", hook.feature) { hook.hook() }
        }
        HookReporter.remember(results)

        val failed = results.firstOrNull { !it.ok }
        Log.done(
            "钩子汇总：${HookReporter.counts(results)}" +
                "（host=${HostProfile.describe()}，历史验证=${HostProfile.verifiedVersionCodes.joinToString("/")}）"
        )
        for (r in results) {
            fun line() = r.toLogLine(HostProfile.hostVersionCode, HostProfile.targetVersionCode)
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event(
                "hookPlan", "feature=${r.feature} status=${r.status} installed=${r.installed} host=${HostProfile.hostVersionCode} locator=${r.locator}",
            )
            when {
                r.status == HookStatus.SUCCESS || r.status == HookStatus.SKIPPED -> Log.stepWhenEnabled { line() }
                else -> Log.w(line())
            }
        }
        if (failed != null) {
            BannerTips.error(string(R.string.hook_error, failed.toLogLine(HostProfile.hostVersionCode, HostProfile.targetVersionCode)))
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