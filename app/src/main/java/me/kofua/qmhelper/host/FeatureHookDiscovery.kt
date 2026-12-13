package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.data.clazz
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.utils.DexHelper
import me.kofua.qmhelper.utils.Log
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

/** Obfuscated host methods identified through strings, signatures, and call relationships. */
internal class FeatureHookDiscovery(private val dex: DexHelper) {
    private companion object {
        const val QQ = "com.tencent.qqmusic."
        const val SONG = "com.tencent.qqmusicplayerprocess.songinfo.SongInfo"
        const val VIEW = "android.view.View"
        const val STRING = "java.lang.String"
        const val ARRAY_LIST = "java.util.ArrayList"
        const val LIST = "java.util.List"
        const val CELL_ADAPTER = QQ + "modular.module.musichall.views.CellRecyclerViewAdapter"
        const val CARD = QQ + "modular.module.musichall.beans.CardModel"
        const val CONTEXT = "android.content.Context"
        const val PET_UPDATE = "[updateMusicPetUi]showMusicPet"
        const val COMMENT_VIEW_EMPTY = "onAdLoaded： no ad"
        const val COMMENT_MANAGER_EMPTY = "onAdLoaded: no ad"
        const val HOME_AD_LOAD = "loadAdAndShow, onAdLoaded(), fromPageSwitch ="
        const val MINE_AD = "[processAdIfNeed] ad expectIndex:"
        const val MINE_BANNER = "return dynamic banner"
        const val MINE_PROFILE = "[getAllModels] unified banner added, source="
        const val BOTTOM_NAV_REFRESH_LOG = "[refreshItemContent] selectedIndex = "
        const val COIN_STRATEGY = "[earningLaunchPopup] launch push strategy, pushStrategyType="
        const val COIN_PUSH = "[earningLaunchPopup] invalid pushStrategyType="
        const val DESKTOP_HEADER = QQ + "ui.desktopheader.BaseDesktopHeaderNew"
        const val EARNING_VIEW = QQ + "business.ad.vipearningmode.VipEarningModeEntranceView"
        const val EARNING_PAG_VIEW = QQ + "business.ad.vipearningmode.VipEarningModeEntrancePagView"
        const val FREE_MODE_HEADER = "[showFreeModeView] from="
        const val FREE_MODE_VIEW = QQ + "business.ad.freemode.view.FreeModeTimeView"
        const val FREE_DIALOG = "[showAdVipBlockDialog]scene:"
        const val GREEN_DIALOG = "[showAdGreenVipOpenDialog] set needStopPlayingBlockDialog = true"
        const val GREEN_NATIVE_RESPONSE = "popupData"
        const val GREEN_REWARD_TITLE = "送你1天豪华绿钻体验卡"
        const val HYBRID_VIEW = "com.tencent.qqmusiccommon.hybrid.HybridView"
        const val HYBRID_ENTRY = "com.tencent.qqmusiccommon.hybrid.HybridViewEntry"
        const val HYBRID_VIEW_ERROR = "[onViewError] hasShow == false. code: "
        const val HYBRID_LAUNCH = "[runHippyActivity] ignore landScape"
        const val HYBRID_ACTIVITY_ENTRY = "HYBRID_VIEW_ENTRY"
        const val CLOSE_POPUP_PAGER = "[closePageWithoutAnimate] page: "
        const val SONG_POPUP = "com.tme.qqmusic.qmkuikly.pages.feat.songpopup."
        const val KUIKLY_BASE_PAGER = "com.tme.qqmusic.qmkuikly.base.BasePager"
        const val GREEN_RESET = "[showAdGreenVipOpenDialog] onError, reset needStopPlayingBlockDialog = false"
        const val ROUTE = "goFragmentOrScheme jumpUrl:"
        const val VIP_PLACE = "findInsertVipBannerPos start at:"
        const val VIP_INSERT = "[insert]priorityResult:"
        const val VIP_DIALOG = "[showDialogIfNeed]failed to parse banner info"
        const val LONG_AUDIO = "LongAudioNonBlockingDialogManager longAudioNonBlockingDialog showing"
        const val LONG_AUDIO_BANNER_UPDATE = "[showOrRemoveLongAudioVipBanner] canShow:"
        const val MINIBAR = "[innerShowTips]"
        const val MINIBAR_MANAGER = "showTip ignored during Activity handoff"
        const val SEARCH_AI = "initAiAssistant"
        const val DESKTOP_AI = "pag/ai_agent_logo_search_input.pag"
        const val HOME_REFRESH_AD = "triggerFakeRefreshForBgAd"
        const val HOME_REFRESH_ON_SHOW = "[onShow]:needRefreshOnShow:"
        const val HOME_REFRESH_EVENT = "recommend quality free trial changed"
        const val PUSH_ALL = "AllSongsFreeTIPS is empty"
        const val PUSH_FREE = "TIPS is empty"
        const val PUSH_CAR = "null cannot be cast to non-null type android.app.NotificationManager"
        const val VIDEO = "setProxyMaxStorageSizeMB size ="
        const val WEBVIEW = "[preloadWebView] wait tbs preload finish"
        const val EARNING = "show EARNING_MODE entrance,type ="
        const val SHARE_GUIDE = "showShareGuide: isHit = "
        const val SKIN_UPDATE = "updateTopRecordStyleDefinedSettingButtonVisible true"
        const val CARD_LIST_MARKER = "CardList(["
        const val SPLASH_SELECT_LOG = "handleSplashWeightSort 最终结果"
        const val SPLASH_PUBLISH_LOG = "postSplashResult ad_fetch"
        const val SPLASH_COLD_BOOT_LOG = "initSplash mSplashShowTime = "
        const val SPLASH_COLD_GATE = "skip splashAD,bootloader test"
        const val SPLASH_WARM_START_LOG = "startHotLaunchSplash activity="
        const val SPLASH_WARM_OVERLAY_LOG = "DialogShowHotLaunchSplashManager"
        const val INTERACTIVE_AD_KEY = "isAllowShowSplashInteractiveAd"
        const val AUDIO_COUNT = "[getMaxPreloadNextSongCount] isWifi="
        const val AUDIO_NEXT = "preloadNextNextSong songName ="
        const val TAB_MODEL = "TabSettingItem(content="
        const val VIDEO_SWIPE = "[isCanSlideToVideoPage]"
        const val LIGHT_EFFECT_KEY = "KEY_GLOBAL_LIGHT_EFFECT_SWITCH"
        const val DOWNLOAD_SONG = "[getDownloadSongName] songInfo is null"
        const val LIVE_DATA = "androidx.lifecycle.LiveData"
        const val MUTABLE_LIVE_DATA = "androidx.lifecycle.MutableLiveData"
    }

