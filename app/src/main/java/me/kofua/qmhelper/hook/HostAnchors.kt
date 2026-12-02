package me.kofua.qmhelper.hook

/**
 * 宿主版本表与功能锚点表：适配目标、已验证版本、各功能依赖的定位点。
 */
object HostAnchors {

    /** 当前适配目标（版本号 = versionCode）。基于 21.0.5.8 制作。 */
    const val TARGET_VERSION_CODE = 7758

    /** versionCode → 版本名；只读表，新增适配在这里加一行。 */
    val verified: Map<Int, String> = linkedMapOf(
        7753 to "21.0.5.3",
        7755 to "21.0.5.5",
        7758 to "21.0.5.8",
    )

    /** 适配锚点说明：功能 → 依赖的宿主定位点。用于文档与排错，也方便以后按版本切换。 */
    val anchorTable: Map<String, String> = linkedMapOf(
        "SettingsHook" to "Setting#with / BaseRecyclerSettingFragment + BaseSettingPackage",
        "SplashHook" to "OperExpertSplashAdapter#handleSplashWeightSort()",
        "LockScreenHook" to "qqmusicplayer 偏好 enableLockScreen",
        "EKeyHook" to "EKeyDecryptor#<init>(String) / EKeyDecryptor\$a#a(src,dest,eKey) / AudioStreamFileEKeyTable",
        "HomeTopTabHook" to "HomePageFragment#h5(x0) / x0#h()",
        "HomePageHook" to "首页搜索栏及我的页入口 / 播放页净化",
        "SearchPageHook" to "SearchFunctionView#setData / OnlineSearchFragment#U4 / BaseDesktopHeaderNew#S",
        "PlayerTopEntrancesHook" to "playernew.view.v4#L5(int) / playernew.view.do#n4 / Q7 / w5 / r5",
        "MusicPetHook" to "musicpet.x#r0 / playerstyle.d5#Z0(PlayerStyle) / Tme3dPlayerViewModel#j7",
        "CgiHook" to "JsonRespParser#parseModuleItem（按 cgi path 改 JSON）",
        "CopyHook" to "评论/专辑简介长按菜单",
        "CommonAdsHook" to "AdResponseData.editor + BannerManager#requestAd",
        "WebViewHook" to "宿主 webview callback 类",
        "JceHook" to "JCE 响应转换",
    )

    fun describeSupported(): String = verified.entries.joinToString(" / ") { "${it.value}(${it.key})" }

    fun isTolerated(versionCode: Int): Boolean = versionCode <= 0 || verified.containsKey(versionCode)
}