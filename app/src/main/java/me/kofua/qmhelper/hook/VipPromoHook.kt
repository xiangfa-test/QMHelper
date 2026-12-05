package me.kofua.qmhelper.hook

import android.content.SharedPreferences
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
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

    fun supportsHomeBanner() = listOf(
        FeatureMethod.HOME_VIP_PLACE, FeatureMethod.HOME_VIP_INSERT, FeatureMethod.HOME_VIP_DIALOG,
        FeatureMethod.LONG_AUDIO_BANNER, FeatureMethod.LONG_AUDIO_DIALOG, FeatureMethod.MINIBAR_SHOW,
    ).any(hookInfo.featureMethods::containsKey)

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        val homeSupported = supportsHomeBanner()
        val hidePlayerReminder = prefs.getBoolean(PREF_HIDE_VIP_REMINDER, true)
        if (!homeSupported && !hidePlayerReminder) return AdapterResult.skipped()

        var installed = 0
        if (homeSupported && host.hookBefore(host.featureMethod(FeatureMethod.HOME_VIP_PLACE)) { param ->
                if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                    // 首次插入和刷新时重新定位都把 null 视为未找到可插入的位置。
                    param.result = null
                    logHomeBlock()
                }
            }
        ) installed++

        if (homeSupported) {
            // 运营分支会在插入卡片之前触发自动购买提醒。false 表示本次未插入。
            if (host.hookBefore(host.featureMethod(FeatureMethod.HOME_VIP_INSERT)) { param ->
                    if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                        param.result = false
                        logHomeBlock()
                    }
                }) installed++
            if (host.hookBefore(host.featureMethod(FeatureMethod.HOME_VIP_DIALOG)) { param ->
                    if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) param.result = null
                }) installed++
            installed += hookLongAudioPromos(host, prefs)
            if (hookMinibarPromo(host, prefs)) installed++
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
        if (host.hookBefore(host.featureMethod(FeatureMethod.LONG_AUDIO_BANNER)) { param ->
                if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                    param.result = null
                    if (longAudioBannerBlocked.compareAndSet(false, true)) {
                        Log.done("会员推广：已拦截首页有声书会员横条")
                    }
                }
            }) installed++

        // 只跳过自动提醒的页面展示，沿用宿主的购买配置和主动入口。
        if (host.hookBefore(host.featureMethod(FeatureMethod.LONG_AUDIO_DIALOG)) { param ->
                if (prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)) {
                    param.result = null
                    if (longAudioPopupBlocked.compareAndSet(false, true)) {
                        Log.done("会员推广：已拦截自动弹出的有声书购买提醒")
                    }
                }
            }) installed++
        return installed
    }

    private fun hookMinibarPromo(host: HostApi, prefs: SharedPreferences): Boolean {
        val show = host.featureMethod(FeatureMethod.MINIBAR_SHOW) ?: return false
        val dismiss = host.featureMethod(FeatureMethod.MINIBAR_DISMISS) ?: return false
        val content = host.featureMethod(FeatureMethod.MINIBAR_TEXT) ?: return false
        if (show.returnType != Void.TYPE || dismiss.returnType != Void.TYPE ||
            show.parameterTypes.firstOrNull() != content.declaringClass || content.returnType != String::class.java
        ) return false

        val reportedSubscription = AtomicBoolean(false)
        val reportedDts = AtomicBoolean(false)
        val membershipLabels = listOf("开通会员", "开通绿钻", "开通超级会员", "开通VIP")

        return host.hookBefore(show) { param ->
            val hideSubscription = prefs.getBoolean(PREF_HIDE_HOME_VIP_BANNER, true)
            val hideDts = prefs.getBoolean(CommonAdsHook.PREF_BLOCK_COMMON_ADS, false)
            if (!hideSubscription && !hideDts) return@hookBefore
            val tip = param.args.firstOrNull() ?: return@hookBefore
            val text = runCatching { content.invoke(tip) as? String }.getOrNull()?.filterNot(Char::isWhitespace)
                ?: return@hookBefore
            val dts = hideDts && isDtsPromotion(text)
            val subscription = hideSubscription && membershipLabels.any { it in text } &&
                ("立即开通" in text || "享上亿曲库" in text || "开通VIP畅享" in text)
            if (!dts && !subscription) return@hookBefore

            // Reuse the same dismissal as the host's rejected-tip path.
            runCatching { dismiss.invoke(param.thisObject, 1, true) }
            param.result = null
            if (dts) {
                if (reportedDts.compareAndSet(false, true)) Log.i("推广：已屏蔽底部播放栏 DTS 音效横条")
            } else if (reportedSubscription.compareAndSet(false, true)) {
                Log.i("会员推广：已屏蔽底部播放栏开通提醒")
            }
        }
    }

    internal fun isDtsPromotion(text: String): Boolean =
        text.contains("DTS音效", ignoreCase = true) && ("影院级听觉盛宴" in text || "立即使用" in text)

    private fun blockPlayerReminder(host: HostApi): Boolean {
        val anchor = hookInfo.vipWeakReminder
        val owner = anchor.clazz.from(classLoader)
        val method = host.methodOf(owner, anchor.showDialog) ?: return false
        if (method.returnType != Void.TYPE) return false
        val installed = host.replace(method) { null }
        if (installed) Log.done("会员推广：已接管播放页会员弱提醒（${method.declaringClass.simpleName}#${method.name}）")
        return installed
    }
}
