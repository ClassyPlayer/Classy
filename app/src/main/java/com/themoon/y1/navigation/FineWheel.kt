package com.themoon.y1.navigation

/**
 * A screen that is not a list but follows the thumb between two of its steps in Wheel Mode Fine (Cover Flow):
 * [PadWheel] counts its steps with a [FineRows] of its own. [com.themoon.y1.controllers.ScreenController.fineWheel]
 * gives it; null: the screen gets whole steps.
 *
 * Each step comes as a wheel key, as for a list, so the sleep timer, the backlight timer and the screen-off see it.
 * While [PadWheel.isFineScreenStep] is true the screen moves one step of the key's direction (the thumb is too fast
 * to follow when [PadWheel.fineScreenFast]) and tells the result with [PadWheel.fineStepDone]: [FineRows.Step.HELD]
 * (it waits for [follow]), [FineRows.Step.MOVED] or [FineRows.Step.NONE] (the rest of the move does not count: a
 * letter jump started). A key that no screen takes is [FineRows.Step.NONE].
 */
interface FineWheel {
    /** True while the screen waits for [follow] (and shows). */
    fun isHeld(): Boolean

    /** The screen shows [progress] (0..1) of the way to the step. */
    fun follow(progress: Float)

    /** The screen is at the step: the click. */
    fun aligned()

    /** The screen moves to the step by itself, then clicks. */
    fun land()

    /** Forgets the thumb (no click): the screen moves to the step. */
    fun drop()
}
