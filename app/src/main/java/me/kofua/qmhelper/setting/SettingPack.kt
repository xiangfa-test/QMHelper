package me.kofua.qmhelper.setting

import android.app.Activity
import me.kofua.qmhelper.ui.MusicDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.AdPageHook
import me.kofua.qmhelper.hook.AudioPreloadHook
import me.kofua.qmhelper.hook.CoinCenterSignIn
import me.kofua.qmhelper.hook.CoinSignInPopupHook
import me.kofua.qmhelper.hook.CommonAdsHook
import me.kofua.qmhelper.hook.FeatureAvailability
import me.kofua.qmhelper.hook.HomeFortuneCard
import me.kofua.qmhelper.hook.HomeFeedRefreshHook
import me.kofua.qmhelper.hook.HomePageHook
import me.kofua.qmhelper.hook.LiquidGlassHook
import me.kofua.qmhelper.hook.MineBadges
import me.kofua.qmhelper.hook.MiscHook
import me.kofua.qmhelper.hook.PlayerTopEntrancesHook
import me.kofua.qmhelper.hook.PushNotificationHook
import me.kofua.qmhelper.hook.SingerPromotionHook
import me.kofua.qmhelper.hook.VideoPreloadHook
import me.kofua.qmhelper.hook.WebViewPreloadHook
import me.kofua.qmhelper.hook.VipPromoHook
import me.kofua.qmhelper.hook.VipStationSignIn
import me.kofua.qmhelper.hook.VipLevelSignIn
import me.kofua.qmhelper.hook.CopyHook
import me.kofua.qmhelper.hook.SplashHook
import me.kofua.qmhelper.hook.LockScreenHook
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.utils.*
import kotlin.system.exitProcess

class SettingPack private constructor(host: Activity) {
    private val hostRef = java.lang.ref.WeakReference(host)
    private val activity get() = hostRef.get()

    private val diagnostics = SettingsDiagnostics { activity }
    private val fileActions = SettingsFileActions({ activity }, ::restartApplication)
    private val optionDialogs = SettingsOptionDialogs { activity }
    private val easterEggCounter = EasterEggCounter()

    companion object {
        // Host callbacks and both settings UIs must share the pending actions of this window.
        private val windows = java.util.WeakHashMap<Activity, SettingPack>()

        @androidx.annotation.MainThread
        internal fun existing(host: Activity): SettingPack? = windows[host]

        @androidx.annotation.MainThread
        fun forActivity(host: Activity): SettingPack = windows.getOrPut(host) { SettingPack(host) }

        @JvmStatic
        fun restartApplication(activity: Activity) {
            val pm = activity.packageManager
            val intent = pm.getLaunchIntentForPackage(activity.packageName) ?: return
            activity.finishAffinity()
            activity.startActivity(intent)
            exitProcess(0)
        }
    }

    private fun hostSwitch(key: String, title: Int, summary: Int? = null, defValue: Boolean = false) =
        Setting.switch(key, title, summary, defValue).requiresHost(SettingCompatibility.switch(key))

    private fun restartSwitch(key: String, title: Int, summary: Int? = null, defValue: Boolean = false) =
        switchWithNotice(key, title, R.string.prefs_restart_required, summary, defValue)

    private fun nextBindSwitch(key: String, title: Int, summary: Int? = null, defValue: Boolean = false) =
        switchWithNotice(key, title, R.string.prefs_next_binding, summary, defValue)

    private fun motionSwitch(key: String, title: Int, summary: Int = R.string.prefs_glass_required) = Setting.switch(key, title, summary) {
        LiquidGlassHook.refreshMotion()
    }.requiresHost(LiquidGlassHook.isDeviceSupported() && SettingCompatibility.switch(key))

    private fun switchWithNotice(key: String, title: Int, notice: Int, summary: Int? = null, defValue: Boolean = false) =
        Setting.switch(key, title, summary, defValue) {
            BannerTips.success(notice)
        }.requiresHost(SettingCompatibility.switch(key))

