package me.kofua.qmhelper.setting

import android.content.SharedPreferences
import android.view.View
import androidx.annotation.StringRes
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.qmPackage
import me.kofua.qmhelper.utils.*

typealias IsSwitchOn = () -> Boolean
typealias OnSwitchChanged = (enabled: Boolean) -> Unit

/** 一条设置项的纯数据规格，需要宿主对象时再显式转换。 */
class Setting {
    enum class Type(val key: Int) {
        SWITCH(0), BUTTON_WITHOUT_ARROW(1), BUTTON_WITH_ARROW(2), CATEGORY(3), DIVIDER(6)
    }

    companion object {
        const val TITLE_DIVIDER = "blank space"

        fun get(build: Setting.() -> Unit): Setting = Setting().apply(build)

        fun switch(
            title: String,
            summary: String? = null,
            isSwitchOn: IsSwitchOn? = null,
            onSwitchChanged: OnSwitchChanged? = null
        ) = get {
            this.type = Type.SWITCH
            this.title = title
            this.summary = summary
            this.isSwitchOn = isSwitchOn
            this.onSwitchChanged = onSwitchChanged
        }

        fun switch(
            @StringRes title: Int,
            @StringRes summary: Int? = null,
            isSwitchOn: IsSwitchOn? = null,
            onSwitchChanged: OnSwitchChanged? = null
        ) = switch(string(title), summary?.let { string(it) }, isSwitchOn, onSwitchChanged)

        fun switch(
            key: String,
            title: String,
            summary: String? = null,
            defValue: Boolean = false,
            prefs: SharedPreferences = sPrefs,
            afterChange: OnSwitchChanged? = null,
        ) = switch(
            title,
            summary,
            { prefs.getBoolean(key, defValue) },
        ) {
            prefs.edit { putBoolean(key, it) }
            if (me.kofua.qmhelper.utils.ModuleDiagnostics.isRecording()) {
                me.kofua.qmhelper.utils.ModuleDiagnostics.event("setting", "$key=$it")
            }
            afterChange?.invoke(it)
        }

        fun switch(
            key: String,
            @StringRes title: Int,
            @StringRes summary: Int? = null,
            defValue: Boolean = false,
            prefs: SharedPreferences = sPrefs,
            afterChange: OnSwitchChanged? = null,
        ) = switch(key, string(title), summary?.let { string(it) }, defValue, prefs, afterChange)

        fun button(
            title: String,
            summary: String? = null,
            rightDesc: String? = null,
            arrow: Boolean = true,
            clickListener: View.OnClickListener? = null
        ) = get {
            this.type = if (arrow) Type.BUTTON_WITH_ARROW else Type.BUTTON_WITHOUT_ARROW
            this.title = title
            this.summary = summary
            this.rightDesc = rightDesc
            this.clickListener = clickListener
        }

        fun button(
            @StringRes title: Int,
            @StringRes summary: Int? = null,
            @StringRes rightDesc: Int? = null,
            arrow: Boolean = true,
            clickListener: View.OnClickListener? = null
        ) = button(
            string(title),
            summary?.let { string(it) },
            rightDesc?.let { string(it) },
            arrow,
            clickListener
        )

        fun category(title: String) = get {
            this.type = Type.CATEGORY
            this.title = title
        }

        fun category(@StringRes title: Int) = category(string(title))

        fun divider() = get {
            this.type = Type.DIVIDER
            this.title = TITLE_DIVIDER
        }
    }

    var type: Type = Type.SWITCH
    var title: String? = null
    var rightDesc: String? = null
    var summary: String? = null
    var isSwitchOn: IsSwitchOn? = null
    var onSwitchChanged: OnSwitchChanged? = null
    var clickListener: View.OnClickListener? = null
    var longClickListener: View.OnLongClickListener? = null
    private var supported = true
    internal var confirmEnable: ((() -> Unit) -> Unit)? = null
    internal var refreshSwitch: (() -> Unit)? = null

    internal fun forceOnWhen(controller: Setting) = apply {
        disabledBy = controller
        val saved = isSwitchOn
        isSwitchOn = { controller.isSwitchOn?.invoke() == true || saved?.invoke() == true }
    }

    internal var disabledBy: Setting? = null
    internal var refreshDependents: (() -> Unit)? = null
    val enabled: Boolean
        get() = supported && disabledBy?.isSwitchOn?.invoke() != true

    internal fun changeSwitch(checked: Boolean) {
        if (!enabled || (refreshDependents != null && isSwitchOn?.invoke() == checked)) return
        if (checked) confirmEnable?.let { ask ->
            // Roll back the tentative native toggle even if the dialog is dismissed via Back.
            refreshSwitch?.invoke()
            ask {
                if (enabled && isSwitchOn?.invoke() != true) {
                    onSwitchChanged?.invoke(true)
                    refreshSwitch?.invoke()
                    refreshDependents?.invoke()
                }
            }
            return
        }
        onSwitchChanged?.invoke(checked)
        refreshDependents?.invoke()
    }

