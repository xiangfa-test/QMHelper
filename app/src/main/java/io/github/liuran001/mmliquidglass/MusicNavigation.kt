package io.github.liuran001.mmliquidglass

import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.R
import kotlin.math.roundToInt

/** Binds the native QQ Music tabs to the glass renderer. */
@RequiresApi(Build.VERSION_CODES.S)
internal object MusicNavigation {
    fun refresh(row: ViewGroup) {
        if (!row.isAttachedToWindow || row.width == 0) return
        (row.getTag(R.id.qm_glass_navigation_binding) as? NavigationBinding)?.let {
            it.syncNavigation()
            return
        }
        val dock = row.parent as? ViewGroup ?: return
        val pages = findBackdrop(dock, row) ?: return
        row.setTag(R.id.qm_glass_navigation_binding, NavigationBinding(row, dock, pages))
    }

    private fun findBackdrop(dock: ViewGroup, row: ViewGroup): ViewGroup? {
        var branch: View = dock
        repeat(5) {
            val parent = branch.parent as? ViewGroup ?: return null
            for (index in parent.indexOfChild(branch) - 1 downTo 0) {
                val sibling = parent.getChildAt(index)
                if (sibling is ViewGroup && sibling.isShown &&
                    sibling.width >= row.width / 2 && sibling.height > 2 * row.height
                ) return sibling
            }
            branch = parent
        }
        return null
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private class NavigationBinding(
    private val row: ViewGroup,
    private val dock: ViewGroup,
    pages: ViewGroup,
) : View.OnAttachStateChangeListener {
    private val density = row.resources.displayMetrics.density
    private val stack = DesktopPageStack(pages)
    private val host = LiquidGlassHostLayout(row.context, pages, row)
    private val glass = LiquidGlassPanel(row.context, pages, density, host.isDarkMode)
    private val droplet = DropletPanel(row.context, pages, row, density, host.isDarkMode)
    private val drag = DropletDragController(droplet, row, density, host.isDarkMode)
    private val miniPlayer = MusicMinibarGlass(dock, pages, density, host.isDarkMode)
    private val navigation: View
    private var navigationVisible = true
    private var selectedIndex = -1
    private var observer: ViewTreeObserver? = null
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        miniPlayer.sync()
        syncNavigation()
    }

    init {
        drag.setPill(glass)
        drag.setHost(host)
        droplet.setPill(glass)
        host.setDragHandler(drag)
        host.clipChildren = false
        host.clipToPadding = false
        host.setGlassTuner(object : LiquidGlassHostLayout.GlassTuner {
            override fun onSize(width: Int, height: Int, radius: Float) = glass.invalidate()

            override fun onTheme(dark: Boolean) {
                glass.setTheme(dark)
                droplet.setTheme(dark)
                miniPlayer.setTheme(dark)
            }

            override fun isCompanionVisible() = miniPlayer.isShown
        })
        navigation = installNavigation()
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncNavigation() }
        dock.addOnAttachStateChangeListener(this)
        if (dock.isAttachedToWindow) startObserving()
    }

