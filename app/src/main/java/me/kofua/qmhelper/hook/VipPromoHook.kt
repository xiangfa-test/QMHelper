package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** 首页的会员优惠及购买提醒，以及播放页的会员弱提醒。 */
object VipPromoHook : HostFeatureHook("VipPromoHook") {

    const val PREF_HIDE_VIP_REMINDER = "hide_vip_weak_reminder"
    const val PREF_HIDE_HOME_VIP_BANNER = "hide_home_vip_banner"

    private val homeBannerBlocked = AtomicBoolean(false)

    fun supportsHomeBanner() = HostProfile.hostVersionCode == QmLocators.PROMO_HOST_VERSION

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        val homeSupported = supportsHomeBanner()
        val hidePlayerReminder = prefs.getBoolean(PREF_HIDE_VIP_REMINDER, true)
        if (!homeSupported && !hidePlayerReminder) return AdapterResult.skipped()

        var installed = 0
        if (homeSupported && host.hookBefore(QmLocators.homeVipBannerPlacement) { param ->
                if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                    // 首次插入和刷新时重新定位都把 null 视为未找到可插入的位置。
                    param.result = null
                    logHomeBlock()
                }
            }
        ) installed++

        if (homeSupported) {
            // 运营分支会在插入卡片之前触发自动购买提醒。false 表示本次未插入。
            if (host.hookBefore(QmLocators.homeVipOperation) { param ->
                    if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                        param.result = false
                        logHomeBlock()
                    }
                }) installed++
            if (host.hookBefore(QmLocators.homeVipPurchaseReminder) { param ->
                    if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) param.result = null
                }) installed++
        }
        if (hidePlayerReminder && blockPlayerReminder(host)) installed++
        return if (installed > 0) AdapterResult.ok(installed) else AdapterResult.failed("会员推广锚点未安装")
    }

    private fun logHomeBlock() {
        if (homeBannerBlocked.compareAndSet(false, true)) Log.done("会员推广：已拦截首页会员优惠")
    }

    private fun blockPlayerReminder(host: HostApi): Boolean {
        val installed = host.replace(
            MethodLocator(
                QmLocators.vipWeakReminderDelegate,
                QmLocators.VIP_WEAK_REMINDER_METHOD,
                QmLocators.vipWeakReminderParams,
                "播放页会员弱提醒",
            ),
        ) { null }
        if (installed) Log.done("会员推广：已屏蔽播放页会员弱提醒")
        return installed
    }
}
