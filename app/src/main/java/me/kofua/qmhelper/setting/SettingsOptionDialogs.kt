package me.kofua.qmhelper.setting

import android.app.Activity
import android.app.AlertDialog
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.HomeTopTabHook
import me.kofua.qmhelper.hook.LiquidGlassHook
import me.kofua.qmhelper.hook.MusicPetHook
import me.kofua.qmhelper.hook.SettingsHook
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.GlassTextPreference
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import me.kofua.qmhelper.utils.stringArray
import me.kofua.qmhelper.utils.themeIdForDialog

internal class SettingsOptionDialogs(private val activityProvider: () -> Activity?) {
    fun onGlassTextColorClicked() {
        val activity = activityProvider() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val theme = themeIdForDialog
        val input = EditText(ContextThemeWrapper(activity, theme)).apply {
            isSingleLine = true
            hint = "#RRGGBB"
            setText(sPrefs.getString(GlassTextPreference.KEY, ""))
        }
        val inset = (24 * activity.resources.displayMetrics.density).toInt()
        val content = FrameLayout(activity).apply {
            setPadding(inset, 0, inset, 0)
            addView(input)
        }
        fun save(value: String) {
            sPrefs.edit { putString(GlassTextPreference.KEY, value) }
            LiquidGlassHook.updateTextColor(value)
        }
        val dialog = AlertDialog.Builder(activity, theme)
            .setTitle(string(R.string.prefs_glass_text_color_title))
            .setMessage(string(R.string.prefs_glass_text_color_format))
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(string(R.string.prefs_glass_text_color_default)) { _, _ -> save("") }
            .setPositiveButton(android.R.string.ok, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = input.text.toString().trim()
            val color = if (value.isEmpty()) "" else GlassTextPreference.normalize(value)
            if (color == null) {
                input.error = string(R.string.prefs_glass_text_color_invalid)
            } else {
                save(color)
                dialog.dismiss()
            }
        }
    }

    fun onPurifyHomeTopTabClicked() {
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

    fun onPurifyMorePageClicked() {
        val checkedItemIds =
            sPrefs.getStringSet(SettingsHook.PREF_MORE_ITEMS, null) ?: SettingsHook.MORE_PAGE_DEFAULT_HIDDEN
        val items = stringArray(R.array.more_items_entries)
        val itemIds = stringArray(R.array.more_items_values)
        showMultiChoiceDialog(items, itemIds, checkedItemIds, SettingCompatibility::more) {
            sPrefs.edit { putStringSet(SettingsHook.PREF_MORE_ITEMS, it) }
            BannerTips.success(R.string.prefs_more_reopen_required)
        }
    }

    private fun showMultiChoiceDialog(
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
        val labels = options.map { it.first }
        val values = options.map { it.second }
        val builder = AlertDialog.Builder(host, themeIdForDialog)
        val enabled = values.map(isSupported)
        val newCheckedValues = checkedValues.toMutableSet()
        if (enabled.all { it }) {
            val checkedStates = values.map { it in checkedValues }.toBooleanArray()
            builder.setMultiChoiceItems(labels.toTypedArray(), checkedStates) { _, index, checked ->
                if (checked) newCheckedValues.add(values[index]) else newCheckedValues.remove(values[index])
            }
        } else {
            val displayLabels = labels.mapIndexed { index, title ->
                if (enabled[index]) title else string(R.string.prefs_choice_unavailable, title)
            }
            // ListView owns the checkmarks. Disabled entries retain their original values.
            val list = ListView(builder.context).apply {
                choiceMode = ListView.CHOICE_MODE_MULTIPLE
                adapter = object : ArrayAdapter<String>(
                    context, android.R.layout.simple_list_item_multiple_choice, displayLabels,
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

    fun onPurifySearchClicked() {
        val checkedValues = sPrefs.getStringSet("purify_search", null) ?: setOf()
        val entries = stringArray(R.array.purify_search_entries)
        val values = stringArray(R.array.purify_search_values)
        showMultiChoiceDialog(entries, values, checkedValues, SettingCompatibility::search) {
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

    fun onPlayerMenuClicked() {
        val menu = me.kofua.qmhelper.hook.PlayerMenuFilter
        showMultiChoiceDialog(menu.choices.values.toTypedArray(), menu.choices.keys.toTypedArray(),
            sPrefs.getStringSet(menu.PREF, null).orEmpty()) { selected ->
            sPrefs.edit { putStringSet(menu.PREF, selected) }
        }
    }

    fun onBlockCoverAdsClicked() {
        val entries = stringArray(R.array.block_cover_ads_entries)
        val values = stringArray(R.array.block_cover_ads_values)
        val checkedValues = sPrefs.getStringSet("block_cover_ads", null) ?: setOf()
        showMultiChoiceDialog(entries, values, checkedValues, SettingCompatibility::cover) {
            sPrefs.edit { putStringSet("block_cover_ads", it) }
        }
    }
}
