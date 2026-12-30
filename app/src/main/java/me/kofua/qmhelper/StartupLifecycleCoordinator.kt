package me.kofua.qmhelper

import android.app.Application
import android.os.SystemClock
import me.kofua.qmhelper.utils.*

/** Owns optional startup timing output while the libxposed entry remains lifecycle-focused. */
internal class StartupLifecycleCoordinator(
    private val moduleLoadedAt: () -> Long,
    private val packageLoadedAt: () -> Long,
    private val packageLoadedDuration: () -> Long,
    private val packageReadyAt: () -> Long,
    private val packageReadyDuration: () -> Long,
) {
    fun start(application: Application, preferencesStarted: Long) {
        if (!sPrefs.getBoolean(StartupDiagnostics.KEY, false)) return
        val preferencesDuration = SystemClock.elapsedRealtime() - preferencesStarted
        StartupDiagnostics.start(application)
        StartupDiagnostics.event("生命周期", "LSPosed 加载模块", moduleLoadedAt())
        if (packageLoadedAt() != 0L) {
            StartupDiagnostics.event("初始化", "LSPosed onPackageLoaded", packageLoadedAt(), packageLoadedDuration())
        }
        StartupDiagnostics.event("初始化", "LSPosed onPackageReady", packageReadyAt(), packageReadyDuration())
        StartupDiagnostics.event("读取", "QMHelper 启动偏好", preferencesStarted, preferencesDuration)
    }

}
