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

    /** 宿主进程的 classloader。 */
    @Volatile
    var classLoader: ClassLoader? = null

    /** 宿主进程的 Application context。 */
    @Volatile
    var appContext: Application? = null

    /** 本模块 APK 里的 Resources（可以读本模块的 string-array / drawable）。 */
    @Volatile
    var moduleResources: Resources? = null

    /** 本模块 APK 的路径。 */
    @Volatile
    var moduleApkPath: String = ""

    /** 本模块自己的 ApplicationInfo（nativeLibraryDir 从这里拿）。 */
    @Volatile
    var moduleApplicationInfo: ApplicationInfo? = null

    /** 当前进程名（框架在 onModuleLoaded 里给出）。 */
    @Volatile
    var processName: String = ""

    /** 宿主当前处于前台（已 resume 未 finish）的 Activity，NULL 表示没有。 */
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

    /**
     * 统一日志出口。
     *
     * 优先走框架的 [XposedModule.log]（会进 LSPosed 的模块日志，跟 logcat 都看得到），
     * 框架还没挂上时退回 android.util.Log。
     */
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