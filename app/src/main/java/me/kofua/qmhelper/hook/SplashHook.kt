package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

object SplashHook : HostFeatureHook("SplashHook") {

    private const val KEY = "purify_splash"
    private const val NO_AD_CODE = 300005
    private const val COLD_ELIGIBLE = 0
    private const val COLD_SKIP_REASON = 7
    private const val COLD_NO_AD_STAGE = 2
    private val coldAdStages = setOf(1, 3, 4, 5, 6, 7)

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

    private fun coldEligibility(host: HostApi) = host.featureMethod(FeatureMethod.SPLASH_COLD_ELIGIBILITY)
        ?.takeIf { it.returnType == Int::class.javaPrimitiveType && it.parameterCount == 0 }

    private fun coldStage(host: HostApi) = host.featureMethod(FeatureMethod.SPLASH_COLD_STAGE)
        ?.takeIf { it.returnType == Int::class.javaPrimitiveType && it.parameterCount == 0 }

    private fun coldView(host: HostApi) = host.featureMethod(FeatureMethod.SPLASH_COLD_VIEW)
        ?.takeIf { View::class.java.isAssignableFrom(it.returnType) && it.parameterCount == 0 }

    private fun warmGate(host: HostApi, feature: FeatureMethod) = host.featureMethod(feature)
        ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType }

    internal fun isSupported(host: HostApi): Boolean =
        (selectionTarget(host) != null && publishTarget(host) != null) ||
            coldEligibility(host) != null ||
            (coldStage(host) != null && coldView(host) != null) ||
            warmGate(host, FeatureMethod.SPLASH_WARM_ACTIVITY) != null ||
            warmGate(host, FeatureMethod.SPLASH_WARM_OVERLAY) != null

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY, false)) return AdapterResult.skipped()

        val adapter = installAdapter(host)
        var installed = adapter.installed
        val notes = adapter.notes.toMutableList()
        val gate = coldEligibility(host)
        if (gate != null) {
            val reported = AtomicBoolean(false)
            if (host.hookAfter(gate) {
                    if (it.result != COLD_ELIGIBLE) return@hookAfter
                    // The host's existing skip reason takes the normal no-ad Activity branch.
                    it.result = COLD_SKIP_REASON
                    if (reported.compareAndSet(false, true)) Log.i("净化开屏：已走无广告启动分支")
                }) installed++ else notes += "开屏展示资格 Hook 安装失败"
        }
        val stage = coldStage(host)
        val view = coldView(host)
        if (stage != null && view != null) {
            // Startup consumes state 2 with a null view and runs its own no-ad completion.
            // Keep pending states so the host can finish its asynchronous initialisation.
            if (host.hookAfter(stage) {
                    if ((it.result as? Int) in coldAdStages) it.result = COLD_NO_AD_STAGE
                }) {
                installed++
                if (host.replace(view) { null }) installed++ else notes += "启动开屏视图 Hook 安装失败"
            } else {
                notes += "启动开屏状态 Hook 安装失败"
            }
        }
        for (feature in listOf(FeatureMethod.SPLASH_WARM_ACTIVITY, FeatureMethod.SPLASH_WARM_OVERLAY)) {
            val gate = warmGate(host, feature) ?: continue
            if (host.replace(gate) { false }) installed++ else notes += "回前台开屏 Hook 安装失败 $feature"
        }
        if (installed > 0) Log.done("净化开屏：已接管 $installed 处广告入口")
        return AdapterResult(installed, notes = notes)
    }

    private fun installAdapter(host: HostApi): AdapterResult {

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
        return AdapterResult.ok(2)
    }
}
