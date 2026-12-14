package me.kofua.qmhelper.hook

import android.os.Build
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import io.github.liuran001.mmliquidglass.MusicNavigation
import me.kofua.qmhelper.utils.HookCallback
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.StartupDiagnostics

/** The refresh and selection callbacks share one first-layout measurement per installation. */
@RequiresApi(Build.VERSION_CODES.S)
internal fun navigationRefreshCallback(): HookCallback {
    var measuredInitialLayout = false
    return callback@{ call ->
        val bar = call.thisObject as? ViewGroup ?: return@callback
        // The host updates labels and icons first. Selection and drawing stay on the UI thread.
        bar.post {
            runCatching {
                if (StartupDiagnostics.isRecording && !measuredInitialLayout
                    && bar.isAttachedToWindow && bar.width > 0
                ) {
                    measuredInitialLayout = true
                    StartupDiagnostics.measure("布局", "液态玻璃底栏首次绑定", logcat = true) {
                        MusicNavigation.refresh(bar)
                    }
                } else {
                    MusicNavigation.refresh(bar)
                }
            }.onFailure { Log.w("液态玻璃：底部导航初始化失败 ${it.message}") }
        }
    }
}
