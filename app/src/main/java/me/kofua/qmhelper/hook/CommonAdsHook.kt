package me.kofua.qmhelper.hook

import android.content.SharedPreferences
import android.net.Uri
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import org.json.JSONObject

/**
 * 过滤带广告标记的推广，以及单独下发的广告卡片和弹窗。
 *
 * 判定沿用宿主自己的字段：`creative.option.isShowAdMark` 或 `madAdInfo.adTag == "广告"`。
 * 字段读取全部走 [RobustReflection]，某个版本少一个字段也只是少一条判定，不会打断整条 hook。
 */
object CommonAdsHook : HostFeatureHook("CommonAdsHook") {

    private const val KEY = "block_common_ads"
    const val PREF_HIDE_MINE_PROFILE_PROMOTION = "hide_mine_profile_promotion"

    fun supportsMineProfilePromotion() = HostProfile.hostVersionCode == QmLocators.PROMO_HOST_VERSION
    private const val FREE_LISTEN_PROMO_PAGE = "dialog_advip_countdown"

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs

        var installed = 0
        hookInfo.adResponseData.item.forEach { item ->
            val owner = item.clazz.from(classLoader)
            item.getAds.forEach { spec ->
                val method = host.methodOf(owner, spec)
                if (host.hookAfter(method) { param ->
                    if (prefs.getBoolean(KEY, false)) filterAds(param.result)
                }) installed++
            }
        }
        // 横幅请求直接返回空
        val bannerOwner = hookInfo.bannerManager.clazz.from(classLoader)
        if (host.hookBefore(host.methodOf(bannerOwner, hookInfo.bannerManager.requestAd)) {
                if (prefs.getBoolean(KEY, false)) it.result = null
            }) installed++

        if (HostProfile.hostVersionCode == QmLocators.MINE_ADS_HOST_VERSION) {
            installed += hookSeparatePromotions(host, prefs)
        }

        if (supportsMineProfilePromotion()) {
            installed += QmLocators.mineProfilePromotions.count { locator ->
                host.hookBefore(locator) { param ->
                    if (prefs.getBoolean(PREF_HIDE_MINE_PROFILE_PROMOTION, true)) param.result = null
                }
            }
        }
        if (installed > 0) Log.done("推广：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    private fun hookSeparatePromotions(host: HostApi, prefs: SharedPreferences): Int {
        var installed = listOf(QmLocators.mineMiddleAd, QmLocators.mineAdBanner, QmLocators.freeListenPromoDialog)
            .count { locator ->
                host.hookBefore(locator) { param ->
                    if (prefs.getBoolean(KEY, false) ||
                        (locator == QmLocators.mineAdBanner && prefs.getBoolean(PREF_HIDE_MINE_PROFILE_PROMOTION, true))
                    ) param.result = null
                }
            }

        // 同一个免费试听推广页也可由服务端配置通过 Kuikly 路由打开。
        if (host.hookBefore(QmLocators.kuiklyRoute) { param ->
                val route = param.args.getOrNull(1) as? String ?: return@hookBefore
                if (FREE_LISTEN_PROMO_PAGE in route && prefs.getBoolean(KEY, false) && isFreeListenPromo(route)) {
                    param.result = null
                }
            }
        ) installed++
        return installed
    }

    private fun isFreeListenPromo(route: String): Boolean = runCatching {
        val uri = Uri.parse(route)
        if (uri.scheme != "qqmusic" || uri.host != "qq.com" || uri.path != "/ui/openKuikly") {
            return false
        }
        val pageOptions = uri.getQueryParameter("p") ?: return false
        JSONObject(pageOptions).optString("page_name") == FREE_LISTEN_PROMO_PAGE
    }.getOrDefault(false)

    /** 从广告列表里摘掉带标记的条目。 */
    private fun filterAds(result: Any?) {
        val ads = result as? MutableList<*> ?: return
        for (i in ads.size - 1 downTo 0) {
            val ad = ads[i] ?: continue
            val showAdMark = RobustReflection.getBoolean(
                RobustReflection.get(ad, "creative")?.let { RobustReflection.get(it, "option") },
                "isShowAdMark",
            )
            val adTag = RobustReflection.getString(
                RobustReflection.get(ad, "madAdInfo"),
                "adTag",
            )
            if (showAdMark || adTag == "广告") ads.removeAt(i)
        }
    }
}