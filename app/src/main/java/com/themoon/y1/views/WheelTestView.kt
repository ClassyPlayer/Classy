package com.themoon.y1.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.themoon.y1.MainActivity
import com.themoon.y1.ThemeManager
import com.themoon.y1.core.ApiCompat
import com.themoon.y1.games.WheelPads
import com.themoon.y1.navigation.PadAngle
import com.themoon.y1.navigation.PadDecoder
import com.themoon.y1.navigation.PadWheel
import com.themoon.y1.navigation.TestModeGuard
import com.themoon.y1.navigation.WheelProc
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Settings → Developer → Wheel Test: the wheel's touch pads as a ring, as the touch test of a phone. A touched pad is
 * lit; the open circle is the position that [PadWheel] reads from the mask ([PadDecoder], half a pad), with a short
 * trail. The ring shows the pads at their places ([WheelPads.padTurns]), with their numbers. The marks around the ring
 * are the places of the buttons (Menu at 12 o'clock, Next at 3, Play/Pause at 6, Previous at 9): a finger on a button
 * must light the pads at its mark. The text gives the player's pads, the mask and the turn
 * of the touch; the centre gives the position in degrees.
 *
 * It reads [WheelProc.TEST_MODE] (and [WheelProc.ANGLE]) about 50 times a second while it shows. When the pad wheel does not run (Wheel Mode
 * Classic), it turns the test mode on itself, and off when it goes; [TestModeGuard] arms it again after a late screen-on.
 */
class WheelTestView(context: Context) : View(context) {
    private var input: WheelProc.Reader? = null
    /** The controller's own angle (Y2 with the Classy wheel firmware, [PadAngle]); null without it. */
    private var angleInput: WheelProc.Reader? = null
    private val reader = PadDecoder.Reader()
    private var ownTestMode = false

    private var mask = 0
    private var position = PadDecoder.NONE
    /**
     * The exact centre of the touched pads (turns), for the drawing and the text; null with no touch. [position] is it
     * rounded to the 30 positions (on the Y2 a pad centre falls half way between two of them).
     */
    private var centre: Double? = null
    /** Positions since the thumb touched (clockwise positive). */
    private var travel = 0
    private var reads = 0

    /**
     * The fine angle of the touch from the wheel chip (the Y2 with the Classy wheel firmware gives 600 steps a turn, read
     * from /proc/tpd_wheelAngle at each poll), or null when there is none.
     *
     * Unit: turns, in [0, 1) (a value out of it is wrapped). Zero and direction are the same as for the pad position:
     * 0 is 12 o'clock (pad [WheelPads.PAD_AT_TOP], Menu), and the value goes up clockwise, so position p is
     * p / [PadDecoder.POSITIONS] turns. 0.25 is 3 o'clock (Next), 0.5 is 6 o'clock (Play/Pause).
     *
     * With a value, the ring shows a second marker (orange) with a short trail, and the text an Angle line in degrees.
     * After the first value, the Angle line stays and shows "–" for null. Set it on the main thread, once a poll while
     * a finger is on the wheel, and null when the finger lifts; the poll draws the view again.
     */
    var fineTurn: Double? = null
        set(value) {
            field = value?.let { WheelPads.wrap(it) }
            if (value != null) {
                fineSeen = true
                fineTrail.add(WheelPads.wrap(value), SystemClock.uptimeMillis())
            }
        }
    private var fineSeen = false

    /** The last positions that the touch left (in turns), and the last fine angles. */
    private val positionTrail = WheelTrail(8, TRAIL_MS)
    private val fineTrail = WheelTrail(24, TRAIL_MS)

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11f)
        textAlign = Paint.Align.CENTER
    }
    private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(10f)
        textAlign = Paint.Align.CENTER
    }
    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(28f)
        textAlign = Paint.Align.CENTER
    }
    private val fineReadoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(15f)
        textAlign = Paint.Align.CENTER
    }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(13f) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(14f) }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(14f) }
    private val ring = RectF()

    /** The button glyphs, centred on (0, 0), [GLYPH_DP] tall. */
    private val nextGlyph = Path()
    private val previousGlyph = Path()
    private val playPauseGlyph = Path()

    init {
        val u = dp(GLYPH_DP)
        nextGlyph.apply {
            triangle(-0.85f * u, -0.1f * u, u)
            triangle(-0.1f * u, 0.65f * u, u)
            addRect(0.65f * u, -0.5f * u, 0.85f * u, 0.5f * u, Path.Direction.CW)
        }
        previousGlyph.addPath(nextGlyph, Matrix().apply { setScale(-1f, 1f) })
        playPauseGlyph.apply {
            triangle(-0.85f * u, -0.05f * u, u)
            addRect(0.15f * u, -0.5f * u, 0.38f * u, 0.5f * u, Path.Direction.CW)
            addRect(0.62f * u, -0.5f * u, 0.85f * u, 0.5f * u, Path.Direction.CW)
        }
    }

    /** A triangle that points right, from [left] to [tip], [u] tall. */
    private fun Path.triangle(left: Float, tip: Float, u: Float) {
        moveTo(left, -0.5f * u)
        lineTo(tip, 0f)
        lineTo(left, 0.5f * u)
        close()
    }

    private val poll = object : Runnable {
        override fun run() {
            if (inView()) {
                acquire()
                read()
                invalidate()
                postDelayed(this, POLL_MS)
            } else {
                release()
                postDelayed(this, IDLE_MS)
            }
        }
    }

    /** True after [acquire] and before [release]: the file is open (when it can be) and the test mode is set. */
    private var acquired = false

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(poll)
        // The list's height is known after its first layout: measure again with it
        post {
            val list = parent as? View ?: return@post
            if (list.height - list.paddingTop - list.paddingBottom != height) requestLayout()
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(poll)
        release()
        super.onDetachedFromWindow()
    }

    /**
     * The page shows: on Android 4.2 a screen-off only pauses the activity (the window stays visible), so as
     * [PadWheel] it also needs the screen on, the window focus and not the app's own screen-off. [isShown]: a hidden
     * Settings screen (Hold Back to Now Playing) keeps the row attached, but the page is gone.
     */
    private fun inView(): Boolean {
        if (windowVisibility != VISIBLE || !isShown || !hasWindowFocus()) return false
        return ApiCompat.isInteractive(context) && (context as? MainActivity)?.isFakeScreenOff != true
    }

    private fun acquire() {
        if (acquired) return
        acquired = true
        if (!PadWheel.isActive) {
            ownTestMode = TestModeGuard.arm()
            if (ownTestMode) TestModeGuard.hold()
        }
        input = WheelProc.Reader(WheelProc.TEST_MODE).takeIf { it.isOpen }
        angleInput = WheelProc.Reader(WheelProc.ANGLE).takeIf { it.isOpen }
    }

    private fun release() {
        if (!acquired) return
        acquired = false
        input?.close()
        angleInput?.close()
        input = null
        angleInput = null
        fineTurn = null
        // When the pad wheel started meanwhile, the test mode is its own now
        if (ownTestMode) {
            TestModeGuard.unhold()
            if (!PadWheel.isActive) WheelProc.setTestMode(false)
        }
        ownTestMode = false
        // A touch after the return is a new touch
        mask = 0
        position = PadDecoder.NONE
        centre = null
        travel = 0
    }

    private fun read() {
        val m = (input ?: return).read().coerceAtLeast(0)
        TestModeGuard.onMask(m)
        reads++
        val p = reader.read(m, position)
        if (p == PadDecoder.NONE) travel = 0
        else if (position != PadDecoder.NONE) travel += PadDecoder.shortest(position, p)
        val c = when {
            p == PadDecoder.NONE -> null
            reader.lastGroups <= 1 -> WheelPads.turns(m and WheelPads.MASK)
            else -> p.toDouble() / PadDecoder.POSITIONS // two fingers: the group that the reader chose
        }
        // The trail: each place that the touch leaves
        val old = centre
        if (old != null && old != c) positionTrail.add(old, SystemClock.uptimeMillis())
        mask = m
        position = p
        centre = c
        angleInput?.let { a ->
            val fine = PadAngle.position(a.read())
            fineTurn = if (fine == PadDecoder.NONE) null else fine.toDouble() / PadAngle.POSITIONS
        }
    }

    /** The view is the only row of its list: it takes the list's height (known after the list's first layout). */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val list = parent as? View
        val room = if (list == null) 0 else list.height - list.paddingTop - list.paddingBottom
        val h = if (room > 0) minOf(room, (w * 0.8f).toInt()) else (w * 0.62f).toInt()
        setMeasuredDimension(w, h)
    }


    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val text = ThemeManager.getTextColorPrimary()
        val dim = ThemeManager.getTextColorSecondary()
        for (p in arrayOf(numberPaint, readoutPaint, fineReadoutPaint, headerPaint, labelPaint, valuePaint)) {
            p.typeface = ThemeManager.getCustomFont()
        }
        menuPaint.typeface = ThemeManager.getCustomFontBold()
        readoutPaint.typeface = ThemeManager.getCustomFontBold()

        // The ring at the right, with the same margin at the top, the bottom and the right (outside the button marks)
        val h = height.toFloat()
        val margin = dp(MARGIN_DP)
        val outer = h / 2 - margin - dp(MARK_ROOM_DP)
        val stroke = outer * 0.26f
        val r = outer - stroke / 2
        val inner = outer - stroke
        val cx = width - margin - dp(MARK_ROOM_DP) - outer
        val cy = h / 2

        drawPads(canvas, cx, cy, r, stroke, dim)
        drawButtonMarks(canvas, cx, cy, outer, inner - dp(22f), dim)
        drawPosition(canvas, cx, cy, r, stroke, text, now)
        drawFine(canvas, cx, cy, outer, inner, now)
        drawReadout(canvas, cx, cy, text, dim)
        drawStats(canvas, margin, cx - outer - dp(MARK_ROOM_DP) - dp(STATS_GAP_DP), h, text, dim)
    }

    /** The pads at their places ([WheelPads.padTurns]): pad i runs from i - 0.5 to i + 0.5. */
    private fun drawPads(canvas: Canvas, cx: Float, cy: Float, r: Float, stroke: Float, dim: Int) {
        val pads = WheelPads.PADS
        val lit = ThemeManager.getListButtonFocusedBg()
        val onLit = ThemeManager.getListButtonFocusedTextColor()
        ring.set(cx - r, cy - r, cx + r, cy + r)
        padPaint.strokeWidth = stroke
        // The same gap (in pixels) between the pads on all players
        val gap = Math.toDegrees(dp(PAD_GAP_DP) / r.toDouble()).toFloat()
        val numberShift = numberPaint.textSize * CAP_HALF
        for (i in 0 until pads) {
            val on = mask shr i and 1 == 1
            val centre = (WheelPads.padTurns(i.toDouble()) * 360.0).toFloat()
            val start = (WheelPads.padTurns(i - 0.5) * 360.0).toFloat()
            val sweep = ((WheelPads.padTurns(i + 0.5) * 360.0).toFloat() - start + 360f) % 360f
            padPaint.color = if (on) lit else dim
            padPaint.alpha = if (on) 255 else if (ThemeManager.isClassicLightTheme()) 60 else 90
            canvas.drawArc(ring, start - 90f + gap / 2, sweep - gap, false, padPaint)
            numberPaint.color = if (on) onLit else dim
            canvas.drawText(i.toString(), x(cx, r, centre), y(cy, r, centre) + numberShift, numberPaint)
        }
    }

    /**
     * The buttons at their real places: a tick outside the ring and a glyph inside it ([glyph]: the radius of the
     * glyphs).
     */
    private fun drawButtonMarks(canvas: Canvas, cx: Float, cy: Float, outer: Float, glyph: Float, dim: Int) {
        linePaint.color = dim
        linePaint.strokeWidth = dp(2f)
        for (k in 0 until 4) {
            val deg = k * 90f
            val a = dp(2.5f)
            val b = dp(MARK_ROOM_DP - 1.5f)
            canvas.drawLine(x(cx, outer + a, deg), y(cy, outer + a, deg), x(cx, outer + b, deg), y(cy, outer + b, deg), linePaint)
        }
        menuPaint.color = dim
        canvas.drawText("MENU", cx, cy - glyph + menuPaint.textSize * CAP_HALF, menuPaint)
        fillPaint.color = dim
        drawGlyph(canvas, nextGlyph, cx + glyph, cy)
        drawGlyph(canvas, playPauseGlyph, cx, cy + glyph)
        drawGlyph(canvas, previousGlyph, cx - glyph, cy)
    }

    private fun drawGlyph(canvas: Canvas, glyph: Path, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.drawPath(glyph, fillPaint)
        canvas.restore()
    }

    /** The position of the mask: an open circle on the pads (the number stays readable), with the fading trail. */
    private fun drawPosition(canvas: Canvas, cx: Float, cy: Float, r: Float, stroke: Float, text: Int, now: Long) {
        val radius = stroke * 0.36f
        linePaint.color = text
        linePaint.strokeWidth = dp(1.5f)
        for (i in 0 until positionTrail.size) {
            val s = positionTrail.strength(i, now)
            if (s <= 0f) continue
            val deg = (positionTrail.turn(i) * 360).toFloat()
            linePaint.alpha = (s * 110).toInt()
            canvas.drawCircle(x(cx, r, deg), y(cy, r, deg), radius, linePaint)
        }
        val deg = ((centre ?: return) * 360.0).toFloat()
        linePaint.alpha = 255
        linePaint.strokeWidth = dp(2.5f)
        canvas.drawCircle(x(cx, r, deg), y(cy, r, deg), radius, linePaint)
    }

    /** The fine angle ([fineTurn]): an orange line across the pads and a dot inside the ring, with a fading trail. */
    private fun drawFine(canvas: Canvas, cx: Float, cy: Float, outer: Float, inner: Float, now: Long) {
        val head = inner - dp(9f)
        fillPaint.color = FINE_COLOR
        for (i in 0 until fineTrail.size) {
            val s = fineTrail.strength(i, now)
            if (s <= 0f) continue
            val deg = (fineTrail.turn(i) * 360).toFloat()
            fillPaint.alpha = (s * 200).toInt()
            canvas.drawCircle(x(cx, head, deg), y(cy, head, deg), dp(1.5f) + dp(1.5f) * s, fillPaint)
        }
        fillPaint.alpha = 255
        val turn = fineTurn ?: return
        val deg = (turn * 360).toFloat()
        linePaint.color = FINE_COLOR
        linePaint.strokeWidth = dp(3f)
        val a = inner - dp(3f)
        val b = outer + dp(3f)
        canvas.drawLine(x(cx, a, deg), y(cy, a, deg), x(cx, b, deg), y(cy, b, deg), linePaint)
        canvas.drawCircle(x(cx, head, deg), y(cy, head, deg), dp(4f), fillPaint)
    }

    /** In the centre: the position in degrees ("–" with no touch), and the fine angle under it when there is one. */
    private fun drawReadout(canvas: Canvas, cx: Float, cy: Float, text: Int, dim: Int) {
        val fine = fineTurn
        val big = readoutPaint.textSize * CAP_HALF
        val baseline = if (fine == null) cy + big else cy + big - dp(9f)
        val c = centre
        if (c == null) {
            readoutPaint.color = dim
            canvas.drawText("–", cx, baseline, readoutPaint)
        } else {
            readoutPaint.color = text
            canvas.drawText(degrees(c * 360.0), cx, baseline, readoutPaint)
        }
        if (fine != null) {
            fineReadoutPaint.color = FINE_COLOR
            canvas.drawText(fineDegrees(fine), cx, baseline + dp(22f), fineReadoutPaint)
        }
    }

    /** The numbers, left of the ring, between [left] and [right]: a label column and a value column. */
    private fun drawStats(canvas: Canvas, areaLeft: Float, right: Float, h: Float, text: Int, dim: Int) {
        val pads = WheelPads.PADS
        val rows = ArrayList<Pair<String, String>>(7)
        if (input != null) {
            rows += "Mask" to String.format(Locale.ROOT, "0x%0${(pads + 3) / 4}X", mask)
            rows += "Pads" to (0 until pads).filter { mask shr it and 1 == 1 }.joinToString(" ").ifEmpty { "–" }
            rows += PAD_CENTRE to (centre?.let { degrees(it * 360.0) } ?: "–")
            if (fineSeen || angleInput != null) rows += CHIP_ANGLE to (fineTurn?.let { fineDegrees(it) } ?: "–")
            rows += "Groups" to reader.lastGroups.toString()
            rows += "Turn" to String.format(Locale.ROOT, "%+.2f", travel.toDouble() / PadDecoder.POSITIONS)
            rows += "Reads" to reads.toString()
        }
        val header = "$pads pads · ${PadDecoder.POSITIONS} positions"
        var labelWidth = 0f
        for ((label, _) in rows) labelWidth = max(labelWidth, labelPaint.measureText(label))
        // The block in the middle of its space: its width from the labels and a typical wide value (no move at each read)
        val block = max(headerPaint.measureText(header),
            labelWidth + dp(LABEL_GAP_DP) + dp(ICON_DP) + valuePaint.measureText(WIDE_VALUE))
        val left = areaLeft + max(0f, (right - areaLeft - block) / 2)
        val lines = if (input == null) 2 else rows.size
        val lineHeight = dp(25f)
        val headerGap = dp(10f)
        val blockHeight = headerPaint.textSize + headerGap + lineHeight * (lines - 1) + labelPaint.textSize
        var y = (h - blockHeight) / 2 + headerPaint.textSize
        headerPaint.color = dim
        drawFitted(canvas, header, left, y, right - left, headerPaint)
        y += headerGap + labelPaint.textSize

        if (input == null) {
            valuePaint.color = text
            drawFitted(canvas, "No pad data", left, y, right - left, valuePaint)
            labelPaint.color = dim
            drawFitted(canvas, WheelProc.TEST_MODE.path, left, y + lineHeight, right - left, labelPaint)
            return
        }
        val valueX = left + labelWidth + dp(LABEL_GAP_DP)
        labelPaint.color = dim
        for ((label, value) in rows) {
            canvas.drawText(label, left, y, labelPaint)
            // The two places of the thumb: the same mark as on the ring before the value (a legend)
            val iconY = y - valuePaint.textSize * CAP_HALF
            val x = when (label) {
                PAD_CENTRE -> {
                    linePaint.color = text
                    linePaint.alpha = 255
                    linePaint.strokeWidth = dp(1.5f)
                    canvas.drawCircle(valueX + dp(4.5f), iconY, dp(4f), linePaint)
                    valueX + dp(ICON_DP)
                }
                CHIP_ANGLE -> {
                    linePaint.color = FINE_COLOR
                    linePaint.strokeWidth = dp(2f)
                    canvas.drawLine(valueX + dp(4.5f), iconY - dp(6f), valueX + dp(4.5f), iconY + dp(6f), linePaint)
                    fillPaint.color = FINE_COLOR
                    fillPaint.alpha = 255
                    canvas.drawCircle(valueX + dp(4.5f), iconY - dp(2f), dp(2.5f), fillPaint)
                    valueX + dp(ICON_DP)
                }
                else -> valueX
            }
            valuePaint.color = if (label == CHIP_ANGLE) FINE_COLOR else text
            drawFitted(canvas, value, x, y, right - x, valuePaint)
            y += lineHeight
        }
    }

    /** Draws [s], narrower when it is wider than [maxWidth]. */
    private fun drawFitted(canvas: Canvas, s: String, x: Float, y: Float, maxWidth: Float, paint: Paint) {
        paint.textScaleX = 1f
        val w = paint.measureText(s)
        if (w > maxWidth && maxWidth > 0) paint.textScaleX = maxWidth / w
        canvas.drawText(s, x, y, paint)
        paint.textScaleX = 1f
    }

    /** A point at [radius] from the centre, [deg] degrees clockwise from 12 o'clock. */
    private fun x(cx: Float, radius: Float, deg: Float) = cx + radius * sin(Math.toRadians(deg.toDouble())).toFloat()
    private fun y(cy: Float, radius: Float, deg: Float) = cy - radius * cos(Math.toRadians(deg.toDouble())).toFloat()

    private companion object {
        const val POLL_MS = 20L
        /** Out of view: a check for the return only. */
        const val IDLE_MS = 250L
        /** How long a point of a trail shows. */
        const val TRAIL_MS = 450L
        /** Room around the ring for the button marks. */
        const val MARK_ROOM_DP = 9f
        /** The margin round the ring and left of the stats. */
        const val MARGIN_DP = 24f
        private const val WIDE_VALUE = "348.0°"
        /** Room for the legend mark before a value. */
        const val ICON_DP = 13f
        /** Between a label and its value, and between the stats and the button marks of the ring. */
        const val LABEL_GAP_DP = 8f
        const val STATS_GAP_DP = 10f
        /** The centre of the touched pads (the open circle on the ring; 30 positions a turn on the Y2). */
        const val PAD_CENTRE = "Pad centre"
        /** The wheel chip's own angle (the orange mark; Y2 with the Classy wheel firmware, 600 steps a turn). */
        const val CHIP_ANGLE = "Chip angle"
        const val PAD_GAP_DP = 4f
        const val GLYPH_DP = 9f
        /** Half the cap height of Nimbus Sans, in em: the baseline shift that centres digits and capitals. */
        const val CAP_HALF = 0.36f
        /** The fine angle: orange, apart from the blue of the lit pads in both themes. */
        const val FINE_COLOR = 0xFFFF9500.toInt()

        /** Degrees with one decimal only when they are not whole (22.5° steps on the Y1). */
        fun degrees(d: Double): String =
            if (abs(d - d.roundToLong()) < 1e-6) "${d.roundToLong()}°" else String.format(Locale.ROOT, "%.1f°", d)

        fun fineDegrees(turn: Double): String = String.format(Locale.ROOT, "%.1f°", turn * 360)
    }
}
