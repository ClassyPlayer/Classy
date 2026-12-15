package com.themoon.y1.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.themoon.y1.ThemeManager
import com.themoon.y1.views.ClassyMetrics as M

/** The places of the parts of a [ModeSelectorView]. No Android dependencies. */
object ModeSelectorLayout {

    /** The widths of the parts: each text with the same space at its two sides; together they fill [width]. */
    fun partWidths(textWidths: FloatArray, width: Float): FloatArray {
        if (textWidths.isEmpty()) return textWidths
        val space = (width - textWidths.sum()) / (2 * textWidths.size)
        return FloatArray(textWidths.size) { textWidths[it] + 2 * space }
    }

    /**
     * The width of the box: [width] when the texts fit in it with [minSpace] at each side of each text; wider for
     * longer texts (other languages), up to [maxWidth].
     */
    fun boxWidth(textWidths: FloatArray, width: Float, maxWidth: Float, minSpace: Float): Float =
        (textWidths.sum() + 2 * minSpace * textWidths.size).coerceIn(width, maxWidth)

    /** The scale (1 or less) at which the texts fit in a box of [width] with [minSpace] at each side of each text. */
    fun textScale(textWidths: FloatArray, width: Float, minSpace: Float): Float {
        val room = width - 2 * minSpace * textWidths.size
        val sum = textWidths.sum()
        return if (sum <= room || sum <= 0f || room <= 0f) 1f else room / sum
    }
}

/**
 * A selector in the bottom row of Now Playing, as the Shuffle selector of the iPod classic: a glyph at the left and
 * a box with one part for each value. The selected part is lighter and its text has the value colour (blue). The wheel moves the
 * selection ([PlayerController][com.themoon.y1.controllers.player.PlayerController]).
 *
 * The view is the full width of the screen and as tall as the box; the places are those of the iPod
 * ([ClassyMetrics], SELECTOR values).
 */
class ModeSelectorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var glyph: Array<String>? = null
    private var labels: List<String> = emptyList()
    private var selected = 0

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val part = RectF()
    private val bounds = Rect()
    private var glyphBitmap: Bitmap? = null
    private var glyphKey: Any? = null

    /** Shows [glyph] and one part for each of [labels], with part [selected] as the selected one. */
    fun show(glyph: Array<String>, labels: List<String>, selected: Int) {
        if (this.glyph === glyph && this.labels == labels && this.selected == selected) return
        this.glyph = glyph
        this.labels = labels
        this.selected = selected
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (labels.isEmpty() || height == 0) return
        val light = ThemeManager.isClassicLightTheme()
        val primary = ThemeManager.getTextColorPrimary()
        val textColor = if (light) TEXT else primary
        drawGlyph(canvas, textColor)

        text.typeface = ThemeManager.getCustomFontBold()
        text.textSize = M.TIME_SP * density
        val widths = FloatArray(labels.size) { text.measureText(labels[it]) }
        val minSpace = M.SELECTOR_MIN_SPACE * density
        val left = M.SELECTOR_LEFT * density
        val width = ModeSelectorLayout.boxWidth(widths, M.SELECTOR_WIDTH * density, M.SELECTOR_MAX_WIDTH * density, minSpace)
        val scale = ModeSelectorLayout.textScale(widths, width, minSpace)
        if (scale < 1f) {
            text.textSize = M.TIME_SP * density * scale
            for (i in widths.indices) widths[i] = text.measureText(labels[i])
        }
        val parts = ModeSelectorLayout.partWidths(widths, width)
        val half = line.strokeWidth / 2
        box.set(left + half, half, left + width - half, height - half)
        val radius = M.SELECTOR_RADIUS * density

        // The box
        fill.shader = gradient(if (light) BOX_TOP else alpha(primary, 0x24), if (light) BOX_BOTTOM else alpha(primary, 0x38))
        canvas.drawRoundRect(box, radius, radius, fill)
        // The selected part, nearer to the colour of the page than the box (lighter on the white page of the iPod),
        // so that the value colour of the theme reads on it as on the page: the full height of the box
        var x = left
        for (i in parts.indices) {
            if (i == selected) {
                part.set(Math.max(x, box.left), box.top, Math.min(x + parts[i], box.right), box.bottom)
                fill.shader = gradient(if (light) SELECTED_TOP else alpha(primary, 0x08), if (light) SELECTED_BOTTOM else alpha(primary, 0x12))
                canvas.save()
                canvas.clipRect(part)
                canvas.drawRoundRect(box, radius, radius, fill)
                canvas.restore()
            }
            x += parts[i]
        }
        fill.shader = null
        line.color = if (light) BOX_LINE else alpha(primary, 0x60)
        canvas.drawRoundRect(box, radius, radius, line)

        // The texts: the capitals are on the centre line of the box
        text.getTextBounds("H", 0, 1, bounds)
        val baseline = height / 2f + bounds.height() / 2f
        x = left
        for (i in parts.indices) {
            text.color = if (i == selected) ThemeManager.getValueTextColor() else textColor
            canvas.drawText(labels[i], x + parts[i] / 2, baseline, text)
            x += parts[i]
        }
    }

    private fun drawGlyph(canvas: Canvas, color: Int) {
        val paths = glyph ?: return
        val glyphHeight = Math.round(M.SELECTOR_GLYPH_HEIGHT * density)
        val key = Triple(paths, glyphHeight, color)
        if (glyphKey != key) {
            glyphBitmap = TablerIcons.renderFitted(paths, glyphHeight, color)
            glyphKey = key
        }
        val bitmap = glyphBitmap ?: return
        val x = M.SELECTOR_GLYPH_CENTRE * density - bitmap.width / 2f
        canvas.drawBitmap(bitmap, Math.round(x).toFloat(), Math.round((height - bitmap.height) / 2f).toFloat(), bitmapPaint)
    }

    private fun gradient(top: Int, bottom: Int): Shader =
        LinearGradient(0f, 0f, 0f, height.toFloat(), top, bottom, Shader.TileMode.CLAMP)

    private fun alpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    private companion object {
        // Classic Light: the greys of the iPod selector on its white page (from the video of a 6G; photo colours,
        // not exact)
        const val TEXT = 0xFF3C3C43.toInt()
        const val BOX_TOP = 0xFFE2E6EB.toInt()
        const val BOX_BOTTOM = 0xFFCDD3DB.toInt()
        const val BOX_LINE = 0xFFB3BAC4.toInt()
        const val SELECTED_TOP = 0xFFF6F8FA.toInt()
        const val SELECTED_BOTTOM = 0xFFE6EAEF.toInt()
    }
}
