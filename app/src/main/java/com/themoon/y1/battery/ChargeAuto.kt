package com.themoon.y1.battery

import java.io.File

/**
 * Charge Speed Auto: a controller that uses all the charging power while the PMIC is under the target temperature and
 * lowers the limit as it passes it (Y2 battery 1300 mAh). Lithium-ion ages about twice as fast for each 10 C more, and the
 * current is the heat. The Y2 has no working battery sensor (the kernel always says 25.0 C), so the temperature is the
 * PMIC zone (the charger's chip, next to the battery; the CPU zone follows the load and is bad for a while after sleep),
 * [pmic]; the target is [ChargeTarget] (35 to 55 C, Settings → Battery → Charge Target).
 *
 * Each [update] (every [UPDATE_MS] while a charger is in) changes the limit by KI mA for each degree under the target (a
 * negative change over it) and KD mA for each degree the PMIC rose since the last update (the PMIC lags the current:
 * this lowers the limit before the target is passed). The limit stays between [MIN_MA] and [MAX_MA]; at [MAX_MA] there is no
 * limit (-1). Over the target it goes under [MIN_MA], down to a pause ([ChargeSpeed.OFF_MA]: a 200 mA charge still heats a
 * PMIC that is 5 C over; [ChargeSpeed.autoLimit] keeps the pause away from a low battery). It starts from the limit the kernel has ([seed]), and a charger plug keeps it ([plugged]).
 *
 * Real current ([measuredMa], the y2_adc module): when the charger gives less than the limit (a USB port, or the end of the
 * charge when the current falls by itself) a higher limit does nothing, so the limit never stays more than [MARGIN_MA]
 * over it: it does not wind up while it does nothing, and it can act at once when the PMIC warms.
 *
 * shortcut: KD and the fall were tuned on one log and a model (one Y2, one start from 34 C); KI is still the first estimate.
 * Tune again from a charge log (tools/y2-thermal-monitor.sh) if the drift is not small.
 */
object ChargeAuto {
    /** The lowest limit in the normal range; over the target the limit can go lower, to a pause ([ChargeSpeed.OFF_MA]). */
    const val MIN_MA = 200
    /** The charger's current (a Y2 wall charger gives 1100 mA): at this limit the app writes -1. */
    const val MAX_MA = 1100
    /**
     * The time between updates. The kernel takes a new limit at its battery thread's next tick (~10 s), and the measured
     * current follows in ~2 s, so there is no use in going under 10 s.
     */
    const val UPDATE_MS = 10_000L
    /** The gains are for 30 s (the first design); each is scaled to the update time. */
    private const val SCALE = UPDATE_MS / 30_000f
    /** mA for each degree under (+) or over (-) the target, at each update. */
    private const val KI = 25f * SCALE
    /**
     * mA for each degree the PMIC rose since the last update (taken off): the rises of all updates add up as before, so no scale.
     * From a charge log (the PMIC rose 7 C in 40 s at full current, and 5 C over the target before the limit was low) and a
     * two-pole model of it (tools/y2-charge-sim.py: a die term of 25 s and a board term of 10 min): 150 and a fast fall keep the peak under
     * +0.5 C (with 60 and a fall of 67 mA each 10 s: +3.8 C, 6 min over 41 C) at the same mean current.
     */
    private const val KD = 150f
    private const val MAX_UP = 100f * SCALE
    /** The fall is fast and the rise slow: heat comes at once, and the PMIC takes minutes to cool. */
    private const val MAX_DOWN = 400f
    /** How far over the measured current the limit can stay (mA): the driver's steps and the noise of the reading. */
    private const val MARGIN_MA = 150
    /** 2 updates (20 s): the kernel takes a new charger and a new limit at its next tick (~10 s), the current follows in ~2 s. */
    private const val GRACE_UPDATES = 2
    /** The charger's sense resistor: 0.2 ohm (the calibration of tools/y2-adc-calibrate.sh: 59, 90, 139, 178, 218 mV at 300 to 1100 mA). */
    private const val MA_PER_MV = 5
    /** The limit when the temperature cannot be read: not full speed. */
    private const val UNKNOWN_MA = 400f

