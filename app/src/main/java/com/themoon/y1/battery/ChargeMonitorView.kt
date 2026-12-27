package com.themoon.y1.battery

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.themoon.y1.ThemeManager
import java.io.File
import java.util.Locale

/**
 * Settings → Battery → Charge Monitor (Y2): the charger's numbers from /sys/class/power_supply/battery, once a second
 * while it shows (read on a thread). Sense-Bat is the voltage over the charger's sense resistor: it falls with the
 * current, so it shows what Charge Speed does (about 300 mV at 1100 mA from the wall, about 50 mV at 300 mA).
 */
class ChargeMonitorView(context: Context, private val localize: (String) -> String) : TextView(context) {
    @Volatile private var reading = false

    private val tick = object : Runnable {
        override fun run() {
            // One read at a time: a read that is slow (the ADC) does not start a thread each second
            if (!reading) {
                reading = true
                Thread {
                    val s = format(read(), localize)
                    reading = false
                    post { text = s }
                }.start()
            }
            postDelayed(this, 1000)
        }
    }

    init {
        textSize = 15f
        typeface = ThemeManager.getCustomFont() ?: Typeface.MONOSPACE
        setTextColor(ThemeManager.getTextColorPrimary())
        gravity = Gravity.CENTER_VERTICAL
        setPadding(12, 8, 12, 8)
    }

    /** One loop, and only while the view shows (Settings can stay attached but hidden, under Now Playing). */
    private fun sync() {
        removeCallbacks(tick)
        if (windowToken != null && isShown) post(tick)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        sync()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        sync()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        sync()
    }

    /** The numbers of the charger; null = not readable. Temp in 0.1 C. */
    class Values(
        val status: String?, val charger: Int?, val sense: Int?, val battery: Int?, val cpu: Int?, val pmic: Int?,
        val level: Int?, val limit: Int?, val shown: Int? = null, val buck: Int? = null, val current: Int? = null
    )

    private fun read(): Values = Values(
        try { File("$DIR/status").readText().trim() } catch (_: Exception) { null },
        int("ChargerVoltage"), int("ISenseVoltage"), int("batt_vol"), ChargeAuto.zone("mtktscpu"), ChargeAuto.zone("mtktspmic"), int("capacity"), ChargeSpeed.applied,
        BatteryGuard.percent().takeIf { it >= 0 },
        int("/sys/devices/platform/mt-pmic/BUCK_CURRENT_METER"), ChargeAuto.measuredMa()
    )

    private fun int(name: String): Int? = try {
        File(if (name.startsWith("/")) name else "$DIR/$name").readText().trim().toIntOrNull()
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val DIR = "/sys/class/power_supply/battery"

        private fun temp(t: Int?): String = t?.let { String.format(Locale.US, "%.1f C", it / 10.0) } ?: "?"

        /** The lines of the page; [localize] gives the label words (the numbers and units stay). */
        fun format(v: Values, localize: (String) -> String): String {
            fun line(key: String, value: String) = key to value
            val diff = if (v.sense != null && v.battery != null) "${v.sense - v.battery} mV" else "?"
            return listOf(
                line("Status", v.status ?: "?"),
                line("Charger", v.charger?.let { "$it mV" } ?: "?"),
                line("Sense", v.sense?.let { "$it mV" } ?: "?"),
                line("Battery", v.battery?.let { "$it mV" } ?: "?"),
                line("Sense-Bat", diff),
                // The battery sensor of the Y2 always says 25.0 C: the CPU and the PMIC (charger chip) zones are the live ones
                line("CPU", temp(v.cpu)),
                line("PMIC", temp(v.pmic)),
                line("Level", v.level?.let { "$it %" } ?: "?"),
                // The status bar's level (a voltage model while discharging), which can differ from the gauge's
                line("Shown", v.shown?.let { "$it %" } ?: "?"),
                line("Limit", when (v.limit) {
                    null -> localize("not set by the app")
                    -1 -> localize("none")
                    ChargeSpeed.OFF_MA -> localize("charging off")
                    else -> "${v.limit} mA"
                }),
                // The PMIC's buck current meter: it changes every second (the battery numbers only each ~10 s); the unit is not known
                line("Buck", v.buck?.toString() ?: "?"),
                // The charge current from the y2_adc module's live ADC reads (what Auto uses): 5 mA for each mV
                line("Charge Current", v.current?.let { "$it mA" } ?: "?"),
            ).let { rows ->
                // The values start in one column, right after the longest label
                val width = maxOf(12, rows.maxOf { localize(it.first).length } + 1)
                rows.joinToString("\n") { localize(it.first).padEnd(width) + it.second }
            }
        }
    }
}
