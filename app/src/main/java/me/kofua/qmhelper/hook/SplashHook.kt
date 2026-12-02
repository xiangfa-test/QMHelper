package me.kofua.qmhelper.hook

import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

object SplashHook : HostFeatureHook("SplashHook") {

    private const val KEY = "purify_splash"
    private const val NO_AD_CODE = 300005

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY, false)) return AdapterResult.skipped()

        val owner = hookInfo.splashAdapter.name
        if (owner.isEmpty()) return AdapterResult.failed("开屏广告适配器未定位")
        val select = host.method(MethodLocator(owner, "handleSplashWeightSort", note = "开屏广告选择"))
            ?: return AdapterResult.failed("开屏广告选择方法未定位")
        val publish = host.method(MethodLocator(owner, "postSplashResult", listOf("boolean", "boolean")))
            ?: return AdapterResult.failed("开屏广告结果发布方法未定位")
        if (select.returnType.name != "kotlin.Triple") {
            return AdapterResult.failed("开屏广告选择结果类型不兼容")
        }

        val showType = host.clazz(ClassLocator("com.tencentmusic.ad.core.constant.SplashShowType"))
            ?: return AdapterResult.failed("开屏广告展示类型未定位")
        if (publish.returnType != showType) return AdapterResult.failed("开屏广告发布结果类型不兼容")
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