    private var limit = MAX_MA.toFloat()
    private var lastTemp: Int? = null

    private var seeded = false
    /** Updates after a plug that do not use the measured current: the charger takes seconds to come up, and 0 mA is not a limit. */
    private var grace = 0

    /** Full power again, and the temperature of the last update is not valid (tests; a charger does not do this, see [plugged]). */
    @Synchronized fun reset() {
        limit = MAX_MA.toFloat()
        lastTemp = null
        seeded = true
        grace = 0
    }

    /**
     * A charger came (or came again for a moment): the limit stays where it was, since the PMIC is as warm as it was, and
     * only the temperature of the last update is not valid.
     */
    @Synchronized fun plugged() {
        lastTemp = null
        grace = GRACE_UPDATES
    }

    @Synchronized fun isSeeded(): Boolean = seeded

    /**
     * Starts from [ma], the limit that the kernel has (it keeps it until the next boot, also over a restart of the app), one
     * time; -1 or more than the charger gives = full power.
     */
    @Synchronized fun seed(ma: Int) {
        if (seeded) return
        seeded = true
        limit = if (ma < 0 || ma > MAX_MA) MAX_MA.toFloat() else ma.toFloat()
    }

    /** The limit now (mA, -1 = none), without a new update. */
    @Synchronized fun current(): Int = toMa(limit)

    /**
     * One update for the PMIC [temp] and the [target] (both 0.1 C; temp null = unknown) and the [measured] charge current
     * in mA (null = unknown): the new limit (mA, -1 = none).
     */
    @Synchronized fun update(temp: Int?, target: Int, measured: Int? = null): Int {
        val m = if (grace > 0) { grace--; null } else measured
        limit = control(capped(limit, m), temp, lastTemp, target)
        lastTemp = temp
        return toMa(limit)
    }

    /** The next limit from the [limit], the PMIC [temp] and the one of the update before ([last]); all temperatures in 0.1 C. */
    fun control(limit: Float, temp: Int?, last: Int?, target: Int): Float {
        if (temp == null) return UNKNOWN_MA
        val under = (target - temp) / 10f
        val rise = if (last == null) 0f else (temp - last) / 10f
        val change = (KI * under - KD * rise).coerceIn(-MAX_DOWN, MAX_UP)
        return (limit + change).coerceIn(ChargeSpeed.OFF_MA.toFloat(), MAX_MA.toFloat())
    }

    /** The [limit] held to what the charger gives: at most [MARGIN_MA] over the [measured] current (null = no measure). */
    fun capped(limit: Float, measured: Int?): Float =
        if (measured == null) limit else minOf(limit, maxOf(MIN_MA, measured + MARGIN_MA).toFloat())

    private const val ADC = "/sys/module/y2_adc/parameters"

    /** The charge current in mA from the voltages [isenseMv] and [vbatMv] (-1 = a failed read); null when one failed. */
    fun milliamps(isenseMv: Int, vbatMv: Int): Int? =
        if (isenseMv < 0 || vbatMv < 0) null else ((isenseMv - vbatMv) * MA_PER_MV).coerceAtLeast(0)

    /**
     * The charge current now (mA): the median of 5 fresh reads of the y2_adc module (one read in some is wrong, when the
     * battery thread uses the ADC too). Null when the module is not loaded or the reads fail.
     */
    fun measuredMa(): Int? {
        fun read(name: String): Int = try { File("$ADC/$name").readText().trim().toInt() } catch (_: Exception) { -1 }
        val reads = (1..5).mapNotNull { milliamps(read("isense_mv"), read("vbat_mv")) }.sorted()
        return if (reads.size >= 3) reads[reads.size / 2] else null
    }

    private fun toMa(limit: Float): Int = if (limit >= MAX_MA) -1 else limit.toInt()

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

    /** The PMIC temperature (0.1 C); null when it cannot be read or is not plausible (Auto then uses [UNKNOWN_MA]). */
    fun pmic(): Int? = plausible(zone("mtktspmic"))

    fun plausible(temp: Int?): Int? = temp?.takeIf { it >= PLAUSIBLE }
}
