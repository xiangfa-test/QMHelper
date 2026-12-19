package me.kofua.qmhelper.ui

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import me.kofua.qmhelper.R
import me.kofua.qmhelper.setting.Setting
import me.kofua.qmhelper.setting.SettingPack
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.isBlackSkinInUse
import me.kofua.qmhelper.utils.dp
import me.kofua.qmhelper.utils.string

/** 模块设置的对话框，由各页面共用，供宿主原生设置页不可用时使用。 */
object ModuleSettingsDialog {

    @Volatile
    private var dialog: AlertDialog? = null

    val isShowing: Boolean
        get() = dialog?.isShowing == true

    /** 在宿主当前 Activity 上弹面板，无需额外 Activity 声明。 */
    fun show(activity: android.app.Activity): Boolean {
        return try {
            if (dialog?.isShowing == true) {
                dialog?.dismiss()
                dialog = null
            }
            val settings = SettingPack.forActivity(activity).getSettings()
            val d = buildDialog(activity, string(R.string.app_name), settings, android.R.string.cancel)
            d.setOnDismissListener { if (dialog === d) dialog = null }
            d.show()
            dialog = d
            Log.d("模块设置面板已打开")
            true
        } catch (t: Throwable) {
            Log.e("模块设置面板打开失败")
            Log.e(t)
            false
        }
    }

    fun dismiss() {
        runCatching { dialog?.dismiss() }
        dialog = null
    }

    // ------------------------------------------------------------------ 渲染

    fun showSubpage(context: Context, title: String, settings: (() -> Unit) -> List<Setting>) {
        lateinit var page: AlertDialog
        val rows = settings {
            if (page.isShowing) {
                page.dismiss()
                showSubpage(context, title, settings)
            }
        }
        page = buildDialog(context, title, rows, R.string.back)
        page.show()
    }

    private fun buildDialog(context: Context, title: String, specs: List<Setting>, closeLabel: Int): AlertDialog {
        val dark = runCatching { isBlackSkinInUse }.getOrElse {
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val closeText = if (closeLabel == R.string.back) string(closeLabel) else context.getText(closeLabel)
        return AlertDialog.Builder(context)
            .apply {
                if (context is android.app.Activity) {
                    setCustomTitle(me.kofua.qmhelper.setting.RestartAction.header(context, title, dark))
                } else setTitle(title)
            }
            .setView(buildContent(context, dark, specs))
            .setNegativeButton(closeText, null)
            .create()
    }

    private fun buildContent(context: Context, dark: Boolean, specs: List<Setting>): View {
        val textColor = if (dark) Color.WHITE else Color.BLACK
        val subColor = if (dark) 0xFFAAAAAA.toInt() else 0xFF666666.toInt()
        val divider = if (dark) 0xFF333333.toInt() else 0xFFE0E0E0.toInt()
        val highlight = if (dark) 0xFF1F1F1F.toInt() else 0xFFFFFFFF.toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 6.dp, 0, 6.dp)
        }

        for (spec in specs) {
            when (spec.type) {
                Setting.Type.CATEGORY -> root.addView(
                    TextView(context).apply {
                        text = spec.title
                        setTextColor(subColor)
                        textSize = 13f
                        setPadding(20.dp, 14.dp, 20.dp, 6.dp)
                    }
                )

                Setting.Type.DIVIDER -> root.addView(
                    View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 1.dp
                        )
                        setBackgroundColor(divider)
                        setPadding(0, 0, 0, 0)
                    }
                )

                Setting.Type.SWITCH -> root.addView(buildSwitchRow(context, spec, textColor, subColor, highlight))

                else -> root.addView(buildButtonRow(context, spec, textColor, subColor, highlight))
            }
        }

        specs.forEachIndexed { index, spec ->
            spec.disabledBy?.refreshDependents = {
                root.removeViewAt(index)
                root.addView(buildSwitchRow(context, spec, textColor, subColor, highlight), index)
            }
        }

        if (specs.isEmpty()) {
            root.addView(
                TextView(context).apply {
                    text = "（没有可显示的设置项）"
                    setTextColor(subColor)
                    setPadding(20.dp, 20.dp, 20.dp, 20.dp)
                }
            )
        }

        return ScrollView(context).apply {
            addView(root)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (context.resources.displayMetrics.heightPixels * 0.7f).toInt()
            )
        }
    }

    private fun buildSwitchRow(
        context: Context,
        spec: Setting,
        textColor: Int,
        subColor: Int,
        highlight: Int,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20.dp, 10.dp, 20.dp, 10.dp)
            setBackgroundColor(highlight)
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(context).apply {
            text = spec.title
            setTextColor(textColor)
            textSize = 16f
        })
        spec.summary?.takeIf { it.isNotEmpty() }?.let {
            texts.addView(TextView(context).apply {
                text = it
                setTextColor(subColor)
                textSize = 12f
            })
        }
        row.addView(texts)

        val switch = Switch(context).apply {
            isEnabled = spec.enabled
            isChecked = runCatching { spec.isSwitchOn?.invoke() ?: false }.getOrDefault(false)
        }
        if (spec.enabled) switch.setOnCheckedChangeListener { _, checked ->
            runCatching { spec.changeSwitch(checked) }
                .onFailure { Log.e("开关 ${spec.title} 写入失败"); Log.e(it) }
        }
        row.addView(switch)
        if (spec.enabled) spec.longClickListener?.let { row.setOnLongClickListener(it); switch.setOnLongClickListener(it) }
        row.isEnabled = spec.enabled
        if (!spec.enabled) texts.alpha = 0.55f
        return row
    }

    private fun buildButtonRow(
        context: Context,
        spec: Setting,
        textColor: Int,
        subColor: Int,
        highlight: Int,
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20.dp, 12.dp, 20.dp, 12.dp)
            setBackgroundColor(highlight)
            isEnabled = spec.enabled
            if (!isEnabled) alpha = 0.55f
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(context).apply {
            text = spec.title
            setTextColor(textColor)
            textSize = 16f
        })
        spec.summary?.takeIf { it.isNotEmpty() }?.let {
            texts.addView(TextView(context).apply {
                text = it
                setTextColor(subColor)
                textSize = 12f
            })
        }
        row.addView(texts)
        spec.rightDesc?.takeIf { it.isNotEmpty() }?.let {
            row.addView(TextView(context).apply {
                text = it
                setTextColor(subColor)
                textSize = 13f
            })
        }
        if (spec.enabled) row.setOnClickListener { view ->
            runCatching { spec.clickListener?.onClick(view) }
                .onFailure { Log.e("点击 ${spec.title} 失效"); Log.e(it) }
        }
        if (spec.enabled) spec.longClickListener?.let(row::setOnLongClickListener)
        return row
    }


}
