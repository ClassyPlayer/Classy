package com.themoon.y1.games

import android.os.SystemClock
import com.themoon.y1.navigation.PadSource
import com.themoon.y1.navigation.TestModeGuard
import com.themoon.y1.navigation.WheelProc

/**
 * The wheel as a position sensor, for the games ([WheelTracker] turns its positions into [GameInput]). The positions
 * come from a [PadSource], as in the menus: the controller's angle when the player has it, else the pad mask.
 *
 * The wheel controller has a test mode, switched by the kernel's /proc/tpd_testAdcCh ([WheelProc.TEST_MODE]; on the Y1
 * from the Classy ROM's kernel module): it then reports which of its touch pads ([WheelPads.geometry]: Y2 15, Y1 8) a
 * finger covers. While it is on (Y2; the Y1 keeps its step keys, and the game drops them too):
 * - the wheel sends no steps (the app's lists do not scroll): [stop] it before a menu of the app;
 * - every change of the mask repeats the last step key (DPAD_LEFT / DPAD_RIGHT): the game drops those keys;
 * - a screen-on puts the controller back to steps (the kernel's resume): [start] it again after the screen was off;
 *   when the controller wakes up later than that, its first step key arms it again ([TestModeGuard]).
 *
 * [start] is false without that file (another device or kernel): the game keeps the scroll steps.
 */
class WheelSensor(private val onInputs: (List<GameInput>) -> Unit) {
    @Volatile
    private var thread: Thread? = null
    private var source: PadSource? = null
    private var tracker: WheelTracker? = null

    val isActive: Boolean get() = thread != null

    fun start(): Boolean {
        if (thread != null) return true
        if (!setTestMode(true)) return false
        TestModeGuard.hold()
        val s = PadSource.open()
        val t = WheelTracker(s.follower())
        source = s
        tracker = t
        thread = Thread({ poll(s, t) }, "WheelSensor").also { it.start() }
        return true
    }

    /** Back to scroll steps; a finger on the wheel lifts for the game. */
    fun stop() {
        val t = thread ?: return
        thread = null
        try {
            t.join(200)
        } catch (_: InterruptedException) {}
        source?.close()
        source = null
        TestModeGuard.unhold()
        setTestMode(false)
        val lift = tracker?.lift().orEmpty()
        tracker = null
        if (lift.isNotEmpty()) onInputs(lift)
    }

    private fun poll(source: PadSource, tracker: WheelTracker) {
        while (thread === Thread.currentThread()) {
            val inputs = tracker.onPosition(source.read(tracker.near), SystemClock.uptimeMillis())
            if (inputs.isNotEmpty()) onInputs(inputs)
            try {
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                return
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
            val ok = if (on) TestModeGuard.arm() else WheelProc.setTestMode(false)
            if (!ok) FliwheelBridge.log("wheel test mode ${if (on) "on" else "off"} failed")
            return ok
        }
    }
}