    private val anchors by lazy {
        dex.findStringAnchors(
            listOf(
                "show menulist but song is null", PET_UPDATE, HOME_AD_LOAD, COMMENT_VIEW_EMPTY, COMMENT_MANAGER_EMPTY, MINE_AD, MINE_BANNER, MINE_PROFILE, FREE_MODE_HEADER, FREE_DIALOG, BOTTOM_NAV_REFRESH_LOG,
                GREEN_DIALOG, GREEN_RESET, GREEN_NATIVE_RESPONSE, GREEN_REWARD_TITLE, CLOSE_POPUP_PAGER, HYBRID_VIEW_ERROR,
                HYBRID_LAUNCH, HYBRID_ACTIVITY_ENTRY,
                "popup_query_on_parsed", ROUTE, VIP_PLACE, VIP_INSERT, VIP_DIALOG,
                LONG_AUDIO, LONG_AUDIO_BANNER_UPDATE, MINIBAR, MINIBAR_MANAGER,
                SEARCH_AI, DESKTOP_AI, HOME_REFRESH_AD, HOME_REFRESH_ON_SHOW, HOME_REFRESH_EVENT,
                PUSH_ALL, PUSH_FREE, PUSH_CAR, VIDEO, WEBVIEW, EARNING, SKIN_UPDATE, SHARE_GUIDE,
                CARD_LIST_MARKER, SPLASH_SELECT_LOG, SPLASH_PUBLISH_LOG, SPLASH_COLD_BOOT_LOG,
                SPLASH_COLD_GATE, SPLASH_WARM_START_LOG, SPLASH_WARM_OVERLAY_LOG, INTERACTIVE_AD_KEY, AUDIO_COUNT, AUDIO_NEXT, TAB_MODEL,
                VIDEO_SWIPE, LIGHT_EFFECT_KEY, DOWNLOAD_SONG, COIN_STRATEGY, COIN_PUSH,
            ) + PromotionPlacements.entries.map { it.marker }.distinct(),
        )
    }

