package io.github.liuran001.mmliquidglass

import android.graphics.Outline
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** Adds the glass surface beneath the native mini-player controls. */
@RequiresApi(Build.VERSION_CODES.S)
internal class MusicMinibarGlass(
    private val dock: ViewGroup,
    private val pages: ViewGroup,
    private val density: Float,
    private var dark: Boolean,
) {
    private val supportedDock = dock.isMusicBottomDock()
    private var glass: LiquidGlassPanel? = null
    private var progressView: View? = null
    private var progressSize = 0
    private val glassPosition = IntArray(2)
    private val artworkPosition = IntArray(2)

    val isShown: Boolean get() = glass?.isShown == true

    fun setTheme(night: Boolean) {
        dark = night
        glass?.setTheme(night)
    }

    fun sync() {
        if (!supportedDock) return
        var container: FrameLayout? = null
        var miniPlayer: ViewGroup? = null
        var background: View? = null

        for (index in 0 until dock.childCount) {
            val child = dock.getChildAt(index)
            if (child is FrameLayout) {
                for (position in 0 until child.childCount) {
                    val root = child.getChildAt(position)
                    if (root is ViewGroup && root.javaClass.name.endsWith(".MinibarRootLayout")) {
                        container = child
                        miniPlayer = root
                        break
                    }
                }
            } else if (child is ViewGroup && isSkinBackground(child)) {
                background = child
            }
        }
        val controls = miniPlayer ?: return
        val frame = container ?: return
        if (background != null && background.alpha != 0f) background.alpha = 0f
        for (index in 0 until frame.childCount) {
            val child = frame.getChildAt(index) as? ViewGroup ?: continue
            val image = child.getChildAt(0) as? ImageView ?: continue
            if (!child.isClickable && image.javaClass.name.endsWith(".MiniBarContentChangeImageView")) {
                child.alpha = 0f
            }
        }
        if (dock.background != null) dock.background = null
        if (frame.background != null) frame.background = null
        if (controls.background != null) controls.background = null
        val heroImage = controls.getChildAt(0)
        if (heroImage is ImageView && !heroImage.isClickable && heroImage.alpha != 0f &&
            heroImage.width >= dock.width * 0.9f
        ) heroImage.alpha = 0f

        val side = (12 * density).roundToInt()
        val params = controls.layoutParams as? FrameLayout.LayoutParams
        if (params != null && controls.getTag(R.id.qm_glass_minibar_inset) == null) {
            params.leftMargin += side
            params.rightMargin += side
            params.bottomMargin += (3 * density).roundToInt()
            controls.setTag(R.id.qm_glass_minibar_inset, true)
            controls.layoutParams = params
        }

        val surface = glass ?: LiquidGlassPanel(controls.context, pages, density, dark, MINI_CORNER_RADIUS_DP)
            .also { panel ->
                panel.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                panel.translationZ = -density
                glass = panel
            }
        if (surface.parent !== frame) {
            (surface.parent as? ViewGroup)?.removeView(surface)
            frame.addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.TOP).apply {
                setMargins(side, 0, side, (6 * density).roundToInt())
            })
        }
        if (surface.height > 0) {
            surface.getLocationInWindow(glassPosition)
            roundArtwork(controls, glassPosition[1] + surface.height * 0.5f)
        }
    }

    private fun isSkinBackground(group: ViewGroup): Boolean {
        if (!group.javaClass.name.endsWith(".RoundedConstraintLayout") ||
            group.isClickable || group.childCount != 1
        ) return false
        val inner = group.getChildAt(0) as? ViewGroup ?: return false
        val image = inner.getChildAt(0)
        return !inner.isClickable && inner.childCount == 1 && image is ImageView && !image.isClickable
    }

    private fun roundArtwork(group: ViewGroup, centerY: Float) {
        for (index in 0 until group.childCount) {
            val progress = group.getChildAt(index)
            if (!progress.javaClass.name.endsWith(".MinibarRectProgressView") || progress.width <= 0) continue
            group.getLocationInWindow(artworkPosition)
            updateProgressShape(progress)
            val centerX = progress.left + progress.width / 2
            val nativeCenter = progress.top + progress.height / 2
            for (position in 0 until group.childCount) {
                val layer = group.getChildAt(position)
                if (layer !== progress && layer !is ImageView) continue
                if (abs(layer.left + layer.width / 2 - centerX) > density * 7 ||
                    abs(layer.top + layer.height / 2 - nativeCenter) > density * 12
                ) continue
                layer.translationY = centerY - artworkPosition[1] + group.scrollY - layer.top - layer.height * 0.5f
                if (layer.outlineProvider !== ARTWORK_OUTLINE) {
                    layer.outlineProvider = ARTWORK_OUTLINE
                    layer.clipToOutline = true
                    layer.scaleX = 0.86f
                    layer.scaleY = 0.86f
                }
            }
            return
        }
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child is ViewGroup) roundArtwork(child, centerY)
        }
    }

    private fun updateProgressShape(progress: View) {
        val size = minOf(progress.width, progress.height)
        if (size <= 0 || (progress === progressView && size == progressSize)) return
        progressView = progress
        progressSize = size
        try {
            progress.javaClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(progress, size * 0.5f, (3 * density).roundToInt().coerceAtLeast(1))
        } catch (_: NoSuchMethodException) {
            // A host layout without this setter retains its own progress shape.
        } catch (failure: ReflectiveOperationException) {
            LiquidGlassModule.logErr("minibar progress radius", failure)
        }
    }

    private companion object {
        const val MINI_CORNER_RADIUS_DP = 24f
        val ARTWORK_OUTLINE = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val size = minOf(view.width, view.height)
                val left = (view.width - size) / 2
                val top = (view.height - size) / 2
                outline.setOval(left, top, left + size, top + size)
            }
        }
    }
}
