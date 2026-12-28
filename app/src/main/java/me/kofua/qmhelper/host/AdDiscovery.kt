package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import java.lang.reflect.Modifier

private const val INTERACTIVE_AD_KEY = "isAllowShowSplashInteractiveAd"
private const val ARRAY_LIST = "java.util.ArrayList"
private const val CELL_ADAPTER = QQ + "modular.module.musichall.views.CellRecyclerViewAdapter"
private const val COMMENT_VIEW_EMPTY = "onAdLoaded： no ad"
private const val COMMENT_MANAGER_EMPTY = "onAdLoaded: no ad"
private const val HOME_AD_LOAD = "loadAdAndShow, onAdLoaded(), fromPageSwitch ="
private const val MINE_AD = "[processAdIfNeed] ad expectIndex:"
private const val MINE_BANNER = "return dynamic banner"
private const val SINGER_LIGHT = "[updateLightSignEntrance] lightSignEntry="
private const val SINGER_REFRESH = "[onBind] lightSignEntryLiveData="
private const val SINGER_ROW = "SingerPageSecondViewDelegate"
private const val SINGER_BANNER = "[homepageHeaderDataLiveData] bannerData.size="
private const val MINE_PROFILE = "[getAllModels] unified banner added, source="
private const val FREE_DIALOG = "[showAdVipBlockDialog]scene:"
private const val POPUP_PARSED = "popup_query_on_parsed"
private const val POPUP_QUERY = "popup_query_start"
private const val POPUP_SCHEDULED = "enqueueServerDialog"
private const val POPUP_KUIKLY = "query_popup"
private const val GREEN_DIALOG = "[showAdGreenVipOpenDialog] set needStopPlayingBlockDialog = true"
private const val GREEN_NATIVE_RESPONSE = "popupData"
private const val REWARD_TASK_FIELD = "vip_blocking_popup"
private const val HYBRID_VIEW = "com.tencent.qqmusiccommon.hybrid.HybridView"
private const val HYBRID_ENTRY = "com.tencent.qqmusiccommon.hybrid.HybridViewEntry"
private const val HYBRID_VIEW_ERROR = "[onViewError] hasShow == false. code: "
private const val HYBRID_LAUNCH = "[runHippyActivity] ignore landScape"
private const val HYBRID_ACTIVITY_ENTRY = "HYBRID_VIEW_ENTRY"
private const val CLOSE_POPUP_PAGER = "[closePageWithoutAnimate] page: "
private const val SONG_POPUP = "com.tme.qqmusic.qmkuikly.pages.feat.songpopup."
private const val KUIKLY_BASE_PAGER = "com.tme.qqmusic.qmkuikly.base.BasePager"
private const val GREEN_RESET = "[showAdGreenVipOpenDialog] onError, reset needStopPlayingBlockDialog = false"
private const val ROUTE = "goFragmentOrScheme jumpUrl:"
private const val VIP_PLACE = "findInsertVipBannerPos start at:"
private const val VIP_INSERT = "[insert]priorityResult:"
private const val VIP_DIALOG = "[showDialogIfNeed]failed to parse banner info"
private const val LONG_AUDIO = "LongAudioNonBlockingDialogManager longAudioNonBlockingDialog showing"
private const val LONG_AUDIO_BANNER_UPDATE = "[showOrRemoveLongAudioVipBanner] canShow:"
private const val MINIBAR = "[innerShowTips]"
private const val MINIBAR_MANAGER = "showTip ignored during Activity handoff"
private const val SPLASH_SELECT_LOG = "handleSplashWeightSort 最终结果"
private const val SPLASH_PUBLISH_LOG = "postSplashResult ad_fetch"
private const val SPLASH_COLD_BOOT_LOG = "initSplash mSplashShowTime = "
private const val SPLASH_COLD_GATE = "skip splashAD,bootloader test"
private const val SPLASH_WARM_START_LOG = "startHotLaunchSplash activity="
private const val SPLASH_WARM_OVERLAY_LOG = "DialogShowHotLaunchSplashManager"

