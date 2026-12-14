package me.kofua.qmhelper.setting

import android.os.Bundle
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
import me.kofua.qmhelper.utils.findMethodExactOrNull

/** Checks known targets when a settings page opens, including features that are switched off. */
internal object SettingCompatibility {
    private val host by lazy { HostApi(classLoader) }

    private fun ClassInfo.has(method: Method) =
        method.name.isNotEmpty() && runCatching { host.methodOf(clazz.from(classLoader), method) != null }
            .getOrDefault(false)

    private fun has(method: FeatureMethod) = runCatching { host.featureMethod(method) != null }.getOrDefault(false)

    private fun any(vararg methods: FeatureMethod) = methods.any(::has)

    private fun all(vararg methods: FeatureMethod) = methods.all(::has)

    private fun reported(hook: BaseHook) = FeatureAvailability.isHealthy(hook.feature)

    private fun cgi() = hookInfo.jsonRespParser.run { has(parseModuleItem) } && reported(CgiHook)

    fun switch(key: String): Boolean = runCatching { checkSwitch(key) }.getOrDefault(false)

    private fun checkSwitch(key: String): Boolean = when (key) {
        HomeFortuneCard.PREF_HIDE_FORTUNE ->
            all(FORTUNE_BIND, FORTUNE_CHILDREN, FORTUNE_COPY, FORTUNE_STYLE, FORTUNE_EXTRA)
        CoinSignInPopupHook.PREF_ENABLED -> all(COIN_POPUP_STRATEGY, COIN_POPUP_PUSH) && reported(CoinSignInPopupHook)
        VipPromoHook.PREF_HIDE_HOME_VIP_BANNER ->
            any(HOME_VIP_PLACE, HOME_VIP_INSERT, HOME_VIP_DIALOG, LONG_AUDIO_BANNER, LONG_AUDIO_DIALOG) ||
                all(MINIBAR_SHOW, MINIBAR_DISMISS, MINIBAR_TEXT)
        CommonAdsHook.PREF_HIDE_MINE_PROFILE_PROMOTION -> any(MINE_AD_BANNER, MINE_PROMO_PRIMARY, MINE_PROMO_SECONDARY)
        HomePageHook.PREF_HIDE_MINE_PULL -> HomePageHook.supportsMinePullEntrance
        HomePageHook.PREF_HOME_EARNING -> HomePageHook.supportsHomeEarning(host)
        HomePageHook.PREF_MINE_CALENDAR -> HomePageHook.supportsMineCalendar()
        HomePageHook.PREF_MINE_SKIN -> HomePageHook.supportsMineSkin()
        HomePageHook.PREF_DESKTOP_FREE_ENTRY -> HomePageHook.supportsDesktopFreeEntry(host)
        LiquidGlassHook.PREF_ENABLED ->
            FeatureAvailability.supports(LiquidGlassHook.feature) { LiquidGlassHook.isSupported(host) }
        "hide_mine_profile_vip", "hide_mine_profile_cash", "hide_mine_profile_coin",
        "hide_mine_profile_streak", "hide_mine_card_art" -> MineProfileCard.supports(key)
        "block_live", "remove_mine_kol", "hide_song_list_guide", "block_comment_banners",
        "remove_comment_recommend", "unlock_lyric_kinetic", AdCgiDump.KEY -> cgi()
        "unlock_theme", "unlock_font" -> cgi() ||
            (hookInfo.jceRespConverter.run { has(parse) } && reported(JceHook))
        HomePageHook.PREF_FAVORITE_PROMO -> HomePageHook.supportsFavoritePromo(host)
        "hide_vip_bubble" -> hookInfo.userInfoHolder.run { has(showBubble) } ||
            hookInfo.vipAdBarData.from(classLoader)?.declaredConstructors.orEmpty().any {
                it.parameterTypes.let { types -> types.size == 10 && types[8] == Boolean::class.javaPrimitiveType }
            }
        "purify_red_dots" -> cgi() || any(SETTING_BADGE_BIND, MESSAGE_BADGE_BIND) ||
            hookInfo.personalEntryView.run { has(update) } || hookInfo.settingFragment.run { has(resume) }
        PushNotificationHook.PREF_BLOCK_PROMOTIONAL_PUSH ->
            any(PUSH_ALL_SONGS, PUSH_FREE_MODE, PUSH_CAR_AD) && reported(PushNotificationHook)
        HomeFeedRefreshHook.PREF_DISABLE_AUTO_REFRESH -> HomeFeedRefreshHook.isSupported() && reported(HomeFeedRefreshHook) && (
            host.method(QmLocators.homeFeedCrossDayRefresh) != null ||
                host.method(QmLocators.homeFeedSwitchToRecommendations) != null ||
                any(HOME_AD_REFRESH) ||
                (any(HOME_RADIO_REFRESH) && hookInfo.homeRadioRefreshPending.isNotEmpty()) ||
                all(HOME_SEARCH_REFRESH_EVENT, HOME_REFRESH_MESSAGE_TYPE)
            )
        VideoPreloadHook.PREF_SKIP_VIDEO_PRELOAD ->
            FeatureAvailability.supports(VideoPreloadHook.feature) { all(VIDEO_INIT, VIDEO_BOOT_TASK) }
        WebViewPreloadHook.PREF_SKIP_WEBVIEW_PRELOAD ->
            FeatureAvailability.supports(WebViewPreloadHook.feature) { any(WEBVIEW_POOL) }
        AudioPreloadHook.PREF_LIMIT_AUDIO_PRELOAD -> all(AUDIO_MAX_PRELOAD, AUDIO_NEXT_NEXT) ||
            (HostProfile.hostVersionCode == QmLocators.AUDIO_PRELOAD_HOST_VERSION &&
                host.method(QmLocators.nextSongPreloadCount) != null &&
                host.method(QmLocators.preloadNextNextSong) != null)
        "purify_splash" -> SplashHook.isSupported(host) && reported(SplashHook)
        CommonAdsHook.PREF_BLOCK_COMMON_ADS -> cgi() || any(HOME_AD_LOADED, MINE_AD_INSERT, MINE_AD_BANNER, FREE_LISTEN_DIALOG,
            FREE_LISTEN_ROUTE, SERVER_POPUP_QUERY, SERVER_POPUP_SCHEDULED, SERVER_POPUP_KUIKLY, POPUP_REWARD_FETCH) || all(GREEN_TRIAL_DIALOG, GREEN_TRIAL_RESET) ||
            (all(GREEN_TRIAL_RENDER, GREEN_TRIAL_ABORT) && hookInfo.greenTrialQueueId.isNotEmpty()) ||
            all(MINIBAR_SHOW, MINIBAR_DISMISS, MINIBAR_TEXT) ||
            hookInfo.bannerManager.run { has(requestAd) } ||
            hookInfo.adResponseData.item.any { item -> item.getAds.any { item.has(it) } }
        "copy_enhance" -> CopyHook.isSupported(host) && reported(CopyHook)
        "purify_live_guide" -> any(CURRENT_LISTEN) || hookInfo.topAreaDelegate.run {
            has(initLiveGuide) || has(showCurListen)
        }
        HomePageHook.PREF_FORBID_VIDEO_SWIPE -> HomePageHook.supportsVideoSwipe
        PlayerTopEntrancesHook.PREF_HIDE_EARNING -> any(PLAYER_EARNING)
        PlayerTopEntrancesHook.PREF_HIDE_SKIN -> any(PLAYER_SKIN_VIEW) && any(PLAYER_SKIN_BIND, PLAYER_SKIN_UPDATE)
        AdPageHook.PREF_BLOCK_AD_PAGE -> listOf(QmLocators.rewardAdActivity, QmLocators.gdtLandingPageActivity)
            .any { target -> host.clazz(target)?.let { findMethodExactOrNull(it, "onCreate", Bundle::class.java) } != null } &&
            reported(AdPageHook)
        VipPromoHook.PREF_HIDE_VIP_REMINDER -> hookInfo.vipWeakReminder.run { has(showDialog) }
        "disable_lock_screen" -> reported(LockScreenHook) &&
            (host.method(QmLocators.sharedPrefsGetBoolean) != null || host.method(QmLocators.sharedPrefsPutBoolean) != null)
        MiscHook.PREF_FIX_FILENAME -> MiscHook.supportsFilename
        "allow_save_to_sdcard_extern" -> hookInfo.storageUtils.run { has(getVolumes) }
        else -> true
    }