    private fun pageEntry(title: Int, settings: () -> List<Setting>) =
        refreshablePage(title) { settings() }

    private fun refreshablePage(title: Int, rows: (() -> Unit) -> List<Setting>) = Setting.button(title) {
        val host = activity ?: return@button
        val pageTitle = string(title)
        if (!ModuleSettingsDialog.isShowing &&
            NativeSettingsPage.openInHost(host, hookInfo.appStarterActivity.addSecondFragment, pageTitle, rows)
        ) return@button
        ModuleSettingsDialog.showSubpage(host, pageTitle, rows)
    }

    private fun homeSettings() = buildList {
        add(Setting.button(R.string.prefs_purify_home_top_tab_title) {
            optionDialogs.onPurifyHomeTopTabClicked()
        }.requiresHost(SettingCompatibility.homeTabs()))
        add(hostSwitch("block_live", R.string.prefs_block_live_title))
        add(hostSwitch(
            CoinSignInPopupHook.PREF_ENABLED,
            R.string.prefs_hide_coin_popup_title,
            defValue = true,
        ))
        add(hostSwitch(
            HomeFortuneCard.PREF_HIDE_FORTUNE,
            R.string.prefs_hide_home_fortune_title,
            R.string.prefs_home_refresh_required,
            defValue = true,
        ))
        add(hostSwitch(
            VipPromoHook.PREF_HIDE_HOME_VIP_BANNER,
            R.string.prefs_hide_home_vip_banner_title,
            defValue = true,
        ))
        add(nextBindSwitch(HomePageHook.PREF_HOME_EARNING, R.string.prefs_hide_home_earning_entry_title))
    }

    private fun mineSettings() = buildList {
        add(Setting.category(R.string.prefs_category_mine_entries))
        add(nextBindSwitch(HomePageHook.PREF_MINE_CALENDAR, R.string.prefs_hide_mine_calendar_entry_title))
        add(nextBindSwitch(HomePageHook.PREF_MINE_SKIN, R.string.prefs_hide_mine_skin_entry_title))
        add(switchWithNotice(
            HomePageHook.PREF_HIDE_MINE_PULL,
            R.string.prefs_hide_mine_pull_entrance_title,
            R.string.prefs_mine_reopen_required,
        ))
        add(hostSwitch("remove_mine_kol", R.string.prefs_remove_mine_kol_title))
        add(hostSwitch(
            "hide_song_list_guide",
            R.string.prefs_hide_song_list_guide_title,
        ))
        add(nextBindSwitch(HomePageHook.PREF_FAVORITE_PROMO, R.string.prefs_hide_ad_bar_title))
        add(nextBindSwitch(
            "hide_vip_bubble",
            R.string.prefs_hide_vip_bubble_title,
        ))

        add(Setting.category(R.string.prefs_category_mine_card))
        add(hostSwitch(
            CommonAdsHook.PREF_HIDE_MINE_PROFILE_PROMOTION,
            R.string.prefs_hide_mine_profile_promotion_title,
            R.string.prefs_mine_reopen_required,
            defValue = true,
        ))
        add(nextBindSwitch(MineBadges.VIP, R.string.prefs_hide_mine_vip_badge_title))
        add(nextBindSwitch(MineBadges.MEDAL, R.string.prefs_hide_mine_medal_badge_title))
        add(nextBindSwitch("hide_mine_profile_vip", R.string.prefs_hide_mine_profile_vip_title))
        add(nextBindSwitch("hide_mine_profile_cash", R.string.prefs_hide_mine_profile_cash_title))
        add(nextBindSwitch("hide_mine_profile_coin", R.string.prefs_hide_mine_profile_coin_title))
        add(nextBindSwitch("hide_mine_profile_streak", R.string.prefs_hide_mine_profile_streak_title))
        add(nextBindSwitch("hide_mine_card_art", R.string.prefs_hide_mine_card_art_title, defValue = true))

        add(Setting.category(R.string.prefs_category_more))
        add(Setting.button(R.string.prefs_purify_more_items_title) {
            optionDialogs.onPurifyMorePageClicked()
        }.requiresHost(stringArray(R.array.more_items_values).any(SettingCompatibility::more)))
        add(nextBindSwitch(
            "purify_red_dots",
            R.string.prefs_purify_red_dots_title,
        ))
    }

