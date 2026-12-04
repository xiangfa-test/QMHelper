package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.MethodLocator

/**
 * 宿主定位锚点配置表。
 *
 * 按功能记录宿主类名、方法签名和适用版本，供 Hook 安装时使用。
 */
object QmLocators {

    // ------------------------------------------------------------------ 推广通知

    const val PROMOTIONAL_PUSH_HOST_VERSION = 7758
    private const val FREE_MODE_PUSH = "com.tencent.qqmusic.business.ad.freemode.push.f"
    val promotionalPushMethods = listOf(
        MethodLocator(FREE_MODE_PUSH, "q", note = "全曲库免费听到期通知"),
        MethodLocator(FREE_MODE_PUSH, "r", note = "免费模式到期通知"),
        MethodLocator(
            "com.tencent.qqmusic.business.ad.carAd.d", "m",
            listOf("android.content.Context", "android.app.Notification"), "车载广告通知",
        ),
    )

    // ------------------------------------------------------------------ 设置页红点

    const val SETTING_BADGE_HOST_VERSION = 7758
    const val SETTING_BADGE_VIEW = "com.tencent.qqmusic.fragment.morefeatures.ui.BadgeView"
    private const val SETTING = "com.tencent.qqmusic.fragment.morefeatures.settings.base.Setting"
    private const val SETTING_VIEW_PACKAGE = "com.tencent.qqmusic.fragment.morefeatures.settings.view"

    val settingRowBind = MethodLocator(
        "$SETTING_VIEW_PACKAGE.SettingView", "setSetting", listOf(SETTING), "绑定普通设置项",
    )
    val messageRowBind = MethodLocator(
        "$SETTING_VIEW_PACKAGE.MsgEntryView", "setSetting", listOf(SETTING), "绑定消息入口",
    )

    // ------------------------------------------------------------------ 锁屏开关

    /** 宿主播放器偏好里的锁屏总开关。 */
    const val PREF_LOCK_SCREEN_ENABLE = "enableLockScreen"

    /** 偏好文件名（`qqmusicplayer.xml`）。 */
    const val PREF_LOCK_SCREEN_FILE = "qqmusicplayer"

    val sharedPrefsImpl = ClassLocator(
        anchor = "android.app.SharedPreferencesImpl",
        note = "系统偏好实现，用来拦 getBoolean",
    )

    val sharedPrefsEditor = ClassLocator(
        anchor = "android.app.SharedPreferencesImpl\$EditorImpl",
        note = "系统偏好编辑器，用来拦 putBoolean",
    )

    val sharedPrefsPutBoolean = MethodLocator(
        owner = sharedPrefsEditor.anchor,
        methodName = "putBoolean",
        parameterTypes = listOf(String::class.java, "boolean"),
        note = "写 enableLockScreen 的入口",
    )

    val sharedPrefsGetBoolean = MethodLocator(
        owner = sharedPrefsImpl.anchor,
        methodName = "getBoolean",
        parameterTypes = listOf(String::class.java, "boolean"),
        note = "读 enableLockScreen 的入口",
    )

    // ------------------------------------------------------------------ eKey 采集

    val eKeyDecryptor = ClassLocator(
        anchor = "com.tencent.qqmusicplayerprocess.audio.playermanager.EKeyDecryptor",
        note = "构造参数就是当前曲目的 eKey",
    )

    val eKeyDecryptCompanion = ClassLocator(
        anchor = "com.tencent.qqmusicplayerprocess.audio.playermanager.EKeyDecryptor\$a",
        note = "整文件解密入口",
    )

    val eKeyDecryptFile = MethodLocator(
        owner = eKeyDecryptCompanion.anchor,
        methodName = "a",
        parameterTypes = listOf(String::class.java, String::class.java, String::class.java),
        note = "a(srcFilePath, destFilePath, eKey)",
    )

    val eKeyTable = ClassLocator(
        anchor = "com.tencent.qqmusicplayerprocess.audio.playermanager.AudioStreamFileEKeyTable",
        note = "宿主自己的文件锁定表",
    )

    val eKeyTableQuery = MethodLocator(
        owner = eKeyTable.anchor,
        methodName = "query",
        parameterTypes = listOf(String::class.java),
        note = "query(filePath): eKey",
    )

