package me.kofua.qmhelper.setting

import android.app.Activity
import android.view.WindowManager
import me.kofua.qmhelper.ui.MusicDialog
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.HomeTopTabHook
import me.kofua.qmhelper.hook.LiquidGlassHook
import me.kofua.qmhelper.hook.MusicPetHook
import me.kofua.qmhelper.hook.SettingsHook
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import me.kofua.qmhelper.utils.stringArray
import me.kofua.qmhelper.utils.themeIdForDialog

internal class SettingsOptionDialogs(private val activityProvider: () -> Activity?) {
    fun onGlassSelectionColorClicked() {
        val activity = activityProvider() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val dialog = MusicDialog(activity, string(R.string.prefs_glass_selection_color_title), wide = true)
        val picker = GlassColorPicker(android.view.ContextThemeWrapper(activity, themeIdForDialog),
            sPrefs.getString(GlassSelectionColorPreference.KEY, "").orEmpty())
        val input = picker.input
        fun save(value: String) {
            sPrefs.edit { putString(GlassSelectionColorPreference.KEY, value) }
            LiquidGlassHook.updateSelectionContentColor(value)
        }
        dialog.message(string(R.string.prefs_glass_selection_color_format))
        dialog.content(picker)
        dialog.action(activity.getText(android.R.string.cancel))
        dialog.action(string(R.string.prefs_glass_selection_color_default)) { save("") }
        dialog.action(activity.getText(android.R.string.ok), primary = true, close = false) {
            val value = input.text.toString().trim()
            val color = if (value.isEmpty()) "" else GlassSelectionColorPreference.normalize(value)
            if (color == null) {
                input.error = string(R.string.prefs_glass_selection_color_invalid)
            } else {
                save(color)
                dialog.dismiss()
            }
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
        picker.requestFocus()
    }

    fun onPurifyHomeTopTabClicked() {
        val key = HomeTopTabHook.PREF_HIDDEN_TABS
        val checkedTabIds = sPrefs.getStringSet(key, null).orEmpty()
        val options = HomeTopTabHook.options()
        showMultiChoiceDialog(
            R.string.prefs_purify_home_top_tab_title, options.map { it.label }.toTypedArray(),
            options.map { it.key }.toTypedArray(),
            checkedTabIds,
        ) {
            sPrefs.edit { putStringSet(key, it) }
            BannerTips.success(R.string.prefs_restart_required)
        }
    }

    fun onPurifyMorePageClicked() {
        val checkedItemIds =
            sPrefs.getStringSet(SettingsHook.PREF_MORE_ITEMS, null) ?: SettingsHook.MORE_PAGE_DEFAULT_HIDDEN
        val items = stringArray(R.array.more_items_entries)
        val itemIds = stringArray(R.array.more_items_values)
        showMultiChoiceDialog(R.string.prefs_purify_more_items_title, items, itemIds, checkedItemIds, SettingCompatibility::more) {
            sPrefs.edit { putStringSet(SettingsHook.PREF_MORE_ITEMS, it) }
            BannerTips.success(R.string.prefs_more_reopen_required)
        }
    }

    private fun showMultiChoiceDialog(
        title: Int,
        entries: Array<String>,
        keys: Array<String>,
        checkedValues: Set<String>,
        isSupported: (String) -> Boolean = { true },
        onConfirm: (newCheckedValues: Set<String>) -> Unit,
    ) {
        val host = activityProvider()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        // Pair labels with keys before binding. An incomplete resource array cannot misindex a row.
        val options = entries.zip(keys).distinctBy { it.second }
        if (options.isEmpty()) return
        val pending = checkedValues.toMutableSet()
        MusicDialog(host, string(title), wide = true).apply {
            for ((label, key) in options) {
                val enabled = isSupported(key)
                val text = if (enabled) label else string(R.string.prefs_choice_unavailable, label)
                checkItem(text, key in pending, enabled) { checked ->
                    if (checked) pending.add(key) else pending.remove(key)
                }
            }
            action(host.getText(android.R.string.cancel))
            action(host.getText(android.R.string.ok), primary = true) { onConfirm(pending) }
            show()
        }
    }

    fun onPurifySearchClicked() {
        val checkedValues = sPrefs.getStringSet("purify_search", null) ?: setOf()
        val entries = stringArray(R.array.purify_search_entries)
        val values = stringArray(R.array.purify_search_values)
        showMultiChoiceDialog(R.string.prefs_purify_search_title, entries, values, checkedValues, SettingCompatibility::search) {
            sPrefs.edit { putStringSet("purify_search", it) }
        }
    }

    private val playerContentOptions = linkedMapOf(
        "block_bottom_tips" to R.string.prefs_block_bottom_tips_title,
        "block_user_guide" to R.string.prefs_block_user_guide_title,
        "purify_share_guide" to R.string.prefs_purify_share_guide_title,
        MusicPetHook.PREF_HIDE_MUSIC_PET to R.string.prefs_hide_music_pet_title,
    )

    fun hasPlayerContentOptions() = playerContentOptions.keys.any(SettingCompatibility::player)

    fun onHidePlayerContentClicked() {
        val prefs = sPrefs
        val options = playerContentOptions
        val checked = options.keys.filterTo(mutableSetOf()) { key ->
            val default = key == MusicPetHook.PREF_HIDE_MUSIC_PET && MusicPetHook.DEFAULT_HIDE_MUSIC_PET
            prefs.getBoolean(key, default)
        }
        showMultiChoiceDialog(
            R.string.prefs_hide_player_content_title, options.values.map { string(it) }.toTypedArray(),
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

    fun onPlayerMenuClicked() {
        val menu = me.kofua.qmhelper.hook.PlayerMenuFilter
        showMultiChoiceDialog(R.string.prefs_player_cover_menu_title, menu.choices.values.toTypedArray(), menu.choices.keys.toTypedArray(),
            sPrefs.getStringSet(menu.PREF, null).orEmpty()) { selected ->
            sPrefs.edit { putStringSet(menu.PREF, selected) }
        }
    }

    fun onBlockCoverAdsClicked() {
        val entries = stringArray(R.array.block_cover_ads_entries)
        val values = stringArray(R.array.block_cover_ads_values)
        val checkedValues = sPrefs.getStringSet("block_cover_ads", null) ?: setOf()
        showMultiChoiceDialog(R.string.prefs_block_cover_ads_title, entries, values, checkedValues, SettingCompatibility::cover) {
            sPrefs.edit { putStringSet("block_cover_ads", it) }
        }
    }
}
