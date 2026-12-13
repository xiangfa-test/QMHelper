package me.kofua.qmhelper.setting

import android.app.Activity
import android.app.AlertDialog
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
import me.kofua.qmhelper.hook.MiscHook
import me.kofua.qmhelper.hook.PlayerTopEntrancesHook
import me.kofua.qmhelper.hook.PushNotificationHook
import me.kofua.qmhelper.hook.VideoPreloadHook
import me.kofua.qmhelper.hook.WebViewPreloadHook
import me.kofua.qmhelper.hook.VipPromoHook
import me.kofua.qmhelper.hook.VipStationSignIn
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.utils.*
import kotlin.system.exitProcess

class SettingPack {
    var activity by Weak<Activity> { null }

    private val diagnostics = SettingsDiagnostics { activity }
    private val fileActions = SettingsFileActions({ activity }, ::restartApplication)
    private val optionDialogs = SettingsOptionDialogs { activity }
    private var clickCounter = 0

    companion object {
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

    private fun switchWithNotice(key: String, title: Int, notice: Int, summary: Int? = null, defValue: Boolean = false) =
        Setting.switch(
            title,
            summary,
            isSwitchOn = { sPrefs.getBoolean(key, defValue) },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean(key, enabled) }
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("setting", "$key=$enabled")
                BannerTips.success(notice)
            },
        ).requiresHost(SettingCompatibility.switch(key))

    private fun pageEntry(title: Int, settings: () -> List<Setting>) = Setting.button(title) {
        val host = activity ?: return@button
        val pageTitle = string(title)
        val rows = settings()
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
            R.string.prefs_hide_coin_popup_summary,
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
            R.string.prefs_hide_home_vip_banner_summary,
            defValue = true,
        ))
        add(restartSwitch(HomePageHook.PREF_HOME_EARNING, R.string.prefs_hide_home_earning_entry_title))
    }

    private fun mineSettings() = buildList {
        add(Setting.category(R.string.prefs_category_mine_entries))
        add(restartSwitch(HomePageHook.PREF_MINE_CALENDAR, R.string.prefs_hide_mine_calendar_entry_title))
        add(restartSwitch(HomePageHook.PREF_MINE_SKIN, R.string.prefs_hide_mine_skin_entry_title))
        add(switchWithNotice(
            HomePageHook.PREF_HIDE_MINE_PULL,
            R.string.prefs_hide_mine_pull_entrance_title,
            R.string.prefs_mine_reopen_required,
            R.string.prefs_hide_mine_pull_entrance_summary,
        ))
        add(hostSwitch("remove_mine_kol", R.string.prefs_remove_mine_kol_title))
        add(hostSwitch(
            "hide_song_list_guide",
            R.string.prefs_hide_song_list_guide_title,
            R.string.prefs_hide_song_list_guide_summary,
        ))
        add(restartSwitch(HomePageHook.PREF_FAVORITE_PROMO, R.string.prefs_hide_ad_bar_title))
        add(restartSwitch(
            "hide_vip_bubble",
            R.string.prefs_hide_vip_bubble_title,
            R.string.prefs_hide_vip_bubble_summary,
        ))

        add(Setting.category(R.string.prefs_category_mine_card))
        add(hostSwitch(
            CommonAdsHook.PREF_HIDE_MINE_PROFILE_PROMOTION,
            R.string.prefs_hide_mine_profile_promotion_title,
            R.string.prefs_mine_reopen_required,
            defValue = true,
        ))
        add(restartSwitch("hide_mine_profile_vip", R.string.prefs_hide_mine_profile_vip_title))
        add(restartSwitch("hide_mine_profile_cash", R.string.prefs_hide_mine_profile_cash_title))
        add(restartSwitch("hide_mine_profile_coin", R.string.prefs_hide_mine_profile_coin_title))
        add(restartSwitch("hide_mine_profile_streak", R.string.prefs_hide_mine_profile_streak_title))
        add(restartSwitch("hide_mine_card_art", R.string.prefs_hide_mine_card_art_title, defValue = true))

        add(Setting.category(R.string.prefs_category_more))
        add(Setting.button(R.string.prefs_purify_more_items_title) {
            optionDialogs.onPurifyMorePageClicked()
        }.requiresHost(stringArray(R.array.more_items_values).any(SettingCompatibility::more)))
        add(restartSwitch(
            "purify_red_dots",
            R.string.prefs_purify_red_dots_title,
            R.string.prefs_purify_red_dots_summary,
        ))
    }

    private fun experimentalSettings() = buildList {
        add(Setting.switch(
            R.string.prefs_liquid_glass_title,
            R.string.prefs_liquid_glass_summary,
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
        add(Setting.button(R.string.prefs_glass_selection_color_title, R.string.prefs_glass_selection_color_summary) {
            optionDialogs.onGlassSelectionColorClicked()
        }.requiresHost(LiquidGlassHook.isDeviceSupported()))
        add(hostSwitch(
            PushNotificationHook.PREF_BLOCK_PROMOTIONAL_PUSH,
            R.string.prefs_block_promotional_push_title,
            R.string.prefs_block_promotional_push_summary,
        ))

        add(hostSwitch(
            HomeFeedRefreshHook.PREF_DISABLE_AUTO_REFRESH,
            R.string.prefs_disable_home_auto_refresh_title,
            R.string.prefs_disable_home_auto_refresh_summary,
        ))

        add(restartSwitch(
            VideoPreloadHook.PREF_SKIP_VIDEO_PRELOAD,
            R.string.prefs_skip_video_preload_title,
            R.string.prefs_skip_video_preload_summary,
        ))

        add(restartSwitch(
            WebViewPreloadHook.PREF_SKIP_WEBVIEW_PRELOAD,
            R.string.prefs_skip_webview_preload_title,
            R.string.prefs_skip_webview_preload_summary,
        ))

        add(restartSwitch(
            AudioPreloadHook.PREF_LIMIT_AUDIO_PRELOAD,
            R.string.prefs_limit_audio_preload_title,
            R.string.prefs_limit_audio_preload_summary,
        ))
    }

    fun getSettings() = buildList {
        add(pageEntry(R.string.prefs_page_experimental) {
            listOf(Setting.category(R.string.prefs_experimental_notice)) + experimentalSettings()
        })

        addGeneralSettings()
        addSearchSettings()
        addPlayerSettings()
        addLocalMusicSettings()
        addHiddenSettings()
        addDiagnosticSettings()
        addManagementSettings()
        addAboutSettings()
    }

    private fun MutableList<Setting>.addGeneralSettings() {
        add(Setting.category(R.string.prefs_category_purify))
        add(pageEntry(R.string.prefs_page_home, ::homeSettings))
        add(pageEntry(R.string.prefs_page_mine, ::mineSettings))
        add(restartSwitch(
            HomePageHook.PREF_DESKTOP_FREE_ENTRY,
            R.string.prefs_hide_free_entry_title,
            R.string.prefs_hide_free_entry_summary,
            defValue = HomePageHook.desktopFreeEntryDefault(sPrefs),
        ))
        add(restartSwitch("purify_splash", R.string.prefs_purify_splash_title))
        add(hostSwitch(
            CommonAdsHook.PREF_BLOCK_COMMON_ADS,
            R.string.prefs_block_common_ads_title,
            R.string.prefs_block_common_ads_summary,
        ))

        add(Setting.category(R.string.prefs_category_main))
        add(restartSwitch("copy_enhance", R.string.prefs_copy_enhance_title, R.string.prefs_copy_enhance_summary))
        add(Setting.switch(CoinCenterSignIn.PREF_ENABLED, R.string.prefs_daily_sign_in_title, R.string.prefs_daily_sign_in_summary))
        add(switchWithNotice(
            VipStationSignIn.PREF_ENABLED,
            R.string.prefs_vip_station_sign_in_title,
            R.string.prefs_next_launch_required,
        ))
    }

    private fun MutableList<Setting>.addSearchSettings() {
        add(Setting.category(R.string.prefs_category_search_comments))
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

    private fun MutableList<Setting>.addPlayerSettings() {
        add(Setting.category(R.string.prefs_category_player))
        add(Setting.button(R.string.prefs_player_cover_menu_title) {
            optionDialogs.onPlayerMenuClicked()
        }.requiresHost(SettingCompatibility.player("hidden_player_menu_actions")))
        add(restartSwitch(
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
            R.string.prefs_block_ad_page_summary,
            defValue = true,
        ))
        add(switchWithNotice(
            VipPromoHook.PREF_HIDE_VIP_REMINDER,
            R.string.prefs_hide_vip_weak_reminder_title,
            R.string.prefs_player_reopen_required,
            R.string.prefs_hide_vip_weak_reminder_summary,
            defValue = true,
        ))
        val lightEffect = LightEffectPreference.connect()
        add(Setting.switch(
            R.string.prefs_global_light_effect_title,
            isSwitchOn = { lightEffect?.isDisabled() ?: false },
            onSwitchChanged = { lightEffect?.setDisabled(it) },
        ).requiresHost(lightEffect != null))
        add(hostSwitch(
            "disable_lock_screen",
            R.string.prefs_disable_lock_screen_title,
            R.string.prefs_disable_lock_screen_summary,
            defValue = true,
        ))
    }

    private fun MutableList<Setting>.addLocalMusicSettings() {
        add(Setting.category(R.string.prefs_category_misc))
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
            R.string.prefs_auto_cover_download_title,
            R.string.prefs_auto_cover_download_summary,
            isSwitchOn = { sPrefs.getBoolean("auto_cover_download", false) },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean("auto_cover_download", enabled) }
                if (enabled) CoverSweeper.onHostResumed()
            },
        ))

        add(Setting.button(
            R.string.prefs_scan_local_covers_title,
            R.string.prefs_scan_local_covers_summary,
            arrow = false,
        ) { fileActions.scanLocalCovers() })
    }

    private fun MutableList<Setting>.addHiddenSettings() {
        if (sPrefs.getBoolean("hidden", false)) {
            add(Setting.category(R.string.prefs_category_hidden))
            add(Setting.switch(
                R.string.prefs_hidden_title,
                isSwitchOn = { sPrefs.getBoolean("hidden", false) },
                onSwitchChanged = { enabled ->
                    sPrefs.edit { putBoolean("hidden", enabled) }
                    if (enabled) {
                        BannerTips.success(R.string.hidden_enabled)
                    } else {
                        BannerTips.success(R.string.hidden_disabled)
                    }
                }
            ))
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
                R.string.prefs_unlock_font_summary
            ))
            add(hostSwitch(
                "unlock_lyric_kinetic",
                R.string.prefs_unlock_lyric_kinetic_title
            ))
        }
    }

    private fun MutableList<Setting>.addDiagnosticSettings() {
        add(Setting.category(R.string.prefs_category_dev))
        add(Setting.switch(
            string(R.string.prefs_startup_diagnostics_title),
            string(R.string.prefs_startup_diagnostics_summary),
            isSwitchOn = { sPrefs.getBoolean(StartupDiagnostics.KEY, false) },
            onSwitchChanged = { enabled -> sPrefs.edit { putBoolean(StartupDiagnostics.KEY, enabled) } },
        ))
        add(Setting.button(string(R.string.prefs_share_startup_diagnostics_title)) {
            diagnostics.shareStartupDiagnostics()
        })
        add(Setting.switch(
            R.string.prefs_module_diagnostics_title,
            R.string.prefs_module_diagnostics_summary,
            isSwitchOn = { sPrefs.getBoolean(ModuleDiagnostics.KEY, false) },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean(ModuleDiagnostics.KEY, enabled) }
                ModuleDiagnostics.setEnabled(currentContext, enabled)
            },
        ))
        add(Setting.button(R.string.prefs_share_module_diagnostics_title) {
            diagnostics.shareModuleDiagnostics()
        })
        add(Setting.button(
            string(R.string.prefs_log_level_title),
            string(R.string.prefs_log_level_summary),
            rightDesc = Log.levelName(),
        ) {
            diagnostics.showLogLevel()
        })
        add(Setting.switch(
            R.string.prefs_log_to_xposed_title,
            R.string.prefs_log_to_xposed_summary,
            isSwitchOn = { sPrefs.getBoolean("log_to_xposed", true) },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean("log_to_xposed", enabled) }
                Log.refresh()
            }
        ))
        add(Setting.switch(
            string(R.string.prefs_dump_ad_cgi_title),
            string(R.string.prefs_dump_ad_cgi_summary),
            isSwitchOn = { AdCgiDump.recording },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean(AdCgiDump.KEY, enabled) }
                AdCgiDump.setRecording(enabled)
                if (enabled) {
                    BannerTips.success(
                        string(R.string.ad_cgi_recording_started, AdCgiDump.sessionFile?.absolutePath ?: "")
                    )
                } else {
                    BannerTips.success(string(R.string.ad_cgi_recording_stopped, AdCgiDump.lines))
                }
            }
        ).requiresHost(SettingCompatibility.switch(AdCgiDump.KEY)))
        add(Setting.button(
            string(R.string.prefs_share_ad_cgi_title),
        ) {
            diagnostics.shareAdCgi()
        })
        add(Setting.switch(
            string(R.string.prefs_dump_web_traffic_title),
            string(R.string.prefs_dump_web_traffic_summary),
            isSwitchOn = { WebTraffic.recording },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean(WebTraffic.KEY, enabled) }
                WebTraffic.setRecording(enabled)
                if (enabled) {
                    BannerTips.success(
                        string(R.string.web_traffic_recording_started, WebTraffic.sessionFile?.absolutePath ?: "")
                    )
                } else {
                    BannerTips.success(string(R.string.web_traffic_recording_stopped, WebTraffic.lines))
                }
            }
        ).requiresHost(SettingCompatibility.switch(WebTraffic.KEY)))
        add(Setting.button(
            string(R.string.prefs_share_web_traffic_title),
        ) {
            diagnostics.shareWebTraffic()
        })
        add(Setting.button(
            string(R.string.prefs_hook_status_title),
            string(R.string.prefs_hook_status_summary),
        ) {
            diagnostics.showHookStatus()
        })

        add(Setting.switch(
            string(R.string.prefs_save_log_title),
            string(R.string.prefs_save_log_summary, FileLog.currentFile.absolutePath),
            isSwitchOn = { FileLog.isEnabled },
            onSwitchChanged = FileLog::updateEnabled,
        ))
        add(Setting.button(R.string.prefs_share_log_title) {
            diagnostics.shareLog()
        })
    }

    private fun MutableList<Setting>.addManagementSettings() {
        add(Setting.category(R.string.prefs_category_settings))
        add(Setting.button(
            R.string.reboot_host,
        ) {
            activity?.let { restartApplication(it) }
        })

        add(Setting.category(R.string.prefs_category_backup))
        add(Setting.button(R.string.prefs_export_title) {
            fileActions.onExportClicked()
        })
        add(Setting.button(R.string.prefs_import_title) {
            fileActions.onImportClicked()
        })
    }

    private fun MutableList<Setting>.addAboutSettings() {
        add(Setting.category(R.string.prefs_category_about))
        add(Setting.button(R.string.consent_title) {
            activity?.let(ModuleConsent::showAbout)
        })
        add(Setting.button(
            string(R.string.prefs_version_title),
            rightDesc = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        ) {
            onVersionClicked()
        })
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
        if (++clickCounter == 7) {
            clickCounter = 0
            sPrefs.edit { putBoolean("hidden", true) }
            BannerTips.success(R.string.hidden_enabled)
        } else if (clickCounter >= 4) {
            BannerTips.success(string(R.string.hidden_remain_click_count, 7 - clickCounter))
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
                host, hookInfo.appStarterActivity.addSecondFragment, pageTitle, settings
            )
        ) return
        AlertDialog.Builder(host, themeIdForDialog)
            .setTitle(pageTitle)
            .setItems(links.map { string(it.first) }.toTypedArray()) { _, index ->
                openLink(links[index].second)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }


}