    val eKeyTableInsert = MethodLocator(
        owner = eKeyTable.anchor,
        methodName = "insertOrUpdate",
        parameterTypes = listOf(String::class.java, String::class.java),
        note = "insertOrUpdate(filePath, eKey)",
    )

    // 「我的」页广告与免费试听推广
    const val MINE_ADS_HOST_VERSION = 7758

    private const val MINE_AD_MANAGER = "com.tencent.qqmusic.fragment.mymusic.recommend.MergeMyMusicAdManager"
    val mineMiddleAd = MethodLocator(
        MINE_AD_MANAGER, "M", listOf(ArrayList::class.java, "int"), "插入我的页信息流广告",
    )
    val mineAdBanner = MethodLocator(MINE_AD_MANAGER, "m", emptyList(), "构建我的页广告横幅")
    val homeRecommendedAdLoaded = MethodLocator(
        "com.tencent.qqmusic.business.ad.recommend.y\$a", "onAdLoaded",
        listOf(List::class.java), "首页推荐信息流广告回调",
    )
    val freeListenPromoDialog = MethodLocator(
        "com.tencent.qqmusic.advip.mgr.c", "h",
        listOf("android.content.Context", String::class.java, "com.tencent.qqmusic.ui.dialog.i"),
        "展示免费试听推广弹窗",
    )
    private const val FREE_MODE_DIALOG_MANAGER = "com.tencent.qqmusic.business.ad.freemode.x1"
    val greenVipTrialAdDialog = MethodLocator(
        FREE_MODE_DIALOG_MANAGER, "f0", emptyList(), "绿钻体验卡推广弹窗",
    )
    val setFreeModeDialogPlaybackBlock = MethodLocator(
        FREE_MODE_DIALOG_MANAGER, "d0", listOf("boolean"), "设置免广告弹窗的播放等待状态",
    )
    private const val MINIBAR_TOP_TIP = "com.tencent.qqmusic.minibarviptips.view.MinibarTopTipView"
    val showMinibarTopTip = MethodLocator(
        MINIBAR_TOP_TIP, "r0",
        listOf("com.tencent.qqmusic.minibarviptips.data.o", "com.tencent.qqmusicplayerprocess.songinfo.SongInfo"),
        "展示底部迷你播放栏提示",
    )
    val dismissMinibarTopTip = MethodLocator(
        MINIBAR_TOP_TIP, "h", listOf("int", "boolean"), "收起底部迷你播放栏提示",
    )
    val minibarTipContent = MethodLocator(
        "com.tencent.qqmusic.minibarviptips.data.o", "b", emptyList(), "播放栏提示文案",
    )
    val kuiklyRoute = MethodLocator(
        "com.tencent.qqmusic.fragment.jump.k", "H", listOf("android.content.Context", String::class.java),
        "打开宿主内路由",
    )

    // 首页推荐流的自动刷新来源
    const val HOME_FEED_REFRESH_HOST_VERSION = 7758
    private const val HOME_FEED_FRAME = "com.tencent.qqmusic.modular.module.musichall.frames.k3"
    private const val HOST_MESSAGE = "com.tencent.qqmusic.business.message.h"
    val homeFeedCrossDayRefresh = MethodLocator(
        "com.tencent.qqmusic.abtest.abtester.RecommendCrossDayRefreshABTester",
        "isCrossDayRefreshEnabled", emptyList(), "首页跨天刷新",
    )
    val homeFeedSwitchToRecommendations = MethodLocator(
        "com.tencent.qqmusic.fragment.mainpage.MainDesktopFragment",
        "switch2RecTab", listOf("boolean"), "返回首页推荐时的刷新标志",
    )
    val homeFeedAdRefresh = MethodLocator(
        HOME_FEED_FRAME, "X6", emptyList(), "首页背景广告触发的模拟刷新",
    )
    val homeFeedRadioRefresh = MethodLocator(
        HOME_FEED_FRAME, "Y6", emptyList(), "首页有声播放触发的自动刷新",
    )
    const val HOME_FEED_RADIO_REFRESH_PENDING = "K0"
    val homeFeedMessage = MethodLocator(
        HOME_FEED_FRAME, "onEventMainThread", listOf(HOST_MESSAGE), "首页推荐刷新事件",
    )
    val homeFeedMessageType = MethodLocator(HOST_MESSAGE, "a", emptyList(), "宿主消息类型")
    const val HOME_FEED_SEARCH_REFRESH_MESSAGE = 0x13029 // MSG_USER_DO_SEARCH

