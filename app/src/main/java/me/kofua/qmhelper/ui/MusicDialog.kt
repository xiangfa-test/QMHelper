package me.kofua.qmhelper.ui

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.kofua.qmhelper.utils.dp
import me.kofua.qmhelper.utils.isBlackSkinInUse

/** 宿主消息框不支持自定义内容时使用。长正文单独滚动，标题和操作区保持可见。 */
internal class MusicDialog(
    host: Context,
    title: CharSequence,
    header: View? = null,
    wide: Boolean = false,
    useHostSkin: Boolean = true,
) : Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar) {
    // 协议确认和强制更新阶段不能触发 QMPackage 的惰性初始化。
    private val dark = (if (useHostSkin) runCatching { isBlackSkinInUse }.getOrNull() else null)
        ?: (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    private val labelColor = if (dark) Color.WHITE else 0xff202020.toInt()
    private val divider = if (dark) 0x22ffffff else 0x10000000
    private val accent = if (dark) 0xff31d99a.toInt() else 0xff00aa73.toInt()
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val actions = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        dividerDrawable = GradientDrawable().apply {
            setColor(divider)
            setSize(1, 1)
        }
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = 10.dp.toFloat()
            setColor(if (dark) 0xff262626.toInt() else Color.WHITE)
        }
        clipToOutline = true
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setTitle(title)
        root.addView(header ?: label(title).apply {
            gravity = Gravity.CENTER
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(16.dp, 14.dp, 16.dp, 10.dp)
        }, MATCH_PARENT, WRAP_CONTENT)
        root.addView(ScrollView(context).apply { addView(body, MATCH_PARENT, WRAP_CONTENT) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
        root.addView(line(), MATCH_PARENT, 1)
        root.addView(actions, MATCH_PARENT, WRAP_CONTENT)
        setContentView(android.widget.FrameLayout(context).apply {
            setPadding(0, 20.dp, 0, 20.dp)
            addView(root, MATCH_PARENT, WRAP_CONTENT)
        })
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = host.resources.displayMetrics.widthPixels - 32.dp
            setLayout(minOf(width, if (wide) 440.dp else 280.dp), WRAP_CONTENT)
            setDimAmount(0.48f)
        }
        setCanceledOnTouchOutside(true)
    }

    private fun line() = View(context).apply { setBackgroundColor(divider) }

    private fun label(value: CharSequence) = TextView(context).apply {
        text = value
        textSize = 15f
        setTextColor(labelColor)
    }

    private fun control(value: CharSequence, highlighted: Boolean) = label(value).apply {
        if (highlighted) setTextColor(accent)
        isFocusable = true
        gravity = Gravity.CENTER
        minHeight = 48.dp
        setPadding(6.dp, 10.dp, 6.dp, 10.dp)
        val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        background = attrs.getDrawable(0)
        attrs.recycle()
    }

    fun content(view: View) = body.addView(view, MATCH_PARENT, WRAP_CONTENT)

    fun message(value: CharSequence, selectable: Boolean = false) {
        content(label(value).apply {
            setPadding(22.dp, 6.dp, 22.dp, 18.dp)
            setLineSpacing(3.dp.toFloat(), 1f)
            if (selectable) setTextIsSelectable(true)
        })
    }

    fun checkItem(text: String, checked: Boolean, enabled: Boolean, changed: (Boolean) -> Unit) {
        val row = CheckBox(context).apply {
            this.text = text
            textSize = 15f
            setTextColor(labelColor)
            buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, if (dark) 0xffaaaaaa.toInt() else 0xff999999.toInt()),
            )
            minHeight = 48.dp
            setPadding(8.dp, 6.dp, 8.dp, 6.dp)
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.5f
            isChecked = checked
            setOnCheckedChangeListener { _, value -> if (enabled) changed(value) }
        }
        body.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            marginStart = 16.dp
            marginEnd = 12.dp
        })
    }

    fun choices(labels: List<String>, selected: Int = -1, choose: (Int) -> Unit) {
        labels.forEachIndexed { index, text ->
            content(control(text, selected == index).apply {
                isSelected = selected == index
                if (isSelected) setTypeface(typeface, Typeface.BOLD)
                setOnClickListener { dismiss(); choose(index) }
            })
        }
    }

    fun action(text: CharSequence, primary: Boolean = false, close: Boolean = true, click: ((View) -> Unit)? = null) {
        val button = control(text, primary).apply {
            setOnClickListener {
                if (close) dismiss()
                click?.invoke(it)
            }
        }
        actions.addView(button, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }
}
