package me.kofua.qmhelper

import android.app.Activity
import me.kofua.qmhelper.hook.DailySignIn
import me.kofua.qmhelper.setting.HotfixGate
import me.kofua.qmhelper.utils.*

/** Tracks the host foreground Activity without retaining it strongly. */
internal class HostActivityTracker {
    fun install() = runCatching {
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

}
