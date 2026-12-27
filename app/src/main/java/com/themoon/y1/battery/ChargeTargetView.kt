package com.themoon.y1.battery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import com.themoon.y1.ThemeManager
import kotlin.math.roundToInt

/**
 * Settings → Battery → Charge Target: a slider from [ChargeTarget.MIN] to [ChargeTarget.MAX] C (the wheel moves it one
 * degree a step), the value, and a warning about what the PMIC temperature normally is. [onChange] gets each new value.
 */
class ChargeTargetView(
    context: Context, private val localize: (String) -> String, value: Int, private val onChange: (Int) -> Unit
) : View(context) {
    var value: Int = ChargeTarget.clamp(value)
        private set

    private val d = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /** The wheel moved by [delta]; true when the value changed. */
    fun step(delta: Int): Boolean {
        val next = ChargeTarget.step(value, delta)
        if (next == value) return false
        value = next
        onChange(next)
        invalidate()
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> minOf(MeasureSpec.getSize(heightMeasureSpec), (MIN_HEIGHT * d).roundToInt())
            else -> (MIN_HEIGHT * d).roundToInt()
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val primary = ThemeManager.getTextColorPrimary()
        val secondary = ThemeManager.getTextColorSecondary()
        val pad = 16 * d

        // The value
        text.typeface = ThemeManager.getCustomFontBold()
        text.color = primary
        text.textSize = 34 * d
        text.textAlign = Paint.Align.CENTER
        canvas.drawText("$value \u00B0C", w / 2, 46 * d, text)

        // The slider: the track, the part up to the value (the warm colour from 50 C), the ends
        val track = RectF(pad, 64 * d, w - pad, 74 * d)
        paint.style = Paint.Style.FILL
        paint.color = (secondary and 0x00FFFFFF) or 0x55000000
        canvas.drawRoundRect(track, 5 * d, 5 * d, paint)
        val fraction = (value - ChargeTarget.MIN).toFloat() / (ChargeTarget.MAX - ChargeTarget.MIN)
        val filled = RectF(track.left, track.top, track.left + track.width() * fraction, track.bottom)
        paint.color = if (value >= HIGH) WARM else ThemeManager.getListButtonFocusedBg()
        canvas.drawRoundRect(filled, 5 * d, 5 * d, paint)
        paint.color = primary
        canvas.drawCircle(filled.right, (track.top + track.bottom) / 2, 9 * d, paint)
        text.typeface = ThemeManager.getCustomFont()
        text.color = secondary
        text.textSize = 13 * d
        text.textAlign = Paint.Align.LEFT
        canvas.drawText("${ChargeTarget.MIN}", pad, 94 * d, text)
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText("${ChargeTarget.MAX}", w - pad, 94 * d, text)

        // The warning
        text.textAlign = Paint.Align.LEFT
        text.color = primary
        text.textSize = 14 * d
        val layout = StaticLayout(localize(WARNING), text, (w - 2 * pad).toInt(), Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
        canvas.save()
        canvas.translate(pad, 106 * d)
        layout.draw(canvas)
        canvas.restore()
    }

    companion object {
        /** From this value the slider is warm: the PMIC at 55 C is high. */
        private const val HIGH = 50
        private const val WARM = 0xFFE0662E.toInt()
        private const val MIN_HEIGHT = 230
        const val WARNING = "Charging slows down above this PMIC temperature. The PMIC is normally at about 40 \u00B0C. 45 \u00B0C is reasonable. 55 \u00B0C is high."
    }
}
