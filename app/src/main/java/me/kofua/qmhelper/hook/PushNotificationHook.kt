package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

object PushNotificationHook : HostFeatureHook("PushNotificationHook") {
    const val PREF_BLOCK_PROMOTIONAL_PUSH = "block_promotional_push"

    fun isSupported() = HostProfile.hostVersionCode == QmLocators.PROMOTIONAL_PUSH_HOST_VERSION

    override fun install(host: HostApi): AdapterResult {
        if (!isSupported()) return AdapterResult.skipped()

        val prefs = sPrefs
        val installed = QmLocators.promotionalPushMethods.count { target ->
            val method = host.method(target)
            if (method?.returnType != Void.TYPE) return@count false
            host.hookBefore(method) { param ->
                if (prefs.getBoolean(PREF_BLOCK_PROMOTIONAL_PUSH, false)) {
                    param.result = null
                    Log.step("推送拦截：已拦截${target.note}")
                }
            }
        }
        return AdapterResult.ok(installed)
    }
}