    private fun installNavigation(): View {
        val slot = newSlot()
        val availableWidth = row.width
        val height = row.height
        val lift = (4 * density).roundToInt()
        val original = row.layoutParams
        if (original.height == ViewGroup.LayoutParams.WRAP_CONTENT) original.height = height
        if (original is ViewGroup.MarginLayoutParams) original.topMargin += lift
        val position = dock.indexOfChild(row)
        slot.id = row.id
        dock.removeViewAt(position)
        dock.addView(slot, position, original)

        val count = TabBarBridge.tabCount(row).coerceAtLeast(1)
        val width = minOf(availableWidth - (20 * density).roundToInt(), ((count * 86 + 16) * density).roundToInt())
            .coerceAtLeast(1)
        slot.addView(host, FrameLayout.LayoutParams(width, height.coerceAtLeast(1), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        host.addView(glass, FrameLayout.LayoutParams(-1, -1))
        row.background = null
        host.addView(row, FrameLayout.LayoutParams(-1, -1))
        host.addView(droplet, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT))
        droplet.visibility = View.INVISIBLE

        val frame = dock.parent as? FrameLayout ?: return slot
        if (!dock.isMusicBottomDock() || frame.getTag(R.id.qm_glass_dock_inset) != null ||
            frame.layoutParams !is ViewGroup.MarginLayoutParams
        ) return slot

        // Reserve mini-player lift and leave room for the pressed lens outside the native clip.
        val bleed = (16 * density).roundToInt()
        frame.setPadding(frame.paddingLeft, frame.paddingTop, frame.paddingRight,
            frame.paddingBottom + lift + (8 * density).roundToInt())
        frame.clipChildren = false
        frame.clipToPadding = false
        val floating = newSlot()
        val bounds = FrameLayout.LayoutParams(width + 2 * bleed, height + 2 * bleed, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        bounds.bottomMargin = -lift - bleed
        slot.removeView(host)
        frame.addView(floating, bounds)
        floating.addView(host, FrameLayout.LayoutParams(width, height, Gravity.CENTER))
        frame.setTag(R.id.qm_glass_dock_inset, true)
        return floating
    }

    private fun newSlot() = FrameLayout(row.context).apply {
        clipChildren = false
        clipToPadding = false
    }

    override fun onViewAttachedToWindow(view: View) = startObserving()

    override fun onViewDetachedFromWindow(view: View) {
        observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(layoutListener)
        observer = null
        navigation.animate().cancel()
        host.detach()
    }

    private fun startObserving() {
        if (observer?.isAlive == true) return
        observer = dock.viewTreeObserver.also { it.addOnGlobalLayoutListener(layoutListener) }
        navigationVisible = stack.isDesktopOnTop()
        updateInteraction(navigationVisible)
        navigation.alpha = 1f
        navigation.translationY = 0f
        navigation.visibility = if (navigationVisible) View.VISIBLE else View.INVISIBLE
        miniPlayer.sync()
        host.attach()
        row.post { syncNavigation() }
    }

    private fun updateInteraction(enabled: Boolean) {
        host.setNavigationInteractive(enabled)
        navigation.importantForAccessibility = if (enabled) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun animateNavigation(show: Boolean) {
        if (navigationVisible == show) return
        navigationVisible = show
        updateInteraction(show)
        val offset = 24 * density
        val animation = navigation.animate()
        animation.cancel()
        if (show && navigation.visibility != View.VISIBLE) {
            navigation.alpha = 0f
            navigation.translationY = offset
            navigation.visibility = View.VISIBLE
        }
        animation.alpha(if (show) 1f else 0f)
            .translationY(if (show) 0f else offset)
            .setDuration(PAGE_TRANSITION_MS)
            .setInterpolator(PAGE_TRANSITION)
            .withEndAction { if (!navigationVisible) navigation.visibility = View.INVISIBLE }
            .start()
    }

    fun syncNavigation() {
        if (observer?.isAlive != true) return
        val show = stack.isDesktopOnTop()
        animateNavigation(show)
        if (!show || host.height == 0) return
        val selected = TabBarBridge.selectedIndex(row).takeIf { it >= 0 } ?: selectedIndex.coerceAtLeast(0)
        val tab = TabBarBridge.tabAt(row, selected) ?: return
        if (tab.width == 0) return

        row.translationY = (host.height - row.height) * 0.5f - row.top
        val inset = (4 * density).roundToInt()
        val width = (tab.width - 2 * inset).coerceAtLeast(1)
        val height = (host.height - 2 * inset).coerceAtLeast(1)
        val params = droplet.layoutParams
        val resized = params.width != width || params.height != height
        if (resized) {
            params.width = width
            params.height = height
            droplet.layoutParams = params
        }
        droplet.translationY = (host.height - height) * 0.5f
        if (resized && selected == selectedIndex) drag.animateToIndex(selected, true)
        droplet.visibility = View.VISIBLE
        drag.animateToIndex(selected, selectedIndex < 0)
        selectedIndex = selected
    }

    private companion object {
        const val PAGE_TRANSITION_MS = 200L
        val PAGE_TRANSITION = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    }
}

internal fun View.isMusicBottomDock() = javaClass.name.endsWith(".ClipBottomConstraintLayout")