    private fun experimentalSettings() = buildList {
        add(Setting.category(R.string.prefs_experimental_notice))
        add(Setting.category(R.string.prefs_section_glass))
        add(Setting.switch(
            R.string.prefs_liquid_glass_title,
            isSwitchOn = { sPrefs.getBoolean(LiquidGlassHook.PREF_ENABLED, false) },
            onSwitchChanged = { enabled ->
                if (enabled && !LiquidGlassHook.isDeviceSupported()) {
                    BannerTips.error(R.string.prefs_liquid_glass_unsupported)
                } else {
                    sPrefs.edit { putBoolean(LiquidGlassHook.PREF_ENABLED, enabled) }
                    BannerTips.success(R.string.prefs_restart_required)
                }
            },
        ))
        val pinned = motionSwitch(LiquidGlassHook.PREF_PINNED, R.string.prefs_glass_pinned)
        add(motionSwitch(LiquidGlassHook.PREF_IDLE, R.string.prefs_glass_idle, R.string.prefs_glass_idle_summary).apply {
            disabledBy = pinned
            longClickListener = android.view.View.OnLongClickListener {
                val classic = !sPrefs.getBoolean(LiquidGlassHook.PREF_CLASSIC, false)
                sPrefs.edit { putBoolean(LiquidGlassHook.PREF_CLASSIC, classic) }
                LiquidGlassHook.updateClassicStyle(classic)
                BannerTips.success(if (classic) R.string.glass_classic_on else R.string.glass_classic_off)
                true
            }
        })
        add(pinned)
        add(motionSwitch(LiquidGlassHook.PREF_SCROLL, R.string.prefs_glass_scroll))
        val hidden = Setting.switch(LiquidGlassHook.PREF_HIDDEN, "完全隐藏底栏", string(R.string.prefs_glass_required)) {
            LiquidGlassHook.refreshMotion()
        }.requiresHost(LiquidGlassHook.isDeviceSupported() && SettingCompatibility.switch(LiquidGlassHook.PREF_ENABLED))
        hidden.confirmEnable = { confirm ->
            activity?.showMessageDialog("完全隐藏底栏", "开启后可能会导致页面移动困难，确定开启吗？\n\n如需紧急打开设置时，在 QQ 音乐搜索框输入「Q音助手」即可。",
                "确定开启", "取消") { confirm() }
        }
        add(motionSwitch(LiquidGlassHook.PREF_SWIPE, R.string.prefs_glass_swipe)
            .forceOnWhen(hidden))
        add(motionSwitch(LiquidGlassHook.PREF_GESTURE_AREA, R.string.prefs_glass_gesture_area)
            .requiresHost(LiquidGlassHook.isDeviceSupported()))
        add(hidden)
        add(restartSwitch(
            LiquidGlassHook.PREF_WEB_PANEL,
            R.string.prefs_glass_web_panel,
            R.string.prefs_glass_web_panel_summary,
        ))
        add(Setting.button(R.string.prefs_glass_selection_color_title) {
            optionDialogs.onGlassSelectionColorClicked()
        }.requiresHost(LiquidGlassHook.isDeviceSupported()))
        add(Setting.category(R.string.prefs_section_push_refresh))
        add(hostSwitch(
            PushNotificationHook.PREF_BLOCK_PROMOTIONAL_PUSH,
            R.string.prefs_block_promotional_push_title,
        ))

        add(hostSwitch(
            HomeFeedRefreshHook.PREF_DISABLE_AUTO_REFRESH,
            R.string.prefs_disable_home_auto_refresh_title,
        ))

        add(Setting.category(R.string.prefs_section_preload))
        add(restartSwitch(
            VideoPreloadHook.PREF_SKIP_VIDEO_PRELOAD,
            R.string.prefs_skip_video_preload_title,
        ))

        add(hostSwitch(
            WebViewPreloadHook.PREF_SKIP_WEBVIEW_PRELOAD,
            R.string.prefs_skip_webview_preload_title,
        ))

        add(restartSwitch(
            AudioPreloadHook.PREF_LIMIT_AUDIO_PRELOAD,
            R.string.prefs_limit_audio_preload_title,
        ))
    }

