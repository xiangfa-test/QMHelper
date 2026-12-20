package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

object PushNotificationHook : BaseHook("PushNotificationHook") {
    const val PREF_BLOCK_PROMOTIONAL_PUSH = "block_promotional_push"

    private val targets = mapOf(
        FeatureMethod.PUSH_ALL_SONGS to "全曲库免费听到期通知",
        FeatureMethod.PUSH_FREE_MODE to "免费模式到期通知",
        FeatureMethod.PUSH_CAR_AD to "车载广告通知",
    )

    private fun targetMethod(host: HostApi, target: FeatureMethod) =
        host.featureMethod(target)?.takeIf { it.returnType == Void.TYPE }

    internal fun isSupported(host: HostApi) = targets.keys.any { targetMethod(host, it) != null }

    override fun install(host: HostApi) {
        if (targets.keys.none(hookInfo.featureMethods::containsKey)) return

        val prefs = sPrefs
        targets.forEach { (target, label) ->
            val method = targetMethod(host, target) ?: return@forEach
            host.hookBefore(method) { param ->
                val block = prefs.getBoolean(PREF_BLOCK_PROMOTIONAL_PUSH, false)
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("push:$target", if (block) "BLOCKED" else "DISABLED")
                if (block) {
                    param.result = null
                    Log.step("推送拦截：已拦截$label")
                }
            }
        }
    }
}