internal val adAnchors = listOf(
    SINGER_BANNER, SINGER_LIGHT, SINGER_REFRESH, SINGER_ROW,
    HOME_AD_LOAD, COMMENT_VIEW_EMPTY, COMMENT_MANAGER_EMPTY, MINE_AD, MINE_BANNER, MINE_PROFILE,
    FREE_DIALOG, POPUP_QUERY, POPUP_SCHEDULED, POPUP_KUIKLY, GREEN_DIALOG, GREEN_RESET,
    GREEN_NATIVE_RESPONSE, REWARD_TASK_FIELD, CLOSE_POPUP_PAGER, HYBRID_VIEW_ERROR, HYBRID_LAUNCH,
    HYBRID_ACTIVITY_ENTRY, POPUP_PARSED, ROUTE, VIP_PLACE, VIP_INSERT, VIP_DIALOG, LONG_AUDIO,
    LONG_AUDIO_BANNER_UPDATE, MINIBAR, MINIBAR_MANAGER, SPLASH_SELECT_LOG, SPLASH_PUBLISH_LOG,
    SPLASH_COLD_BOOT_LOG, SPLASH_COLD_GATE, SPLASH_WARM_START_LOG, SPLASH_WARM_OVERLAY_LOG,
    INTERACTIVE_AD_KEY,
)

internal fun FeatureHookDiscovery.resolveAds(info: HookInfo) {
    for ((key, marker) in listOf(COMMENT_AD_VIEW_LOADED to COMMENT_VIEW_EMPTY, COMMENT_AD_MANAGER_LOADED to COMMENT_MANAGER_EMPTY)) {
        info.record(key, anchor(marker) {
            belongsTo("business.ad.comment.") && name == "onAdLoaded" && signature("void", LIST) &&
                (key != COMMENT_AD_VIEW_LOADED || declaredClassName.endsWith(".CommentAdView"))
        })
    }
    info.record(HOME_AD_LOADED, anchor(HOME_AD_LOAD) { signature("void", LIST) })
    info.record(MINE_AD_INSERT, anchor(MINE_AD) { signature("void", ARRAY_LIST, "int") })
    info.record(MINE_AD_BANNER, anchor(MINE_BANNER) { signature(CARD) })
    info.record(FREE_LISTEN_DIALOG, anchor(FREE_DIALOG) {
        returnTypeName == "void" && paramCount == 3 && paramTypeNames.take(2) == listOf(CONTEXT, STRING)
    })
    info.record(FREE_LISTEN_ROUTE, anchor(ROUTE) { signature("void", CONTEXT, STRING) })

    resolveGreenTrial(info)

    // 只拦截歌手页专用轮播，避免影响共用 banner 数据模型的其他主页。
    info.record(SINGER_HEADER_BANNER, anchor(SINGER_BANNER) {
        belongsTo("homepage.header.viewdelegate.singernew.") && Modifier.isStatic(modifiers) &&
            returnTypeName == "kotlin.Unit" && paramCount == 2 && paramTypeNames.first() == declaredClassName &&
            declaredClass?.fields?.count { it.typeName == "android.view.ViewGroup" } == 1
    })

    val light = anchor(SINGER_LIGHT) {
        belongsTo("homepage.header.viewdelegate.topbar.") && !Modifier.isStatic(modifiers) &&
            returnTypeName == "void" && paramCount == 1 &&
            paramTypeNames.single().startsWith(QQ + "homepage.header.") &&
            "HomepageLightSignEntranceViewDelegate" in usingStrings
    }
    if (light != null) {
        info.record(SINGER_LIGHT_BIND, light)
        info.record(SINGER_LIGHT_REFRESH, anchor(SINGER_REFRESH) {
            declaredClassName == light.declaredClassName && Modifier.isStatic(modifiers) &&
                signature("void", light.declaredClassName, light.paramTypeNames.single())
        })
    }
    info.record(SINGER_MEDAL_ROW, anchor(SINGER_ROW) {
        belongsTo("homepage.header.viewdelegate.singernew.") && !Modifier.isStatic(modifiers) &&
            returnTypeName == "void" && paramCount == 1 &&
            paramTypeNames.single().startsWith(QQ + "homepage.header.") &&
            "[updateUI] set dataList=" in usingStrings &&
            invokes.any { it.signature("androidx.recyclerview.widget.RecyclerView") }
    })

    val profile = anchor(MINE_PROFILE) { belongsTo("fragment.mymusic.recommend.") }
    val getters = profile?.invokes.orEmpty().filter {
        it.belongsTo("fragment.mymusic.recommend.banner.") && it.signature(CARD)
    }
    info.record(MINE_PROMO_PRIMARY, getters.unique { declaredClassName.endsWith(".MyMusicBannerSlotCoordinator") })
    info.record(MINE_PROMO_SECONDARY, getters.unique { !declaredClassName.endsWith(".MyMusicBannerSlotCoordinator") })

    val readInteractiveAds = anchor(INTERACTIVE_AD_KEY) {
        declaredClassName == "com.qq.e.tg.TangramUtil" && signature("boolean")
    }
    info.record(INTERACTIVE_AD_DEFAULT_READ, readInteractiveAds?.invokes?.unique {
        declaredClassName.startsWith("com.qq.e.") && signature("int", STRING, "int")
    })
}

