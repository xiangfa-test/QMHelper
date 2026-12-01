package me.kofua.qmhelper.hook

import android.app.Activity
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

/**
 * 广告页面拦截：激励视频和广告落地页。
 *
 * 这类广告是独立 Activity，弹出后盖住整个界面，只能等倒计时或手动关闭。
 * 这里在 `onCreate` 跑完后立刻结束页面，用户看不到广告内容，宿主也不会停在广告页。
 */
object AdPageHook : HostFeatureHook("AdPageHook") {

    const val PREF_BLOCK_AD_PAGE = "block_ad_page"

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(PREF_BLOCK_AD_PAGE, true)) return AdapterResult.skipped()

        var installed = 0
        for ((locator, note) in pages()) {
            val onCreate = host.method(
                MethodLocator(locator.anchor, "onCreate", listOf("android.os.Bundle"), note),
            ) ?: continue
            if (host.hookAfter(onCreate) { param ->
                    // 广告页只在 onCreate 之后结束，避开宿主的 super.onCreate 检查。
                    (param.thisObject as? Activity)?.finish()
                }
            ) {
                installed++
                Log.step("广告页拦截：已接管「$note」")
            }
        }
        if (installed == 0) return AdapterResult.failed("广告页锚点全部未命中")
        Log.done("广告页拦截：已接管 $installed 个页面")
        return AdapterResult.ok(installed)
    }

    private fun pages() = listOf(
        QmLocators.rewardAdActivity to "激励视频广告",
        QmLocators.gdtLandingPageActivity to "广点通广告落地页",
    )
}