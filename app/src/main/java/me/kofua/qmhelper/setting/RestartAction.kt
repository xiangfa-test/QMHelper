package me.kofua.qmhelper.setting

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import me.kofua.qmhelper.R
import me.kofua.qmhelper.hook.MiMusicHost
import me.kofua.qmhelper.utils.*

internal object RestartAction {
    private const val TAG = "qmhelper.restart"

    fun attach(activity: Activity, fragment: Any, title: String) {
        if (activity.isDestroyed || activity.isFinishing) return
        runCatching {
            val root = fragment.callMethodOrNullAs<View>("getView")
            val label = root?.findTitle(title)
            // QQ 音乐的标题外还有一层居中的容器，外侧标题栏包含状态栏。
            val bar = label?.parent?.parent as? RelativeLayout
            if (label == null || bar == null) {
                ModuleDiagnostics.event("settingsRestart", "missing header root=" + root?.javaClass?.name)
                return
            }
            if (bar.findViewWithTag<View>(TAG) != null) return
            bar.addView(button(activity, label.currentTextColor), RelativeLayout.LayoutParams(48.dp, 48.dp).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                marginEnd = 7.dp
            })
        }.onFailure { Log.e(it) }
    }

    private fun View.findTitle(title: String): TextView? {
        if (this is TextView && text.toString() == title) return this
        if (this is ViewGroup) {
            for (i in 0 until childCount) getChildAt(i).findTitle(title)?.let { return it }
        }
        return null
    }

    fun header(activity: Activity, title: String, dark: Boolean) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(20.dp, 8.dp, 8.dp, 0)
        val color = if (dark) Color.WHITE else Color.BLACK
        addView(TextView(activity).apply {
            text = title
            textSize = 20f
            setTextColor(color)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(button(activity, color), 48.dp, 48.dp)
    }

    internal fun button(activity: Activity, color: Int) = ImageButton(activity).apply {
        tag = TAG
        contentDescription = string(R.string.reboot_host)
        val icon = checkNotNull(HookEnv.moduleResources).getDrawable(R.drawable.ic_restart_host, null).mutate()
        icon.setTint(color)
        setImageDrawable(icon)
        val attrs = activity.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
        background = attrs.getDrawable(0)
        attrs.recycle()
        setPadding(12.dp, 12.dp, 12.dp, 12.dp)
        setOnClickListener {
            val lite = activity.packageName == MiMusicHost.PACKAGE
            if (lite && !MiMusicHost.canShowSettings()) return@setOnClickListener
            activity.showMessageDialog(
                title = string(R.string.tips_title),
                message = string(if (lite) R.string.confirm_restart_mi_music else R.string.confirm_restart_host),
                posText = string(R.string.reboot_host),
                negText = activity.getString(android.R.string.cancel),
            ) { if (!lite || MiMusicHost.canShowSettings()) SettingPack.restartApplication(activity) }
        }
    }
}
