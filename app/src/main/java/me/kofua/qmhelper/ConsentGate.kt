package me.kofua.qmhelper

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import io.github.libxposed.api.XposedModule
import me.kofua.qmhelper.hook.SettingsHook
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.setting.HotfixGate
import me.kofua.qmhelper.setting.ModuleConsent
import me.kofua.qmhelper.utils.*
import java.util.concurrent.atomic.AtomicBoolean

/** Handles consent gating and the one-time Application.onCreate bridge. */
internal class ConsentGate {
    private val initialized = AtomicBoolean()
    private var consentAtLoad: Boolean? = null

    fun featuresEnabled(dataDir: String?): Boolean =
        consentAtLoad ?: (ModuleConsent.isAccepted(dataDir) && !HotfixGate.load(dataDir)).also { enabled ->
            Log.consentEntryOnly = !enabled
            consentAtLoad = enabled
        }

    fun installApplicationHook(
        packageName: String,
        enabled: Boolean,
        initialize: (Application, String) -> Unit,
    ) = try {
        Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate", Application::class.java)
            .hookAround { chain ->
                val application = chain.args.getOrNull(0) as? Application
                if (application?.packageName != packageName || !initialized.compareAndSet(false, true)) {
                    return@hookAround chain.proceed()
                }
                if (enabled) {
                    initialize(application, packageName)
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

    fun initializeConsentEntry(application: Application) {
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

}