    // 播放页与搜索页净化
    const val PLAYER_TOP_ENTRANCES_HOST_VERSION = 7758

    val playerEarningEntrance = MethodLocator(
        "com.tencent.qqmusic.business.playernew.view.v4", "L5", listOf("int"), "播放页赚钱入口",
    )
    private const val TOP_AREA = "com.tencent.qqmusic.business.playernew.view.do"
    val playerSkinView = MethodLocator(TOP_AREA, "w5", emptyList(), "播放页换肤容器")
    val playerSkinGuide = MethodLocator(TOP_AREA, "r5", emptyList(), "播放页换肤引导动画")
    val playerSkinUpdates = listOf(
        MethodLocator(TOP_AREA, "n4", emptyList(), "绑定播放页顶部控件"),
        MethodLocator(TOP_AREA, "Q7", emptyList(), "更新播放页换肤入口"),
    )

    val musicPetEnabled = MethodLocator(
        "com.tencent.qqmusic.business.musicpet.x", "r0", emptyList(), "播放页宠物显示开关",
    )
    val playerStyleSupportsPet = MethodLocator(
        "com.tencent.qqmusic.business.playernew.interactor.playerstyle.d5",
        "Z0",
        listOf("com.tencent.qqmusic.business.playernew.interactor.playerstyle.PlayerStyle"),
        "播放样式是否支持宠物",
    )
    val musicPetSceneState = MethodLocator(
        "com.tencent.qqmusic.business.playernew.view.playersong.tme3dplayer.Tme3dPlayerViewModel",
        "j7", emptyList(), "3D 场景宠物状态序号",
    )

    // 首页推荐横排与「我的」页头像下方推广
    private const val HALL = "com.tencent.qqmusic.modular.module.musichall"
    private const val BINDABLE_MODEL = "$HALL.beans.k"
    const val PROMO_HOST_VERSION = 7758
    val fortuneRowBind = MethodLocator(
        "$HALL.views.viewholders.cell.BlockListViewHolder", "onBindViewHolder",
        listOf(BINDABLE_MODEL, "int", "int", BINDABLE_MODEL, BINDABLE_MODEL), "绑定首页横排卡片",
    )
    const val CARD_LIST_MODEL = "$HALL.beans.m"
    const val CARD_MODEL = "$HALL.beans.CardModel"
    val cardListChildren = MethodLocator(CARD_LIST_MODEL, "d", emptyList(), "获取横排卡片列表")
    val copyCardList = MethodLocator(
        CARD_LIST_MODEL, "a", listOf(CARD_LIST_MODEL, "boolean"), "复制横排卡片属性",
    )
    val cardStyle = MethodLocator(CARD_MODEL, "getStyle", emptyList(), "识别卡片样式")
    val cardExtra = MethodLocator(CARD_MODEL, "getMiscellany", listOf(String::class.java), "读取卡片属性")

    val mineProfilePromotions = listOf(
        MethodLocator(
            "com.tencent.qqmusic.fragment.mymusic.recommend.banner.MyMusicBannerSlotCoordinator",
            "t", emptyList(), "获取我的页统一推广横幅",
        ),
        MethodLocator(
            "com.tencent.qqmusic.fragment.mymusic.recommend.banner.i",
            "t", emptyList(), "获取我的页活动横幅",
        ),
    )

    // 21.0.5.8 启动完成任务中的视频 SDK 预加载。
    const val VIDEO_PRELOAD_HOST_VERSION = 7758
    val thumbPlayerInit = MethodLocator(
        "com.tencent.qqmusic.qvp.player.config.e", "b", note = "ThumbPlayer 初始化",
    )
    val thumbPlayerPreloadCaller = MethodLocator(
        "com.tencent.qqmusic.boot.task.bootfinish.l", "p", note = "启动完成后的 ThumbPlayer 预加载",
    )

    const val WEBVIEW_POOL_HOST_VERSION = 7758
    val xsonicWebViewPoolPreload = MethodLocator(
        "com.tencent.qqmusiccommon.xsonic.u", "K", note = "XSonic 备用 WebView 预建",
    )

    const val AUDIO_PRELOAD_HOST_VERSION = 7758
    val nextSongPreloadCount = MethodLocator(
        "com.tencent.qqmusicplayerprocess.audio.playermanager.p2p.AudioStreamNewP2PPreloadManager",
        "A", note = "后续歌曲预取数量上限",
    )
    val preloadNextNextSong = MethodLocator(
        "com.tencent.qqmusicplayerprocess.audio.playlist.w", "Y6", note = "独立的下下首歌曲预取",
    )

