package me.kofua.qmhelper

import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.*
import me.kofua.qmhelper.utils.*

/** Builds the ordered install plan and keeps per-hook result reporting out of the lifecycle entry. */
internal class HookInstallCoordinator {
    fun installAll() = startHook(allHooks())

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

}
