package com.themoon.y1.views

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * The background of the selected row: the blue gradient of the iPod classic, almost flat in its first quarter.
 *
 * The colours are from the main menu picture of Apple's iPod classic user guide (160GB, 2009), which has the pixels
 * of the screen: the gradient is a fit to its 19 clean rows (largest difference: 3 of 255 levels).
 *
 * Not a GradientDrawable: that one takes the positions of the colours only from Android 10.
 * It has a constant state, so that List Glide can copy the background of the focused row for the moving highlight.
 */
class SelectionBarDrawable : Drawable() {
    private val fill = Paint()
    private var alpha = 255

    override fun onBoundsChange(bounds: Rect) {
        fill.shader = shader(bounds.top, bounds.bottom)
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        fill.alpha = alpha
        canvas.drawRect(bounds, fill)
    }

    override fun setAlpha(alpha: Int) {
        if (this.alpha == alpha) return
        this.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): ConstantState = State

    private object State : ConstantState() {
        override fun newDrawable(): Drawable = SelectionBarDrawable()

        override fun getChangingConfigurations(): Int = 0
    }

    companion object {
        // The top colour, the colour at the end of the almost flat part, the bottom colour
        private val COLORS = intArrayOf(0xFF3FACE4.toInt(), 0xFF3EA7E3.toInt(), 0xFF1380CF.toInt())
        private val POSITIONS = floatArrayOf(0f, 0.26f, 1f)

        /** The gradient of the bar from [top] to [bottom], for a view that draws the look of the bar itself. */
        fun shader(top: Int, bottom: Int): Shader =
            LinearGradient(0f, top.toFloat(), 0f, bottom.toFloat(), COLORS, POSITIONS, Shader.TileMode.CLAMP)
    }
}
