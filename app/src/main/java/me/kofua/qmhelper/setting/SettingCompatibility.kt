package me.kofua.qmhelper.setting

import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.data.ClassInfo
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.Method
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hook.*
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.AdCgiDump
import me.kofua.qmhelper.utils.ModuleDiagnostics

/** Checks known targets when a settings page opens, including features that are switched off. */
internal object SettingCompatibility {
    private val host by lazy { HostApi(classLoader) }

    private inline fun checkTarget(target: String, check: () -> Boolean): Boolean =
        runCatching(check).getOrElse { error ->
            if (ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.changed("settingCompatibility:$target",
                    "${error.javaClass.simpleName}: ${error.message.orEmpty().take(240)}")
            }
            false
        }

    private fun ClassInfo.has(method: Method) =
        method.name.isNotEmpty() && checkTarget(method.name) { host.methodOf(clazz.from(classLoader), method) != null }

    private fun has(method: FeatureMethod) = checkTarget(method.name) { host.featureMethod(method) != null }

    private fun any(vararg methods: FeatureMethod) = methods.any(::has)

    private fun all(vararg methods: FeatureMethod) = methods.all(::has)

    // 只有共用同一个安装入口的功能才能复用整组结果。
    private fun <T : BaseHook> T.supported(probe: T.() -> Boolean) = FeatureAvailability.supports(feature) { probe() }

    private fun cgi() = CgiHook.supported { hookInfo.jsonRespParser.run { has(parseModuleItem) } }

    fun switch(key: String): Boolean = checkTarget(key) { checkSwitch(key) }

    private fun checkSwitch(key: String): Boolean = when (key) {
        HomeFortuneCard.PREF_HIDE_FORTUNE ->
            all(FORTUNE_BIND, FORTUNE_CHILDREN, FORTUNE_COPY, FORTUNE_STYLE, FORTUNE_EXTRA)
        CoinSignInPopupHook.PREF_ENABLED -> CoinSignInPopupHook.supported { all(COIN_POPUP_STRATEGY, COIN_POPUP_PUSH) }
        VipPromoHook.PREF_HIDE_HOME_VIP_BANNER ->
            any(HOME_VIP_PLACE, HOME_VIP_INSERT, HOME_VIP_DIALOG, LONG_AUDIO_BANNER, LONG_AUDIO_DIALOG) ||
                all(MINIBAR_SHOW, MINIBAR_DISMISS, MINIBAR_TEXT)
        SingerPromotionHook.PREF_ENABLED -> SingerPromotionHook.supported {
            all(SINGER_LIGHT_BIND, SINGER_LIGHT_REFRESH, SINGER_MEDAL_ROW)
        }
        CommonAdsHook.PREF_HIDE_SINGER_BANNER -> all(SINGER_HEADER_BANNER)
        CommonAdsHook.PREF_HIDE_PLAYLIST_PROMOS -> CommonAdsHook.supportsPlaylistPromos(host)
        CommonAdsHook.PREF_HIDE_MINE_PROFILE_PROMOTION -> any(MINE_AD_BANNER, MINE_PROMO_PRIMARY, MINE_PROMO_SECONDARY)
        HomePageHook.PREF_HIDE_MINE_PULL -> HomePageHook.supportsMinePullEntrance
        HomePageHook.PREF_HOME_EARNING -> HomePageHook.supportsHomeEarning(host)
        HomePageHook.PREF_MINE_CALENDAR -> HomePageHook.supportsMineCalendar()
        HomePageHook.PREF_MINE_SKIN -> HomePageHook.supportsMineSkin()
        HomePageHook.PREF_DESKTOP_FREE_ENTRY -> HomePageHook.supportsDesktopFreeEntry(host)
        LiquidGlassHook.PREF_ENABLED, LiquidGlassHook.PREF_WEB_PANEL ->
            LiquidGlassHook.supported { isSupported(host) }
        MineBadges.VIP, MineBadges.MEDAL -> MineBadges.supports(key)
        "hide_mine_profile_vip", "hide_mine_profile_cash", "hide_mine_profile_coin",
        "hide_mine_profile_streak", "hide_mine_card_art" -> MineProfileCard.supports(key)
        "block_live", "remove_mine_kol", "hide_song_list_guide", "block_comment_banners",
        "remove_comment_recommend", "unlock_lyric_kinetic", AdCgiDump.KEY -> cgi()
        "unlock_theme", "unlock_font" -> cgi() ||
            (hookInfo.jceRespConverter.run { has(parse) } && FeatureAvailability.isHealthy(JceHook.feature))
        HomePageHook.PREF_FAVORITE_PROMO -> HomePageHook.supportsFavoritePromo(host)
        "hide_vip_bubble" -> hookInfo.userInfoHolder.run { has(showBubble) } ||
            hookInfo.vipAdBarData.from(classLoader)?.declaredConstructors.orEmpty().any {
                it.parameterTypes.let { types -> types.size == 10 && types[8] == Boolean::class.javaPrimitiveType }
            }
        "purify_red_dots" -> cgi() || any(SETTING_BADGE_BIND, MESSAGE_BADGE_BIND, MINE_MESSAGE_BADGE_UPDATE) ||
            hookInfo.personalEntryView.run { has(update) } || hookInfo.settingFragment.run { has(resume) }
        PushNotificationHook.PREF_BLOCK_PROMOTIONAL_PUSH -> PushNotificationHook.supported { isSupported(host) }
        HomeFeedRefreshHook.PREF_DISABLE_AUTO_REFRESH -> HomeFeedRefreshHook.supported { isSupported(host) }
        VideoPreloadHook.PREF_SKIP_VIDEO_PRELOAD ->
            VideoPreloadHook.supported { all(VIDEO_INIT, VIDEO_BOOT_TASK) }
        WebViewPreloadHook.PREF_SKIP_WEBVIEW_PRELOAD ->
            WebViewPreloadHook.supported { has(WEBVIEW_POOL) }
        AudioPreloadHook.PREF_LIMIT_AUDIO_PRELOAD ->
            AudioPreloadHook.isSupported(host, HostProfile.hostVersionCode, hookInfo.featureMethods)
        SplashHook.PREF_ENABLED -> SplashHook.supported { isSupported(host) }
        CommonAdsHook.PREF_BLOCK_COMMON_ADS -> cgi() || any(HOME_AD_LOADED, MINE_AD_INSERT, MINE_AD_BANNER, FREE_LISTEN_DIALOG,
            FREE_LISTEN_ROUTE, SERVER_POPUP_QUERY, SERVER_POPUP_SCHEDULED, SERVER_POPUP_KUIKLY, POPUP_REWARD_FETCH) || all(GREEN_TRIAL_DIALOG, GREEN_TRIAL_RESET) ||
            (all(GREEN_TRIAL_RENDER, GREEN_TRIAL_ABORT) && hookInfo.greenTrialQueueId.isNotEmpty()) ||
            all(MINIBAR_SHOW, MINIBAR_DISMISS, MINIBAR_TEXT) ||
            hookInfo.bannerManager.run { has(requestAd) } ||
            hookInfo.adResponseData.item.any { item -> item.getAds.any { item.has(it) } }
        CopyHook.PREF_ENABLED -> CopyHook.supported { isSupported(host) }
        "purify_live_guide" -> has(CURRENT_LISTEN) || hookInfo.topAreaDelegate.run {
            has(initLiveGuide) || has(showCurListen)
        }
        HomePageHook.PREF_FORBID_VIDEO_SWIPE -> HomePageHook.supportsVideoSwipe
        PlayerTopEntrancesHook.PREF_HIDE_EARNING -> has(PLAYER_EARNING)
        PlayerTopEntrancesHook.PREF_HIDE_SKIN -> has(PLAYER_SKIN_VIEW) && any(PLAYER_SKIN_BIND, PLAYER_SKIN_UPDATE)
        AdPageHook.PREF_BLOCK_AD_PAGE -> AdPageHook.supported { isSupported(host) }
        VipPromoHook.PREF_HIDE_VIP_REMINDER -> hookInfo.vipWeakReminder.run { has(showDialog) }
        LockScreenHook.PREF_ENABLED -> LockScreenHook.supported {
            host.method(QmLocators.sharedPrefsGetBoolean) != null || host.method(QmLocators.sharedPrefsPutBoolean) != null
        }
        MiscHook.PREF_FIX_FILENAME -> MiscHook.supportsFilename
        "allow_save_to_sdcard_extern" -> hookInfo.storageUtils.run { has(getVolumes) }
        else -> true
    }

