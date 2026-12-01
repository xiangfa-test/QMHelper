package me.kofua.qmhelper.hook

import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

/**
 * 屏蔽带「广告」标记的三方推广。
 *
 * 判定沿用宿主自己的字段：`creative.option.isShowAdMark` 或 `madAdInfo.adTag == "广告"`。
 * 字段读取全部走 [RobustReflection]，某个版本少一个字段也只是少一条判定，不会打断整条 hook。
 */
object CommonAdsHook : HostFeatureHook("CommonAdsHook") {

    private const val KEY = "block_common_ads"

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

        if (installed > 0) Log.done("三方推广：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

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