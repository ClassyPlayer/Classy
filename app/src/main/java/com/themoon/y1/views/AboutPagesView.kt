package com.themoon.y1.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.themoon.y1.ThemeManager
import com.themoon.y1.controllers.storage.AboutPages
import com.themoon.y1.views.ClassyMetrics as M

/**
 * The About pages, as on the iPod classic: on top of each page the used and the free space at the two sides of the
 * name; below, one of three pages (the capacity bar with its legend, the counts in two columns, the model and the
 * version), and one dot for each page. [StorageController][com.themoon.y1.controllers.storage.StorageController]
 * gives the content and changes the page.
 *
 * The view starts below the status bar; the places are those of the iPod ([ClassyMetrics], ABOUT values).
 */
class AboutPagesView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    /** One part of the capacity bar, with its place in the legend. */
    class Part(val label: String, val color: Int, val bytes: Long)

    /**
     * [parts]: null while the folders are measured; then the bar shows the used space in one grey part.
     * [counts]: label and value, the left column first. [info]: label and value.
     */
    class Content(
        val name: String, val used: String, val free: String,
        val capacity: Long, val usedBytes: Long, val parts: List<Part>?, val legend: List<Part>,
        val counts: List<Pair<String, String>>, val info: List<Pair<String, String>>
    )

    private var content: Content? = null
    private var page = AboutPages.CAPACITY

    private val density = resources.displayMetrics.density
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val rect = RectF()
    private val bounds = Rect()

    fun show(content: Content, page: Int) {
        this.content = content
        this.page = page
        invalidate()
    }

    private fun px(dp: Int): Float = dp * density

    /** The baseline that puts the capitals of the text paint on the centre line [centreY]. */
    private fun baseline(centreY: Float): Float {
        text.getTextBounds("H", 0, 1, bounds)
        return centreY + bounds.height() / 2f
    }

    /** Sets the text paint; a text wider than [room] gets smaller to fit. Returns the width of [value]. */
    private fun prepare(value: String, bold: Boolean, sizeSp: Float, room: Float): Float {
        text.typeface = if (bold) ThemeManager.getCustomFontBold() else ThemeManager.getCustomFont()
        text.textSize = sizeSp * density
        var width = text.measureText(value)
        if (room > 0f && width > room) {
            text.textSize = sizeSp * density * room / width
            width = text.measureText(value)
        }
        return width
    }

    private fun drawText(canvas: Canvas, value: String, x: Float, centreY: Float, align: Paint.Align) {
        text.textAlign = align
        canvas.drawText(value, x, baseline(centreY), text)
    }

    override fun onDraw(canvas: Canvas) {
        val c = content ?: return
        val primary = ThemeManager.getTextColorPrimary()
        text.color = primary

        // The top of each page: used space, name, free space
        val side = px(M.ABOUT_SIDE_WIDTH)
        prepare(c.used, true, M.ABOUT_TEXT_SP, side)
        drawText(canvas, c.used, px(M.ABOUT_USED_CENTRE), px(M.ABOUT_HEADER_CENTRE_Y), Paint.Align.CENTER)
        prepare(c.free, true, M.ABOUT_TEXT_SP, side)
        drawText(canvas, c.free, px(M.ABOUT_FREE_CENTRE), px(M.ABOUT_HEADER_CENTRE_Y), Paint.Align.CENTER)
        prepare(c.name, true, M.ABOUT_NAME_SP, px(M.ABOUT_FREE_CENTRE - M.ABOUT_USED_CENTRE) - side - px(M.ABOUT_GAP))
        drawText(canvas, c.name, width / 2f, px(M.ABOUT_HEADER_CENTRE_Y), Paint.Align.CENTER)

        when (page) {
            AboutPages.CAPACITY -> drawCapacity(canvas, c, primary)
            AboutPages.COUNTS -> drawCounts(canvas, c)
            else -> drawInfo(canvas, c)
        }

        // One dot for each page
        val pitch = px(M.ABOUT_DOT_PITCH)
        val first = width / 2f - pitch * (AboutPages.COUNT - 1) / 2f
        for (i in 0 until AboutPages.COUNT) {
            fill.shader = null
            fill.color = if (i == page) primary else alpha(primary, 0x50)
            canvas.drawCircle(first + i * pitch, px(M.ABOUT_DOT_CENTRE_Y), px(M.ABOUT_DOT_SIZE) / 2f, fill)
        }
    }

    private fun drawCapacity(canvas: Canvas, c: Content, primary: Int) {
        val light = ThemeManager.isClassicLightTheme()
        val left = px(M.ABOUT_LEFT)
        val right = width - px(M.ABOUT_LEFT)
        val half = line.strokeWidth / 2
        rect.set(left + half, px(M.ABOUT_BAR_TOP) + half, right - half, px(M.ABOUT_BAR_TOP + M.ABOUT_BAR_HEIGHT) - half)
        val radius = rect.height() / 2f

        // The parts: the round bar drawn one time for each part, cut to the part (a rect clip; no clip path: API 17)
        val empty = if (light) TRACK else alpha(primary, 0x30)
        val parts = c.parts ?: listOf(Part("", if (light) MEASURING else alpha(primary, 0x70), c.usedBytes))
        val widths = AboutPages.partWidths(LongArray(parts.size) { parts[it].bytes }, c.capacity, rect.width(), px(M.ABOUT_PART_MIN))
        fill.shader = null
        fill.color = empty
        canvas.drawRoundRect(rect, radius, radius, fill)
        var x = rect.left
        for (i in parts.indices) {
            if (widths[i] <= 0f) continue
            fill.color = parts[i].color
            canvas.save()
            canvas.clipRect(x, rect.top, Math.min(rect.right, x + widths[i]), rect.bottom)
            canvas.drawRoundRect(rect, radius, radius, fill)
            canvas.restore()
            x += widths[i]
        }
        // The gloss: light in the top half (a gradient of two colours; Android 4.4 draws one of four colours too light)
        fill.color = 0xFFFFFFFF.toInt()
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.centerY(), 0x59FFFFFF, 0x1AFFFFFF, Shader.TileMode.CLAMP)
        canvas.save()
        canvas.clipRect(rect.left, rect.top, rect.right, rect.centerY())
        canvas.drawRoundRect(rect, radius, radius, fill)
        canvas.restore()
        fill.shader = null
        line.color = if (light) TRACK_LINE else alpha(primary, 0x60)
        canvas.drawRoundRect(rect, radius, radius, line)

        // The legend: the four kinds with the same space between them
        val square = px(M.ABOUT_LEGEND_SQUARE)
        val gap = px(M.ABOUT_LEGEND_GAP)
        text.typeface = ThemeManager.getCustomFontBold()
        text.textSize = M.ABOUT_TEXT_SP * density
        val room = right - left
        var total = 0f
        for (item in c.legend) total += square + gap + text.measureText(item.label)
        val minSpace = px(M.ABOUT_GAP) * (c.legend.size - 1)
        if (total + minSpace > room) {
            text.textSize *= (room - minSpace - (square + gap) * c.legend.size) / (total - (square + gap) * c.legend.size)
            total = 0f
            for (item in c.legend) total += square + gap + text.measureText(item.label)
        }
        val space = if (c.legend.size > 1) (room - total) / (c.legend.size - 1) else 0f
        val centreY = px(M.ABOUT_LEGEND_CENTRE_Y)
        x = left
        for (item in c.legend) {
            fill.color = item.color
            canvas.drawRect(x, centreY - square / 2, x + square, centreY + square / 2, fill)
            x += square + gap
            drawText(canvas, item.label, x, centreY, Paint.Align.LEFT)
            x += text.measureText(item.label) + space
        }
    }

    /** Two columns of three rows: label at the left of the column, value at its right. */
    private fun drawCounts(canvas: Canvas, c: Content) {
        val rows = (c.counts.size + 1) / 2
        for (i in c.counts.indices) {
            val column = i / rows
            val labelX = px(if (column == 0) M.ABOUT_LABEL_LEFT else M.ABOUT_COLUMN_2_LEFT)
            val valueX = if (column == 0) px(M.ABOUT_COLUMN_1_RIGHT) else width - px(M.ABOUT_LEFT)
            val centreY = px(M.ABOUT_ROW_CENTRE_Y + (i % rows) * M.ABOUT_ROW_PITCH)
            val (label, value) = c.counts[i]
            val valueWidth = prepare(value, false, M.ABOUT_TEXT_SP, 0f)
            drawText(canvas, value, valueX, centreY, Paint.Align.RIGHT)
            prepare(label, true, M.ABOUT_TEXT_SP, valueX - valueWidth - px(M.ABOUT_GAP) - labelX)
            drawText(canvas, label, labelX, centreY, Paint.Align.LEFT)
        }
    }

    /**
     * Label at the left, value in its column. If one value is too wide for the column (a long version name), all
     * values end at the right edge, and that value gets smaller to fit after its label.
     */
    private fun drawInfo(canvas: Canvas, c: Content) {
        val labelX = px(M.ABOUT_LABEL_LEFT)
        val valueX = px(M.ABOUT_VALUE_LEFT)
        val right = width - px(M.ABOUT_LEFT)
        val inColumn = c.info.all { prepare(it.second, false, M.ABOUT_TEXT_SP, 0f) <= right - valueX }
        for (i in c.info.indices) {
            val centreY = px(M.ABOUT_ROW_CENTRE_Y + i * M.ABOUT_ROW_PITCH)
            val (label, value) = c.info[i]
            val labelWidth = prepare(label, true, M.ABOUT_TEXT_SP, valueX - px(M.ABOUT_GAP) - labelX)
            drawText(canvas, label, labelX, centreY, Paint.Align.LEFT)
            prepare(value, false, M.ABOUT_TEXT_SP, right - labelX - labelWidth - px(M.ABOUT_GAP))
            if (inColumn) drawText(canvas, value, valueX, centreY, Paint.Align.LEFT) else drawText(canvas, value, right, centreY, Paint.Align.RIGHT)
        }
    }

    private fun alpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    companion object {
        // The colours of the kinds, as on the iPod (photo colours, not exact)
        const val AUDIO = 0xFF4DB3EA.toInt()
        const val VIDEO = 0xFF7C93E6.toInt()
        const val PHOTOS = 0xFFF2BC3D.toInt()
        const val OTHER = 0xFFEF8A4E.toInt()
        private const val TRACK = 0xFFE9EBEF.toInt()
        private const val TRACK_LINE = 0xFFB4BAC2.toInt()
        private const val MEASURING = 0xFFB9BEC6.toInt()
    }
}
