package me.kofua.qmhelper.hook

import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

/**
 * 净化开屏：把所有「开屏展示类型」方法直接返回 `NO_AD`，并让广告管理器取不到广告。
 *
 * 宿主那侧的类型枚举是 `com.tencentmusic.ad.core.constant.SplashShowType`，
 * 这里只按「返回类型等于这个枚举」来批量匹配，不写死方法名——宿主改名也不影响。
 */
object SplashHook : HostFeatureHook("SplashHook") {

    private const val KEY = "purify_splash"

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY, false)) return AdapterResult.skipped()

        val showType = host.clazz(ClassLocator("com.tencentmusic.ad.core.constant.SplashShowType"))
        val noAd = showType?.let { RobustReflection.staticField(it, "NO_AD") }
        if (noAd == null) {
            Log.w("净化开屏：SplashShowType.NO_AD 拿不到，跳过展示类型替换")
        }

        val adapter = hookInfo.splashAdapter.from(classLoader)
        var installed = 0
        if (noAd != null) {
            installed += host.hookBeforeAll(adapter, { it.returnType == showType }) { param ->
                param.result = noAd
            }
        }

        val adManagerOwner = hookInfo.adManager.clazz.from(classLoader)
        if (host.replace(host.methodOf(adManagerOwner, hookInfo.adManager.get)) { null }) installed++

        if (installed > 0) Log.done("净化开屏：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }
}