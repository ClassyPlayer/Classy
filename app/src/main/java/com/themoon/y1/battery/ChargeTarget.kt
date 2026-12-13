package com.themoon.y1.battery

/**
 * Settings → Battery → Charge Target (Y2): the PMIC temperature that Charge Speed Auto keeps ([ChargeAuto]). The PMIC
 * (the charger's chip) is normally at about 40 C; 45 C is reasonable, 55 C is high. Auto limits the charge from the target.
 */
object ChargeTarget {
    const val MIN = 35
    const val MAX = 55
    const val DEFAULT = 40

    /** AppPrefs key. */
    const val PREF = "charge_target"

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)

    /** The value after a wheel step of [delta] (one degree a step), inside the range. */
    fun step(value: Int, delta: Int): Int = clamp(value + if (delta > 0) 1 else -1)
}
