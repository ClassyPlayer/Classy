package com.themoon.y1.views

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.Spanned
import android.text.TextUtils
import android.util.AttributeSet
import android.util.LruCache
import android.view.View
import android.widget.TextView
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * The TextView of the app: the letters at their true places, as on a Mac.
 *
 * Android 4.2/4.4 hints the glyphs (each advance is rounded to a whole pixel, and round letters lose their overshoot)
 * and the GPU renderer puts each glyph at a whole pixel. With no hinting alone the advances keep their fractions, but
 * the whole-pixel glyph places then make uneven gaps. So the text is drawn in software (Skia) with SUBPIXEL_TEXT_FLAG and
 * HINTING_OFF, and the GPU draws the result as a bitmap:
 * - Text that a view shows for the first time goes into a shared cache (the key is all that changes the pixels): one
 *   ALPHA_8 bitmap, only the columns with ink; the GPU adds the colour. A new screen with known texts draws no text.
 *   A full-width ARGB bitmap for each view (a software layer) needed a large free block in the fragmented Dalvik heap:
 *   each screen change then had a ~90 ms GC_FOR_ALLOC.
 * - New text on a view that showed text before (a reused list row, a Cover Flow card, a time) goes into the view's own
 *   ALPHA_8 bitmap, made one time.
 * - A marquee that moves: its line is drawn one time; each frame only moves it.
 * - Text with spans, a shadow or a compound drawable (which has its own colour): one full-colour bitmap for each view.
 * - Subpixel text (Settings → Display → Subpixel Text, [SubpixelText]): the same, drawn 3 times as wide and kept as
 *   two ARGB bitmaps, one value for each colour stripe ([renderSubpixel]). Views that are turned, scaled or
 *   see-through keep grey text.
 * - No text (for example the focused-row arrow, a drawable on an empty view), or a view larger than one screen: drawn
 *   as usual.
 */
