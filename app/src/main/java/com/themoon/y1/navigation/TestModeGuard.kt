package com.themoon.y1.navigation

import android.os.SystemClock

/**
 * Keeps the wheel controller in its test mode ([WheelProc.TEST_MODE]), for all its users: [PadWheel], the games
 * ([com.themoon.y1.games.WheelSensor]) and Wheel Test ([com.themoon.y1.views.WheelTestView]); the same on the Y1 and Y2.
 *
 * A screen-on puts the controller back to steps (the kernel's resume), but the kernel's flag stays on: the mask then
 * stays 0, and the wheel sends its own step keys. The controller can wake up some seconds after the screen (up to 5 s,
 * measured on a Y2), after an arm at the screen-on. The sign: a wheel step key with no pad in the mask in the
 * [REAL_STEP_MS] before it ([isRealStep]). In the test mode a step key comes only with a thumb on the pads (the Y2
 * repeats the last key at each mask change, also at the lift; the Y1 keeps its steps). Only the mask counts: the Y2's
 * angle ([WheelProc.ANGLE]) also shows the thumb when the controller is back to steps.
 */
object TestModeGuard {
    /** A step key is a real step when no pad was in the mask in this time before it. */
    const val REAL_STEP_MS = 150L
    /** The mask comes up to ~20 ms after the key (the poll): decide this long after it. */
    const val CHECK_MS = 60L
    /** At most one arm in this time: an arm with a thumb on the wheel can make the controller lose the thumb. */
    const val REARM_MIN_MS = 500L
    /**
     * No arm and no pad poll in this time after a screen-on: the wheel sends its step keys. An arm and the poll while
     * the controller and the display wake up made the Y2's GPU stop for 3–14 s (Mali "GP Job / Frame didn't finished
     * in 1000000 us"): the screen froze and the keys (also POWER) came late.
     */
    const val SCREEN_ON_WAIT_MS = 1000L

    /** Uptime of the last read with a pad in the mask (any poll thread). */
    @Volatile
    var lastPadMs = 0L
        private set

    @Volatile
    var lastArmMs = 0L
        private set

    /** Users of the test mode other than [PadWheel] (Wheel Test in Wheel Mode Classic, a game). */
    @Volatile
    private var holders = 0

    /** A mask was read: a pad in it counts as the thumb. */
    fun onMask(mask: Int, nowMs: Long = SystemClock.uptimeMillis()) {
        if (mask > 0) lastPadMs = nowMs
    }

    /**
     * Test mode on: 0, then 1. A write of 1 alone does nothing on the Y2 kernel when its flag is on already (the
     * controller back to steps after a screen-on). False when the file is missing or a write fails.
     */
    fun arm(nowMs: Long = SystemClock.uptimeMillis()): Boolean {
        lastArmMs = nowMs
        return WheelProc.setTestMode(false) && WheelProc.setTestMode(true)
    }

    /** A user other than [PadWheel] starts ([hold]) or ends ([unhold]) its use of the test mode. */
    fun hold() {
        holders++
    }

    fun unhold() {
        if (holders > 0) holders--
    }

    /** True while a user other than [PadWheel] needs the test mode: [PadWheel.filterKey] then checks its step keys. */
    val isHeld: Boolean get() = holders > 0

    /** True when a step key at [keyMs] is a real step: no pad in the mask since [REAL_STEP_MS] before it. */
    fun isRealStep(keyMs: Long, lastPadMs: Long): Boolean = lastPadMs < keyMs - REAL_STEP_MS

    /** True when the pads may be used again: [SCREEN_ON_WAIT_MS] after the last screen-on. */
    fun screenOnWaitDone(nowMs: Long, screenOnMs: Long): Boolean = nowMs - screenOnMs >= SCREEN_ON_WAIT_MS

    /** True when an arm may come now ([REARM_MIN_MS] after the last one). */
    fun mayArm(nowMs: Long, lastArmMs: Long): Boolean = nowMs - lastArmMs >= REARM_MIN_MS

    /**
     * For a wheel step key, [CHECK_MS] after it: arm when it was a real step (the controller is back to steps). True
     * when it was a real step, also when the arm had to wait.
     */
    fun checkStep(keyMs: Long, nowMs: Long = SystemClock.uptimeMillis()): Boolean {
        if (!isRealStep(keyMs, lastPadMs)) return false
        if (mayArm(nowMs, lastArmMs)) arm(nowMs)
        return true
    }
}
