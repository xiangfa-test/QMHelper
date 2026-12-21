package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.ModuleDiagnostics
import android.app.Activity
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.utils.findFieldByExactType
import android.widget.ViewFlipper
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.probeClass
import me.kofua.qmhelper.utils.sPrefs
import org.json.JSONObject
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/** 过滤带广告标记的推广及单独下发的广告卡片和弹窗；字段读取走 [RobustReflection]，缺字段只少一条判定。 */
object CommonAdsHook : BaseHook("CommonAdsHook") {

    const val PREF_HIDE_SINGER_BANNER = "hide_singer_header_banner"
    const val PREF_BLOCK_COMMON_ADS = "block_common_ads"
    // 沿用儿童专区测试版的偏好键，保留开关与备份。
    const val PREF_HIDE_PLAYLIST_PROMOS = "hide_child_playlist_banner"
    const val PREF_HIDE_MINE_PROFILE_PROMOTION = "hide_mine_profile_promotion"

    override fun install(host: HostApi) {
        val prefs = sPrefs

        var installed = section("广告响应与请求") { hookResponses(host, prefs) }
        if (section("歌手横幅") { hookSingerBanner(host, prefs) }) installed++
        if (section("歌单轮播") { hookPlaylistPromos(host, prefs) }) installed++
        installed += section("独立推广与弹窗") { hookSeparatePromotions(host, prefs) }
        installed += section("我的资料推广") {
            listOf(FeatureMethod.MINE_PROMO_PRIMARY, FeatureMethod.MINE_PROMO_SECONDARY).count { target ->
                host.hookBefore(host.featureMethod(target)) { param ->
                    if (prefs.getBoolean(PREF_HIDE_MINE_PROFILE_PROMOTION, true)) param.result = null
                }
            }
        }
        if (installed > 0) Log.done("推广：已接管 $installed 处")
    }

