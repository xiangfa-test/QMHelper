package me.kofua.qmhelper.setting

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.DocumentsContract
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.AdPageHook
import me.kofua.qmhelper.hook.AudioPreloadHook
import me.kofua.qmhelper.hook.CoinSignInPopupHook
import me.kofua.qmhelper.hook.CommonAdsHook
import me.kofua.qmhelper.hook.FeatureAvailability
import me.kofua.qmhelper.hook.HomeFortuneCard
import me.kofua.qmhelper.hook.HomeFeedRefreshHook
import me.kofua.qmhelper.hook.HomePageHook
import me.kofua.qmhelper.hook.HomeTopTabHook
import me.kofua.qmhelper.hook.LiquidGlassHook
import me.kofua.qmhelper.hook.MiscHook
import me.kofua.qmhelper.hook.MusicPetHook
import me.kofua.qmhelper.hook.PlayerTopEntrancesHook
import me.kofua.qmhelper.hook.PushNotificationHook
import me.kofua.qmhelper.hook.SettingsHook
import me.kofua.qmhelper.hook.VideoPreloadHook
import me.kofua.qmhelper.hook.WebViewPreloadHook
import me.kofua.qmhelper.hook.VipPromoHook
import me.kofua.qmhelper.hook.VipStationSignIn
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.utils.*
import java.io.File
import kotlin.system.exitProcess

class SettingPack {
    var activity by Weak<Activity> { null }

    private val diagnostics = SettingsDiagnostics { activity }
    private var clickCounter = 0