    fun getSettings() = buildList {
        add(Setting.category(R.string.prefs_category_pages))
        add(pageEntry(R.string.prefs_page_home, ::homeSettings))
        add(pageEntry(R.string.prefs_page_mine, ::mineSettings))
        add(pageEntry(R.string.prefs_category_search_comments, ::searchSettings))
        add(pageEntry(R.string.prefs_category_player, ::playerSettings))

        add(Setting.category(R.string.prefs_category_features))
        add(pageEntry(R.string.prefs_page_promos, ::promotionSettings))
        add(pageEntry(R.string.prefs_page_tools, ::toolSettings))
        add(pageEntry(R.string.prefs_category_misc, ::localMusicSettings))
        add(pageEntry(R.string.prefs_page_experimental, ::experimentalSettings))
        if (sPrefs.getBoolean("hidden", false)) {
            add(pageEntry(R.string.prefs_category_hidden, ::hiddenSettings))
        }

        add(Setting.category(R.string.prefs_category_settings))
        add(pageEntry(R.string.prefs_category_backup, ::backupSettings))
        add(pageEntry(R.string.prefs_category_dev, diagnostics::settings))
        add(refreshablePage(R.string.prefs_category_about, ::aboutSettings))
    }

    private fun promotionSettings() = buildList {
        add(Setting.category(R.string.prefs_section_global))
        add(restartSwitch(
            HomePageHook.PREF_DESKTOP_FREE_ENTRY,
            R.string.prefs_hide_free_entry_title,
            defValue = HomePageHook.desktopFreeEntryDefault(sPrefs),
        ))
        add(restartSwitch(SplashHook.PREF_ENABLED, R.string.prefs_purify_splash_title))
        add(hostSwitch(
            CommonAdsHook.PREF_BLOCK_COMMON_ADS,
            R.string.prefs_block_common_ads_title,
            R.string.prefs_block_common_ads_summary,
        ))

        add(Setting.category(R.string.prefs_section_banners))
        add(hostSwitch(
            CommonAdsHook.PREF_HIDE_SINGER_BANNER,
            R.string.prefs_hide_singer_banner_title,
            defValue = true,
        ))
        add(hostSwitch(
            SingerPromotionHook.PREF_ENABLED,
            R.string.prefs_hide_singer_promotions_title,
            R.string.prefs_hide_singer_promotions_summary,
            defValue = true,
        ))
        add(hostSwitch(
            CommonAdsHook.PREF_HIDE_PLAYLIST_PROMOS,
            R.string.prefs_hide_playlist_promos_title,
            defValue = true,
        ))
    }

    private fun toolSettings() = buildList {
        add(restartSwitch(CopyHook.PREF_ENABLED, R.string.prefs_copy_enhance_title))
        add(Setting.category(R.string.prefs_section_signin))
        add(Setting.switch(CoinCenterSignIn.PREF_ENABLED, R.string.prefs_daily_sign_in_title))
        add(switchWithNotice(
            VipStationSignIn.PREF_ENABLED,
            R.string.prefs_vip_station_sign_in_title,
            R.string.prefs_next_launch_required,
        ))
        add(Setting.switch(VipLevelSignIn.PREF_ENABLED, R.string.prefs_vip_level_sign_in_title))
    }

