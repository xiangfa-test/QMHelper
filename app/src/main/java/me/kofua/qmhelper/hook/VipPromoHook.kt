package me.kofua.qmhelper.hook

import android.content.SharedPreferences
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
    private val longAudioBannerBlocked = AtomicBoolean(false)
    private val longAudioPopupBlocked = AtomicBoolean(false)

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
            installed += hookLongAudioPromos(host, prefs)
            if (hookMinibarSubscriptionPromo(host, prefs)) installed++
        }
        if (hidePlayerReminder && blockPlayerReminder(host)) installed++
        return if (installed > 0) AdapterResult.ok(installed) else AdapterResult.failed("会员推广锚点未安装")
    }

    private fun logHomeBlock() {
        if (homeBannerBlocked.compareAndSet(false, true)) Log.done("会员推广：已拦截首页会员优惠")
    }

    private fun hookLongAudioPromos(host: HostApi, prefs: SharedPreferences): Int {
        var installed = 0
        // 在广告管理器向推荐列表插入横条前过滤，保留标题和节目列表。
        if (host.hookBefore(QmLocators.homeLongAudioVipBanner) { param ->
                if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                    param.result = null
                    if (longAudioBannerBlocked.compareAndSet(false, true)) {
                        Log.done("会员推广：已拦截首页有声书会员横条")
                    }
                }
            }) installed++

        // 只跳过自动提醒的页面展示，沿用宿主的购买配置和主动入口。
        if (host.hookBefore(QmLocators.longAudioVipPurchasePopup) { param ->
                if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                    param.result = null
                    if (longAudioPopupBlocked.compareAndSet(false, true)) {
                        Log.done("会员推广：已拦截自动弹出的有声书购买提醒")
                    }
                }
            }) installed++
        return installed
    }

    private fun hookMinibarSubscriptionPromo(host: HostApi, prefs: SharedPreferences): Boolean {
        val show = host.method(QmLocators.showMinibarTopTip) ?: return false
        val dismiss = host.method(QmLocators.dismissMinibarTopTip) ?: return false
        val content = host.method(QmLocators.minibarTipContent) ?: return false
        if (show.returnType != Void.TYPE || dismiss.returnType != Void.TYPE ||
            show.parameterTypes.firstOrNull() != content.declaringClass || content.returnType != String::class.java
        ) return false

        val reported = AtomicBoolean(false)
        return host.hookBefore(show) { param ->
            val tip = param.args.firstOrNull() ?: return@hookBefore
            if (!prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) return@hookBefore
            val text = runCatching { content.invoke(tip) as? String }.getOrNull()?.filterNot(Char::isWhitespace)
                ?: return@hookBefore
            val subscription = "开通会员" in text || "开通绿钻" in text || "开通超级会员" in text
            if (subscription && ("立即开通" in text || "享上亿曲库" in text)) {
                // Reuse the same dismissal as the host's rejected-tip path.
                runCatching { dismiss.invoke(param.thisObject, 1, true) }
                param.result = null
                if (reported.compareAndSet(false, true)) Log.i("会员推广：已屏蔽底部播放栏开通提醒")
            }
        }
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