    private fun hookResponses(host: HostApi, prefs: SharedPreferences): Int {
        var installed = 0
        hookInfo.adResponseData.item.forEach { item ->
            val owner = item.clazz.from(classLoader)
            item.getAds.forEach { spec ->
                val method = host.methodOf(owner, spec)
                if (host.hookAfter(method) { param ->
                    if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false)) filterAds(param.result)
                }) installed++
            }
        }
        val bannerOwner = hookInfo.bannerManager.clazz.from(classLoader)
        if (host.hookBefore(host.methodOf(bannerOwner, hookInfo.bannerManager.requestAd)) {
                if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false)) it.result = null
            }) installed++

        val interactiveDefault = host.featureMethod(FeatureMethod.INTERACTIVE_AD_DEFAULT_READ)
        if (interactiveDefault != null && host.hookBefore(interactiveDefault) { call ->
                // Change only the SDK's missing-value fallback; keep the user's stored choice.
                if (call.args[0] == "isAllowShowSplashInteractiveAd") call.args[1] = 0
            }) installed++

        return installed
    }

    private fun hookSingerBanner(host: HostApi, prefs: SharedPreferences): Boolean {
        val bind = host.featureMethod(FeatureMethod.SINGER_HEADER_BANNER) ?: return false
        val container = bind.declaringClass.findFieldByExactType<ViewGroup>() ?: return false
        // 回调返回宿主类加载器中的 Kotlin Unit。
        val unit = runCatching { bind.returnType.getField("INSTANCE").get(null) }.getOrElse {
            Log.w("推广：歌手页横幅返回值定位失败，${it.javaClass.simpleName}")
            return false
        }
        val reported = AtomicBoolean()
        return host.hookBefore(bind) { call ->
            if (!prefs.getBoolean(PREF_HIDE_SINGER_BANNER, true)) {
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.state("singerBanner", me.kofua.qmhelper.utils.RuntimeState.DISABLED)
                return@hookBefore ModuleDiagnostics.result("singerBanner", "DISABLED")
            }
            val view = container.get(call.args[0]) as? ViewGroup
                ?: run {
                    if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.state("singerBanner", me.kofua.qmhelper.utils.RuntimeState.UNEXPECTED)
                    return@hookBefore ModuleDiagnostics.result("singerBanner", "NO_VIEW", true)
                }
            view.visibility = View.GONE
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("singerBanner", view)
            call.result = unit
            ModuleDiagnostics.result("singerBanner", "HIDDEN")
            if (reported.compareAndSet(false, true)) Log.i("推广：已屏蔽歌手页横幅，入口=$bind")
        }
    }

    private const val CHILD_BANNER = "com.tencent.qqmusic.fragment.folderalbum.vip.ChildPlaylistBannerView"
    private const val VIP_BANNER = "com.tencent.qqmusic.fragment.folderalbum.vip.TopVipAdBar"
    private val addCarouselItem = MethodLocator(
        "android.widget.ViewAnimator", "addView",
        listOf(View::class.java, Int::class.javaPrimitiveType!!, android.view.ViewGroup.LayoutParams::class.java),
    )

    private fun hasPlaylistPromo(host: HostApi) =
        CHILD_BANNER.probeClass(host.classLoader) != null || VIP_BANNER.probeClass(host.classLoader) != null

    fun supportsPlaylistPromos(host: HostApi): Boolean =
        hasPlaylistPromo(host) && host.method(addCarouselItem) != null

    private fun hookPlaylistPromos(host: HostApi, prefs: SharedPreferences): Boolean {
        if (!hasPlaylistPromo(host)) return false
        val childReported = AtomicBoolean()
        val vipReported = AtomicBoolean()
        // 仅拒绝两种推广子项，由宿主根据实际卡片数决定是否展示轮播。
        return host.hookBefore(addCarouselItem) { call ->
            if (call.thisObject !is ViewFlipper) return@hookBefore
            val reported = when (call.args.firstOrNull()?.javaClass?.name) {
                CHILD_BANNER -> childReported
                VIP_BANNER -> vipReported
                else -> return@hookBefore
            }
            val hide = prefs.getBoolean(PREF_HIDE_PLAYLIST_PROMOS, true)
            if (hide) call.result = null
            ModuleDiagnostics.result(if (reported === childReported) "playlistChild" else "playlistVip",
                if (hide) "BLOCKED" else "DISABLED")
            if (reported.compareAndSet(false, true)) {
                Log.i("推广：歌单卡片 ${call.args[0]?.javaClass?.simpleName} hide=$hide")
            }
        }
    }

    private fun hookSeparatePromotions(host: HostApi, prefs: SharedPreferences): Int {
        var installed = listOf(
            FeatureMethod.MINE_AD_INSERT, FeatureMethod.MINE_AD_BANNER, FeatureMethod.FREE_LISTEN_DIALOG,
        ).count { target ->
            host.hookBefore(host.featureMethod(target)) { param ->
                if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false) ||
                    (target == FeatureMethod.MINE_AD_BANNER && prefs.getBoolean(PREF_HIDE_MINE_PROFILE_PROMOTION, true))
                ) param.result = null
            }
        }

        val reportedCommentAd = AtomicBoolean(false)
        for (target in listOf(FeatureMethod.COMMENT_AD_VIEW_LOADED, FeatureMethod.COMMENT_AD_MANAGER_LOADED)) {
            val loaded = host.featureMethod(target) ?: continue
            if (host.hookBefore(loaded) { call ->
                    if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false) &&
                        (call.args.firstOrNull() as? List<*>)?.isNotEmpty() == true) {
                        call.args[0] = emptyList<Any>()
                        if (reportedCommentAd.compareAndSet(false, true)) Log.i("推广：已屏蔽评论列表广告素材")
                    }
                }) installed++
        }
        for (spec in me.kofua.qmhelper.host.PromotionPlacements.entries) {
            val target = host.featureMethod(spec.key) ?: continue
            if (host.hookBefore(target) { call ->
                    if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false))
                        call.result = if (spec.returns == "boolean") false else null
                }) installed++
        }
        // void 请求直接跳过。排期返回 null 表示没有任务，false 会让宿主等待重试。
        for (target in listOf(FeatureMethod.SERVER_POPUP_QUERY, FeatureMethod.SERVER_POPUP_SCHEDULED,
            FeatureMethod.SERVER_POPUP_KUIKLY, FeatureMethod.POPUP_REWARD_FETCH)) {
            val method = host.featureMethod(target) ?: continue
            Log.i("推广：定位到 $target -> $method")
            if (host.hookBefore(method) { call ->
                    if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false)) {
                        call.result = null
                        Log.i("推广：已阻断 $target")
                    }
                }) installed++
        }
        installed += section("绿钻体验卡") { hookTrialOffers(host) }
        val reportedHomeAd = AtomicBoolean(false)
        if (host.hookBefore(host.featureMethod(FeatureMethod.HOME_AD_LOADED)) { param ->
                val ads = param.args.firstOrNull() as? List<*> ?: return@hookBefore
                if (ads.isNotEmpty() && prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false)) {
                    // Follow the host's no-ad branch before inserting any recommendation card.
                    param.args[0] = emptyList<Any>()
                    if (reportedHomeAd.compareAndSet(false, true)) {
                        Log.i("推广：已屏蔽首页推荐流广告")
                    }
                }
            }) installed++

        // 缓存或深链可跳过通用弹窗管理器，直接打开 Kuikly 页面。
        if (host.hookBefore(host.featureMethod(FeatureMethod.FREE_LISTEN_ROUTE)) { param ->
                val route = param.args.getOrNull(1) as? String ?: return@hookBefore
                if (prefs.getBoolean(PREF_BLOCK_COMMON_ADS, false) && isPopupRoute(route)) {
                    param.result = null
                    Log.i("推广：已阻断 Kuikly 推广弹窗路由")
                }
            }
        ) installed++
        return installed
    }

    private fun hookTrialOffers(host: HostApi): Int {
        var installed = hookGreenVipTrialAd(host)
        if (hookUniversalTrialOffer(host)) installed++
        if (hookNativeTrialOffer(host)) installed++
        if (hookGreenTrialRewardPopup(host)) installed++
        return installed + hookGreenHybridPopup(host)
    }

    private fun hookUniversalTrialOffer(host: HostApi): Boolean {
        val parse = host.featureMethod(FeatureMethod.UNIVERSAL_TRIAL_RESPONSE) ?: return false
        val model = parse.parameterTypes.firstOrNull() ?: return false
        // Resolve wire names from the host annotations, not obfuscated field names.
        val fields = model.declaredFields
        fun field(wire: String, type: Class<*>) = fields.singleOrNull { f ->
            f.type == type && f.declaredAnnotations.any { annotation ->
                val a = annotation.annotationClass.java
                a.name == "com.google.gson.annotations.SerializedName" &&
                    runCatching { a.getMethod("value").invoke(annotation) == wire }.getOrDefault(false)
            }
        }?.apply { isAccessible = true }
        val params = field("params", String::class.java)
        val enable = field("enable", Integer.TYPE) ?: return false
        return host.hookBefore(parse) { call ->
            val response = call.args.firstOrNull() ?: return@hookBefore
            if (enable.getInt(response) == 0) return@hookBefore
            if (!suppressServerPopup(sPrefs.getBoolean(PREF_BLOCK_COMMON_ADS, false)) {
                    params?.get(response) as? String
                }) return@hookBefore
            // Preserve queue completion by letting the host process a disabled offer.
            enable.setInt(response, 0)
            Log.i("推广：已禁用云端弹窗响应")
        }
    }

    private fun hookNativeTrialOffer(host: HostApi): Boolean {
        val show = host.featureMethod(FeatureMethod.GREEN_TRIAL_NATIVE_RESPONSE) ?: return false
        if (show.returnType != Void.TYPE) return false
        return host.hookBefore(show) { call ->
            val payload = call.args.firstOrNull()?.toString() ?: return@hookBefore
            if (!GreenTrialOffer.matches(payload)) return@hookBefore
            // This path has not submitted its HybridViewEntry to the popup queue yet.
            call.result = null
            Log.i("推广：已屏蔽原生弹窗数据中的一天绿钻体验卡")
        }
    }

    private fun hookGreenHybridPopup(host: HostApi): Int {
        val bundle = host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_BUNDLE) ?: return 0
        fun isTrial(entry: Any?, extras: Bundle? = null): Boolean {
            val args = entry?.let { bundle.invoke(it) as? Bundle }
            return (args != null && GreenTrialOffer.matches(args)) ||
                (extras != null && GreenTrialOffer.matches(extras))
        }

        var installed = 0
        if (host.hookBefore(host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_LAUNCH)) { call ->
                if (!isTrial(call.args[1], call.args.lastOrNull() as? Bundle)) return@hookBefore
                call.result = null
                Log.i("推广：已在启动混合页面前屏蔽一天绿钻体验卡")
            }) installed++

        val activityClass = host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_ACTIVITY)?.declaringClass
        if (activityClass != null && host.hookBefore(host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_LOAD)) { call ->
                val activity = call.args.lastOrNull() as? Activity ?: return@hookBefore
                if (!activityClass.isInstance(activity) ||
                    !isTrial(call.args.firstOrNull(), activity.intent?.extras)
                ) return@hookBefore
                call.result = null
                activity.finish()
                Log.i("推广：已在混合页面加载前屏蔽一天绿钻体验卡")
            }) installed++

        val show = host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_SHOW) ?: return installed
        val entry = host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_ENTRY) ?: return installed
        val onError = host.featureMethod(FeatureMethod.GREEN_TRIAL_HYBRID_ERROR) ?: return installed
        val invokeCallback = runCatching { onError.returnType.getMethod("invoke") }.getOrNull() ?: return installed
        if (host.hookBefore(show) { call ->
                val dialog = call.thisObject ?: return@hookBefore
                if (!isTrial(entry.invoke(dialog))) return@hookBefore
                // Release the caller's queue through the normal hybrid load error callback.
                call.result = null
                runCatching { onError.invoke(dialog)?.let { invokeCallback.invoke(it) } }
                    .onFailure { Log.w("推广：绿钻体验卡队列取消失败（${it.javaClass.simpleName}）") }
                Log.i("推广：已在混合弹窗创建视图前屏蔽一天绿钻体验卡")
            }) installed++
        Log.i("推广：已安装 $installed 处绿钻体验卡混合页面拦截")
        return installed
    }

    private fun hookGreenTrialRewardPopup(host: HostApi): Boolean {
        val callback = host.featureMethod(FeatureMethod.GREEN_TRIAL_REWARD_CALLBACK) ?: return false
        val payload = host.featureMethod(FeatureMethod.GREEN_TRIAL_REWARD_PAYLOAD) ?: return false
        val getPager = host.featureMethod(FeatureMethod.GREEN_TRIAL_REWARD_PAGER) ?: return false
        val close = host.featureMethod(FeatureMethod.GREEN_TRIAL_CLOSE_PAGER) ?: return false
        val banner = host.locator.field(callback.declaringClass, hookInfo.greenTrialBannerOwner) ?: return false
        if (callback.returnType != Void.TYPE || !getPager.declaringClass.isAssignableFrom(banner.type)) {
            return false
        }
        return host.hookBefore(callback) { call ->
            val reply = call.args.firstOrNull() ?: return@hookBefore
            val raw = payload.invoke(reply)?.toString() ?: return@hookBefore
            if (!GreenTrialOffer.matchesRewardTask(raw)) return@hookBefore
            val component = banner.get(call.thisObject) ?: return@hookBefore
            val pager = getPager.invoke(component) ?: return@hookBefore
            if (pager.javaClass.simpleName != "DialogSongPopupPage" || !close.declaringClass.isInstance(pager)) {
                return@hookBefore
            }
            // Dismiss the instance that received this reward without simulating a click or back gesture.
            runCatching { close.invoke(pager) }
                .onSuccess {
                    call.result = null
                    Log.i("推广：已关闭异步出现的一天绿钻体验卡")
                }
                .onFailure { Log.w("推广：关闭绿钻体验卡失败（${it.javaClass.simpleName}）") }
        }
    }

    private fun hookGreenVipTrialAd(host: HostApi): Int {
        val reported = AtomicBoolean(false)
        val reportedFailure = AtomicBoolean(false)
        fun block(stage: String, cancel: () -> Unit): Boolean {
            return runCatching(cancel).onSuccess {
                if (reported.compareAndSet(false, true)) Log.i("推广：已屏蔽绿钻体验卡弹窗（$stage）")
            }.onFailure {
                if (reportedFailure.compareAndSet(false, true)) {
                    Log.w("推广：绿钻体验卡取消失败（$stage，${it.cause?.javaClass?.simpleName ?: it.javaClass.simpleName}）")
                }
            }.isSuccess
        }

        var installed = 0
        val show = host.featureMethod(FeatureMethod.GREEN_TRIAL_DIALOG)
        val setPlaybackBlock = host.featureMethod(FeatureMethod.GREEN_TRIAL_RESET)
        if (show != null && setPlaybackBlock != null &&
            show.returnType == Void.TYPE && setPlaybackBlock.returnType == Void.TYPE &&
            host.hookBefore(show) { param ->
                if (block("请求") { setPlaybackBlock.invoke(param.thisObject, false) }) param.result = null
            }
        ) installed++

        val render = host.featureMethod(FeatureMethod.GREEN_TRIAL_RENDER)
        val abort = host.featureMethod(FeatureMethod.GREEN_TRIAL_ABORT)
        val queueId = render?.let { host.locator.field(it.declaringClass, hookInfo.greenTrialQueueId) }
        if (render != null && render.returnType == Void.TYPE && abort != null && Modifier.isStatic(abort.modifiers) &&
            queueId != null && queueId.type == Int::class.javaPrimitiveType &&
            host.hookBefore(render) { param ->
                // This callback clears the playback latch and releases the actual queued request.
                if (block("展示") { abort.invoke(null, queueId.getInt(param.thisObject)) }) param.result = null
            }
        ) {
            installed++
            Log.d("推广：已接管绿钻体验卡弹窗展示")
        }
        return installed
    }

    private fun isPopupRoute(route: String): Boolean = runCatching {
        val uri = Uri.parse(route)
        if (uri.scheme != "qqmusic" || uri.host != "qq.com" || uri.path != "/ui/openKuikly") {
            return false
        }
        val pageOptions = uri.getQueryParameter("p") ?: return false
        isPromotionPage(JSONObject(pageOptions).optString("page_name"))
    }.getOrDefault(false)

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