    private fun searchSettings() = buildList {
        add(Setting.button(R.string.prefs_purify_search_title, R.string.prefs_purify_search_timing) {
            optionDialogs.onPurifySearchClicked()
        }.requiresHost(stringArray(R.array.purify_search_values).any(SettingCompatibility::search)))
        add(hostSwitch(
            "block_comment_banners",
            R.string.prefs_block_comment_banners_title,
        ))
        add(hostSwitch(
            "remove_comment_recommend",
            R.string.prefs_remove_comment_recommend_title,
        ))
    }

    private fun playerSettings() = buildList {
        add(Setting.category(R.string.prefs_section_controls))
        add(Setting.button(R.string.prefs_player_cover_menu_title) {
            optionDialogs.onPlayerMenuClicked()
        }.requiresHost(SettingCompatibility.player("hidden_player_menu_actions")))
        add(nextBindSwitch(
            "purify_live_guide",
            R.string.prefs_purify_live_guide_title,
            R.string.prefs_purify_live_guide_summary,
        ))
        add(hostSwitch(
            HomePageHook.PREF_FORBID_VIDEO_SWIPE,
            R.string.prefs_forbid_slide_title,
        ))
        add(Setting.button(R.string.prefs_hide_player_content_title) {
            optionDialogs.onHidePlayerContentClicked()
        }.requiresHost(optionDialogs.hasPlayerContentOptions()))
        add(Setting.button(
            R.string.prefs_block_cover_ads_title,
        ) {
            optionDialogs.onBlockCoverAdsClicked()
        }.requiresHost(stringArray(R.array.block_cover_ads_values).any(SettingCompatibility::cover)))
        add(Setting.category(R.string.prefs_section_entrances))
        add(switchWithNotice(
            PlayerTopEntrancesHook.PREF_HIDE_EARNING,
            R.string.prefs_hide_player_earning_entry_title,
            R.string.prefs_player_reopen_required,
        ))
        add(switchWithNotice(
            PlayerTopEntrancesHook.PREF_HIDE_SKIN,
            R.string.prefs_hide_player_skin_entry_title,
            R.string.prefs_player_reopen_required,
        ))
        add(switchWithNotice(
            AdPageHook.PREF_BLOCK_AD_PAGE,
            R.string.prefs_block_ad_page_title,
            R.string.prefs_player_reopen_required,
            defValue = true,
        ))
        add(switchWithNotice(
            VipPromoHook.PREF_HIDE_VIP_REMINDER,
            R.string.prefs_hide_vip_weak_reminder_title,
            R.string.prefs_player_reopen_required,
            defValue = true,
        ))
        add(Setting.category(R.string.prefs_section_effects))
        val lightEffect = LightEffectPreference.connect()
        add(Setting.switch(
            R.string.prefs_global_light_effect_title,
            isSwitchOn = { lightEffect?.isDisabled() ?: false },
            onSwitchChanged = { lightEffect?.setDisabled(it) },
        ).requiresHost(lightEffect != null))
        add(hostSwitch(
            LockScreenHook.PREF_ENABLED,
            R.string.prefs_disable_lock_screen_title,
            defValue = true,
        ))
    }

    private fun localMusicSettings() = buildList {
        add(hostSwitch(
            MiscHook.PREF_FIX_FILENAME,
            R.string.prefs_fix_song_filename_title,
            R.string.prefs_fix_song_filename_summary,
        ))
        add(hostSwitch(
            "allow_save_to_sdcard_extern",
            R.string.prefs_allow_save_to_sdcard_extern_title,
            R.string.prefs_allow_save_to_sdcard_extern_summary,
        ))
        add(Setting.switch(
            CoverSweeper.KEY_SWITCH,
            R.string.prefs_auto_cover_download_title,
            R.string.prefs_auto_cover_download_summary,
        ) { enabled -> if (enabled) CoverSweeper.onHostResumed() })

        add(Setting.button(
            R.string.prefs_scan_local_covers_title,
            arrow = false,
        ) { fileActions.scanLocalCovers() })
    }

