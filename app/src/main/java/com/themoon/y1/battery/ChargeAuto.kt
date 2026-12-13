package com.themoon.y1.battery

/**
 * Charge Speed Auto: the limit steps down as the battery warms (Y2 battery 1300 mAh: 650 mA is 0.5 C, 400 mA 0.3 C).
 * Lithium-ion ages about twice as fast for each 10 C more, and the current is the heat. A step up needs the battery
 * [HYSTERESIS] cooler than the step's threshold, so the limit does not flip back and forth.
 *
 * shortcut: the temperatures and limits are first estimates, tune them from Charge Monitor logs of a charge.
 */
object ChargeAuto {
    /** The limit (mA, -1 = none) of each step. */
    val LIMITS = intArrayOf(-1, 650, 400, 200)
    /** From this battery temperature (0.1 C) up: step 1, 2, 3. */
    private val UP = intArrayOf(320, 370, 410)
    private const val HYSTERESIS = 20
    /** The step when the temperature cannot be read: not full speed. */
    private const val UNKNOWN_STEP = 2

    @Volatile private var step = 0

    /** The limit for the temperature now ([temp] in 0.1 C, null = unknown); keeps the step it is in. */
    fun next(temp: Int?): Int {
        step = stepFor(step, temp)
        return LIMITS[step]
    }

    fun stepFor(previous: Int, temp: Int?): Int {
        if (temp == null) return UNKNOWN_STEP
        var s = previous
        while (s < UP.size && temp >= UP[s]) s++
        while (s > 0 && temp < UP[s - 1] - HYSTERESIS) s--
        return s
    }
}