    fun resolve(info: HookInfo) {
        for (spec in PromotionPlacements.entries) locateHookGroup(spec.key.name) {
            info.record(spec.key, anchor(spec.marker) {
                PromotionPlacements.matches(spec, declaredClassName, returnTypeName, paramTypeNames)
            })
        }
        locateHookGroup("播放页封面菜单") {
            val build = anchor("show menulist but song is null") {
                belongsTo("business.playernew.actionsheet.") && returnTypeName == "void" &&
                    paramTypeNames.firstOrNull()?.endsWith(".ActionSheetConfig") == true
            }
            info.record(PLAYER_MENU_BUILD, build)
            info.record(PLAYER_MENU_OVERRIDE, build?.invokes?.unique {
                belongsTo("business.playernew.actionsheet.") && signature(LIST)
            })
        }
        locateHookGroup("音乐宠物") { info.resolvePet() }
        locateHookGroup("广告推广") {
            info.resolveAds()
            val readInteractiveAds = anchor(INTERACTIVE_AD_KEY) {
                declaredClassName == "com.qq.e.tg.TangramUtil" && signature("boolean")
            }
            info.record(INTERACTIVE_AD_DEFAULT_READ, readInteractiveAds?.invokes?.unique {
                declaredClassName.startsWith("com.qq.e.") && signature("int", STRING, "int")
            })
        }
        locateHookGroup("首页赚钱入口") { info.resolveHomeEarning() }
        locateHookGroup("免费听歌入口") { info.resolveDesktopFreeEntry() }
        locateHookGroup("底部导航") {
            info.record(BOTTOM_NAV_REFRESH, anchor(BOTTOM_NAV_REFRESH_LOG) {
                belongsTo("ui.minibar.navigation.") && signature("void") &&
                    declaredClass?.methods?.any { it.name == "setSelectedItem" && it.signature("void", "int") } == true
            })
        }
        locateHookGroup("金币签到弹窗") {
            val strategy = anchor(COIN_STRATEGY) {
                belongsTo("business.ad.vipearningmode.") && signature("boolean", "long", "int", STRING)
            }
            val push = anchor(COIN_PUSH) {
                declaredClassName == strategy?.declaredClassName && returnTypeName == "void" && paramCount == 1
            }
            if (strategy != null && push != null) {
                info.record(COIN_POPUP_STRATEGY, strategy)
                info.record(COIN_POPUP_PUSH, push)
            }
        }
        locateHookGroup("会员推广") { info.resolveVip() }
        locateHookGroup("搜索") { info.resolveSearch() }
        locateHookGroup("首页刷新") { info.resolveHomeRefresh() }
        locateHookGroup("通知与预加载") { info.resolveNotificationsAndPreload() }
        locateHookGroup("播放页") { info.resolvePlayer() }
        locateHookGroup("运势牌") { info.resolveFortune() }
        locateHookGroup("红点") { info.resolveBadges() }
        locateHookGroup("开屏") { info.resolveSplash() }
        locateHookGroup("歌曲预取") { info.resolveAudio() }
        locateHookGroup("首页标签") { info.resolveHomeTabs() }
        locateHookGroup("播放页上滑") { info.resolveVideoSwipe() }
        locateHookGroup("律动光效") { info.resolveLightEffect() }
        locateHookGroup("下载文件名") { info.resolveDownloadFilename() }
        Log.i("DexKit 功能定位：${info.featureMethods.size} 个方法已确认")
        if (Log.level >= Log.LEVEL_FULL) {
            Log.step("DexKit 未命中：${FeatureMethod.entries.filterNot(info.featureMethods::containsKey).joinToString()}")
        }
    }

    private fun HookInfo.resolvePet() {
        val update = anchor(PET_UPDATE) { belongsTo("business.playernew.view.playersong.") }
        record(PET_ENABLED, update?.invokes?.unique {
            signature("boolean") && belongsTo("business.musicpet.")
        })
        record(PET_STYLE, update?.invokes?.unique {
            signature("boolean", QQ + "business.playernew.interactor.playerstyle.PlayerStyle") &&
                invokes.any { it.declaredClassName == "kotlin.jvm.internal.Intrinsics" && it.name == "areEqual" }
        })
        val viewModel = dex.classData(QQ + "business.playernew.view.playersong.tme3dplayer.Tme3dPlayerViewModel")
        record(PET_SCENE, viewModel?.methods?.unique {
            signature("java.lang.Integer") && invokes.any {
                it.declaredClassName == "java.lang.Enum" && it.name == "ordinal"
            }
        })
    }

    private fun HookInfo.resolveAds() {
        for ((key, marker) in listOf(COMMENT_AD_VIEW_LOADED to COMMENT_VIEW_EMPTY, COMMENT_AD_MANAGER_LOADED to COMMENT_MANAGER_EMPTY)) {
            record(key, anchor(marker) {
                belongsTo("business.ad.comment.") && name == "onAdLoaded" && signature("void", LIST) &&
                    (key != COMMENT_AD_VIEW_LOADED || declaredClassName.endsWith(".CommentAdView"))
            })
        }
        record(HOME_AD_LOADED, anchor(HOME_AD_LOAD) { signature("void", LIST) })
        record(MINE_AD_INSERT, anchor(MINE_AD) { signature("void", ARRAY_LIST, "int") })
        record(MINE_AD_BANNER, anchor(MINE_BANNER) { signature(CARD) })
        record(FREE_LISTEN_DIALOG, anchor(FREE_DIALOG) {
            returnTypeName == "void" && paramCount == 3 && paramTypeNames.take(2) == listOf(CONTEXT, STRING)
        })
        record(FREE_LISTEN_ROUTE, anchor(ROUTE) { signature("void", CONTEXT, STRING) })

        resolveGreenTrial()

        val profile = anchor(MINE_PROFILE) { belongsTo("fragment.mymusic.recommend.") }
        val getters = profile?.invokes.orEmpty().filter {
            it.belongsTo("fragment.mymusic.recommend.banner.") && it.signature(CARD)
        }
        record(MINE_PROMO_PRIMARY, getters.unique { declaredClassName.endsWith(".MyMusicBannerSlotCoordinator") })
        record(MINE_PROMO_SECONDARY, getters.unique { !declaredClassName.endsWith(".MyMusicBannerSlotCoordinator") })
    }