    // 广告页面与会员推广
    val rewardAdActivity = ClassLocator(
        "com.tencent.qqmusic.business.ad.reward.QQMusicRewardADActivity",
        "激励视频广告页（看广告免费听）",
    )
    val gdtLandingPageActivity = ClassLocator(
        "com.tencent.qqmusic.activity.GDTLandingPageWebViewActivity",
        "广点通广告落地页",
    )

    val homeVipBannerPlacement = MethodLocator(
        "com.tencent.qqmusic.modular.module.musichall.views.viewholders.cell.VipBannerAdViewHolder\$a",
        "c",
        listOf("com.tencentmusic.ad.integration.nativead.TMENativeAdAsset", List::class.java),
        "首页会员推广卡片位置",
    )

    val homeVipOperation = MethodLocator(
        "com.tencent.qqmusic.business.ad.recommend.banner.w", "f",
        listOf(
            "com.tencent.qqmusic.business.ad.recommend.banner.j", ArrayList::class.java,
            "$HALL.views.CellRecyclerViewAdapter", "boolean", "java.lang.Boolean",
        ),
        "插入首页会员运营卡片并触发购买提醒",
    )
    val homeVipPurchaseReminder = MethodLocator(
        "com.tencent.qqmusic.business.vip.n", "H", listOf(String::class.java), "自动展示会员购买提醒",
    )

    val homeLongAudioVipBanner = MethodLocator(
        "com.tencent.qqmusic.business.ad.recommend.n", "m",
        listOf(ArrayList::class.java, "$HALL.views.CellRecyclerViewAdapter"),
        "插入首页有声书会员横条",
    )
    val longAudioVipPurchasePopup = MethodLocator(
        "com.tencent.qqmusic.business.longaudio.unblocking.p", "p0",
        listOf(
            "com.tencent.qqmusic.activity.baseactivity.BaseActivity",
            "com.tencent.jce.longRadio.IsTrackCanPlayNeedPopUpResp",
            "com.tencent.qqmusicplayerprocess.songinfo.SongInfo",
        ),
        "自动展示有声书会员购买弹窗",
    )

    /** 播放页会员弱提醒的 delegate，`showDialogIfReady` 决定是否弹出推广卡片。 */
    val vipWeakReminderDelegate = "com.tencent.qqmusic.business.playernew.view.cj"
    const val VIP_WEAK_REMINDER_METHOD = "p2"
    val vipWeakReminderParams = listOf(
        "com.tencent.qqmusic.business.playernew.view.bi",
        String::class.java,
        "android.view.View",
        "android.view.View",
        "android.view.View",
        "android.view.View",
        "com.tme.qqmusic.knative.data.KuiklyRouterInfo",
    )

    private const val ONLINE_SEARCH = "com.tencent.qqmusic.fragment.search.OnlineSearchFragment"

    val searchAnimatedHint = MethodLocator(
        "com.tencent.qqmusic.ui.SearchInputAnimationView",
        "setHint", listOf(String::class.java, String::class.java, "boolean"), "首页和我的页搜索框提示",
    )
    val searchInitialData = MethodLocator(
        ONLINE_SEARCH, "initData", listOf("android.os.Bundle"), "搜索页接收入口传入的推荐词",
    )
    val searchBuildHint = MethodLocator(
        ONLINE_SEARCH, "S4",
        listOf("com.tencent.qqmusic.business.online.response.gson.SearchResultHintItemGson"),
        "生成搜索页输入框提示",
    )

    val searchShortcuts = MethodLocator(
        "com.tencent.qqmusic.fragment.search.view.SearchFunctionView",
        "setData", listOf(List::class.java), "搜索页快捷入口",
    )
    val searchYuanbao = MethodLocator(
        ONLINE_SEARCH, "U4", emptyList(), "搜索页元宝入口",
    )
    const val SEARCH_YUANBAO_VIEW_FIELD = "C0"
    val desktopSearchYuanbao = MethodLocator(
        "com.tencent.qqmusic.ui.desktopheader.BaseDesktopHeaderNew",
        "S", listOf("boolean"), "首页和我的页搜索栏元宝入口",
    )
}