    companion object {
        private const val CODE_EXPORT = 2333
        private const val CODE_IMPORT = 2334
        private const val CODE_STORAGE = 2335
        private const val CODE_CHOOSE_DECRYPT_DIR = 2336

        @JvmStatic
        fun restartApplication(activity: Activity) {
            val pm = activity.packageManager
            val intent = pm.getLaunchIntentForPackage(activity.packageName)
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
            onPurifyHomeTopTabClicked()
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
            onPurifyMorePageClicked()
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
        add(Setting.switch("daily_sign_in", R.string.prefs_daily_sign_in_title, R.string.prefs_daily_sign_in_summary))
        add(switchWithNotice(
            VipStationSignIn.PREF_ENABLED,
            R.string.prefs_vip_station_sign_in_title,
            R.string.prefs_next_launch_required,
        ))
    }

    private fun MutableList<Setting>.addSearchSettings() {
        add(Setting.category(R.string.prefs_category_search_comments))
        add(Setting.button(R.string.prefs_purify_search_title, R.string.prefs_purify_search_timing) {
            onPurifySearchClicked()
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
            onHidePlayerContentClicked()
        }.requiresHost(playerContentOptions.keys.any(SettingCompatibility::player)))
        add(Setting.button(
            R.string.prefs_block_cover_ads_title,
        ) {
            onBlockCoverAdsClicked()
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
        ) { scanLocalCovers() })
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
                onDecryptButtonClicked()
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
            onExportClicked()
        })
        add(Setting.button(R.string.prefs_import_title) {
            onImportClicked()
        })
    }

    private fun MutableList<Setting>.addAboutSettings() {
        add(Setting.category(R.string.prefs_category_about))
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

    private fun scanLocalCovers() {
        val started = CoverSweeper.scanLocalMusic { result ->
            if (result == null) BannerTips.error(R.string.prefs_scan_local_covers_failed)
            else BannerTips.success(string(
                R.string.prefs_scan_local_covers_result,
                result.added,
                result.alreadyCovered,
                result.skipped,
            ))
        }
        BannerTips.success(
            if (started) R.string.prefs_scan_local_covers_started else R.string.prefs_scan_local_covers_running,
        )
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            CODE_EXPORT, CODE_IMPORT -> {
                val uri = data?.data
                if (uri == null || resultCode != Activity.RESULT_OK) return
                val importing = requestCode == CODE_IMPORT
                mainScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val resolver = currentContext.contentResolver
                            if (importing) {
                                checkNotNull(resolver.openInputStream(uri)).use {
                                    PreferenceBackup.restore(sPrefs, it)
                                }
                            } else {
                                checkNotNull(resolver.openOutputStream(uri, "wt")).use {
                                    PreferenceBackup.export(sPrefs, it)
                                }
                            }
                        }
                    }
                    result.onSuccess {
                        if (importing) {
                            activity?.showMessageDialog(
                                R.string.tips_title,
                                R.string.pls_reboot_host,
                                R.string.yes,
                                R.string.no
                            ) {
                                activity?.let { restartApplication(it) }
                            }
                        } else {
                            BannerTips.success(R.string.prefs_export_success)
                        }
                    }.onFailure {
                        Log.e(it)
                        BannerTips.error(if (importing) R.string.prefs_import_failed else R.string.prefs_export_failed)
                    }
                }
            }

            CODE_CHOOSE_DECRYPT_DIR -> {
                val uri = data?.data
                if (uri == null || resultCode != Activity.RESULT_OK) return
                val saveDir = uri.realDirPath()?.let { File(it) }
                    ?: run { BannerTips.failed(R.string.invalid_storage_path); return }
                decryptSongs(saveDir)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        if (requestCode == CODE_STORAGE) {
            val activity = activity ?: return
            if (grantResults.isNotEmpty() && grantResults.first() == PERMISSION_GRANTED) {
                chooseDecryptSaveDir()
            } else {
                val storagePerm = Manifest.permission.WRITE_EXTERNAL_STORAGE
                if (activity.shouldShowRequestPermissionRationale(storagePerm)) {
                    activity.showMessageDialog(
                        R.string.tips_title,
                        R.string.need_to_request_storage_perm,
                        android.R.string.ok,
                        android.R.string.cancel
                    ) {
                        activity.requestPermissions(arrayOf(storagePerm), CODE_STORAGE)
                    }
                } else {
                    BannerTips.failed(R.string.storage_perm_grant_failed)
                }
            }
        }
    }

    private fun onPurifyHomeTopTabClicked() {
        val key = HomeTopTabHook.PREF_HIDDEN_TABS
        val checkedTabIds = sPrefs.getStringSet(key, null).orEmpty()
        val options = HomeTopTabHook.options()
        showMultiChoiceDialog(
            options.map { it.label }.toTypedArray(),
            options.map { it.key }.toTypedArray(),
            checkedTabIds,
        ) {
            sPrefs.edit { putStringSet(key, it) }
            BannerTips.success(R.string.prefs_restart_required)
        }
    }

    private fun onPurifyMorePageClicked() {
        val checkedItemIds =
            sPrefs.getStringSet("purify_more_items", null) ?: SettingsHook.MORE_PAGE_DEFAULT_HIDDEN
        val items = stringArray(R.array.more_items_entries)
        val itemIds = stringArray(R.array.more_items_values)
        showMultiChoiceDialog(items, itemIds, checkedItemIds, SettingCompatibility::more) {
            sPrefs.edit { putStringSet("purify_more_items", it) }
            BannerTips.success(R.string.prefs_restart_required)
        }
    }

    private fun showMultiChoiceDialog(
        entries: Array<String>,
        values: Array<String>,
        checkedValues: Set<String>,
        isSupported: (String) -> Boolean = { true },
        onConfirm: (newCheckedValues: Set<String>) -> Unit,
    ) {
        val host = activity ?: return
        val builder = AlertDialog.Builder(host, themeIdForDialog)
        val enabled = values.map(isSupported)
        val newCheckedValues = checkedValues.toMutableSet()
        if (enabled.all { it }) {
            val checkedStates = values.map { it in checkedValues }.toBooleanArray()
            builder.setMultiChoiceItems(entries, checkedStates) { _, index, checked ->
                if (checked) newCheckedValues.add(values[index]) else newCheckedValues.remove(values[index])
            }
        } else {
            val labels = entries.mapIndexed { index, title ->
                if (enabled[index]) title else string(R.string.prefs_choice_unavailable, title)
            }
            // ListView owns the checkmarks. Disabled entries retain their original values.
            val list = ListView(builder.context).apply {
                choiceMode = ListView.CHOICE_MODE_MULTIPLE
                adapter = object : ArrayAdapter<String>(
                    context, android.R.layout.simple_list_item_multiple_choice, labels,
                ) {
                    override fun areAllItemsEnabled() = false
                    override fun isEnabled(position: Int) = enabled[position]

                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                        super.getView(position, convertView, parent).apply {
                            isEnabled = enabled[position]
                            alpha = if (isEnabled) 1f else 0.55f
                        }
                }
                values.forEachIndexed { index, key -> setItemChecked(index, key in checkedValues) }
                setOnItemClickListener { _, _, index, _ ->
                    if (enabled[index]) {
                        if (isItemChecked(index)) newCheckedValues.add(values[index])
                        else newCheckedValues.remove(values[index])
                    }
                }
            }
            builder.setView(list)
        }
        builder.setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> onConfirm(newCheckedValues) }
            .show()
    }

    private fun onExportClicked() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "text/xml"
            putExtra(Intent.EXTRA_TITLE, "qmhelper.xml")
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            activity?.startActivityForResult(
                Intent.createChooser(
                    intent,
                    string(R.string.save_prefs_file)
                ), CODE_EXPORT
            )
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.open_file_manager_failed)
        }
    }

    private fun onImportClicked() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "text/xml"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            activity?.startActivityForResult(
                Intent.createChooser(
                    intent,
                    string(R.string.choose_prefs_file)
                ), CODE_IMPORT
            )
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.open_file_manager_failed)
        }
    }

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

    private fun onPurifySearchClicked() {
        val checkedValues = sPrefs.getStringSet("purify_search", null) ?: setOf()
        val entries = stringArray(R.array.purify_search_entries)
        val values = stringArray(R.array.purify_search_values)
        showMultiChoiceDialog(entries, values, checkedValues, SettingCompatibility::search) {
            sPrefs.edit { putStringSet("purify_search", it) }
        }
    }

    private fun onDecryptButtonClicked() {
        val activity = activity ?: return

        // eKey 采集没装上时，解密会全部因为「没有 eKey」失败——先提醒，但不拦（旧记录可能还有效）
        if (!FeatureAvailability.isHealthy("EKeyHook")) {
            Log.w("解密：eKey 采集不可用 ${FeatureAvailability.note("EKeyHook")}")
            BannerTips.failed(
                string(R.string.prefs_decrypt_downloads_title) + FeatureAvailability.note("EKeyHook")
            )
        }

        val storagePerm = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (activity.checkSelfPermission(storagePerm) == PERMISSION_GRANTED) {
            chooseDecryptSaveDir()
        } else {
            activity.requestPermissions(arrayOf(storagePerm), CODE_STORAGE)
        }
    }

    private val playerContentOptions = linkedMapOf(
        "block_bottom_tips" to R.string.prefs_block_bottom_tips_title,
        "block_user_guide" to R.string.prefs_block_user_guide_title,
        "purify_share_guide" to R.string.prefs_purify_share_guide_title,
        MusicPetHook.PREF_HIDE_MUSIC_PET to R.string.prefs_hide_music_pet_title,
    )

    private fun onHidePlayerContentClicked() {
        val prefs = sPrefs
        val options = playerContentOptions
        val checked = options.keys.filterTo(mutableSetOf()) { key ->
            val default = key == MusicPetHook.PREF_HIDE_MUSIC_PET && MusicPetHook.DEFAULT_HIDE_MUSIC_PET
            prefs.getBoolean(key, default)
        }
        showMultiChoiceDialog(
            options.values.map { string(it) }.toTypedArray(),
            options.keys.toTypedArray(),
            checked,
            SettingCompatibility::player,
        ) { selection ->
            prefs.edit {
                for (key in options.keys) {
                    if ((key in checked) != (key in selection)) putBoolean(key, key in selection)
                }
            }
        }
    }

    private fun onBlockCoverAdsClicked() {
        val entries = stringArray(R.array.block_cover_ads_entries)
        val values = stringArray(R.array.block_cover_ads_values)
        val checkedValues = sPrefs.getStringSet("block_cover_ads", null) ?: setOf()
        showMultiChoiceDialog(entries, values, checkedValues, SettingCompatibility::cover) {
            sPrefs.edit { putStringSet("block_cover_ads", it) }
        }
    }

    @SuppressLint("InlinedApi")
    private fun chooseDecryptSaveDir() {
        val initialUri = "content://com.android.externalstorage.documents/document/primary:Music"
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri.toUri())
        }
        try {
            BannerTips.success(R.string.pls_choose_save_dir)
            activity?.startActivityForResult(intent, CODE_CHOOSE_DECRYPT_DIR)
        } catch (_: ActivityNotFoundException) {
            BannerTips.error(R.string.open_file_manager_failed)
        }
    }

    private fun decryptSongs(saveDir: File) = mainScope.launch {
        val (total, success, successOrigSongs) = withContext(Dispatchers.IO) {
            Decryptor.batchDecrypt(saveDir) { srcFile, current, total, success ->
                val name = srcFile.name
                if (success) {
                    BannerTips.success(
                        string(R.string.single_decrypt_success, current, total, name)
                    )
                } else {
                    BannerTips.failed(
                        string(R.string.single_decrypt_failed, current, total, name)
                    )
                }
            }
        }
        if (total != 0) delay(3000)
        val failed = total - success
        if (total == 0)
            activity?.showMessageDialog(
                R.string.decrypt_completed_title,
                R.string.decrypt_completed_summary_none,
                android.R.string.ok
            )
        else if (failed == 0)
            activity?.showMessageDialogX(
                string(R.string.decrypt_completed_title),
                string(R.string.decrypt_completed_summary_all, total),
                string(R.string.yes),
                string(R.string.no)
            )?.let {
                if (it) withContext(Dispatchers.IO) {
                    Decryptor.deleteOrigSongs(successOrigSongs)
                }
            }
        else
            activity?.showMessageDialogX(
                string(R.string.decrypt_completed_title),
                string(R.string.decrypt_completed_summary, total, success, failed),
                string(R.string.yes),
                string(R.string.no)
            )?.let {
                if (it) withContext(Dispatchers.IO) {
                    Decryptor.deleteOrigSongs(successOrigSongs)
                }
            }
    }
}
