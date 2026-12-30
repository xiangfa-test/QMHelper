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
    private val consentGate = ConsentGate()
    private val startupLifecycle by lazy {
        StartupLifecycleCoordinator(
            { moduleLoadedAt }, { packageLoadedAt }, { packageLoadedDuration },
            { packageReadyAt }, { packageReadyDuration },
        )
    }
    private val activityTracker = HostActivityTracker()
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
        if (consentGate.featuresEnabled(param.applicationInfo.dataDir)) disableTinker(param.defaultClassLoader)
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
        val enabled = consentGate.featuresEnabled(param.applicationInfo.dataDir)
        val mainProcess = !HookEnv.processName.contains(":")
        if (HotfixGate.blocked) {
            if (mainProcess) {
                activityTracker.install()
            }
            return
        }
        if (enabled) {
            Log.done("模块已加载：process=${HookEnv.processName} api=$apiVersion framework=$frameworkName $frameworkVersion")
            Log.step("模块路径：${HookEnv.moduleApkPath}")
            disableTinker(param.classLoader)
            if (mainProcess) activityTracker.install()
        }
        if (enabled || mainProcess) consentGate.installApplicationHook(param.packageName, enabled, ::initializeApplication)
        packageReadyDuration = SystemClock.elapsedRealtime() - packageReadyAt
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
            startupLifecycle.start(application, moduleStart)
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
            StartupDiagnostics.measure("初始化", "定位和安装 Hook", logcat = true) { installHooks() }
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

    /** Installs the ordered Hook plan and reports every feature. */
    private fun installHooks() = HookInstallCoordinator().installAll()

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