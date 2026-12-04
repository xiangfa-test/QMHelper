package me.kofua.qmhelper.setting

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.AdPageHook
import me.kofua.qmhelper.hook.AudioPreloadHook
import me.kofua.qmhelper.hook.CommonAdsHook
import me.kofua.qmhelper.hook.FeatureAvailability
import me.kofua.qmhelper.hook.HomeFortuneCard
import me.kofua.qmhelper.hook.HomeFeedRefreshHook
import me.kofua.qmhelper.hook.HomePageHook
import me.kofua.qmhelper.hook.HomeTopTabHook
import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.PlayerTopEntrancesHook
import me.kofua.qmhelper.hook.PushNotificationHook
import me.kofua.qmhelper.hook.SettingsHook
import me.kofua.qmhelper.hook.VideoPreloadHook
import me.kofua.qmhelper.hook.WebViewPreloadHook
import me.kofua.qmhelper.hook.VipPromoHook
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.utils.*
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.system.exitProcess

class SettingPack {
    var activity by Weak<Activity> { null }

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
        )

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
        })
        add(Setting.switch("block_live", R.string.prefs_block_live_title))
        if (HomeFortuneCard.isSupported()) {
            add(Setting.switch(
                HomeFortuneCard.PREF_HIDE_FORTUNE,
                R.string.prefs_hide_home_fortune_title,
                R.string.prefs_home_refresh_required,
                defValue = true,
            ))
        }
        if (VipPromoHook.supportsHomeBanner()) {
            add(Setting.switch(
                VipPromoHook.PREF_HIDE_HOME_VIP_BANNER,
                R.string.prefs_hide_home_vip_banner_title,
                R.string.prefs_hide_home_vip_banner_summary,
                defValue = true,
            ))
        }
        if (HomePageHook.supportsMinePullRemoval) {
            add(restartSwitch("hide_home_earning_entry", R.string.prefs_hide_home_earning_entry_title))
        }
    }

    private fun mineSettings() = buildList {
        add(Setting.category(R.string.prefs_category_mine_entries))
        if (HomePageHook.supportsMinePullRemoval) {
            add(restartSwitch("hide_mine_calendar_entry", R.string.prefs_hide_mine_calendar_entry_title))
            add(restartSwitch("hide_mine_skin_entry", R.string.prefs_hide_mine_skin_entry_title))
            add(Setting.switch(
                "hide_mine_pull_entrance",
                R.string.prefs_hide_mine_pull_entrance_title,
                R.string.prefs_hide_mine_pull_entrance_summary,
            ))
        }
        add(Setting.switch("remove_mine_kol", R.string.prefs_remove_mine_kol_title))
        add(Setting.switch(
            "hide_song_list_guide",
            R.string.prefs_hide_song_list_guide_title,
            R.string.prefs_hide_song_list_guide_summary,
        ))
        add(restartSwitch("hide_ad_bar", R.string.prefs_hide_ad_bar_title))
        add(restartSwitch(
            "hide_vip_bubble",
            R.string.prefs_hide_vip_bubble_title,
            R.string.prefs_hide_vip_bubble_summary,
        ))

        if (HomePageHook.supportsMinePullRemoval) {
            add(Setting.category(R.string.prefs_category_mine_card))
            if (CommonAdsHook.supportsMineProfilePromotion()) {
                add(Setting.switch(
                    CommonAdsHook.PREF_HIDE_MINE_PROFILE_PROMOTION,
                    R.string.prefs_hide_mine_profile_promotion_title,
                    R.string.prefs_mine_reopen_required,
                    defValue = true,
                ))
            }
            add(restartSwitch("hide_mine_profile_vip", R.string.prefs_hide_mine_profile_vip_title))
            add(restartSwitch("hide_mine_profile_cash", R.string.prefs_hide_mine_profile_cash_title))
            add(restartSwitch("hide_mine_profile_coin", R.string.prefs_hide_mine_profile_coin_title))
            add(restartSwitch("hide_mine_profile_streak", R.string.prefs_hide_mine_profile_streak_title))
            add(restartSwitch("hide_mine_card_art", R.string.prefs_hide_mine_card_art_title, defValue = true))
        }

        add(Setting.category(R.string.prefs_category_more))
        add(Setting.button(R.string.prefs_purify_more_items_title) {
            onPurifyMorePageClicked()
        })
        add(restartSwitch(
            "purify_red_dots",
            R.string.prefs_purify_red_dots_title,
            R.string.prefs_purify_red_dots_summary,
        ))
    }

    private fun experimentalSettings() = buildList {
        if (PushNotificationHook.isSupported()) {
            add(Setting.switch(
                PushNotificationHook.PREF_BLOCK_PROMOTIONAL_PUSH,
                R.string.prefs_block_promotional_push_title,
                R.string.prefs_block_promotional_push_summary,
            ))
        }

        if (HomeFeedRefreshHook.isSupported()) {
            add(Setting.switch(
                HomeFeedRefreshHook.PREF_DISABLE_AUTO_REFRESH,
                R.string.prefs_disable_home_auto_refresh_title,
                R.string.prefs_disable_home_auto_refresh_summary,
            ))
        }

        if (VideoPreloadHook.isSupported()) {
            add(restartSwitch(
                VideoPreloadHook.PREF_SKIP_VIDEO_PRELOAD,
                R.string.prefs_skip_video_preload_title,
                R.string.prefs_skip_video_preload_summary,
            ))
        }

        if (WebViewPreloadHook.isSupported()) {
            add(restartSwitch(
                WebViewPreloadHook.PREF_SKIP_WEBVIEW_PRELOAD,
                R.string.prefs_skip_webview_preload_title,
                R.string.prefs_skip_webview_preload_summary,
            ))
        }

        if (AudioPreloadHook.isSupported()) {
            add(restartSwitch(
                AudioPreloadHook.PREF_LIMIT_AUDIO_PRELOAD,
                R.string.prefs_limit_audio_preload_title,
                R.string.prefs_limit_audio_preload_summary,
            ))
        }
    }

    fun getSettings() = buildList {
        val experimentalOptions = experimentalSettings()
        if (experimentalOptions.isNotEmpty()) {
            add(pageEntry(R.string.prefs_page_experimental) {
                listOf(Setting.category(R.string.prefs_experimental_notice)) + experimentalOptions
            })
        }

        add(Setting.category(R.string.prefs_category_purify))
        add(pageEntry(R.string.prefs_page_home, ::homeSettings))
        add(pageEntry(R.string.prefs_page_mine, ::mineSettings))
        add(restartSwitch("purify_splash", R.string.prefs_purify_splash_title))
        add(Setting.switch(
            "block_common_ads",
            R.string.prefs_block_common_ads_title,
            R.string.prefs_block_common_ads_summary,
        ))

        add(Setting.category(R.string.prefs_category_main))
        add(restartSwitch("copy_enhance", R.string.prefs_copy_enhance_title, R.string.prefs_copy_enhance_summary))
        add(Setting.switch("daily_sign_in", R.string.prefs_daily_sign_in_title, R.string.prefs_daily_sign_in_summary))
        add(switchWithNotice(
            "vip_station_sign_in",
            R.string.prefs_vip_station_sign_in_title,
            R.string.prefs_next_launch_required,
        ))

        add(Setting.category(R.string.prefs_category_search_comments))
        Setting.button(R.string.prefs_purify_search_title, R.string.prefs_purify_search_timing) {
            onPurifySearchClicked()
        }?.let { add(it) }
        Setting.switch(
            "block_comment_banners",
            R.string.prefs_block_comment_banners_title,
        )?.let { add(it) }
        Setting.switch(
            "remove_comment_recommend",
            R.string.prefs_remove_comment_recommend_title,
        )?.let { add(it) }

        add(Setting.category(R.string.prefs_category_player))
        restartSwitch(
            "purify_live_guide",
            R.string.prefs_purify_live_guide_title,
            R.string.prefs_purify_live_guide_summary,
        )?.let { add(it) }
        Setting.switch(
            "forbid_slide",
            R.string.prefs_forbid_slide_title,
        )?.let { add(it) }
        Setting.switch(
            "block_bottom_tips",
            R.string.prefs_block_bottom_tips_title,
        )?.let { add(it) }
        Setting.button(
            R.string.prefs_block_cover_ads_title,
        ) {
            onBlockCoverAdsClicked()
        }?.let { add(it) }
        Setting.switch(
            "block_user_guide",
            R.string.prefs_block_user_guide_title,
        )?.let { add(it) }
        Setting.switch(
            "purify_share_guide",
            R.string.prefs_purify_share_guide_title,
            R.string.prefs_purify_share_guide_summary
        )?.let { add(it) }
        if (PlayerTopEntrancesHook.isSupported()) {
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
        }
        Setting.switch(
            "hide_music_pet",
            R.string.prefs_hide_music_pet_title,
            R.string.prefs_hide_music_pet_summary,
            defValue = true,
        )?.let { add(it) }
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
        Setting.switch(
            R.string.prefs_global_light_effect_title,
            isSwitchOn = { !qmSp.getBoolean("KEY_GLOBAL_LIGHT_EFFECT_SWITCH", true) },
            onSwitchChanged = { enabled ->
                qmSp.edit { putBoolean("KEY_GLOBAL_LIGHT_EFFECT_SWITCH", !enabled) }
            }
        )?.also { add(it) }
        Setting.switch(
            "disable_lock_screen",
            string(R.string.prefs_disable_lock_screen_title),
            FeatureAvailability.appendNote(
                string(R.string.prefs_disable_lock_screen_summary),
                "LockScreenHook",
            ),
            defValue = true,
        )?.also { add(it) }

        Setting.category(R.string.prefs_category_misc)
            ?.let { add(it) }
        Setting.switch(
            "fix_song_filename",
            R.string.prefs_fix_song_filename_title,
            R.string.prefs_fix_song_filename_summary,
        )?.let { add(it) }
        Setting.switch(
            "allow_save_to_sdcard_extern",
            R.string.prefs_allow_save_to_sdcard_extern_title,
            R.string.prefs_allow_save_to_sdcard_extern_summary,
        )?.let { add(it) }
        Setting.switch(
            R.string.prefs_auto_cover_download_title,
            R.string.prefs_auto_cover_download_summary,
            isSwitchOn = { sPrefs.getBoolean("auto_cover_download", false) },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean("auto_cover_download", enabled) }
                if (enabled) CoverSweeper.onHostResumed()
            },
        )?.let { add(it) }

        add(Setting.button(
            R.string.prefs_scan_local_covers_title,
            R.string.prefs_scan_local_covers_summary,
            arrow = false,
        ) { scanLocalCovers() })

        if (sPrefs.getBoolean("hidden", false)) {
            Setting.category(R.string.prefs_category_hidden)
                ?.let { add(it) }
            Setting.switch(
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
            )?.let { add(it) }
            Setting.button(
                string(R.string.prefs_decrypt_downloads_title),
                FeatureAvailability.note("EKeyHook").takeIf { it.isNotEmpty() },
            ) {
                onDecryptButtonClicked()
            }?.let { add(it) }
            Setting.switch(
                "unlock_theme",
                R.string.prefs_unlock_theme_title
            )?.let { add(it) }
            Setting.switch(
                "unlock_font",
                R.string.prefs_unlock_font_title,
                R.string.prefs_unlock_font_summary
            )?.let { add(it) }
            Setting.switch(
                "unlock_lyric_kinetic",
                R.string.prefs_unlock_lyric_kinetic_title
            )?.let { add(it) }
        }

        Setting.category(R.string.prefs_category_dev)
            ?.let { add(it) }
        Setting.button(
            string(R.string.prefs_log_level_title),
            string(R.string.prefs_log_level_summary),
            rightDesc = Log.levelName(),
        ) {
            onLogLevelClicked()
        }?.let { add(it) }
        Setting.switch(
            R.string.prefs_log_to_xposed_title,
            R.string.prefs_log_to_xposed_summary,
            isSwitchOn = { sPrefs.getBoolean("log_to_xposed", true) },
            onSwitchChanged = { enabled ->
                sPrefs.edit { putBoolean("log_to_xposed", enabled) }
                Log.refresh()
            }
        )?.let { add(it) }
        Setting.switch(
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
        )?.let { add(it) }
        Setting.button(
            string(R.string.prefs_share_ad_cgi_title),
        ) {
            onShareAdCgiClicked()
        }?.let { add(it) }
        Setting.button(
            string(R.string.prefs_hook_status_title),
            string(R.string.prefs_hook_status_summary),
        ) {
            showHookStatus()
        }?.let { add(it) }

        Setting.switch(
            string(R.string.prefs_save_log_title),
            string(R.string.prefs_save_log_summary, FileLog.currentFile.absolutePath),
            isSwitchOn = { FileLog.isEnabled },
            onSwitchChanged = FileLog::updateEnabled,
        )?.let { add(it) }
        Setting.button(R.string.prefs_share_log_title) {
            onShareLogClicked()
        }?.let { add(it) }
        Setting.category(R.string.prefs_category_settings)
            ?.let { add(it) }
        Setting.button(
            R.string.reboot_host,
        ) {
            activity?.let { restartApplication(it) }
        }?.let { add(it) }

        Setting.category(R.string.prefs_category_backup)
            ?.let { add(it) }
        Setting.button(R.string.prefs_export_title) {
            onExportClicked()
        }?.let { add(it) }
        Setting.button(R.string.prefs_import_title) {
            onImportClicked()
        }?.let { add(it) }

        Setting.category(R.string.prefs_category_about)
            ?.let { add(it) }
        Setting.button(
            string(R.string.prefs_version_title),
            rightDesc = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        ) {
            onVersionClicked()
        }?.let { add(it) }
        val latestVer = sCaches.getString("fork_latest_version", "")
        Setting.button(
            R.string.prefs_check_update_title,
            rightDesc = if (!latestVer.isNullOrEmpty()) R.string.found_update else null
        ) {
            checkUpdate(dialog = true, force = true)
        }?.let { add(it) }
        Setting.button(
            R.string.prefs_author_title,
        ) {
            onAuthorClicked()
        }?.let { add(it) }
        Setting.button(
            R.string.prefs_tg_channel_title,
        ) {
            onTGChannelClicked()
        }?.let { add(it) }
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

    private fun showHookStatus() {
        AlertDialog.Builder(activity, themeIdForDialog)
            .setTitle(string(R.string.prefs_hook_status_title))
            .setMessage(HookReporter.summary())
            .setPositiveButton(android.R.string.ok) { _, _ -> }
            .show()
    }

    private fun onLogLevelClicked() {
        val levels = arrayOf(Log.LEVEL_WARN, Log.LEVEL_NORMAL, Log.LEVEL_FULL)
        val labels = levels.map { Log.levelName(it) }.toTypedArray()
        val current = levels.indexOf(sPrefs.getInt("log_level", Log.LEVEL_NORMAL)).coerceAtLeast(0)
        AlertDialog.Builder(activity, themeIdForDialog)
            .setTitle(string(R.string.prefs_log_level_title))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                sPrefs.edit { putInt("log_level", levels[which]) }
                Log.refresh()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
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
        showMultiChoiceDialog(items, itemIds, checkedItemIds) {
            sPrefs.edit { putStringSet("purify_more_items", it) }
            BannerTips.success(R.string.prefs_restart_required)
        }
    }

    private fun showMultiChoiceDialog(
        entries: Array<String>,
        values: Array<String>,
        checkedValues: Set<String>,
        onConfirm: (newCheckedValues: Set<String>) -> Unit
    ) {
        val checkedStates = values.map { checkedValues.contains(it) }
            .toBooleanArray()
        val newCheckedValues = mutableSetOf<String>()
            .apply { addAll(checkedValues) }
        AlertDialog.Builder(activity, themeIdForDialog)
            .setMultiChoiceItems(entries, checkedStates) { _, which, isChecked ->
                if (isChecked) newCheckedValues.add(values[which])
                else newCheckedValues.remove(values[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onConfirm(newCheckedValues)
            }.show()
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

    private fun onShareAdCgiClicked() {
        val host = activity ?: return
        val file = AdCgiDump.latestSession()
        if (file == null || !file.isFile || file.length() == 0L) {
            BannerTips.failed(R.string.ad_cgi_not_found)
            return
        }
        shareDiagnosticFile(
            host, file, "ad_cgi.txt", "text/plain",
            R.string.prefs_share_ad_cgi_title, R.string.ad_cgi_share_failed,
        )
    }

    private fun onShareLogClicked() {
        val host = activity ?: return
        val current = FileLog.currentFile
        val previous = FileLog.previousFile
        if (!current.isFile && !previous.isFile) {
            BannerTips.failed(R.string.not_found_log_file)
            return
        }

        AlertDialog.Builder(host, themeIdForDialog)
            .setTitle(string(R.string.prefs_share_log_title))
            .setItems(arrayOf(current.name, string(R.string.old_log_item, previous.name))) { _, which ->
                val selected = if (which == 0) current else previous
                if (!selected.isFile) {
                    BannerTips.failed(R.string.log_file_not_exist)
                    return@setItems
                }
                shareDiagnosticFile(
                    host, selected, current.name, "text/plain",
                    R.string.prefs_share_log_title, R.string.log_share_failed,
                )
            }
            .show()
    }

    private fun shareDiagnosticFile(
        host: Activity,
        source: File,
        fileName: String,
        mimeType: String,
        title: Int,
        failure: Int,
    ) {
        runCatching {
            // QQ 音乐的 FileProvider 用此路径映射自己的广告 SDK 缓存目录。
            val target = File(host.cacheDir, "com_qq_e_download/$fileName")
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
            val uri = "content://${host.packageName}.fileprovider/gdt_sdk_download_path2/$fileName".toUri()
            val intent = Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                setDataAndType(uri, mimeType)
            }
            host.startActivity(Intent.createChooser(intent, string(title)))
        }.onFailure {
            Log.e("分享诊断文件失败：${it.message}")
            BannerTips.failed(failure)
        }
    }

    fun checkUpdate(dialog: Boolean, force: Boolean = false) = mainScope.launch(Dispatchers.IO) {
        val lastCheckTime = sCaches.getLong("fork_last_check_update_time", 0L)
        if (!force && System.currentTimeMillis() - lastCheckTime < 10 * 60 * 1000)
            return@launch
        val jsonArray = runCatching {
            val source = URL(string(R.string.releases_url))
            val response = readGitHubRelease(source) { connection ->
                check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "HTTP ${connection.responseCode}"
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            }
            JSONArray(response)
        }.recoverCatching {
            Log.w("GitHub Releases API 请求失败：${it.message}")
            val latest = URL(string(R.string.latest_release_url))
            readGitHubRelease(latest) { connection ->
                connection.instanceFollowRedirects = false
                val location = connection.getHeaderField("Location")
                val tag = location?.let { target ->
                    val uri = URL(latest, target)
                    uri.path.removePrefix("/xiangfa-test/QMHelper/releases/tag/")
                        .takeIf {
                            uri.host == latest.host &&
                                uri.path.startsWith("/xiangfa-test/QMHelper/releases/tag/") &&
                                parseReleaseVersion(it.removePrefix("v")) != null
                        }
                }
                checkNotNull(tag) { "GitHub 最新发布跳转不可用（HTTP ${connection.responseCode}）" }
                JSONArray().put(org.json.JSONObject().put("tag_name", tag))
            }
        }.getOrElse {
            Log.w(it.message ?: "检查更新失败")
            if (dialog) BannerTips.error(R.string.check_update_failed)
            return@launch
        }
        sCaches.edit { putLong("fork_last_check_update_time", System.currentTimeMillis()) }
        var latestVer = ""
        var latestVerTag = ""
        var changelog = ""
        for (result in jsonArray) {
            if (result.optBoolean("draft") || result.optBoolean("prerelease")) continue
            val tagName = result.optString("tag_name")
            val version = tagName.removePrefix("v")
            val latest = parseReleaseVersion(version) ?: continue
            val current = parseReleaseVersion(BuildConfig.VERSION_NAME) ?: break
            if (compareValuesBy(latest, current, { it.first }, { it.second }, { it.third }) > 0) {
                latestVer = version
                latestVerTag = tagName
                changelog = result.optString("body").substringAfterLast("更新日志").trim()
                break
            }
        }
        if (latestVer.isNotEmpty()) {
            sCaches.edit { putString("fork_latest_version", latestVer) }
            if (!dialog) return@launch
            withContext(Dispatchers.Main) {
                activity?.showMessageDialog(
                    string(R.string.found_update_with_version, latestVer),
                    changelog,
                    string(R.string.update_now),
                    string(R.string.i_know)
                ) {
                    val uri = string(R.string.update_url, latestVerTag).toUri()
                    activity?.startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
            }
        } else {
            sCaches.edit { remove("fork_latest_version") }
            if (!dialog) return@launch
            BannerTips.success(R.string.no_update)
        }
    }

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

    private inline fun <T> readGitHubRelease(url: URL, read: (HttpURLConnection) -> T): T {
        val request = url.openConnection() as HttpURLConnection
        return try {
            request.connectTimeout = 8_000
            request.readTimeout = 8_000
            request.setRequestProperty("User-Agent", "QMHelper/${BuildConfig.VERSION_NAME}")
            read(request)
        } finally {
            request.disconnect()
        }
    }

    private fun parseReleaseVersion(version: String): Triple<Int, Int, Int>? {
        val parts = version.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size != 3 || parts.any { it < 0 }) return null
        return Triple(parts[0], parts[1], parts[2])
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
        showMultiChoiceDialog(entries, values, checkedValues) {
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

    private fun onBlockCoverAdsClicked() {
        val entries = stringArray(R.array.block_cover_ads_entries)
        val values = stringArray(R.array.block_cover_ads_values)
        val checkedValues = sPrefs.getStringSet("block_cover_ads", null) ?: setOf()
        showMultiChoiceDialog(entries, values, checkedValues) {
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