private fun FeatureHookDiscovery.resolveGreenTrial(info: HookInfo) {
    info.record(UNIVERSAL_TRIAL_RESPONSE, anchor(POPUP_PARSED) {
        belongsTo("dialog.universal.") && returnTypeName == "void" &&
            paramTypeNames.firstOrNull()?.startsWith(QQ + "dialog.universal.response.") == true
    })
    info.record(GREEN_TRIAL_NATIVE_RESPONSE, anchor(GREEN_NATIVE_RESPONSE) {
        belongsTo("business.ad.freemode.") && returnTypeName == "void" &&
            "FreeModeDialog" in usingStrings && "convertGsonJsonObjectToBundle(...)" in usingStrings &&
            paramTypeNames.take(3) == listOf("com.google.gson.JsonObject", "java.lang.Long", STRING) &&
            paramTypeNames.getOrNull(3)?.startsWith(QQ + "dialog.universal.response.") == true &&
            paramCount == 4
    })
    resolveGreenRewardPopup(info)
    resolveGreenHybridPopup(info)
    val abort = anchor(GREEN_RESET) {
        belongsTo("business.ad.freemode.") && signature("kotlin.Unit", "int") && Modifier.isStatic(modifiers)
    } ?: return
    val green = anchor(GREEN_DIALOG) { belongsTo("business.ad.freemode.") && signature("void") }
    val reset = abort.invokes.unique {
        signature("void", "boolean") && declaredClassName == green?.declaredClassName
    }
    if (green != null && reset != null) {
        info.record(GREEN_TRIAL_DIALOG, green)
        info.record(GREEN_TRIAL_RESET, reset)
    }

    val request = dex.classData(abort.declaredClassName) ?: return
    val render = request.methods.unique {
        name == "innerShow" && signature("void", "boolean") &&
            invokes.any { it.paramTypeNames.contains("com.tencent.qqmusiccommon.hybrid.HybridViewEntry") }
    } ?: return
    val queueId = render.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
        it.declaredClassName == request.name && it.typeName == "int" && !Modifier.isStatic(it.modifiers)
    } ?: return
    info.greenTrialQueueId = queueId.name
    info.record(GREEN_TRIAL_RENDER, render)
    info.record(GREEN_TRIAL_ABORT, abort)
}

private fun FeatureHookDiscovery.resolveGreenHybridPopup(info: HookInfo) {
    val bundle = dex.classData(HYBRID_ENTRY)?.methods?.unique {
        signature("android.os.Bundle") && !Modifier.isStatic(modifiers)
    } ?: return
    info.record(GREEN_TRIAL_HYBRID_BUNDLE, bundle)
    info.record(GREEN_TRIAL_HYBRID_LAUNCH, anchor(HYBRID_LAUNCH) {
        declaredClassName.startsWith("com.tencent.qqmusiccommon.hippy.") &&
            signature("void", CONTEXT, HYBRID_ENTRY, "boolean", "boolean", "android.os.Bundle") &&
            invokes.any { it.name == "startActivity" && it.signature("void", "android.content.Intent") }
    })
    val activity = anchor(HYBRID_ACTIVITY_ENTRY) {
        declaredClassName == "com.tencent.qqmusiccommon.hybrid.HybridViewActivity" &&
            signature("void", "android.os.Bundle")
    }
    info.record(GREEN_TRIAL_HYBRID_ACTIVITY, activity)
    info.record(GREEN_TRIAL_HYBRID_LOAD, activity?.invokes?.unique {
        declaredClassName == HYBRID_VIEW && returnTypeName == "void" &&
            paramTypeNames.firstOrNull() == HYBRID_ENTRY &&
            paramTypeNames.lastOrNull()?.startsWith("com.tencent.qqmusiccommon.hybrid.") == true
    })

    val errorHandler = anchor(HYBRID_VIEW_ERROR) {
        declaredClassName.startsWith("com.tencent.qqmusiccommon.hybrid.") &&
            signature("void", "int", "boolean")
    } ?: return
    val errorCallback = errorHandler.invokes.distinctBy { it.descriptor }.unique {
        declaredClassName.startsWith("com.tencent.qqmusiccommon.hybrid.") &&
            signature("kotlin.jvm.functions.Function0")
    } ?: return
    val dialog = dex.classData(errorCallback.declaredClassName) ?: return
    val show = dialog.methods.unique {
        signature("void") && invokes.any { it.declaredClassName == HYBRID_VIEW && it.name == "<init>" } &&
            invokes.any { it.declaredClassName == HYBRID_VIEW && HYBRID_ENTRY in it.paramTypeNames }
    } ?: return
    val entry = dialog.methods.unique { signature(HYBRID_ENTRY) && !Modifier.isStatic(modifiers) } ?: return
    info.record(GREEN_TRIAL_HYBRID_SHOW, show)
    info.record(GREEN_TRIAL_HYBRID_ENTRY, entry)
    info.record(GREEN_TRIAL_HYBRID_ERROR, errorCallback)
}

