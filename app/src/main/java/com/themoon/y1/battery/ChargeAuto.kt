package com.themoon.y1.battery

import java.io.File

/**
 * Charge Speed Auto: the limit steps down as the player warms (Y2 battery 1300 mAh: 650 mA is 0.5 C, 400 mA 0.3 C).
 * Lithium-ion ages about twice as fast for each 10 C more, and the current is the heat. The Y2 has no working battery
 * sensor (the kernel always says 25.0 C), so the temperature is the PMIC zone (the charger's chip, next to the battery;
 * the CPU zone is not used: it follows the load, and it is bad for a while after sleep), [pmic].
 * The steps are set by the target temperature ([ChargeTarget]: 35 to 55 C, Settings → Battery → Charge Target, 40 C at
 * first): 650 mA from it, 400 mA from 5 C over it, 200 mA from 10 C over it. A step up needs the temperature [HYSTERESIS] under the step's
 * threshold, so the limit does not flip back and forth.
 *
 * shortcut: the limits are first estimates, tune them from Charge Monitor logs of a charge.
 */
object ChargeAuto {
    /** The limit (mA, -1 = none) of each step. */
    val LIMITS = intArrayOf(-1, 650, 400, 200)
    /** Step 1, 2, 3 start this far (0.1 C) over the target. */
    private val OFFSETS = intArrayOf(0, 50, 100)
    private const val HYSTERESIS = 20
    /** The step when the temperature cannot be read: not full speed. */
    private const val UNKNOWN_STEP = 2

    @Volatile private var step = 0

    private const val ZONES = "/sys/class/thermal"

    /** The temperature (0.1 C) of the thermal zone of a [type] ("mtktscpu", "mtktspmic"); null when there is none. */
    fun zone(type: String): Int? {
        for (i in 0..9) {
            try {
                if (File("$ZONES/thermal_zone$i/type").readText().trim() == type) {
                    return File("$ZONES/thermal_zone$i/temp").readText().trim().toIntOrNull()?.div(100)
                }
            } catch (_: Exception) {
                // No such zone
            }
        }
        return null
    }

    /** A reading under this (0.1 C) is a bad one: a zone can give 0 to 20 C for a while after sleep, the Y2 is never that cool. */
    private const val PLAUSIBLE = 200

    /** The PMIC temperature (0.1 C); null when it cannot be read or is not plausible (the step is then [UNKNOWN_STEP]). */
    fun pmic(): Int? = plausible(zone("mtktspmic"))

    fun plausible(temp: Int?): Int? = temp?.takeIf { it >= PLAUSIBLE }

    /** The limit for the temperature now ([temp] in 0.1 C, null = unknown) and the [target] (0.1 C); keeps the step it is in. */
    fun next(temp: Int?, target: Int): Int {
        step = stepFor(step, temp, target)
        return LIMITS[step]
    }

    fun stepFor(previous: Int, temp: Int?, target: Int): Int {
        if (temp == null) return UNKNOWN_STEP
        var s = previous
        while (s < OFFSETS.size && temp >= target + OFFSETS[s]) s++
        while (s > 0 && temp < target + OFFSETS[s - 1] - HYSTERESIS) s--
        return s
    }
}
