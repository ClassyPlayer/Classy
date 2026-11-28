package com.themoon.y1.controllers.settings

/**
 * Settings → General → System Update → Current Version: [taps] pushes, each at most [gapMs] after the one before, turn
 * on the Developer options (as Build number does on Android).
 */
class DeveloperUnlock(private val taps: Int = TAPS, private val gapMs: Long = GAP_MS) {
    private var count = 0
    private var lastMs = 0L

    /** A push at [nowMs] (uptime); true at the push that completes the count (the count then starts again). */
    fun push(nowMs: Long): Boolean {
        count = if (count > 0 && nowMs - lastMs <= gapMs) count + 1 else 1
        lastMs = nowMs
        if (count < taps) return false
        count = 0
        return true
    }

    companion object {
        const val TAPS = 7
        const val GAP_MS = 1500L
    }
}
