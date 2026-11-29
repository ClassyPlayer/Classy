package com.themoon.y1.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.PowerManager
import android.view.View
import com.themoon.y1.MainActivity
import com.themoon.y1.ThemeManager
import com.themoon.y1.games.WheelPads
import com.themoon.y1.games.WheelSensor
import com.themoon.y1.navigation.PadDecoder
import com.themoon.y1.navigation.PadWheel
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Settings → Developer → Wheel Test: the wheel's touch pads as a ring, as the touch test of a phone. A touched pad is
 * lit; the dot is the position that [PadWheel] reads from the mask ([PadDecoder], half a pad). The text gives the
 * player's pads, the mask and the turn of the touch.
 *
 * It reads /proc/tpd_testAdcCh about 50 times a second while it shows. When the pad wheel does not run (Wheel Mode
 * Classic), it turns the test mode on itself, and off when it goes.
 */
class WheelTestView(context: Context) : View(context) {
    private val file = File("/proc/tpd_testAdcCh")
    private var input: RandomAccessFile? = null
    private val buffer = ByteArray(32)
    private val reader = PadDecoder.Reader()
    private var ownTestMode = false

    private var mask = 0
    private var position = PadDecoder.NONE
    /** Positions since the thumb touched (clockwise positive). */
    private var travel = 0
    private var reads = 0

    private val density = resources.displayMetrics.density
    private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * density }
    private val ring = RectF()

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
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(poll)
        release()
        super.onDetachedFromWindow()
    }

    /**
     * The page shows: on Android 4.2 a screen-off only pauses the activity (the window stays visible), so as
     * [PadWheel] it also needs the screen on, the window focus and not the app's own screen-off.
     */
    private fun inView(): Boolean {
        if (windowVisibility != VISIBLE || !hasWindowFocus()) return false
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        @Suppress("DEPRECATION")
        val screenOn = pm == null || (if (Build.VERSION.SDK_INT >= 20) pm.isInteractive else pm.isScreenOn)
        return screenOn && (context as? MainActivity)?.isFakeScreenOff != true
    }

    private fun acquire() {
        if (acquired) return
        acquired = true
        if (file.exists() && !PadWheel.isActive) ownTestMode = write(true)
        input = try {
            RandomAccessFile(file, "r")
        } catch (_: Exception) {
            null
        }
    }

    private fun release() {
        if (!acquired) return
        acquired = false
        try {
            input?.close()
        } catch (_: Exception) {}
        input = null
        // When the pad wheel started meanwhile, the test mode is its own now
        if (ownTestMode && !PadWheel.isActive) write(false)
        ownTestMode = false
        // A touch after the return is a new touch
        mask = 0
        position = PadDecoder.NONE
        travel = 0
    }

    private fun write(on: Boolean): Boolean = try {
        FileOutputStream(file).use { it.write(if (on) '1'.code else '0'.code) }
        true
    } catch (_: Exception) {
        false
    }

    private fun read() {
        val f = input ?: return
        val m = try {
            f.seek(0)
            val n = f.read(buffer)
            if (n > 0) WheelSensor.parseMask(buffer, n) else 0
        } catch (_: Exception) {
            0
        }
        reads++
        val p = reader.read(m, position)
        if (p == PadDecoder.NONE) travel = 0
        else if (position != PadDecoder.NONE) travel += PadDecoder.shortest(position, p)
        mask = m
        position = p
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * 0.62f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val pads = WheelPads.PADS
        val text = ThemeManager.getTextColorPrimary()
        val dim = ThemeManager.getTextColorSecondary()
        val lit = ThemeManager.getListButtonFocusedBg()
        val h = height.toFloat()
        val stroke = h * 0.12f
        val r = h / 2 - stroke / 2 - 4 * density
        val cx = width - h / 2
        val cy = h / 2
        ring.set(cx - r, cy - r, cx + r, cy + r)
        padPaint.strokeWidth = stroke

        // The pads, clockwise from 12 o'clock: pad i is centred (i - PAD_AT_TOP) / PADS turns from the top
        val sweep = 360f / pads
        for (i in 0 until pads) {
            val centre = ((i - WheelPads.PAD_AT_TOP) / pads * 360.0).toFloat() - 90f
            padPaint.color = if (mask shr i and 1 == 1) lit else dim
            padPaint.alpha = if (mask shr i and 1 == 1) 255 else 70
            canvas.drawArc(ring, centre - sweep / 2 + 1.5f, sweep - 3f, false, padPaint)
        }
        if (position != PadDecoder.NONE) {
            val a = Math.toRadians(position * 360.0 / PadDecoder.POSITIONS - 90.0)
            dotPaint.color = text
            canvas.drawCircle(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), stroke * 0.32f, dotPaint)
        }

        // The numbers, left of the ring
        val lines = if (input == null) listOf("No pad data", file.path) else listOf(
            "$pads pads, ${PadDecoder.POSITIONS} positions",
            "Mask 0x" + Integer.toHexString(mask),
            "Pads " + (0 until pads).filter { mask shr it and 1 == 1 }.joinToString(" ").ifEmpty { "-" },
            "Position " + if (position == PadDecoder.NONE) "-" else position.toString(),
            "Groups ${reader.lastGroups}",
            "Turn %+.2f".format(travel.toDouble() / PadDecoder.POSITIONS),
            "Reads $reads",
        )
        val lineHeight = textPaint.textSize * 1.35f
        val left = 10 * density
        var y = (h - lineHeight * lines.size) / 2 + textPaint.textSize
        textPaint.color = text
        val maxWidth = min(cx - r - stroke, width.toFloat()) - left
        for (line in lines) {
            textPaint.textScaleX = 1f
            val w = textPaint.measureText(line)
            if (w > maxWidth) textPaint.textScaleX = maxWidth / w
            canvas.drawText(line, left, y, textPaint)
            y += lineHeight
        }
        textPaint.textScaleX = 1f
    }

    private companion object {
        const val POLL_MS = 20L
        /** Out of view: a check for the return only. */
        const val IDLE_MS = 250L
    }
}