    fun requiresHost(supported: Boolean): Setting = apply {
        if (!supported && this.supported) {
            this.supported = false
            val reason = string(R.string.prefs_hook_unavailable)
            summary = listOfNotNull(summary?.takeIf(String::isNotBlank), reason).joinToString("\n")
        }
    }

    /** 通过 Builder 公开方法构造宿主 Setting 条目；SWITCH 由原生页单独走代理。 */
    internal fun toHostEntry(
        settingClass: Class<*>, factory: me.kofua.qmhelper.data.Method,
    ): Any? = runCatchingOrNull {
        val builder = settingClass.callStaticMethodOrNull(factory, currentContext) ?: return null
        val hostType = hostTypeValue(settingClass, type.key) ?: return null
        builder.callMethod("type", hostType)
        builder.callMethod("title", title ?: "")
        rightDesc?.let { runCatching { builder.callMethod("subRightDesc", it) } }
        clickListener?.let { runCatching { builder.callMethod("click", it) } }
        builder.callMethod("build")
    }

    /** 优先按名字解析宿主 Setting 类型常量，取不到时退回旧版数字编号。 */
    private fun hostTypeValue(settingClass: Class<*>, fallback: Int): Int? {
        val names = when (type) {
            Type.SWITCH -> listOf("TYPE_SWITCH")
            Type.BUTTON_WITHOUT_ARROW -> listOf("TYPE_BUTTON_WITHOUT_ARROW")
            Type.BUTTON_WITH_ARROW -> listOf("TYPE_BUTTON_WITH_ARROW")
            Type.CATEGORY -> listOf("TYPE_SECTION", "TYPE_GRUOP_BLANK_HEADER", "TYPE_GROUP_BLANK_HEADER")
            Type.DIVIDER -> listOf("TYPE_BLANK")
        }
        for (name in names) {
            val v = settingClass.getStaticObjectFieldOrNull(name) as? Int
            if (v != null) return v
        }
        return fallback
    }

    /** 显式传入 context，避免原生设置项依赖全局上下文。 */
    fun toHostSetting(context: android.content.Context): Any? = try {
        val settingClass = qmPackage.settingClass ?: return null
        val builder = settingClass
            .callStaticMethodOrNull(hookInfo.setting.with, context) ?: return null
        val hostType = hostTypeValue(settingClass, type.key) ?: return null
        builder.callMethod("type", hostType)
        builder.callMethod("title", title ?: "")
        // 旧版 Setting.Builder 暴露 setEnable，新版有的宿主移除了这个方法。
        // 禁用状态仍由 SettingsRowsHook 在绑定原生行时渲染，因此这里不能让可选
        // 的 Builder 方法缺失导致整页构建失败并回退到模块 Dialog。
        if (!enabled && disabledBy == null) {
            val disabled = builder.callMethodOrNull("setEnable", false)
            if (disabled == null && ModuleDiagnostics.isRecording()) {
                ModuleDiagnostics.event("settingBuilder", "setEnable unavailable: ${title.orEmpty()}")
            }
        }
        summary?.takeIf { it.isNotBlank() }?.let {
            builder.callMethodOrNull("bottomTitle", it)
        }
        rightDesc?.let { runCatching { builder.callMethod("subRightDesc", it) } }
        if (type == Type.SWITCH) {
            // 原生页的开关：挂宿主 SettingView$d 代理（读/写 sPrefs）
            val on = isSwitchOn
            val changed = onSwitchChanged
            if (on != null && changed != null) {
                NativeSettingsPage.switchListenerProxy(
                    builder,
                    { runCatching { on() }.getOrDefault(false) },
                    { changeSwitch(it) }
                )?.let { listener ->
                    runCatching { builder.callMethod("switcher", listener) }
                }
            }
        }
        clickListener?.let { listener ->
            builder.callMethod("click", if (enabled) listener else View.OnClickListener {})
        }
        if (enabled || disabledBy != null) longClickListener?.let { listener ->
            builder.callMethod("longClick", View.OnLongClickListener { enabled && listener.onLongClick(it) })
        }
        builder.callMethod("build")
    } catch (t: Throwable) {
        ModuleDiagnostics.event("settingBuilder", "failed=${title.orEmpty()} ${t.javaClass.simpleName}: ${t.message.orEmpty()}")
        Log.e("设置项构建失败：${title.orEmpty()}")
        Log.e(t)
        null
    }
}
