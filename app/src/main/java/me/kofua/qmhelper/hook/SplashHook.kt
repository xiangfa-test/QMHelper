package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

object SplashHook : HostFeatureHook("SplashHook") {

    private const val KEY = "purify_splash"
    private const val NO_AD_CODE = 300005

    private fun selectionTarget(host: HostApi) =
        (host.featureMethod(FeatureMethod.SPLASH_SELECT)
            ?: hookInfo.splashAdapter.name.takeIf(String::isNotEmpty)?.let {
                host.method(MethodLocator(it, "handleSplashWeightSort"))
            })?.takeIf { it.returnType.name == "kotlin.Triple" }

    private fun publishTarget(host: HostApi) =
        (host.featureMethod(FeatureMethod.SPLASH_PUBLISH)
            ?: hookInfo.splashAdapter.name.takeIf(String::isNotEmpty)?.let {
                host.method(MethodLocator(it, "postSplashResult", listOf("boolean", "boolean")))
            })?.takeIf { it.returnType.name == "com.tencentmusic.ad.core.constant.SplashShowType" }

    internal fun isSupported(host: HostApi): Boolean = selectionTarget(host) != null && publishTarget(host) != null

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY, false)) return AdapterResult.skipped()

        val select = selectionTarget(host) ?: return AdapterResult.failed("开屏广告选择方法未定位或签名不兼容")
        val publish = publishTarget(host) ?: return AdapterResult.failed("开屏广告结果发布方法未定位或签名不兼容")
        val showType = publish.returnType
        val noAd = RobustReflection.staticField(showType, "NO_AD")?.takeIf(showType::isInstance)
            ?: return AdapterResult.failed("开屏广告无广告类型未定位")
        // 用宿主自己的 Triple，供 postSplashResult 继续执行 handleNoAd 并通知首页。
        val noAdSelection = runCatching {
            select.returnType.getConstructor(Any::class.java, Any::class.java, Any::class.java)
                .newInstance(noAd, NO_AD_CODE, "已隐藏开屏推广")
        }.getOrElse { return AdapterResult.failed("无法构造宿主的开屏选择结果：${it.message}") }

        if (!host.replace(select) { noAdSelection }) return AdapterResult.failed("开屏广告选择 Hook 安装失败")
        // 特性开屏可跳过权重选择。让它走同一条无广告分支，发布方法负责收尾。
        if (!host.hookBefore(publish) { it.args[1] = false }) {
            return AdapterResult(1, notes = listOf("特性开屏 Hook 安装失败"))
        }
        Log.done("净化开屏：已接管广告选择")
        return AdapterResult.ok(2)
    }
}
