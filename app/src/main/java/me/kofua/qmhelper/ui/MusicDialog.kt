package me.kofua.qmhelper.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import me.kofua.qmhelper.utils.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.kofua.qmhelper.hook.QmLocators
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.utils.dp
import me.kofua.qmhelper.utils.from

/** 宿主消息框不支持自定义内容时使用。长正文单独滚动，标题和操作区保持可见。 */
internal class MusicDialog(
    private val context: Context,
    private val title: CharSequence,
    private val header: View? = null,
) {
    // 7858 的 QQMusicDialog 在黑色皮肤下也使用浅色面板。
    private val labelColor = 0xff202020.toInt()
    private val accent = 0xff00aa73.toInt()
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var positive: Pair<String, View.OnClickListener>? = null
    private var negative: Pair<String, View.OnClickListener>? = null
    val dialog: Dialog by lazy {
        runCatching { nativeDialog() }.getOrElse {
            Log.w("自定义弹窗回退：${it.javaClass.simpleName}")
            (body.parent as? android.view.ViewGroup)?.removeView(body)
            fallback()
        }
    }

    init {
        header?.let(::content)
    }

    // 7858 的 QQMusicDialogBuilder.h 替换正文，保留宿主标题和操作栏。
    private fun nativeDialog(): Dialog {
        // 同意门槛阶段尚未建立 QMPackage，不能为了弹窗触发完整 DexKit 启动定位。
        val discovered = if (Log.consentEntryOnly) null else runCatching {
            hookInfo.hostClasses["qqMusicDialogBuilder"]
        }.getOrNull()
        val type = discovered
            ?.from(context.classLoader)
            ?: QmLocators.qqMusicDialogBuilder.anchor.from(context.classLoader)
            ?: error("QQ 音乐弹窗 Builder 未定位")
        val api = cachedApi?.takeIf { it.type === type } ?: BuilderApi(type).also { cachedApi = it }
        val builder = api.constructor.newInstance(context)
        api.title.invoke(builder, if (header == null) title.toString() else "")
        // 自定义正文槽不限制高度，长列表必须自己滚动，给标题和底部按钮留出空间。
        val scroll = ScrollView(context).apply {
            addView(body, MATCH_PARENT, WRAP_CONTENT)
            val maxHeight = (context.resources.displayMetrics.heightPixels * 0.52f).toInt()
            measure(View.MeasureSpec.makeMeasureSpec(208.dp, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
            layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, measuredHeight)
        }
        api.content.invoke(builder, scroll)
        api.option.invoke(builder, false)
        negative?.let { api.negative.invoke(builder, it.first, it.second) }
        positive?.let { api.positive.invoke(builder, it.first, it.second) }
        val result = api.build.invoke(builder) as Dialog
        check(scroll.parent != null)
        return result
    }

    // 仅缓存当前宿主类的反射成员，不持有页面、监听器或弹窗实例。
    private class BuilderApi(val type: Class<*>) {
        val constructor = type.getConstructor(Context::class.java)
        val build = type.getMethod("d").also { check(Dialog::class.java.isAssignableFrom(it.returnType)) }
        val title = type.getMethod("F", String::class.java)
        val content = type.getMethod("h", View::class.java)
        val option = type.getMethod("g", Boolean::class.javaPrimitiveType)
        // 无对应按钮的弹窗不依赖可选签名，查找失败时下次仍可重试。
        val negative by lazy { button("t") }
        val positive by lazy { button("x") }

        private fun button(name: String) = type.getMethod(name, String::class.java, View.OnClickListener::class.java)
    }

    private companion object {
        @Volatile var cachedApi: BuilderApi? = null
    }

    private fun fallback(): Dialog {
        val theme = android.R.style.Theme_Material_Light_Dialog_Alert
        val result = android.app.AlertDialog.Builder(context, theme)
            .setTitle(if (header == null) title else null)
            .setView(ScrollView(context).apply { addView(body) })
            .setNegativeButton(negative?.first, null)
            .setPositiveButton(positive?.first, null)
            .create()
        result.setOnShowListener {
            negative?.let { result.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setOnClickListener(it.second) }
            positive?.let { result.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(it.second) }
        }
        return result
    }

    fun show() = dialog.show()
    fun dismiss() = dialog.dismiss()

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
            setPadding(2.dp, 6.dp, 2.dp, 10.dp)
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
                intArrayOf(accent, 0xff999999.toInt()),
            )
            minHeight = 48.dp
            setPadding(8.dp, 6.dp, 8.dp, 6.dp)
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.5f
            isChecked = checked
            setOnCheckedChangeListener { _, value -> if (enabled) changed(value) }
        }
        body.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            marginStart = 0
            marginEnd = 0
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
        val listener = View.OnClickListener {
            if (close) dismiss()
            click?.invoke(it)
        }
        // 原生操作栏只有两个按钮，复制全部、跟随主题放在正文末尾。
        when {
            primary -> positive = text.toString() to listener
            negative == null -> negative = text.toString() to listener
            else -> content(control(text, true).apply { setOnClickListener(listener) })
        }
    }
}