    fun homeTabs() = FeatureAvailability.supports(HomeTopTabHook.feature) {
        hookInfo.homeTopTab.run {
            has(addTab) && listOf(tabId, nativeId, title).any { it.name.isNotEmpty() }
        }
    }

    fun search(value: String) = when (value) {
        "scroll" -> cgi() || any(SEARCH_HINT) || host.method(QmLocators.searchAnimatedHint) != null ||
            host.method(QmLocators.searchInitialData) != null
        "blank_hint" -> any(SEARCH_HINT) || host.method(QmLocators.searchAnimatedHint) != null ||
            SearchPageHook.hasSearchInput(host)
        "shortcuts" -> host.method(QmLocators.searchShortcuts) != null
        "yuanbao" -> any(DESKTOP_YUANBAO) || (any(SEARCH_YUANBAO) && hookInfo.searchYuanbaoView.isNotEmpty())
        else -> cgi()
    }

    fun player(value: String) = when (value) {
        "hidden_player_menu_actions" -> has(PLAYER_MENU_BUILD)
        "block_bottom_tips" -> hookInfo.bottomTipController.run { has(updateBottomTips) }
        "block_user_guide" -> hookInfo.userGuideViewDelegate.run { has(showUserGuide) }
        "purify_share_guide" -> has(PLAYER_SHARE_GUIDE) || hookInfo.topAreaDelegate.run { has(showShareGuide) }
        MusicPetHook.PREF_HIDE_MUSIC_PET -> any(PET_ENABLED, PET_STYLE, PET_SCENE) && reported(MusicPetHook)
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
