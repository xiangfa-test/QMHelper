package io.github.liuran001.mmliquidglass

import android.view.View
import android.view.ViewGroup

/** Uses the host's real stack instead of the visibility of our own overlay. */
internal class DesktopPageStack(private val stack: ViewGroup) {
    private val topMethod = if (stack.javaClass.name.endsWith(".StackLayout")) {
        runCatching { stack.javaClass.getMethod("top") }.getOrNull()
            ?.takeIf { View::class.java.isAssignableFrom(it.returnType) }
    } else null
    private var desktopPage = if (topMethod == null) null else findDesktopPage()
    private var lastTop: View? = null

    fun isDesktopOnTop(): Boolean {
        val method = topMethod ?: return true
        val top = try {
            method.invoke(stack) as? View
        } catch (_: ReflectiveOperationException) {
            return true
        } ?: return true
        if (lastTop !== top && desktopPage?.parent !== stack) desktopPage = findDesktopPage()
        lastTop = top
        return desktopPage?.parent !== stack || top === desktopPage
    }

    private fun findDesktopPage(): View? {
        for (index in 0 until stack.childCount) {
            val child = stack.getChildAt(index)
            if (hasDesktopPager(child)) return child
        }
        return null
    }

    private fun hasDesktopPager(view: View): Boolean {
        if (view.javaClass.name.endsWith(".MainDeskViewPager")) return true
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (hasDesktopPager(view.getChildAt(index))) return true
            }
        }
        return false
    }
}
