package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** 拦截首页推荐的自动刷新来源，保留通用的列表加载与手势回调。 */
object HomeFeedRefreshHook : BaseHook("HomeFeedRefreshHook") {
    const val PREF_DISABLE_AUTO_REFRESH = "disable_home_auto_refresh"

    private fun hasMetadata() = listOf(
        FeatureMethod.HOME_AD_REFRESH, FeatureMethod.HOME_RADIO_REFRESH, FeatureMethod.HOME_SEARCH_REFRESH_EVENT,
    ).any(hookInfo.featureMethods::containsKey)

    private fun radioPending(host: HostApi, refresh: Method?) =
        refresh?.let { host.locator.field(it.declaringClass, hookInfo.homeRadioRefreshPending) }
            ?.takeIf { it.type == Boolean::class.javaPrimitiveType }

    internal fun isSupported(host: HostApi) = hasMetadata() && (
        host.method(QmLocators.homeFeedCrossDayRefresh) != null ||
            host.method(QmLocators.homeFeedSwitchToRecommendations) != null ||
            host.featureMethod(FeatureMethod.HOME_AD_REFRESH) != null ||
            radioPending(host, host.featureMethod(FeatureMethod.HOME_RADIO_REFRESH)) != null ||
            (host.featureMethod(FeatureMethod.HOME_SEARCH_REFRESH_EVENT) != null &&
                host.featureMethod(FeatureMethod.HOME_REFRESH_MESSAGE_TYPE) != null)
        )

    override fun install(host: HostApi) {
        if (!hasMetadata()) return

        val prefs = sPrefs
        val logged = ConcurrentHashMap.newKeySet<String>()
        fun enabled() = prefs.getBoolean(PREF_DISABLE_AUTO_REFRESH, false)
        fun report(reason: String) {
            ModuleDiagnostics.result("homeRefresh", reason)
            if (logged.add(reason)) Log.done("首页自动刷新：$reason")
        }

        var installed = 0
        if (host.hookAfter(QmLocators.homeFeedCrossDayRefresh) { param ->
                if (param.result == true && enabled()) {
                    param.result = false
                    report("已关闭宿主的跨天刷新条件")
                }
            }
        ) installed++
        if (host.hookBefore(QmLocators.homeFeedSwitchToRecommendations) { param ->
                if (param.args.firstOrNull() == true && enabled()) {
                    // 宿主继续切换标签，只取消切换时附带的刷新请求。
                    param.args[0] = false
                    report("已阻止切回推荐页时的刷新")
                }
            }
        ) installed++
        if (host.hookBefore(host.featureMethod(FeatureMethod.HOME_AD_REFRESH)) { param ->
                if (enabled()) {
                    param.result = null
                    report("已阻止背景广告触发的刷新")
                }
            }
        ) installed++

        val radioRefresh = host.featureMethod(FeatureMethod.HOME_RADIO_REFRESH)
        val pending = radioPending(host, radioRefresh)
        if (pending != null && host.hookBefore(radioRefresh) { param ->
                val frame = param.thisObject ?: return@hookBefore
                if (enabled() && pending.getBoolean(frame)) {
                    // 消费这次请求，避免滚动时重复尝试。
                    pending.setBoolean(frame, false)
                    param.result = null
                    report("已阻止有声内容触发的刷新")
                }
            }
        ) installed++

        val messageType = host.featureMethod(FeatureMethod.HOME_REFRESH_MESSAGE_TYPE)
        if (messageType != null && host.hookBefore(host.featureMethod(FeatureMethod.HOME_SEARCH_REFRESH_EVENT)) { param ->
                val message = param.args.firstOrNull() ?: return@hookBefore
                if (enabled() && messageType.invoke(message) == QmLocators.HOME_FEED_SEARCH_REFRESH_MESSAGE) {
                    param.result = null
                    report("已阻止搜索后返回时的刷新")
                }
            }
        ) installed++

        if (installed == 0) failed("首页自动刷新锚点未安装")
    }
}