    private fun hiddenSettings() = buildList {
        add(Setting.switch("hidden", R.string.prefs_hidden_title) { enabled ->
            BannerTips.success(if (enabled) R.string.hidden_enabled else R.string.hidden_disabled)
        })
        add(Setting.button(
            string(R.string.prefs_decrypt_downloads_title),
            FeatureAvailability.note("EKeyHook").takeIf { it.isNotEmpty() },
        ) {
            fileActions.onDecryptButtonClicked()
        })
        add(hostSwitch(
            "unlock_theme",
            R.string.prefs_unlock_theme_title
        ))
        add(hostSwitch(
            "unlock_font",
            R.string.prefs_unlock_font_title,
        ))
        add(hostSwitch(
            "unlock_lyric_kinetic",
            R.string.prefs_unlock_lyric_kinetic_title
        ))
    }

    private fun backupSettings() = buildList {
        add(Setting.button(R.string.prefs_export_title) {
            fileActions.onExportClicked()
        })
        add(Setting.button(R.string.prefs_import_title) {
            fileActions.onImportClicked()
        })
    }

    private fun aboutSettings(onEggUnlocked: () -> Unit) = buildList {
        val egg = MusicEasterEgg.current
        val unlockKey = MusicEasterEgg.UNLOCK_KEY
        add(Setting.button(R.string.consent_title) {
            activity?.let(ModuleConsent::showAbout)
        })
        add(Setting.button(
            string(R.string.prefs_version_title),
            rightDesc = "${BuildConfig.MODULE_VERSION_NAME} (${BuildConfig.MODULE_VERSION_CODE})"
        ) {
            onVersionClicked()
        }.apply {
            longClickListener = android.view.View.OnLongClickListener {
                activity?.let { host ->
                    if (sPrefs.getString(unlockKey, null) != egg.unlockToken) {
                        sPrefs.edit { putString(unlockKey, egg.unlockToken) }
                        runCatching(onEggUnlocked).onFailure { Log.w("彩蛋菜单将在下次进入设置时刷新") }
                    }
                    egg.announce(host)
                    playEasterEgg(egg)
                }
                true
            }
        })
        if (sPrefs.getString(unlockKey, null) == egg.unlockToken) {
            if (BuildConfig.DEBUG) {
                add(Setting.button(
                    R.string.prefs_reset_easter_egg_counter_title,
                    summary = R.string.prefs_debug_only,
                    arrow = false,
                ) {
                    easterEggCounter.reset()
                    BannerTips.success(R.string.prefs_easter_egg_counter_reset)
                })
            }
            add(Setting.button(egg.menuTitle) {
                playEasterEgg(egg)
            }.apply {
                longClickListener = android.view.View.OnLongClickListener {
                    showHiddenEggDialog()
                    true
                }
            })
            add(pageEntry(R.string.prefs_egg_history) {
                MusicEasterEgg.history.map { item ->
                    Setting.button(
                        item.menuTitle,
                        summary = string(R.string.prefs_egg_introduced, item.introducedIn),
                        arrow = false,
                    ) { playEasterEgg(item) }
                }
            })
        }
        add(Setting.button(
            R.string.prefs_check_update_title,
            rightDesc = if (ReleaseUpdateChecker.hasCachedUpdate()) R.string.found_update else null
        ) {
            checkUpdate(dialog = true, force = true)
        })
        add(Setting.button(
            R.string.prefs_author_title,
        ) {
            onAuthorClicked()
        })
        add(pageEntry(R.string.prefs_referenced_projects, ::referencedProjects))
        add(Setting.button(
            R.string.prefs_tg_channel_title,
        ) {
            onTGChannelClicked()
        })
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) =
        fileActions.onActivityResult(requestCode, resultCode, data)

    fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) =
        fileActions.onRequestPermissionsResult(requestCode, permissions, grantResults)

    fun checkUpdate(dialog: Boolean, force: Boolean = false) =
        ReleaseUpdateChecker.check(dialog, force) { activity }

    private fun onVersionClicked() {
        if (sPrefs.getBoolean("hidden", false)) return
        if (easterEggCounter.click()) {
            sPrefs.edit { putBoolean("hidden", true) }
            BannerTips.success(R.string.hidden_enabled)
        } else easterEggCounter.remaining()?.let {
            BannerTips.success(string(R.string.hidden_remain_click_count, it))
        }
    }

    private fun playEasterEgg(egg: MusicEasterEgg) {
        val host = activity ?: return
        try {
            host.startActivity(Intent(Intent.ACTION_VIEW, egg.hostUri()).setPackage(host.packageName))
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.jump_failed)
        } catch (_: SecurityException) {
            BannerTips.error(R.string.jump_failed)
        }
    }

    private fun showHiddenEggDialog() {
        val host = activity ?: return
        MusicDialog(host, "隐藏彩蛋").apply {
            message(HiddenEasterEgg.ENCODED_MESSAGE, selectable = true)
            action("关闭")
            action("解密", primary = true) { showDecodedHiddenEgg(host) }
            show()
        }
    }

    private fun showDecodedHiddenEgg(host: Activity) {
        MusicDialog(host, "隐藏彩蛋").apply {
            message(HiddenEasterEgg.decodeMessage(), selectable = true)
            action("关闭", primary = true)
            show()
        }
    }

    private fun referencedProjects(): List<Setting> {
        val row = Regex("""\| \[([^\]]+)]\((https://[^\s)]+)\) \|""")
        return checkNotNull(HookEnv.moduleResources).openRawResource(R.raw.referenced_projects)
            .bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.mapNotNull { row.matchEntire(it) }.map { match ->
                    val (name, url) = match.destructured
                    Setting.button(name) {
                        try {
                            activity?.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                        } catch (_: ActivityNotFoundException) {
                            BannerTips.error(R.string.jump_failed)
                        } catch (_: SecurityException) {
                            BannerTips.error(R.string.jump_failed)
                        }
                    }
                }.toList()
            }
    }

    private fun onAuthorClicked() = showLinks(
        R.string.prefs_author_title,
        R.string.author_original to R.string.repo_url,
        R.string.author_maintainer to R.string.maintainer_repo_url,
    )

    private fun onTGChannelClicked() = showLinks(
        R.string.prefs_tg_channel_title,
        R.string.tg_release_channel to R.string.tg_release_url,
        R.string.tg_original_channel to R.string.tg_url,
        R.string.tg_maintainer_channel to R.string.tg_maintainer_url,
        R.string.tg_maintainer_second_channel to R.string.tg_maintainer_second_url,
    )

    private fun showLinks(title: Int, vararg links: Pair<Int, Int>) {
        val host = activity ?: return
        fun openLink(url: Int) {
            try {
                host.startActivity(Intent(Intent.ACTION_VIEW, string(url).toUri()))
            } catch (_: ActivityNotFoundException) {
                BannerTips.error(R.string.jump_failed)
            }
        }
        val settings = links.map { (label, url) ->
            Setting.button(string(label)) { openLink(url) }
        }
        val pageTitle = string(title)
        if (NativeSettingsPage.openInHost(
                host, hookInfo.appStarterActivity.addSecondFragment, pageTitle, { settings }
            )
        ) return
        MusicDialog(host, pageTitle).apply {
            choices(links.map { string(it.first) }) { index -> openLink(links[index].second) }
            action(host.getText(android.R.string.cancel))
            show()
        }
    }


}
