package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

/**
 * 会员推广：播放页的会员弱提醒（「豪华绿钻专属特惠」这类卡片/弹窗）。
 *
 * 宿主在 `[showDialogIfReady]` 里决定是否弹出提醒，直接把这一步拦掉就不再构建推广页面。
 */
object VipPromoHook : HostFeatureHook("VipPromoHook") {

    const val PREF_HIDE_VIP_REMINDER = "hide_vip_weak_reminder"

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(PREF_HIDE_VIP_REMINDER, true)) return AdapterResult.skipped()

        val method = host.method(
            MethodLocator(
                QmLocators.vipWeakReminderDelegate,
                QmLocators.VIP_WEAK_REMINDER_METHOD,
                QmLocators.vipWeakReminderParams,
                "播放页会员弱提醒",
            ),
        )
        if (method == null) return AdapterResult.failed("会员弱提醒锚点缺失")
        if (!host.replace(method) { null }) return AdapterResult.failed("会员弱提醒 hook 安装失败")
        Log.done("会员推广：已屏蔽播放页会员弱提醒")
        return AdapterResult.ok(1)
    }
}