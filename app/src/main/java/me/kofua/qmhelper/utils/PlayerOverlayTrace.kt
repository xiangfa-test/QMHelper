package me.kofua.qmhelper.utils

import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.TARGET_PACKAGE
import java.lang.ref.WeakReference

/** 只在用户开启详细日志后观察播放页入场。不要读取文案、图片、播放数据或链接。 */
internal object PlayerOverlayTrace {
    private var current = WeakReference<View>(null)

    fun onResume(activity: Activity) {
        val session = ModuleDiagnostics.sessionId()
        if (session == 0L || activity.javaClass.name != "$TARGET_PACKAGE.business.playernew.view.NewPlayerActivity") return
        val root = activity.window.decorView
        if (current.get() === root) return
        current = WeakReference(root)
        val start = SystemClock.uptimeMillis()
        var previous = emptyMap<Int, String>()
        root.post(object : Runnable {
            override fun run() {
                if (current.get() !== root) return
                val elapsed = SystemClock.uptimeMillis() - start
                if (session != ModuleDiagnostics.sessionId() || !root.isAttachedToWindow ||
                    activity.isFinishing || activity.isDestroyed || elapsed > 12_000) {
                    current.clear()
                    return
                }
                if (root.width > 0 && root.height > 0 && root.isShown) {
                    val visible = snapshot(root)
                    val added = visible.filterKeys { it !in previous }.values
                    val removed = previous.filterKeys { it !in visible }.values
                    if (added.isNotEmpty() || removed.isNotEmpty()) {
                        ModuleDiagnostics.event("playerOverlay", "t=${elapsed}ms added=$added removed=$removed")
                    }
                    previous = visible
                }
                root.postDelayed(this, 300)
            }
        })
    }

    private fun snapshot(root: View): Map<Int, String> {
        val result = mutableMapOf<Int, String>()
        val minWidth = root.width / 2
        val minHeight = root.height / 4
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f || result.size >= 60) return
            if (view.width >= minWidth && view.height >= minHeight &&
                (view !is ViewGroup || view.isClickable || view.background != null || view.childCount == 0)) {
                val parent = view.parent as? View
                result[System.identityHashCode(view)] = "${view.javaClass.simpleName}#${view.id.toString(16)}" +
                    "@${parent?.id?.toString(16)} ${view.width}x${view.height}"
            }
            if (view is ViewGroup) {
                for (i in view.childCount - 1 downTo 0) visit(view.getChildAt(i))
            }
        }
        visit(root)
        return result
    }
}