internal fun FeatureHookDiscovery.resolveServerPopups(info: HookInfo) {
    info.record(SERVER_POPUP_QUERY, anchor(POPUP_QUERY) {
        belongsTo("dialog.universal.") && signature("void", "int", STRING, "boolean") &&
            "popup.query" in usingStrings && "music.yiflow.Nexus:GetAds" in usingStrings
    })
    info.record(SERVER_POPUP_SCHEDULED, anchor(POPUP_SCHEDULED) {
        belongsTo("dialog.universal.") && returnTypeName == "java.lang.Boolean" && paramCount == 3 &&
            paramTypeNames.take(2) == listOf(QQ + "activity.AppStarterActivity", STRING) &&
            "UniversalDialogManager" in usingStrings
    })
    info.record(SERVER_POPUP_KUIKLY, anchor(POPUP_KUIKLY) {
        belongsTo("dialog.kuikly.") && paramCount == 4 && paramTypeNames[0] == STRING &&
            paramTypeNames[1].startsWith(QQ + "dialog.universal.response.") &&
            returnTypeName.startsWith("com.tme.qqmusic.knative.core.feat.popup.") &&
            "[KK]DialogManager-postUniversalDialog" in usingStrings
    })
    val component = dex.classData(SONG_POPUP + "components.popupbanner.MultiAdBannerView")
    info.record(POPUP_REWARD_FETCH, component?.methods?.unique {
        signature("void") && invokes.any { it.declaredClassName.endsWith(".CgiCase") } &&
            invokes.any { it.name == "<init>" && it.declaredClassName.startsWith(declaredClassName + "\$fetchTaskInfo\$") }
    })
}

private fun FeatureHookDiscovery.resolveGreenRewardPopup(info: HookInfo) {
    val callback = anchor(REWARD_TASK_FIELD) {
        declaredClassName.startsWith(SONG_POPUP) && signature("void", "com.tencent.kuiklyx.bridge.ext.a") &&
            "is_reward_one_day_vip" in usingStrings && "vip_blocking_popup" in usingStrings
    } ?: return
    val data = callback.invokes.distinctBy { it.descriptor }.unique {
        declaredClassName == callback.paramTypeNames.single() && paramCount == 0 &&
            returnTypeName.startsWith("com.tencent.kuikly.core.nvi.serialization.json.")
    } ?: return
    val banner = callback.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
        it.declaredClassName == callback.declaredClassName && it.typeName.startsWith(SONG_POPUP) &&
            it.typeName.endsWith(".MultiAdBannerView") && !Modifier.isStatic(it.modifiers)
    } ?: return
    val pager = dex.classData(banner.typeName)?.methods.orEmpty().flatMap { it.invokes }
        .distinctBy { it.descriptor }.unique {
            declaredClassName == "com.tencent.kuikly.core.base.ComposeView" && paramCount == 0 &&
                returnTypeName.startsWith("com.tencent.kuikly.core.pager.")
        } ?: return
    val close = anchor(CLOSE_POPUP_PAGER) {
        declaredClassName == KUIKLY_BASE_PAGER && signature("void") &&
            invokes.any { it.declaredClassName.endsWith(".UIPlugin") }
    } ?: return

    info.greenTrialBannerOwner = banner.name
    info.record(GREEN_TRIAL_REWARD_CALLBACK, callback)
    info.record(GREEN_TRIAL_REWARD_PAYLOAD, data)
    info.record(GREEN_TRIAL_REWARD_PAGER, pager)
    info.record(GREEN_TRIAL_CLOSE_PAGER, close)
}

