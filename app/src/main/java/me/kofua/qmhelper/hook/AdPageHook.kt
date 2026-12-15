package me.kofua.qmhelper.hook

import android.app.Activity
import android.os.Bundle
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.findMethodExactOrNull
import me.kofua.qmhelper.utils.hookAfter
import me.kofua.qmhelper.utils.sPrefs

/**
 * 广告页面拦截：激励视频和广告落地页。
 *
 * 这类广告是独立 Activity，弹出后盖住整个界面，只能等倒计时或手动关闭。
 * 这里在 `onCreate` 跑完后结束页面，用户看不到广告内容。
 *
 * 注意这两个页面本身没有实现 `onCreate`，反射会沿继承链拿到 `BaseActivity` /
 * `WebViewActivity` 的那一份。直接挂上去会把所有继承同一基类的页面一起关掉，
 * 所以必须用运行时的类名做一次精确匹配，只结束目标页面。
 */
object AdPageHook : BaseHook("AdPageHook") {

    const val PREF_BLOCK_AD_PAGE = "block_ad_page"

    override fun install(host: HostApi) {
        if (!sPrefs.getBoolean(PREF_BLOCK_AD_PAGE, true)) return

        var installed = 0
        for ((locator, note) in pages()) {
            if (blockPage(host, locator)) {
                installed++
                Log.step("广告页拦截：已接管「$note」")
            }
        }
        if (installed == 0) return failed("广告页锚点全部未命中")
        Log.done("广告页拦截：已接管 $installed 个页面")
    }

    private fun entry(host: HostApi, anchor: ClassLocator) =
        host.clazz(anchor)?.let { findMethodExactOrNull(it, "onCreate", Bundle::class.java) }

    internal fun isSupported(host: HostApi) = pages().any { (anchor, _) -> entry(host, anchor) != null }

    private fun blockPage(host: HostApi, anchor: ClassLocator): Boolean {
        val onCreate = entry(host, anchor) ?: return false
        return host.hookAfter(onCreate) { param ->
            val activity = param.thisObject as? Activity ?: return@hookAfter
            // onCreate 可能来自基类，只关类名完全一致的目标页面。
            if (activity.javaClass.name == anchor.anchor) activity.finish()
        }
    }

    private fun pages() = listOf(
        QmLocators.rewardAdActivity to "激励视频广告",
        QmLocators.gdtLandingPageActivity to "广点通广告落地页",
    )
}