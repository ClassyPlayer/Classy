package com.themoon.y1.games

import android.os.SystemClock
import com.themoon.y1.navigation.WheelProc

/**
 * The wheel as a position sensor, for the games ([WheelTracker] turns its pad masks into [GameInput]).
 *
 * The wheel controller has a test mode, switched by the kernel's /proc/tpd_testAdcCh ([WheelProc.TEST_MODE]; on the Y1
 * from the Classy ROM's kernel module): it then reports which of its touch pads ([WheelPads.geometry]: Y2 15, Y1 8) a
 * finger covers. While it is on (Y2; the Y1 keeps its step keys, and the game drops them too):
 * - the wheel sends no steps (the app's lists do not scroll): [stop] it before a menu of the app;
 * - every change of the mask repeats the last step key (DPAD_LEFT / DPAD_RIGHT): the game drops those keys;
 * - a screen-on puts the controller back to steps (the kernel's resume): [start] it again after the screen was off.
 *
 * [start] is false without that file (another device or kernel): the game keeps the scroll steps.
 */
class WheelSensor(private val onInputs: (List<GameInput>) -> Unit) {
    @Volatile
    private var thread: Thread? = null
    private val tracker = WheelTracker()

    val isActive: Boolean get() = thread != null

    fun start(): Boolean {
        if (thread != null) return true
        if (!setTestMode(true)) return false
        thread = Thread({ poll() }, "WheelSensor").also { it.start() }
        return true
    }

    /** Back to scroll steps; a finger on the wheel lifts for the game. */
    fun stop() {
        val t = thread ?: return
        thread = null
        try {
            t.join(200)
        } catch (_: InterruptedException) {}
        setTestMode(false)
        val lift = tracker.lift()
        if (lift.isNotEmpty()) onInputs(lift)
    }

    private fun poll() {
        WheelProc.Reader(WheelProc.TEST_MODE).use { file ->
            while (thread === Thread.currentThread()) {
                // The pads a finger covers; 0 with no finger, or when the file says "Not in test mode" (-1)
                val inputs = tracker.onMask(file.read().coerceAtLeast(0), SystemClock.uptimeMillis())
                if (inputs.isNotEmpty()) onInputs(inputs)
                try {
                    Thread.sleep(POLL_MS)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    companion object {
        private const val POLL_MS = 4L

        /** Back to scroll steps, at the app start: after the app died during a game, the wheel is still in test mode. */
        fun resetTestMode() {
            WheelProc.setTestMode(false)
        }

        private fun setTestMode(on: Boolean): Boolean {
            if (!WheelProc.TEST_MODE.exists()) return false
            val ok = WheelProc.setTestMode(on)
            if (!ok) FliwheelBridge.log("wheel test mode ${if (on) "on" else "off"} failed")
            return ok
        }
    }
}