internal fun FeatureHookDiscovery.resolveVip(info: HookInfo) {
    info.record(HOME_VIP_PLACE, anchor(VIP_PLACE) {
        returnTypeName.startsWith(QQ) &&
            paramTypeNames == listOf("com.tencentmusic.ad.integration.nativead.TMENativeAdAsset", LIST)
    })
    info.record(HOME_VIP_INSERT, anchor(VIP_INSERT) {
        returnTypeName == "boolean" && paramCount == 5 &&
            paramTypeNames.drop(1) == listOf(ARRAY_LIST, CELL_ADAPTER, "boolean", "java.lang.Boolean")
    })
    info.record(HOME_VIP_DIALOG, anchor(VIP_DIALOG) { signature("void", STRING) })
    info.record(LONG_AUDIO_DIALOG, anchor(LONG_AUDIO) {
        signature("void", QQ + "activity.baseactivity.BaseActivity", "com.tencent.jce.longRadio.IsTrackCanPlayNeedPopUpResp", SONG)
    })
    val update = anchor(LONG_AUDIO_BANNER_UPDATE) { belongsTo("business.ad.recommend.") }
    val alternate = update?.invokes?.unique {
        declaredClassName == update.declaredClassName && signature("void", ARRAY_LIST, CELL_ADAPTER)
    }
    if (alternate != null) {
        info.record(LONG_AUDIO_BANNER, update.declaredClass?.methods?.unique {
            signature("void", ARRAY_LIST, CELL_ADAPTER) && descriptor != alternate.descriptor
        })
    }

    val show = anchor(MINIBAR) {
        returnTypeName == "void" && paramCount == 2 && paramTypeNames.last() == SONG &&
            declaredClassName.endsWith(".MinibarTopTipView")
    } ?: return
    val showTip = anchor(MINIBAR_MANAGER) { belongsTo("minibarviptips.") }
    val managerGetters = showTip?.invokes.orEmpty().mapTo(mutableSetOf()) { it.descriptor }
    val content = show.invokes.unique {
        declaredClassName == show.paramTypeNames.first() && signature(STRING) && descriptor in managerGetters
    }
    val dismiss = show.invokes.unique {
        declaredClassName == show.declaredClassName && signature("void", "int", "boolean")
    }
    if (dismiss != null) {
        info.record(MINIBAR_SHOW, show)
        info.record(MINIBAR_DISMISS, dismiss)
        if (content != null) info.record(MINIBAR_TEXT, content)
    }
}

internal fun FeatureHookDiscovery.resolveSplash(info: HookInfo) {
    val showType = "com.tencentmusic.ad.core.constant.SplashShowType"
    val select = anchor(SPLASH_SELECT_LOG) { signature("kotlin.Triple") }
    val publish = anchor(SPLASH_PUBLISH_LOG) {
        declaredClassName == select?.declaredClassName && signature(showType, "boolean", "boolean")
    }
    if (select != null && publish != null) {
        info.record(SPLASH_SELECT, select)
        info.record(SPLASH_PUBLISH, publish)
    }
    val boot = anchor(SPLASH_COLD_BOOT_LOG) {
        belongsTo("boot.task.") && signature("void") &&
            "gotoDynamicView" in usingStrings && "call splashView = " in usingStrings
    }
    val gate = anchor(SPLASH_COLD_GATE) {
        declaredClassName == boot?.declaredClassName && signature("int") && "splashnoad" in usingStrings
    }
    if (gate != null && gate.declaredClass?.methods?.any { task ->
            task.name == "run" && task.signature("void") && "init_splash" in task.usingStrings &&
                task.invokes.any { it.descriptor == gate.descriptor } &&
                task.invokes.any { it.declaredClassName == QQ + "activity.AppStarterActivity" &&
                    it.name == "startFromThirdOrRecognize" && it.signature("void", "int") }
        } == true
    ) {
        info.record(SPLASH_COLD_ELIGIBILITY, gate)
    }
    val view = boot?.invokes?.distinctBy { it.descriptor }?.unique {
        belongsTo("start.") && signature("android.view.View")
    }
    val stage = boot?.invokes?.distinctBy { it.descriptor }?.unique {
        declaredClassName == view?.declaredClassName && signature("int")
    }
    if (view != null && stage != null) {
        info.record(SPLASH_COLD_STAGE, stage)
        info.record(SPLASH_COLD_VIEW, view)
    }
    info.record(SPLASH_WARM_ACTIVITY, anchor(SPLASH_WARM_START_LOG) {
        belongsTo("business.ad.splash.hotlaunch.") && signature("boolean", "android.app.Activity") &&
            "startHotLaunchSplash false because screen off" in usingStrings
    })
    info.record(SPLASH_WARM_OVERLAY, anchor(SPLASH_WARM_OVERLAY_LOG) {
        belongsTo("business.ad.splash.hotlaunch.") && signature("boolean") &&
            "needSplash list: " in usingStrings
    })
}
