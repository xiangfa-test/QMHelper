package me.kofua.qmhelper.utils

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.Looper
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference

/** 单个宿主进程中的 libxposed 模块实例、应用上下文和模块资源。 */
object HookEnv {

    const val TAG = "QMHelper"

    @Volatile
    var module: XposedModule? = null
        private set

    @Volatile
    var classLoader: ClassLoader? = null

    @Volatile
    var appContext: Application? = null

    /** 本模块 APK 的 Resources。 */
    @Volatile
    var moduleResources: Resources? = null

    @Volatile
    var moduleApkPath: String = ""

    @Volatile
    var moduleApplicationInfo: ApplicationInfo? = null

    /** 当前进程名。 */
    @Volatile
    var processName: String = ""

    /** 宿主前台 Activity 的弱引用。 */
    @Volatile
    private var activityRef: WeakReference<Any>? = null

    val currentActivity: android.app.Activity?
        get() = (activityRef?.get() as? android.app.Activity)
            ?.takeIf { !it.isFinishing && !it.isDestroyed }

    fun recordActivity(activity: android.app.Activity) {
        activityRef = WeakReference(activity)
    }

    fun attach(instance: XposedModule, process: String) {
        module = instance
        processName = process
        val info = instance.moduleApplicationInfo
        moduleApplicationInfo = info
        moduleApkPath = info.sourceDir ?: info.publicSourceDir.orEmpty()
    }

    /** 为宿主进程提供独立的模块资源实例。 */
    fun loadModuleResources(context: Context): Resources? = runCatching {
        val path = moduleApkPath.ifEmpty { return null }
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
        AssetManager::class.java
            .getDeclaredMethod("addAssetPath", String::class.java)
            .apply { isAccessible = true }
            .invoke(assets, path)
        val base = context.resources
        Resources(assets, base.displayMetrics, base.configuration)
    }.onFailure {
        log(android.util.Log.WARN, TAG, "载入模块资源失败: ${it.message}", it)
    }.getOrNull()

    fun log(priority: Int, message: String) = log(priority, TAG, message, null)

    /** 统一日志出口：优先框架日志，框架未挂载时退回 android.util.Log。 */
    fun log(priority: Int, tag: String?, message: String, tr: Throwable? = null) {
        val text = if (tr == null) message else "$message\n${android.util.Log.getStackTraceString(tr)}"
        val instance = module
        if (instance != null) {
            runCatching { instance.log(priority, tag ?: TAG, text) }
                .onFailure { android.util.Log.println(priority, tag ?: TAG, text) }
        } else {
            android.util.Log.println(priority, tag ?: TAG, text)
        }
    }
}

fun currentApplication(): Application? =
    HookEnv.appContext ?: runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getMethod("currentApplication").invoke(null) as? Application
    }.getOrNull()

fun isMainThread(): Boolean = Looper.myLooper() == Looper.getMainLooper()
