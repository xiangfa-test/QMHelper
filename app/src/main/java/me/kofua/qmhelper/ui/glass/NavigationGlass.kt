package me.kofua.qmhelper.ui.glass

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresApi
import me.kofua.qmhelper.utils.Log
import kotlin.math.roundToInt

/**
 * Draws a shared glass surface behind the mini player and the native tabs. The native view keeps its layout, click handlers,
 * accessibility nodes and badges. The backdrop is a clipped recording of the page sibling.
 * The RenderNode effect stack follows the approach described by WeChat-LiquidGlass.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class NavigationGlass(private val bar: ViewGroup) : Drawable(), View.OnAttachStateChangeListener {
    private val surface = (bar.parent as? ViewGroup)?.takeIf {
        it.javaClass.name == "com.tencent.qqmusic.ui.minibar.ClipBottomConstraintLayout"
    } ?: bar
    val includesMiniPlayer: Boolean get() = surface !== bar

    private val density = bar.resources.displayMetrics.density
    private val padding = (14f * density).roundToInt()
    private val glass = RectF()
    private val shape = Path()
    private val selection = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }

    private val backdrop = RenderNode("QMHelperNavigationGlass")
    private val blur = RenderEffect.createBlurEffect(
        5f * density, 5f * density,
        RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply {
            setSaturation(1.26f)
        })),
        Shader.TileMode.CLAMP,
    )
    private val surfaceLocation = IntArray(2)
    private val pageLocation = IntArray(2)
    private var clipRadius = 0f
    private var useDarkColors = false
    private var captureQueued = false
    private var captureFailed = false
    private var lastCapture = 0L
    private var sampleLogged = false
    private var selectionCenter = Float.NaN
    private var selectionTarget = Float.NaN
    private var selectionWidth = 0f
    private var selectionAnimation: ValueAnimator? = null
    private var observer: ViewTreeObserver? = null
    private var initialFrames = 0
    private val initialSelection = object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            updateSelection(animate = false)
            // Once settled, tab changes are driven by the host refresh hook.
            if (!selectionTarget.isNaN() || ++initialFrames >= 12) {
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            }
            return true
        }
    }

    private val capture = Runnable {
        captureQueued = false
        captureBackdrop()
    }
    private val onScroll = ViewTreeObserver.OnScrollChangedListener { scheduleCapture() }
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener {
        updateHostBackgrounds()
        updateSelection(animate = false)
        scheduleCapture()
    }
    private val onFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused) scheduleCapture() else {
            bar.removeCallbacks(capture)
            captureQueued = false
            cancelSelectionAnimation()
        }
    }

    fun bind() {
        bar.addOnAttachStateChangeListener(this)
        onHostRefresh()
        if (bar.isAttachedToWindow) onViewAttachedToWindow(bar)
    }

    fun onHostRefresh() {
        updateHostBackgrounds()
        val text = tabLabel(bar, 3)
        useDarkColors = if (text != null) {
            Color.luminance(text.currentTextColor) > 0.42f
        } else {
            (bar.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        updateRim()
        updateSelection(animate = true)
        scheduleCapture()
        invalidateSelf()
    }

    private fun updateHostBackgrounds() {
        setBackgroundKeepingPadding(surface, this)
        if (!includesMiniPlayer) return
        setBackgroundKeepingPadding(bar, null)
        // The full dock skin is a purely decorative rounded layout containing one image.
        for (i in 0 until surface.childCount) {
            val child = surface.getChildAt(i) as? ViewGroup ?: continue
            val inner = child.getChildAt(0) as? ViewGroup
            if (child.javaClass.name == "com.tencent.qqmusic.ui.RoundedConstraintLayout" &&
                child.childCount == 1 && !child.isClickable &&
                inner != null && inner.childCount == 1 && !inner.isClickable &&
                inner.getChildAt(0) is ImageView && !inner.getChildAt(0).isClickable
            ) {
                child.alpha = 0f
            }
            if (child is FrameLayout) {
                val miniPlayer = child.getChildAt(0) as? ViewGroup ?: continue
                if (miniPlayer.javaClass.name != "com.tencent.qqmusic.ui.minibar.music.view.MinibarRootLayout") continue
                // This root's full-width first image is the mini player's background, ahead of its controls.
                val background = miniPlayer.getChildAt(0) as? ImageView ?: continue
                if (!background.isClickable && background.width >= surface.width * 0.9f) background.alpha = 0f
            }
        }
    }

    private fun setBackgroundKeepingPadding(view: View, drawable: Drawable?) {
        if (view.background === drawable) return
        val start = view.paddingStart
        val top = view.paddingTop
        val end = view.paddingEnd
        val bottom = view.paddingBottom
        view.background = drawable
        view.setPaddingRelative(start, top, end, bottom)
    }

    override fun onViewAttachedToWindow(view: View) {
        if (observer != null) return
        observer = bar.viewTreeObserver.also {
            it.addOnScrollChangedListener(onScroll)
            it.addOnGlobalLayoutListener(onLayout)
            it.addOnWindowFocusChangeListener(onFocus)
            if (selectionTarget.isNaN()) {
                initialFrames = 0
                it.addOnPreDrawListener(initialSelection)
            }
        }
        scheduleCapture()
    }

    override fun onViewDetachedFromWindow(view: View) {
        observer?.takeIf { it.isAlive }?.let {
            it.removeOnScrollChangedListener(onScroll)
            it.removeOnGlobalLayoutListener(onLayout)
            it.removeOnWindowFocusChangeListener(onFocus)
            it.removeOnPreDrawListener(initialSelection)
        }
        observer = null
        bar.removeCallbacks(capture)
        captureQueued = false
        cancelSelectionAnimation()
        backdrop.discardDisplayList()
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val insetX = (if (includesMiniPlayer) 6f else 10f) * density
        val insetY = 2f * density
        glass.set(bounds.left + insetX, bounds.top + insetY, bounds.right - insetX, bounds.bottom - insetY)
        shape.reset()
        if (glass.isEmpty) return
        clipRadius = if (includesMiniPlayer) minOf(19f * density, glass.height() / 2f) else glass.height() / 2f
        shape.addRoundRect(glass, clipRadius, clipRadius, Path.Direction.CW)
        updateRim()
        updateSelection(animate = false)
        backdrop.discardDisplayList()
        val left = glass.left.roundToInt() - padding
        val top = glass.top.roundToInt() - padding
        backdrop.setPosition(left, top, glass.right.roundToInt() + padding, glass.bottom.roundToInt() + padding)
        backdrop.setRenderEffect(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { LiquidLens.create(blur, glass.width(), glass.height(), clipRadius, padding, density) }.getOrDefault(blur)
        } else blur)
        scheduleCapture()
    }

    private fun updateRim() {
        if (glass.isEmpty) return
        rim.shader = LinearGradient(
            glass.left, glass.top, glass.right, glass.bottom,
            if (useDarkColors) 0x8CE0FFF9.toInt() else Color.WHITE,
            if (useDarkColors) 0x36486D74 else 0x627A9AAB,
            Shader.TileMode.CLAMP,
        )
    }

    private fun updateSelection(animate: Boolean) {
        if (glass.isEmpty) return
        val tabs = (0 until bar.childCount).asSequence().map(bar::getChildAt)
            .filter { it.visibility == View.VISIBLE && it.width > 0 }
        val firstDraw = selectionTarget.isNaN()
        val tab = tabs.firstOrNull { it.isSelected }
            // The initial selection can be published through the host's accessibility delegate.
            ?: (if (firstDraw || animate) tabs.firstOrNull(::accessibilitySelected) else null)
            ?: (if (firstDraw) tabs.firstOrNull() else null)
            ?: return
        val center = (tab.left + tab.right) * 0.5f + if (includesMiniPlayer) bar.left else 0
        val width = minOf(142f * density, tab.width * 0.78f)
        if (center == selectionTarget && width == selectionWidth) return
        selectionWidth = width
        selectionTarget = center
        selectionAnimation?.cancel()
        if (!animate || selectionCenter.isNaN() || !bar.hasWindowFocus()) {
            selectionCenter = center
            invalidateSelf()
            return
        }
        selectionAnimation = ValueAnimator.ofFloat(selectionCenter, center).apply {
            duration = 195L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                selectionCenter = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    @Suppress("DEPRECATION")
    private fun accessibilitySelected(tab: View): Boolean {
        val node = tab.createAccessibilityNodeInfo() ?: return false
        return try {
            node.isSelected
        } finally {
            node.recycle()
        }
    }

    private fun cancelSelectionAnimation() {
        selectionAnimation?.cancel()
        selectionAnimation = null
        selectionCenter = selectionTarget
        invalidateSelf()
    }

    private fun tabLabel(view: View, depth: Int): TextView? {
        if (view is TextView && view.isShown && view.text.isNotEmpty()) return view
        if (view !is ViewGroup || depth <= 0) return null
        for (i in 0 until view.childCount) {
            tabLabel(view.getChildAt(i), depth - 1)?.let { return it }
        }
        return null
    }

    private fun canCapture(): Boolean = !captureFailed && !glass.isEmpty && bar.isAttachedToWindow &&
        bar.isShown && bar.hasWindowFocus() && bar.isHardwareAccelerated

    private fun scheduleCapture() {
        if (captureQueued || !canCapture()) return
        captureQueued = true
        val delay = (80L - (SystemClock.uptimeMillis() - lastCapture)).coerceAtLeast(0)
        bar.postDelayed(capture, delay)
    }

    private fun captureBackdrop() {
        if (!canCapture()) return
        updateSelection(animate = false)
        lastCapture = SystemClock.uptimeMillis()
        surface.getLocationInWindow(surfaceLocation)
        val page = findPageBehindBar() ?: return
        val sampleTop = (surfaceLocation[1] + backdrop.top - pageLocation[1])
            .coerceIn(0, (page.height - backdrop.height).coerceAtLeast(0))
        runCatching {
            val target = backdrop.beginRecording()
            try {
                target.translate((pageLocation[0] - surfaceLocation[0] - backdrop.left).toFloat(), -sampleTop.toFloat())
                page.draw(target)
            } finally {
                backdrop.endRecording()
            }
            if (!sampleLogged) {
                sampleLogged = true
                Log.done("液态玻璃：已采样页面背景")
            }
        }.onFailure {
            captureFailed = true
            backdrop.discardDisplayList()
            Log.w("液态玻璃：页面背景绘制失败，改用半透明底色")
        }
        invalidateSelf()
    }

    /** A preceding sibling cannot contain the bar, so recording it cannot recurse. */
    private fun findPageBehindBar(): View? {
        var branch: View = surface
        repeat(5) {
            val parent = branch.parent as? ViewGroup ?: return null
            for (i in parent.indexOfChild(branch) - 1 downTo 0) {
                val candidate = parent.getChildAt(i)
                if (!candidate.isShown || candidate.width < bar.width / 2 || candidate.height < 2 * bar.height) continue
                candidate.getLocationInWindow(pageLocation)
                val gap = surfaceLocation[1] - (pageLocation[1] + candidate.height)
                if (pageLocation[1] < surfaceLocation[1] && gap <= 2 * bar.height) return candidate
            }
            branch = parent
        }
        return null
    }

    override fun draw(canvas: Canvas) {
        if (glass.isEmpty) return
        val save = canvas.save()
        canvas.clipPath(shape)
        val sampled = canvas.isHardwareAccelerated && backdrop.hasDisplayList()
        if (sampled) canvas.drawRenderNode(backdrop)
        paint.color = if (useDarkColors) {
            if (sampled) 0xAF15242A.toInt() else 0xF2212F36.toInt()
        } else {
            if (sampled) 0xA6F0F9FC.toInt() else 0xF2EFF8FB.toInt()
        }
        canvas.drawRoundRect(glass, clipRadius, clipRadius, paint)
        if (!selectionCenter.isNaN()) {
            val inset = 3.5f * density
            val tabTop = if (includesMiniPlayer) maxOf(glass.top, bar.top.toFloat()) else glass.top
            selection.set(
                selectionCenter - selectionWidth / 2f, tabTop + inset,
                selectionCenter + selectionWidth / 2f, glass.bottom - inset,
            )
            paint.color = if (useDarkColors) 0x487ED8D0 else 0x32649BA7
            canvas.drawRoundRect(selection, selection.height() / 2f, selection.height() / 2f, paint)
        }
        canvas.restoreToCount(save)
        canvas.drawRoundRect(glass, clipRadius, clipRadius, rim)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Drawable")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Pixels near the rounded rim sample inward along its normal. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object LiquidLens {
    fun create(
        input: RenderEffect, width: Float, height: Float, radius: Float, padding: Int, density: Float,
    ): RenderEffect {
        val shader = RuntimeShader(
            """
            uniform shader backdrop;
            uniform float2 size;
            uniform float inset;
            uniform float bend;
            uniform float radius;
            half4 main(float2 p) {
                float2 q = p - float2(inset) - size * 0.5;
                float2 core = max(size * 0.5 - float2(radius), float2(0.0));
                float2 normal = q - clamp(q, -core, core);
                float distanceFromAxis = max(length(normal), 0.01);
                float edge = smoothstep(radius * 0.53, radius, distanceFromAxis);
                return backdrop.eval(p - normal / distanceFromAxis * edge * edge * bend);
            }
            """.trimIndent()
        )
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("inset", padding.toFloat())
        shader.setFloatUniform("bend", 7f * density)
        shader.setFloatUniform("radius", radius)
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "backdrop"), input)
    }
}