    private fun HookInfo.resolveHomeEarning() {
        val header = dex.classData(DESKTOP_HEADER) ?: return
        val init = header.methods.unique {
            if (!signature("void", "int", "boolean")) return@unique false
            val calls = invokes
            calls.any {
                it.declaredClassName == "android.view.ViewStub" && it.name == "inflate" && it.signature(VIEW)
            } && calls.any {
                it.declaredClassName == EARNING_VIEW && it.name == "setFakeView" && it.signature("void", "boolean")
            } && calls.any {
                it.declaredClassName == EARNING_PAG_VIEW && it.name == "setFakeView" && it.signature("void", "boolean")
            }
        }
        record(HOME_EARNING_INIT, init)
    }

    private fun HookInfo.resolveDesktopFreeEntry() {
        val update = anchor(FREE_MODE_HEADER) {
            belongsTo("ui.desktopheader.") && signature("void", "int", "boolean")
        } ?: return
        val view = update.invokes.unique {
            declaredClassName == update.declaredClassName && signature(FREE_MODE_VIEW)
        } ?: return
        val refresh = update.invokes.unique {
            declaredClassName == FREE_MODE_VIEW && signature("void") &&
                invokes.any { it.name == "setVisibility" && it.signature("void", "int") }
        } ?: return
        record(DESKTOP_FREE_ENTRY_UPDATE, update)
        record(DESKTOP_FREE_ENTRY_VIEW, view)
        record(DESKTOP_FREE_ENTRY_REFRESH, refresh)
    }

