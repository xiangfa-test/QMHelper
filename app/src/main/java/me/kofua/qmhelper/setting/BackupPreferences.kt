package me.kofua.qmhelper.setting

import me.kofua.qmhelper.hook.*
import me.kofua.qmhelper.utils.AdCgiDump
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.CoverSweeper
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.StartupDiagnostics
import me.kofua.qmhelper.utils.WebTraffic

/** User settings that may be written by a backup, including keys still read for compatibility. */
internal object BackupPreferences {
    private val booleanKeys = setOf(
        AdPageHook.PREF_BLOCK_AD_PAGE,
        AudioPreloadHook.PREF_LIMIT_AUDIO_PRELOAD,
        CoinCenterSignIn.PREF_ENABLED,
        CoinSignInPopupHook.PREF_ENABLED,
        CommonAdsHook.PREF_BLOCK_COMMON_ADS,
        SingerPromotionHook.PREF_ENABLED,
        CommonAdsHook.PREF_HIDE_SINGER_BANNER,
        CommonAdsHook.PREF_HIDE_PLAYLIST_PROMOS,
        CommonAdsHook.PREF_HIDE_MINE_PROFILE_PROMOTION,
        HomeFeedRefreshHook.PREF_DISABLE_AUTO_REFRESH,
        HomeFortuneCard.PREF_HIDE_FORTUNE,
        HomePageHook.PREF_DESKTOP_FREE_ENTRY,
        HomePageHook.PREF_FAVORITE_PROMO,
        HomePageHook.PREF_FORBID_VIDEO_SWIPE,
        HomePageHook.PREF_HIDE_MINE_PULL,
        HomePageHook.PREF_HOME_EARNING,
        HomePageHook.PREF_MINE_CALENDAR,
        HomePageHook.PREF_MINE_SKIN,
        LiquidGlassHook.PREF_ENABLED,
        LiquidGlassHook.PREF_IDLE,
        LiquidGlassHook.PREF_PINNED,
        LiquidGlassHook.PREF_HIDDEN,
        LiquidGlassHook.PREF_SCROLL,
        LiquidGlassHook.PREF_CLASSIC,
        LiquidGlassHook.PREF_SWIPE,
        LiquidGlassHook.PREF_WEB_PANEL,
        LiquidGlassHook.PREF_GRAVITY,
        LiquidGlassHook.PREF_GESTURE_AREA,
        MiscHook.PREF_FIX_FILENAME,
        MusicPetHook.PREF_HIDE_MUSIC_PET,
        PlayerTopEntrancesHook.PREF_HIDE_EARNING,
        PlayerTopEntrancesHook.PREF_HIDE_SKIN,
        PushNotificationHook.PREF_BLOCK_PROMOTIONAL_PUSH,
        VideoPreloadHook.PREF_SKIP_VIDEO_PRELOAD,
        VipPromoHook.PREF_HIDE_HOME_VIP_BANNER,
        VipPromoHook.PREF_HIDE_VIP_REMINDER,
        VipStationSignIn.PREF_ENABLED,
        VipLevelSignIn.PREF_ENABLED,
        WebViewPreloadHook.PREF_SKIP_WEBVIEW_PRELOAD,
        "allow_save_to_sdcard_extern",
        CoverSweeper.KEY_SWITCH,
        "block_bottom_tips",
        "block_comment_banners",
        "block_live",
        "block_user_guide",
        CopyHook.PREF_ENABLED,
        LockScreenHook.PREF_ENABLED,
        "hidden",
        "hide_home_free_listen_entry",
        "hide_mine_free_listen_entry",
        "hide_mine_card_art",
        "hide_mine_profile_cash",
        "hide_mine_profile_coin",
        "hide_mine_profile_streak",
        MineBadges.VIP,
        MineBadges.MEDAL,
        "hide_mine_profile_vip",
        "hide_song_list_guide",
        "hide_vip_bubble",
        "purify_live_guide",
        "purify_red_dots",
        "purify_share_guide",
        SplashHook.PREF_ENABLED,
        "remove_comment_recommend",
        "remove_mine_kol",
        "unlock_font",
        "unlock_lyric_kinetic",
        "unlock_theme",
        AdCgiDump.KEY,
        ModuleDiagnostics.KEY,
        StartupDiagnostics.KEY,
        WebTraffic.KEY,
        Log.KEY_TO_XPOSED,
        "save_log",
    )

    private val stringSetKeys = setOf(
        HomeTopTabHook.PREF_HIDDEN_TABS,
        PlayerMenuFilter.PREF,
        SettingsHook.PREF_MORE_ITEMS,
        "block_cover_ads",
        "purify_search",
    )

    fun accepts(key: String, value: Any): Boolean = when (value) {
        is Boolean -> key in booleanKeys || key in me.kofua.qmhelper.host.litePreferenceKeys
        is Int -> key == "log_level" && value in Log.LEVEL_WARN..Log.LEVEL_FULL
        is Set<*> -> key in stringSetKeys
        is String -> key == GlassSelectionColorPreference.KEY && (value.isEmpty() || GlassSelectionColorPreference.normalize(value) != null)
        else -> false
    }
}