    fun homeTabs() = HomeTopTabHook.supported {
        hookInfo.homeTopTab.run {
            has(addTab) && listOf(tabId, nativeId, title).any { it.name.isNotEmpty() }
        }
    }

    fun search(value: String) = when (value) {
        "scroll" -> cgi() || has(SEARCH_HINT) || host.method(QmLocators.searchAnimatedHint) != null ||
            host.method(QmLocators.searchInitialData) != null
        "blank_hint" -> has(SEARCH_HINT) || host.method(QmLocators.searchAnimatedHint) != null ||
            SearchPageHook.hasSearchInput(host)
        "shortcuts" -> host.method(QmLocators.searchShortcuts) != null
        "yuanbao" -> has(DESKTOP_YUANBAO) || (has(SEARCH_YUANBAO) && hookInfo.searchYuanbaoView.isNotEmpty())
        else -> cgi()
    }

    fun player(value: String) = when (value) {
        "hidden_player_menu_actions" -> has(PLAYER_MENU_BUILD)
        "block_bottom_tips" -> hookInfo.bottomTipController.run { has(updateBottomTips) }
        "block_user_guide" -> hookInfo.userGuideViewDelegate.run { has(showUserGuide) }
        "purify_share_guide" -> has(PLAYER_SHARE_GUIDE) || hookInfo.topAreaDelegate.run { has(showShareGuide) }
        MusicPetHook.PREF_HIDE_MUSIC_PET -> MusicPetHook.supported { any(PET_ENABLED, PET_STYLE, PET_SCENE) }
        else -> true
    }

    fun cover(value: String) = when (value) {
        "video" -> hookInfo.videoViewDelegate.run { has(onResult) }
        "genre" -> hookInfo.genreViewDelegate.run { has(onBind) } || hookInfo.topSongViewDelegate.run { has(onBind) }
        else -> true
    }

    fun more(value: String) = if (value.startsWith("top:")) {
        SettingsHook.hasDrawerShortcutTarget(host)
    } else {
        SettingsHook.hasDrawerListTarget(host) ||
            (value == "创作者中心" && hookInfo.setting.drawerSettingPack.run { has(initKolEnter) })
    }

}
