package me.kofua.qmhelper.setting

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import me.kofua.qmhelper.R
import me.kofua.qmhelper.utils.GlassSelectionColorPreference
import me.kofua.qmhelper.utils.string
import java.util.Locale
import kotlin.math.roundToInt

@android.annotation.SuppressLint("ViewConstructor") // 由色盘代码传入当前颜色，不从 XML 加载。
internal class GlassColorPicker(context: Context, initialValue: String) : LinearLayout(context) {
    private val hsv = floatArrayOf(0f, 1f, 1f)
    private var updatingInput = false
    private val swatch = GradientDrawable().apply {
        cornerRadius = dp(6).toFloat()
        setStroke(dp(1), 0x80808080.toInt())
    }
    val input = EditText(context).apply {
        isSingleLine = true
        hint = "#RRGGBB"
        setText(initialValue)
    }
    private val shades = ShadePalette(context, hsv, ::publishColor)
    private val hueBar = SeekBar(context).apply {
        max = 359
        contentDescription = string(R.string.prefs_glass_color_hue)
        val rainbow = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
        ).apply { cornerRadius = dp(5).toFloat() }
        progressDrawable = LayerDrawable(arrayOf(rainbow)).apply {
            setLayerGravity(0, Gravity.FILL_HORIZONTAL or Gravity.CENTER_VERTICAL)
            setLayerHeight(0, dp(10))
        }
        progressTintList = null
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                hsv[0] = progress.toFloat()
                shades.updateHue()
                publishColor()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
    }

    init {
        orientation = VERTICAL
        setPadding(dp(24), dp(8), dp(24), 0)
        isFocusableInTouchMode = true
        addView(shades, LayoutParams(LayoutParams.MATCH_PARENT, dp(132)))
        addView(hueBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(input, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(View(context).apply { background = swatch }, LayoutParams(dp(32), dp(32)).apply {
                marginStart = dp(12)
            })
        })
        updateFromInput()
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!updatingInput) updateFromInput()
            }
        })
    }

    private fun updateFromInput() {
        val color = GlassSelectionColorPreference.argb(input.text.toString())
        swatch.setColor(color ?: Color.TRANSPARENT)
        if (color == null) return
        Color.colorToHSV(color, hsv)
        hueBar.progress = hsv[0].roundToInt().coerceAtMost(hueBar.max)
        shades.updateHue()
    }

    private fun publishColor() {
        val color = Color.HSVToColor(hsv)
        swatch.setColor(color)
        val hex = (color and 0xFFFFFF).toString(16).padStart(6, '0').uppercase(Locale.ROOT)
        val value = "#$hex"
        if (input.text.toString() == value) return
        updatingInput = true
        try {
            input.error = null
            input.setText(value)
            input.setSelection(value.length)
        } finally {
            updatingInput = false
        }
    }
}

@android.annotation.SuppressLint("ViewConstructor") // 由色盘代码传入当前颜色，不从 XML 加载。
private class ShadePalette(
    context: Context,
    private val hsv: FloatArray,
    private val onChange: () -> Unit,
) : View(context) {
    private val corner = dp(8).toFloat()
    private val ringRadius = dp(7).toFloat()
    private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        isFocusable = true
        isClickable = true
        contentDescription = string(R.string.prefs_glass_color_shades)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        shadePaint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
        updateHue()
    }

    fun updateHue() {
        if (width == 0) return
        val hue = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        huePaint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, Color.WHITE, hue, Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val right = width.toFloat()
        val bottom = height.toFloat()
        canvas.drawRoundRect(0f, 0f, right, bottom, corner, corner, huePaint)
        canvas.drawRoundRect(0f, 0f, right, bottom, corner, corner, shadePaint)
        val inset = ringRadius + dp(2)
        val x = inset + (right - 2f * inset).coerceAtLeast(0f) * hsv[1]
        val y = inset + (bottom - 2f * inset).coerceAtLeast(0f) * (1f - hsv[2])
        ringPaint.color = Color.BLACK
        ringPaint.strokeWidth = dp(3).toFloat()
        canvas.drawCircle(x, y, ringRadius, ringPaint)
        ringPaint.color = Color.WHITE
        ringPaint.strokeWidth = dp(1).toFloat()
        canvas.drawCircle(x, y, ringRadius, ringPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || height <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE -> Unit
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            else -> return true
        }
        val inset = ringRadius + dp(2)
        val saturation = (event.x - inset) / (width - 2f * inset).coerceAtLeast(1f)
        val brightness = 1f - (event.y - inset) / (height - 2f * inset).coerceAtLeast(1f)
        setShade(saturation, brightness)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> setShade(hsv[1] - 0.05f, hsv[2])
            KeyEvent.KEYCODE_DPAD_RIGHT -> setShade(hsv[1] + 0.05f, hsv[2])
            KeyEvent.KEYCODE_DPAD_UP -> setShade(hsv[1], hsv[2] + 0.05f)
            KeyEvent.KEYCODE_DPAD_DOWN -> setShade(hsv[1], hsv[2] - 0.05f)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun setShade(saturation: Float, brightness: Float) {
        hsv[1] = saturation.coerceIn(0f, 1f)
        hsv[2] = brightness.coerceIn(0f, 1f)
        invalidate()
        onChange()
    }
}

private fun View.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
