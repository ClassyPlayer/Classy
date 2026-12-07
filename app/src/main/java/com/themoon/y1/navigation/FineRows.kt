package com.themoon.y1.navigation

import kotlin.math.abs
import kotlin.math.min

/**
 * Wheel Mode Fine: where the thumb is between two rows. The focus moves to the next row when the thumb leaves a row,
 * and the highlight then follows the thumb from the row it left to that row ([Target.follow]). It is aligned with a
 * row at the end of the travel, or back at the row it left; at a lift it snaps to the nearer one ([settle]).
 */
class FineRows(private val target: Target) {

    enum class Step {
        /** The focus moved and the highlight waits for [Target.follow]. */
        HELD,
        /** The screen stepped but its highlight cannot follow. */
        MOVED,
        /** The rest of the move does not count: the list end, or the letter jump started. */
        NONE,
    }

    interface Target {
        /** Moves the focus one row. */
        fun step(direction: Int): Step

        /** True while the highlight of the last [step] still waits. */
        fun isHeld(): Boolean

        /** The highlight shows [progress] (0..1) of the way to the focused row. */
        fun follow(progress: Float)

        /** The highlight is aligned with a row. */
        fun aligned()

        /** The highlight glides to the focused row by itself, then it is aligned. */
        fun land()
    }

    private var direction = 0
    private var done = 0
    private var rowPositions = 1
    private var held = false

    /** The thumb moved [positions] (signed); a row is [k] positions. */
    fun move(positions: Int, k: Int) {
        if (k <= 0) return
        if (held && !target.isHeld()) reset() // the list changed under the thumb
        rowPositions = k
        var rest = positions
        while (rest != 0) {
            val s = Integer.signum(rest)
            if (direction == 0) {
                val step = target.step(s)
                // At the list end no travel counts: a turn back moves at once
                if (step == Step.NONE) return
                held = step == Step.HELD
                direction = s
                done = 0
            }
            val forward = s == direction
            val take = min(abs(rest), if (forward) k - done else done)
            rest -= s * take
            done += if (forward) take else -take
            if (done == k) {
                if (held) {
                    target.follow(1f)
                    target.aligned()
                }
                reset()
            } else if (done == 0) {
                // Back at the row it left: the focus (or a picked-up row) goes back there
                if (target.step(-direction) == Step.HELD) {
                    target.follow(1f)
                    target.aligned()
                }
                reset()
            } else if (held) {
                target.follow(done.toFloat() / k)
            }
        }
    }

    /** The thumb lifted (or a button was pressed): snap to the nearer row. */
    fun settle() {
        if (direction != 0 && held && target.isHeld() && (done * 2 >= rowPositions || target.step(-direction) == Step.HELD)) target.land()
        reset()
    }

    fun reset() {
        direction = 0
        done = 0
        held = false
    }
}
