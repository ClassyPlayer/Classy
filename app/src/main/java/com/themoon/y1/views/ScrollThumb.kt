package com.themoon.y1.views

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.themoon.y1.ThemeManager

/**
 * The scroll bar of a list, as on the iPod classic: a thumb with round ends at the right edge of the list, with no track. It is
 * always in view in a list that is longer than the screen, and a list that fits has none. It is in place of the
 * Android scroll bar, which shows only for a short time after a move.
 */
internal object ScrollThumb {
    /** Width of the thumb (4 px on the iPod). */
    const val WIDTH = 6

    /** Space between the thumb and the right edge of the list (1 px on the iPod). */
    const val EDGE_GAP = 2

    /** Space above and below the way of the thumb (2 px on the iPod). */
    const val END_GAP = 3

    /** The thumb of a very long list is not shorter than this. */
    const val MIN_LENGTH = 24

    /**
     * Length of the thumb on a way of [track] px, for a list that shows [extent] of [range] (the units of
     * View.computeVerticalScrollRange). 0: the list shows all its rows, so it has no thumb.
     */
    fun length(range: Int, extent: Int, track: Int, minLength: Int): Int {
        if (range <= 0 || extent <= 0 || extent >= range || track <= 0) return 0
        return (track.toLong() * extent / range).toInt().coerceIn(minOf(minLength, track), track)
    }

    /** Top of a thumb [length] long below the top of its way, with the list at [offset] of [range] - [extent]. */
    fun top(range: Int, extent: Int, offset: Int, track: Int, length: Int): Int {
        val most = range - extent
        if (most <= 0 || length >= track) return 0
        return ((track - length).toLong() * offset.coerceIn(0, most) / most).toInt()
    }
}

/** Draws the [ScrollThumb] of a list: one bar with round ends, after the rows and the fade of the list. */
internal class ScrollThumbPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar = RectF()

    /** [canvas] is the canvas of View.draw of [v] (the content moves with the scroll position of the view). */
    fun draw(canvas: Canvas, v: View, range: Int, extent: Int, offset: Int) {
        val d = v.resources.displayMetrics.density
        val gap = Math.round(ScrollThumb.END_GAP * d)
        val track = v.height - 2 * gap
        val length = ScrollThumb.length(range, extent, track, Math.round(ScrollThumb.MIN_LENGTH * d))
        if (length <= 0) return
        val top = v.scrollY + gap + ScrollThumb.top(range, extent, offset, track, length)
        val right = v.scrollX + v.width - Math.round(ScrollThumb.EDGE_GAP * d)
        paint.color = ThemeManager.getScrollThumbColor()
        val width = ScrollThumb.WIDTH * d
        bar.set(right - width, top.toFloat(), right.toFloat(), (top + length).toFloat())
        // The ends are half circles (on the iPod: 4 px wide, the corner pixels of the first and the last row are almost empty)
        canvas.drawRoundRect(bar, width / 2, width / 2, paint)
    }
}
