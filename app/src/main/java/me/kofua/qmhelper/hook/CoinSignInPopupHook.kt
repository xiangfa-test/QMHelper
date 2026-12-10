package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** Suppresses the launch-time coin promotion without changing sign-in requests. */
object CoinSignInPopupHook : HostFeatureHook("CoinSignInPopupHook") {
    const val PREF_ENABLED = "hide_coin_signin_popup"

    override fun install(host: HostApi): AdapterResult {
        val strategy = host.featureMethod(FeatureMethod.COIN_POPUP_STRATEGY)
            ?: return AdapterResult.failed("未定位到金币弹窗策略")
        val push = host.featureMethod(FeatureMethod.COIN_POPUP_PUSH)
            ?: return AdapterResult.failed("未定位到金币弹窗替代推送")
        val logged = AtomicBoolean(false)
        // Install the replacement suppression first. Never redirect the dialog if that fails.
        if (!host.hookBefore(push) { call ->
                if (sPrefs.getBoolean(PREF_ENABLED, true)) {
                    call.result = null
                    if (logged.compareAndSet(false, true)) Log.done("金币弹窗：已屏蔽启动签到推送")
                }
            }) return AdapterResult.failed("金币弹窗替代推送 Hook 安装失败")

        // The host completes its universal dialog queue before dispatching this replacement.
        val installed = host.hookBefore(strategy) { call ->
            if (sPrefs.getBoolean(PREF_ENABLED, true) &&
                (call.args.getOrNull(0) as? Number)?.toLong() == 108102L &&
                (call.args.getOrNull(1) as? Number)?.toInt() == 0
            ) {
                call.result = true
                if (logged.compareAndSet(false, true)) Log.done("金币弹窗：已屏蔽每日签到金币弹窗")
            }
        }
        return if (installed) AdapterResult.ok(2) else AdapterResult.failed("金币弹窗策略 Hook 安装失败")
    }
}
