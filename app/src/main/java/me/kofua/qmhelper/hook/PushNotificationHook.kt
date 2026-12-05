package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

object PushNotificationHook : HostFeatureHook("PushNotificationHook") {
    const val PREF_BLOCK_PROMOTIONAL_PUSH = "block_promotional_push"

    private val targets = mapOf(
        FeatureMethod.PUSH_ALL_SONGS to "全曲库免费听到期通知",
        FeatureMethod.PUSH_FREE_MODE to "免费模式到期通知",
        FeatureMethod.PUSH_CAR_AD to "车载广告通知",
    )

    fun isSupported() = targets.keys.any(hookInfo.featureMethods::containsKey)

    override fun install(host: HostApi): AdapterResult {
        if (!isSupported()) return AdapterResult.skipped()

        val prefs = sPrefs
        val installed = targets.count { (target, label) ->
            val method = host.featureMethod(target)
            if (method?.returnType != Void.TYPE) return@count false
            host.hookBefore(method) { param ->
                if (prefs.getBoolean(PREF_BLOCK_PROMOTIONAL_PUSH, false)) {
                    param.result = null
                    Log.step("推送拦截：已拦截$label")
                }
            }
        }
        return AdapterResult.ok(installed)
    }
}
