package com.themoon.y1.battery

import java.io.File

/**
 * Charge Speed Auto: the limit steps down as the player warms (Y2 battery 1300 mAh: 650 mA is 0.5 C, 400 mA 0.3 C).
 * Lithium-ion ages about twice as fast for each 10 C more, and the current is the heat. The Y2 has no working battery
 * sensor (the kernel always says 25.0 C), so the temperature is the PMIC zone (the charger's chip, next to the battery;
 * the CPU zone is not used: it follows the load, and it is bad for a while after sleep), [pmic]. A step up needs it [HYSTERESIS] cooler than the step's threshold, so the limit does not flip back and forth.
 *
 * shortcut: the temperatures and limits are first estimates (30 C is the first step), tune them from Charge Monitor logs of a charge.
 */
object ChargeAuto {
    /** The limit (mA, -1 = none) of each step. */
    val LIMITS = intArrayOf(-1, 650, 400, 200)
    /** From this battery temperature (0.1 C) up: step 1, 2, 3. */
    private val UP = intArrayOf(300, 350, 400)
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
