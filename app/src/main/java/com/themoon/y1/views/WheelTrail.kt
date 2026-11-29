package com.themoon.y1.views

/**
 * The last points of a finger on the wheel, for a trail that fades out in [fadeMs] (Settings → Developer → Wheel Test).
 * A point is in turns: clockwise from 12 o'clock, in [0, 1). It keeps the last [capacity] points; no allocation after
 * it is made, so the view can add and draw points on each poll.
 */
class WheelTrail(private val capacity: Int, private val fadeMs: Long) {
    private val turns = DoubleArray(capacity)
    private val times = LongArray(capacity)
    private var next = 0

    /** The points that it keeps, old and new: index 0 is the oldest. */
    var size = 0
        private set

    fun add(turn: Double, timeMs: Long) {
        turns[next] = turn
        times[next] = timeMs
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    fun clear() {
        size = 0
        next = 0
    }

    private fun slot(i: Int) = (next - size + i + capacity) % capacity

    /** Point [i] (0 = the oldest kept). */
    fun turn(i: Int): Double = turns[slot(i)]

    /** How much of point [i] shows at [nowMs]: 1 when it is new, down to 0 after [fadeMs] (and for a time to come). */
    fun strength(i: Int, nowMs: Long): Float {
        val age = nowMs - times[slot(i)]
        if (age < 0 || age >= fadeMs) return 0f
        return 1f - age.toFloat() / fadeMs
    }
}