    private fun HookInfo.resolveGreenTrial() {
        record(UNIVERSAL_TRIAL_RESPONSE, anchor("popup_query_on_parsed") {
            belongsTo("dialog.universal.") && returnTypeName == "void" &&
                paramTypeNames.firstOrNull()?.startsWith(QQ + "dialog.universal.response.") == true
        })
        record(GREEN_TRIAL_NATIVE_RESPONSE, anchor(GREEN_NATIVE_RESPONSE) {
            belongsTo("business.ad.freemode.") && returnTypeName == "void" &&
                "FreeModeDialog" in usingStrings && "convertGsonJsonObjectToBundle(...)" in usingStrings &&
                paramTypeNames.take(3) == listOf("com.google.gson.JsonObject", "java.lang.Long", STRING) &&
                paramTypeNames.getOrNull(3)?.startsWith(QQ + "dialog.universal.response.") == true &&
                paramCount == 4
        })
        resolveGreenRewardPopup()
        resolveGreenHybridPopup()
        val abort = anchor(GREEN_RESET) {
            belongsTo("business.ad.freemode.") && signature("kotlin.Unit", "int") && Modifier.isStatic(modifiers)
        } ?: return
        val green = anchor(GREEN_DIALOG) { belongsTo("business.ad.freemode.") && signature("void") }
        val reset = abort.invokes.unique {
            signature("void", "boolean") && declaredClassName == green?.declaredClassName
        }
        if (green != null && reset != null) {
            record(GREEN_TRIAL_DIALOG, green)
            record(GREEN_TRIAL_RESET, reset)
        }

        val request = dex.classData(abort.declaredClassName) ?: return
        val render = request.methods.unique {
            name == "innerShow" && signature("void", "boolean") &&
                invokes.any { it.paramTypeNames.contains("com.tencent.qqmusiccommon.hybrid.HybridViewEntry") }
        } ?: return
        val queueId = render.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
            it.declaredClassName == request.name && it.typeName == "int" && !Modifier.isStatic(it.modifiers)
        } ?: return
        greenTrialQueueId = queueId.name
        record(GREEN_TRIAL_RENDER, render)
        record(GREEN_TRIAL_ABORT, abort)
    }

    private fun HookInfo.resolveGreenHybridPopup() {
        val bundle = dex.classData(HYBRID_ENTRY)?.methods?.unique {
            signature("android.os.Bundle") && !Modifier.isStatic(modifiers)
        } ?: return
        record(GREEN_TRIAL_HYBRID_BUNDLE, bundle)
        record(GREEN_TRIAL_HYBRID_LAUNCH, anchor(HYBRID_LAUNCH) {
            declaredClassName.startsWith("com.tencent.qqmusiccommon.hippy.") &&
                signature("void", CONTEXT, HYBRID_ENTRY, "boolean", "boolean", "android.os.Bundle") &&
                invokes.any { it.name == "startActivity" && it.signature("void", "android.content.Intent") }
        })
        val activity = anchor(HYBRID_ACTIVITY_ENTRY) {
            declaredClassName == "com.tencent.qqmusiccommon.hybrid.HybridViewActivity" &&
                signature("void", "android.os.Bundle")
        }
        record(GREEN_TRIAL_HYBRID_ACTIVITY, activity)
        record(GREEN_TRIAL_HYBRID_LOAD, activity?.invokes?.unique {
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
        record(GREEN_TRIAL_HYBRID_SHOW, show)
        record(GREEN_TRIAL_HYBRID_ENTRY, entry)
        record(GREEN_TRIAL_HYBRID_ERROR, errorCallback)
    }

    private fun HookInfo.resolveGreenRewardPopup() {
        val callback = anchor(GREEN_REWARD_TITLE) {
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

        greenTrialBannerOwner = banner.name
        record(GREEN_TRIAL_REWARD_CALLBACK, callback)
        record(GREEN_TRIAL_REWARD_PAYLOAD, data)
        record(GREEN_TRIAL_REWARD_PAGER, pager)
        record(GREEN_TRIAL_CLOSE_PAGER, close)
    }

    private fun HookInfo.resolveVip() {
        record(HOME_VIP_PLACE, anchor(VIP_PLACE) {
            returnTypeName.startsWith(QQ) &&
                paramTypeNames == listOf("com.tencentmusic.ad.integration.nativead.TMENativeAdAsset", LIST)
        })
        record(HOME_VIP_INSERT, anchor(VIP_INSERT) {
            returnTypeName == "boolean" && paramCount == 5 &&
                paramTypeNames.drop(1) == listOf(ARRAY_LIST, CELL_ADAPTER, "boolean", "java.lang.Boolean")
        })
        record(HOME_VIP_DIALOG, anchor(VIP_DIALOG) { signature("void", STRING) })
        record(LONG_AUDIO_DIALOG, anchor(LONG_AUDIO) {
            signature("void", QQ + "activity.baseactivity.BaseActivity", "com.tencent.jce.longRadio.IsTrackCanPlayNeedPopUpResp", SONG)
        })
        val update = anchor(LONG_AUDIO_BANNER_UPDATE) { belongsTo("business.ad.recommend.") }
        val alternate = update?.invokes?.unique {
            declaredClassName == update.declaredClassName && signature("void", ARRAY_LIST, CELL_ADAPTER)
        }
        if (alternate != null) {
            record(LONG_AUDIO_BANNER, update.declaredClass?.methods?.unique {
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
            record(MINIBAR_SHOW, show)
            record(MINIBAR_DISMISS, dismiss)
            if (content != null) record(MINIBAR_TEXT, content)
        }
    }

    private fun HookInfo.resolveSearch() {
        val init = anchor(SEARCH_AI) { signature("void") && belongsTo("fragment.search.") }
        val entrance = init?.usingFields.orEmpty().map { it.field }.distinctBy { it.descriptor }.singleOrNull {
            it.declaredClassName == init?.declaredClassName && it.typeName == VIEW
        }
        if (init != null && entrance != null) {
            record(SEARCH_YUANBAO, init)
            searchYuanbaoView = entrance.name
        }
        val searchClass = init?.declaredClass ?: dex.classData(QQ + "fragment.search.OnlineSearchFragment")
        record(SEARCH_HINT, searchClass?.methods?.unique {
            signature("android.text.SpannableString", QQ + "business.online.response.gson.SearchResultHintItemGson")
        })
        record(DESKTOP_YUANBAO, anchor(DESKTOP_AI) {
            signature("void", "boolean") && belongsTo("ui.desktopheader.")
        })
    }

    private fun HookInfo.resolveHomeRefresh() {
        record(HOME_AD_REFRESH, anchor(HOME_REFRESH_AD) {
            signature("void") && belongsTo("modular.module.musichall.frames.")
        })
        val shown = anchor(HOME_REFRESH_ON_SHOW) { belongsTo("modular.module.musichall.frames.") }
        val radio = shown?.invokes?.unique {
            signature("void") && declaredClassName == shown.declaredClassName && invokes.any {
                it.declaredClassName == "androidx.recyclerview.widget.RecyclerView" && it.name == "smoothScrollToPosition"
            }
        }
        val pending = radio?.usingFields.orEmpty().filter {
            it.usingType == FieldUsingType.Write &&
                it.field.declaredClassName == radio?.declaredClassName && it.field.typeName == "boolean"
        }.map { it.field }.distinctBy { it.descriptor }.singleOrNull()
        if (radio != null && pending != null) {
            record(HOME_RADIO_REFRESH, radio)
            homeRadioRefreshPending = pending.name
        }
        val event = anchor(HOME_REFRESH_EVENT) {
            returnTypeName == "void" && paramCount == 1 && belongsTo("modular.module.musichall.frames.")
        }
        val messageType = event?.invokes?.unique {
            signature("int") && declaredClassName == event.paramTypeNames.single()
        }
        if (event != null && messageType != null) {
            record(HOME_SEARCH_REFRESH_EVENT, event)
            record(HOME_REFRESH_MESSAGE_TYPE, messageType)
        }
    }

    private fun HookInfo.resolveNotificationsAndPreload() {
        record(PUSH_ALL_SONGS, anchor(PUSH_ALL) { signature("void") && belongsTo("business.ad.freemode.push.") })
        record(PUSH_FREE_MODE, anchor(PUSH_FREE) {
            signature("void") && belongsTo("business.ad.freemode.push.") && PUSH_FREE in usingStrings
        })
        record(PUSH_CAR_AD, anchor(PUSH_CAR) {
            signature("void", CONTEXT, "android.app.Notification") && belongsTo("business.ad.carAd.")
        })
        val video = anchor(VIDEO) { signature("void") && belongsTo("qvp.player.config.") }
        val startup = video?.callers?.unique { signature("kotlin.Unit") && belongsTo("boot.task.bootfinish.") }
        if (video != null && startup != null) {
            record(VIDEO_INIT, video)
            record(VIDEO_BOOT_TASK, startup)
        }
        record(WEBVIEW_POOL, anchor(WEBVIEW) {
            signature("void") && declaredClassName.startsWith("com.tencent.qqmusiccommon.xsonic.")
        })
    }

    private fun HookInfo.resolvePlayer() {
        record(PLAYER_SHARE_GUIDE, anchor(SHARE_GUIDE) {
            belongsTo("business.playernew.view.") && signature("void", "int")
        })
        record(PLAYER_EARNING, anchor(EARNING) { signature("boolean", "int") })
        val update = anchor(SKIN_UPDATE) {
            belongsTo("business.playernew.view.") && (signature("void") || signature("void", "boolean"))
        }
        if (update != null) {
            val bind = update.declaredClass?.methods?.unique { signature("void") && "onBind" in usingStrings }
            val shared = bind?.invokes.orEmpty().mapTo(mutableSetOf()) { it.descriptor }
            val view = update.invokes.unique {
                declaredClassName == update.declaredClassName && signature(VIEW) && descriptor in shared
            }
            if (view != null) {
                record(PLAYER_SKIN_VIEW, view)
                record(PLAYER_SKIN_GUIDE, update.invokes.unique {
                    declaredClassName == update.declaredClassName && signature(QQ + "pag.QQMusicPAGView") &&
                        descriptor in shared
                })
                record(PLAYER_SKIN_UPDATE, update)
                record(PLAYER_SKIN_BIND, bind)
            }
        }

        val label = dex.classData(QQ + "business.currentlisten.model.SongLabel")
        val canShow = label?.methods?.unique { name == "getShow" && signature("int") }
        record(CURRENT_LISTEN, canShow?.callers?.unique {
            signature("boolean", SONG) && belongsTo("business.currentlisten.")
        })
    }

    private fun HookInfo.resolveFortune() {
        val cardList = anchor(CARD_LIST_MARKER) {
            signature(STRING) && belongsTo("modular.module.musichall.beans.")
        }?.declaredClass ?: return
        val holder = dex.classData(QQ + "modular.module.musichall.views.viewholders.cell.BlockListViewHolder")
        val bind = holder?.methods?.unique {
            if (name != "onBindViewHolder" || returnTypeName != "void" || paramCount != 5) return@unique false
            val model = paramTypeNames.first()
            paramTypeNames == listOf(model, "int", "int", model, model)
        }
        val children = cardList.methods.unique { name == "getChildModels" && signature(LIST) }
        val copy = cardList.methods.unique { signature(cardList.name, cardList.name, "boolean") }
        val card = dex.classData(CARD)
        val style = card?.methods?.unique { name == "getStyle" && signature("int") }
        val extra = card?.methods?.unique { name == "getMiscellany" && signature(STRING, STRING) }
        if (bind == null || children == null || copy == null || style == null || extra == null) return
        record(FORTUNE_BIND, bind)
        record(FORTUNE_CHILDREN, children)
        record(FORTUNE_COPY, copy)
        record(FORTUNE_STYLE, style)
        record(FORTUNE_EXTRA, extra)
    }

    private fun HookInfo.resolveBadges() {
        val packageName = QQ + "fragment.morefeatures.settings."
        val setting = packageName + "base.Setting"
        val rows = mapOf(SETTING_BADGE_BIND to "SettingView", MESSAGE_BADGE_BIND to "MsgEntryView")
        for ((target, name) in rows) {
            val bind = dex.classData(packageName + "view." + name)?.methods?.unique {
                this.name == "setSetting" && signature("void", setting)
            } ?: continue
            val rowMethods = listOf(bind) + bind.invokes.filter { it.declaredClassName == bind.declaredClassName }
            val fields = rowMethods.flatMap { method -> method.usingFields.map { it.field } }
                .filter { it.declaredClassName == bind.declaredClassName }
                .distinctBy { it.descriptor }
            val dot = bind.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                it.declaredClassName == bind.declaredClassName && it.typeName == "android.widget.ImageView"
            } ?: findRedDotField(bind)
            val badge = fields.singleOrNull { it.typeName == QQ + "fragment.morefeatures.ui.BadgeView" }
            if (dot == null && badge == null) continue
            record(target, bind)
            settingsBadgeFields[target] = listOfNotNull(dot?.name, badge?.name)
        }
    }

    private fun findRedDotField(bind: MethodData): FieldData? {
        // The regular row binds multiple ImageViews. Find the field written by
        // the initializer immediately after it reads the red_dot resource.
        return bind.declaredClass?.methods.orEmpty()
            .filter { it.name == "<init>" || it.signature("void", CONTEXT) }
            .mapNotNull { initializer ->
                val accesses = initializer.usingFields
                val resource = accesses.indexOfFirst {
                    it.field.name == "red_dot" && it.field.typeName == "int" && it.usingType == FieldUsingType.Read
                }
                if (resource < 0) return@mapNotNull null
                val next = accesses.getOrNull(resource + 1) ?: return@mapNotNull null
                next.field.takeIf {
                    next.usingType == FieldUsingType.Write && it.declaredClassName == bind.declaredClassName &&
                        it.typeName == "android.widget.ImageView"
                }
            }
            .distinctBy { it.descriptor }
            .singleOrNull()
    }

    private fun HookInfo.resolveSplash() {
        val showType = "com.tencentmusic.ad.core.constant.SplashShowType"
        val select = anchor(SPLASH_SELECT_LOG) { signature("kotlin.Triple") }
        val publish = anchor(SPLASH_PUBLISH_LOG) {
            declaredClassName == select?.declaredClassName && signature(showType, "boolean", "boolean")
        }
        if (select != null && publish != null) {
            record(SPLASH_SELECT, select)
            record(SPLASH_PUBLISH, publish)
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
            record(SPLASH_COLD_ELIGIBILITY, gate)
        }
        val view = boot?.invokes?.distinctBy { it.descriptor }?.unique {
            belongsTo("start.") && signature("android.view.View")
        }
        val stage = boot?.invokes?.distinctBy { it.descriptor }?.unique {
            declaredClassName == view?.declaredClassName && signature("int")
        }
        if (view != null && stage != null) {
            record(SPLASH_COLD_STAGE, stage)
            record(SPLASH_COLD_VIEW, view)
        }
        record(SPLASH_WARM_ACTIVITY, anchor(SPLASH_WARM_START_LOG) {
            belongsTo("business.ad.splash.hotlaunch.") && signature("boolean", "android.app.Activity") &&
                "startHotLaunchSplash false because screen off" in usingStrings
        })
        record(SPLASH_WARM_OVERLAY, anchor(SPLASH_WARM_OVERLAY_LOG) {
            belongsTo("business.ad.splash.hotlaunch.") && signature("boolean") &&
                "needSplash list: " in usingStrings
        })
    }

    private fun HookInfo.resolveAudio() {
        record(AUDIO_MAX_PRELOAD, anchor(AUDIO_COUNT) { signature("int") })
        record(AUDIO_NEXT_NEXT, anchor(AUDIO_NEXT) { signature("void") })
    }

    private fun HookInfo.resolveHomeTabs() {
        val describe = anchor(TAB_MODEL) {
            name == "toString" && signature(STRING) && belongsTo("fragment.mainpage.data.") &&
                listOf(", tabId=", ", tabType=", ", nativeLoadId=").all(usingStrings::contains)
        } ?: return
        val ownFields = describe.usingFields.map { it.field }
            .filter { it.declaredClassName == describe.declaredClassName }
            .distinctBy { it.descriptor }
        val fields = ownFields.take(4)
        if (fields.map { it.typeName } != listOf(STRING, STRING, "int", "int")) return

        val model = describe.declaredClass ?: return
        fun getter(index: Int): MethodData? = model.methods.unique {
            val field = fields[index]
            signature(field.typeName) && usingFields.map { it.field.descriptor }.distinct() == listOf(field.descriptor)
        }

        val home = dex.classData(QQ + "business.timeline.ui.HomePageFragment") ?: return
        val add = home.methods.unique { signature("boolean", model.name) } ?: return
        val id = getter(1) ?: return
        homeTopTab.clazz = clazz { name = add.declaredClassName }
        homeTopTab.addTab = dataMethod(add)
        homeTopTab.tabId = dataMethod(id)
        getter(0)?.let { homeTopTab.title = dataMethod(it) }
        getter(3)?.let { homeTopTab.nativeId = dataMethod(it) }
    }

    private fun HookInfo.resolveVideoSwipe() {
        val refresh = anchor(VIDEO_SWIPE) {
            belongsTo("business.playernew.view.musicvideomode.") &&
                signature("void") && invokes.any { it.name == "setScrollable" && it.signature("void", "boolean") }
        } ?: return
        val reader = refresh.invokes.unique {
            belongsTo("business.playernew.viewmodel.") && signature(LIVE_DATA)
        } ?: return
        val implementations = dex.implementations(reader.declaredClassName, QQ + "business.playernew.viewmodel")
        val publisher = implementations.asSequence().flatMap { model ->
            val read = model.methods.unique { name == reader.name && signature(LIVE_DATA) }
                ?: return@flatMap emptySequence()
            val exposed = read.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                it.declaredClassName == model.name && it.typeName == LIVE_DATA
            } ?: return@flatMap emptySequence()
            // The constructor stores the same MutableLiveData in two adjacent fields.
            val sources = model.methods.asSequence().filter { it.isConstructor }.flatMap { ctor ->
                ctor.usingFields.asSequence().filter { it.usingType == FieldUsingType.Write }
                    .map { it.field }.zipWithNext().filter { (source, publicView) ->
                        source.declaredClassName == model.name && source.typeName == MUTABLE_LIVE_DATA &&
                            publicView.descriptor == exposed.descriptor
                    }.map { it.first.descriptor }
            }.distinct().toSet()
            model.methods.asSequence().filter { update ->
                update.signature("void", "boolean") &&
                    update.usingFields.any { it.field.descriptor in sources } &&
                    update.invokes.any {
                        it.declaredClassName == MUTABLE_LIVE_DATA && it.name == "postValue"
                    }
            }
        }.distinctBy { it.descriptor }.singleOrNull()
        record(VIDEO_SWIPE_UPDATE, publisher)
    }

    private fun HookInfo.resolveLightEffect() {
        val readEffect = anchor(LIGHT_EFFECT_KEY) { belongsTo("business.playernew.fxeffect.") && signature("boolean") }
            ?: return
        val writeEffect = anchor(LIGHT_EFFECT_KEY) {
            declaredClassName == readEffect.declaredClassName && signature("void", "boolean")
        } ?: return
        val read = readEffect.invokes.unique {
            belongsTo("sharedfileaccessor.") && signature("boolean", STRING, "boolean")
        } ?: return
        val write = writeEffect.invokes.unique {
            declaredClassName == read.declaredClassName && signature("void", STRING, "boolean")
        } ?: return
        val store = readEffect.invokes.unique {
            declaredClassName == read.declaredClassName && signature(read.declaredClassName) &&
                writeEffect.invokes.any { candidate -> candidate.descriptor == descriptor }
        } ?: return
        record(LIGHT_EFFECT_STORE, store)
        record(LIGHT_EFFECT_READ, read)
        record(LIGHT_EFFECT_WRITE, write)
    }

    private fun HookInfo.resolveDownloadFilename() {
        val download = anchor(DOWNLOAD_SONG) {
            declaredClassName.startsWith("com.tencent.qqmusiccommon.storage.") && signature(STRING, SONG, STRING)
        } ?: return
        val formatter = download.invokes.unique {
            declaredClassName.startsWith("com.tencent.qqmusiccommon.storage.") &&
                signature(STRING, STRING, STRING, STRING)
        } ?: return
        record(DOWNLOAD_SONG_NAME, download)
        record(DOWNLOAD_FILENAME_FORMAT, formatter)
    }

    private fun dataMethod(target: MethodData) = method {
        name = target.name
        paramTypes = target.paramTypeNames.toTypedArray()
    }

    private fun anchor(text: String, predicate: MethodData.() -> Boolean) =
        anchors[text]?.unique(predicate)

    private fun Iterable<MethodData>.unique(predicate: MethodData.() -> Boolean) =
        filter(predicate).distinctBy { it.descriptor }.singleOrNull()

    private fun MethodData.signature(result: String, vararg params: String) =
        returnTypeName == result && paramTypeNames == params.asList()

    private fun MethodData.belongsTo(packagePrefix: String) = declaredClassName.startsWith(QQ + packagePrefix)

    private fun HookInfo.record(target: FeatureMethod, match: MethodData?) {
        if (match == null) return
        featureMethods[target] = LocatedHostMethod(match.declaredClassName, match.name, match.paramTypeNames)
    }
}