open class ClassyTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = android.R.attr.textViewStyle,
) : TextView(context, attrs, defStyle) {

    /** Full-colour bitmap of this view (moving text with no line bitmap, spans, shadow, a drawable). */
    private var argb: Bitmap? = null

    /** ALPHA_8 bitmap of this view for new text after its first draw. */
    private var own: Bitmap? = null
    private var drewBefore = false

    /** False for a view that turns, scales or fades without drawing again (see [subpixelSafe]): grey text only. */
    protected open val subpixelAllowed: Boolean get() = true

    /** Subpixel text of this view for new text after its first draw, and its key. */
    private var ownSubpixel: CachedText? = null
    private var ownKey: Key? = null

    init {
        paint.flags = paint.flags or Paint.SUBPIXEL_TEXT_FLAG
        paint.hinting = Paint.HINTING_OFF
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        val t = text
        // A view larger than one screen (for example the synced lyrics in their ScrollView) draws as usual: its bitmap
        // would be large for the Dalvik heap and can pass the GPU's texture limit
        if (!canvas.isHardwareAccelerated || w <= 0 || h <= 0 || (t.isEmpty() && hint.isNullOrEmpty()) ||
            w.toLong() * h > MAX_PIXELS || w > canvas.maximumBitmapWidth || h > canvas.maximumBitmapHeight
        ) {
            super.onDraw(canvas)
            return
        }
        val sx = scrollX.toFloat()
        val sy = scrollY.toFloat()
        val l = layout
        val d = compoundDrawables
        val drawable = d[0] != null || d[1] != null || d[2] != null || d[3] != null
        val plain = !drawable && t !is Spanned && shadowRadius == 0f && t.isNotEmpty()
        // The marquee moves only when the text is wider than the view
        val moving = ellipsize == TextUtils.TruncateAt.MARQUEE && (isSelected || isFocused) && l != null &&
            l.getLineWidth(0) > w - compoundPaddingLeft - compoundPaddingRight
        if (moving && plain && drawMarquee(canvas, l!!, t)) return
        if (moving || !plain) {
            val b = argb?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { argb = it }
            render(b, sx, sy)
            canvas.drawBitmap(b, sx, sy, null)
            return
        }
        argb = null
        tint.color = currentTextColor or OPAQUE
        val sub = subpixelSafe()
        val key = keyFor(t.toString(), w, h, sub)
        val hit = cache.get(key)
        if (hit != null) {
            drewBefore = true
            drawText(canvas, hit, sx + hit.x0, sy)
            return
        }
        if (sub) {
            // Subpixel text: the view's own pair of bitmaps for new text after its first draw, made at each text change
            val o = if (drewBefore && ownKey == key) ownSubpixel else null
            val ct = o ?: renderSubpixel(w, h) { c -> drawView(c, sx, sy) }
            if (drewBefore) { ownKey = key; ownSubpixel = ct } else cache.put(key, ct)
            drewBefore = true
            drawText(canvas, ct, sx + ct.x0, sy)
            return
        }
        if (drewBefore) {
            val o = own?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8).also { own = it }
            render(o, sx, sy)
            canvas.drawBitmap(o, sx, sy, tint)
            return
        }
        drewBefore = true
        val cached = renderToCache(w, h, sx, sy)
        cache.put(key, cached)
        canvas.drawBitmap(cached.bitmap, sx + cached.x0, sy, tint)
    }

    private fun keyFor(s: String, w: Int, h: Int, subpixel: Boolean) = Key(
        s, currentTextColor, textSize, typeface, paint.flags, w, h, gravity,
        paddingLeft, paddingTop, paddingRight, paddingBottom, maxLines, ellipsize, includeFontPadding,
        lineSpacingExtra, lineSpacingMultiplier, textScaleX, subpixel,
    )

    /**
     * Subpixel text needs the pixels under it as they are on the screen: not when this view or a parent is turned, scaled
     * or see-through (a fade), and not for a see-through text colour. Those views keep grey text.
     *
     * The check runs when the text is drawn. A later change of a parent's transform, or of an alpha that the display
     * list applies ([onSetAlpha] false), replays that drawing without a new check: such a view sets [subpixelAllowed]
     * false. A plain TextView draws its own alpha (records again), and a fading parent draws into a layer, where the two
     * subpixel draws give plain text.
     */
    private fun subpixelSafe(): Boolean {
        if (!subpixel || !subpixelAllowed || Color.alpha(currentTextColor) != 0xFF) return false
        var v: View? = this
        while (v != null) {
            if (v.alpha < 1f || !onlyMoves(v)) return false
            v = v.parent as? View
        }
        return true
    }

    /** True when the view is not turned or scaled: a move (translationX/Y, as the screen slides) keeps the stripes. */
    private fun onlyMoves(v: View): Boolean {
        val m = v.matrix
        if (m.isIdentity) return true
        val f = matrixValues
        m.getValues(f)
        return f[Matrix.MSCALE_X] == 1f && f[Matrix.MSCALE_Y] == 1f && f[Matrix.MSKEW_X] == 0f && f[Matrix.MSKEW_Y] == 0f &&
            f[Matrix.MPERSP_0] == 0f && f[Matrix.MPERSP_1] == 0f
    }

    /** Draws a cached text: grey text as one tinted alpha bitmap, subpixel text in two steps (see [renderSubpixel]). */
    private fun drawText(canvas: Canvas, ct: CachedText, x: Float, y: Float) {
        val inverse = ct.inverse
        if (inverse == null) {
            canvas.drawBitmap(ct.bitmap, x, y, tint)
            return
        }
        canvas.drawBitmap(inverse, x, y, darken)
        lighten.colorFilter = colorFilterFor(currentTextColor)
        canvas.drawBitmap(ct.bitmap, x, y, lighten)
    }

    /** Draws only the view's text (TextView.onDraw) on [c], as the view at its scroll position. */
    @SuppressLint("WrongCall") // onDraw on purpose: only the text, not the background and the fading edges of draw()
    private fun drawView(c: Canvas, sx: Float, sy: Float) {
        c.clipRect(0, 0, width, height)
        c.translate(-sx, -sy)
        super.onDraw(c)
    }

    /** Draws the view's text into the shared scratch bitmap and keeps the columns with ink. */
    private fun renderToCache(w: Int, h: Int, sx: Float, sy: Float): CachedText {
        val sc = scratch(w, h)
        render(sc, sx, sy)
        val rb = sc.rowBytes
        scratchBuf.clear()
        sc.copyPixelsToBuffer(scratchBuf)
        val ink = TextInk.columns(scratchBuf.array(), rb, w, h) ?: intArrayOf(0, 1)
        val b = Bitmap.createBitmap(ink[1] - ink[0], h, Bitmap.Config.ALPHA_8)
        src.set(ink[0], 0, ink[1], h)
        dst.set(0, 0, ink[1] - ink[0], h)
        copy.setBitmap(b)
        copy.drawBitmap(sc, src, dst, null)
        copy.setBitmap(null)
        return CachedText(b, ink[0])
    }

    /** Draws the view's text (TextView.onDraw) into [b] in software, as the view at its scroll position. */
    @SuppressLint("WrongCall") // onDraw on purpose: only the text, not the background and the fading edges of draw()
    private fun render(b: Bitmap, sx: Float, sy: Float) {
        warm(paint, currentTextColor)
        b.eraseColor(0)
        sw.setBitmap(b)
        val n = sw.save()
        sw.clipRect(0, 0, width, height)
        sw.translate(-sx, -sy)
        super.onDraw(sw)
        sw.restoreToCount(n)
        sw.setBitmap(null)
    }

    /**
     * A moving marquee: the full line is drawn one time (cache) and each frame only moves it, as TextView.onDraw does
     * (Android 4.2/4.4: clip, translate to the layout, minus the scroll, and the ghost copy). False when the marquee
     * state cannot be read: then the caller draws in software at each frame.
     */
    private fun drawMarquee(canvas: Canvas, l: Layout, t: CharSequence): Boolean {
        val m = Marquee.of(this) ?: return false
        if (!Marquee.running(m) || l.lineCount != 1 || l.getParagraphDirection(0) != Layout.DIR_LEFT_TO_RIGHT) return false
        val voff = Marquee.verticalOffset(this) ?: return false
        val lw = Math.ceil(l.getLineWidth(0).toDouble()).toInt()
        val lh = l.height
        if (lw <= 0 || lh <= 0 || lw + 2 * PAD > canvas.maximumBitmapWidth || lh > canvas.maximumBitmapHeight) return false
        val sub = subpixelSafe()
        val key = keyFor(t.toString(), -lw, lh, sub)
        val line = cache.get(key) ?: if (sub) {
            paint.color = currentTextColor
            renderSubpixel(lw + 2 * PAD, lh, crop = false) { c ->
                c.translate(PAD.toFloat(), 0f)
                l.draw(c)
            }.let { CachedText(it.bitmap, -PAD, it.inverse) }.also { cache.put(key, it) }
        } else run {
            val b = Bitmap.createBitmap(lw + 2 * PAD, lh, Bitmap.Config.ALPHA_8)
            warm(paint, currentTextColor)
            paint.color = currentTextColor
            sw.setBitmap(b)
            val n = sw.save()
            sw.translate(PAD.toFloat(), 0f)
            l.draw(sw)
            sw.restoreToCount(n)
            sw.setBitmap(null)
            CachedText(b, -PAD).also { cache.put(key, it) }
        }
        val sx = scrollX
        val sy = scrollY
        val vspace = bottom - top - extendedPaddingBottom - extendedPaddingTop
        val clipLeft = (compoundPaddingLeft + sx).toFloat()
        val clipTop = (if (sy == 0) 0 else extendedPaddingTop + sy).toFloat()
        val clipRight = (right - left - compoundPaddingRight + sx).toFloat()
        val clipBottom = (bottom - top + sy - (if (sy == l.height - vspace) 0 else extendedPaddingBottom)).toFloat()
        tint.color = currentTextColor or OPAQUE
        val n = canvas.save()
        canvas.clipRect(clipLeft, clipTop, clipRight, clipBottom)
        canvas.translate(compoundPaddingLeft.toFloat(), (extendedPaddingTop + voff).toFloat())
        val dx = -Marquee.scroll(m)
        drawText(canvas, line, dx + line.x0, 0f)
        if (Marquee.ghost(m)) drawText(canvas, line, dx + Marquee.ghostOffset(m).toInt() + line.x0, 0f)
        canvas.restoreToCount(n)
        return true
    }

    /**
     * Subpixel text: [draw] draws the text at 3 × the width into the shared alpha scratch bitmap, and [LcdFilter] makes
     * one value for each colour stripe. The result is two ARGB bitmaps, drawn in two steps that blend each colour
     * channel on its own (the GPU renderer of Android 4.x has no per-channel alpha, but these blend modes):
     * 1. `inverse` (1 - coverage) with MULTIPLY: the pixels under the text get darker by the coverage of each stripe;
     * 2. `bitmap` (coverage) times the text colour with ADD: the text colour comes in by the same amounts.
     * Together: under × (1 - coverage) + colour × coverage, for red, green and blue apart.
     * With [crop], only the columns with ink are kept (as the grey cache).
     */
    private fun renderSubpixel(w: Int, h: Int, crop: Boolean = true, draw: (Canvas) -> Unit): CachedText {
        warm(paint, currentTextColor)
        val w3 = 3 * w
        val sc = scratch(w3, h, 3 * MAX_PIXELS)
        sc.eraseColor(0)
        sw.setBitmap(sc)
        val n = sw.save()
        sw.clipRect(0, 0, w3, h)
        sw.scale(3f, 1f)
        draw(sw)
        sw.restoreToCount(n)
        sw.setBitmap(null)
        val rb = sc.rowBytes
        scratchBuf.clear()
        sc.copyPixelsToBuffer(scratchBuf)
        val a8 = scratchBuf.array()
        val cols = if (crop) {
            val ink = TextInk.columns(a8, rb, w3, h) ?: intArrayOf(0, 3)
            LcdFilter.pixelColumns(ink[0], ink[1], w)
        } else intArrayOf(0, w)
        val out = cols[1] - cols[0]
        val cover = ByteArray(4 * out * h)
        val inverse = ByteArray(4 * out * h)
        LcdFilter.pack(a8, rb, w3, h, cols[0], cols[1], cover, inverse)
        val cb = Bitmap.createBitmap(out, h, Bitmap.Config.ARGB_8888)
        cb.copyPixelsFromBuffer(ByteBuffer.wrap(cover))
        val ib = Bitmap.createBitmap(out, h, Bitmap.Config.ARGB_8888)
        ib.copyPixelsFromBuffer(ByteBuffer.wrap(inverse))
        return CachedText(cb, cols[0], ib)
    }

    /** [inverse] is set for subpixel text ([renderSubpixel]); [bitmap] is then its coverage, else an alpha bitmap. */
    private class CachedText(val bitmap: Bitmap, val x0: Int, val inverse: Bitmap? = null)

    private data class Key(
        val text: String, val color: Int, val size: Float, val typeface: Typeface?, val flags: Int,
        val w: Int, val h: Int, val gravity: Int, val pl: Int, val pt: Int, val pr: Int, val pb: Int,
        val maxLines: Int, val ellipsize: TextUtils.TruncateAt?, val fontPadding: Boolean,
        val spacingExtra: Float, val spacingMult: Float, val scaleX: Float, val subpixel: Boolean,
    )

    /** TextView's marquee state (private in Android 4.2 and 4.4; read with reflection, null when not there). */
    private object Marquee {
        private val field: Field? = runCatching {
            TextView::class.java.getDeclaredField("mMarquee").apply { isAccessible = true }
        }.getOrNull()
        private val cls: Class<*>? = runCatching { Class.forName("android.widget.TextView\$Marquee") }.getOrNull()
        private fun method(name: String): Method? =
            runCatching { cls!!.getDeclaredMethod(name).apply { isAccessible = true } }.getOrNull()
        private val isRunning = method("isRunning")
        private val getScroll = method("getScroll")
        private val shouldDrawGhost = method("shouldDrawGhost")
        private val getGhostOffset = method("getGhostOffset")
        private val voffset: Method? = runCatching {
            TextView::class.java.getDeclaredMethod("getVerticalOffset", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
        }.getOrNull()
        private val ok = field != null && isRunning != null && getScroll != null && shouldDrawGhost != null &&
            getGhostOffset != null && voffset != null

        fun of(v: TextView): Any? = if (ok) runCatching { field!!.get(v) }.getOrNull() else null
        fun running(m: Any) = isRunning!!.invoke(m) as Boolean
        fun scroll(m: Any) = getScroll!!.invoke(m) as Float
        fun ghost(m: Any) = shouldDrawGhost!!.invoke(m) as Boolean
        fun ghostOffset(m: Any) = getGhostOffset!!.invoke(m) as Float
        fun verticalOffset(v: TextView): Int? = runCatching { voffset!!.invoke(v, false) as Int }.getOrNull()
    }

    companion object {
        private const val OPAQUE = 0xFF000000.toInt()
        private const val PAD = 4
        /** The largest view that draws in software: one screen of the Y2 (480 × 360). */
        private const val MAX_PIXELS = 480L * 360
        /** The menus need ~200 KB of grey text, 8 times as much of subpixel text (two ARGB bitmaps). */
        private const val CACHE_BYTES = 6 * 1024 * 1024

        private val cache = object : LruCache<Key, CachedText>(CACHE_BYTES) {
            override fun sizeOf(key: Key, value: CachedText) =
                value.bitmap.rowBytes * value.bitmap.height * (if (value.inverse != null) 2 else 1)
        }

        /** Subpixel text ([SubpixelText]), for the red-green-blue stripes of the Y2 screen. */
        private var subpixel = false

        /** Turns subpixel text on or off; the caller draws the views again. */
        fun setSubpixel(on: Boolean) {
            if (on == subpixel) return
            subpixel = on
            cache.evictAll()
        }

        private val darken = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) }
        private val lighten = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
        private val colorFilters = HashMap<Int, LightingColorFilter>()
        private val matrixValues = FloatArray(9)

        /** The colour filter that multiplies the coverage by [color] (one for each text colour). */
        private fun colorFilterFor(color: Int): LightingColorFilter =
            colorFilters.getOrPut(color and 0xFFFFFF) { LightingColorFilter(color and 0xFFFFFF, 0) }
        private val sw = Canvas()
        private val copy = Canvas()
        private val tint = Paint()
        private val src = Rect()
        private val dst = Rect()

        /**
         * One ALPHA_8 bitmap for the first draw of new text: the largest width and height so far, but not more than
         * [MAX_PIXELS] (then only the size of this view).
         */
        private var scratchBmp: Bitmap? = null
        private var scratchBuf: ByteBuffer = ByteBuffer.allocate(0)

        private fun scratch(w: Int, h: Int, max: Long = MAX_PIXELS): Bitmap {
            val c = scratchBmp
            if (c != null && c.width >= w && c.height >= h) return c
            var bw = maxOf(w, c?.width ?: 0)
            var bh = maxOf(h, c?.height ?: 0)
            if (bw.toLong() * bh > max) { bw = w; bh = h }
            val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
            scratchBmp = b
            scratchBuf = ByteBuffer.allocate(b.rowBytes * b.height)
            return b
        }

        /**
         * Skia makes each glyph for each of its 4 subpixel places the first time it draws it. A low-priority thread
         * draws all Latin glyphs one time for each font, size and colour, so that the main thread finds them in
         * Skia's glyph cache (a first pass through new albums in Cover Flow was slower without it).
         */
        private val warmed = HashSet<String>()
        private val warmer = Executors.newSingleThreadExecutor { r -> Thread(r, "TextWarm").apply { priority = Thread.MIN_PRIORITY } }
        private val GLYPHS: String = buildString {
            for (c in 0x20..0x7E) append(c.toChar())
            for (c in 0xA0..0xFF) append(c.toChar())
            append("‘’“”–—…•")
        }

        private fun warm(p: Paint, color: Int) {
            if (!warmed.add("${System.identityHashCode(p.typeface)}/${p.textSize}/${p.flags}/$color")) return
            val q = Paint(p).apply { this.color = color }
            warmer.execute {
                val size = q.textSize
                val c = Canvas(Bitmap.createBitmap((size * 3).toInt() + 8, (size * 2).toInt() + 4, Bitmap.Config.ALPHA_8))
                val one = CharArray(1)
                for (ch in GLYPHS) {
                    one[0] = ch
                    for (phase in 0 until 4) c.drawText(one, 0, 1, 4f + phase * 0.25f, size * 1.4f, q)
                }
            }
        }
    }
}
