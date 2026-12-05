package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.MethodLocator

/**
 * 宿主定位锚点配置表。
 *
 * 稳定接口和已核对的旧宿主兼容入口。混淆方法的动态定位集中在 FeatureHookDiscovery。
 */
object QmLocators {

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

    // 首页推荐流的稳定接口。
    val homeFeedCrossDayRefresh = MethodLocator(
        "com.tencent.qqmusic.abtest.abtester.RecommendCrossDayRefreshABTester",
        "isCrossDayRefreshEnabled", emptyList(), "首页跨天刷新",
    )
    val homeFeedSwitchToRecommendations = MethodLocator(
        "com.tencent.qqmusic.fragment.mainpage.MainDesktopFragment",
        "switch2RecTab", listOf("boolean"), "返回首页推荐时的刷新标志",
    )
    const val HOME_FEED_SEARCH_REFRESH_MESSAGE = 0x13029 // MSG_USER_DO_SEARCH

    // 旧宿主播放器进程独立启动时的兼容入口。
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

    private const val ONLINE_SEARCH = "com.tencent.qqmusic.fragment.search.OnlineSearchFragment"

    val searchAnimatedHint = MethodLocator(
        "com.tencent.qqmusic.ui.SearchInputAnimationView",
        "setHint", listOf(String::class.java, String::class.java, "boolean"), "首页和我的页搜索框提示",
    )
    val searchInitialData = MethodLocator(
        ONLINE_SEARCH, "initData", listOf("android.os.Bundle"), "搜索页接收入口传入的推荐词",
    )
    val searchShortcuts = MethodLocator(
        "com.tencent.qqmusic.fragment.search.view.SearchFunctionView",
        "setData", listOf(List::class.java), "搜索页快捷入口",
    )
}
