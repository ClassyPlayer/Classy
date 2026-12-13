package com.themoon.y1.battery

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView
import com.themoon.y1.ThemeManager
import java.io.File
import java.util.Locale

/**
 * Settings → Battery → Charge Monitor (Y2): the charger's numbers from /sys/class/power_supply/battery, once a second
 * while it shows. Sense minus Battery is the voltage over the charger's sense resistor: it falls with the current, so
 * it shows what Charge Speed does (about 170 mV at 500 mA from a PC, less with a limit).
 */
class ChargeMonitorView(context: Context) : TextView(context) {
    private val tick = object : Runnable {
        override fun run() {
            text = lines()
            postDelayed(this, 1000)
        }
    }

    init {
        textSize = 15f
        typeface = ThemeManager.getCustomFont() ?: Typeface.MONOSPACE
        setTextColor(ThemeManager.getTextColorPrimary())
        gravity = Gravity.CENTER_VERTICAL
        setPadding(12, 8, 12, 8)
        text = lines()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private fun lines(): String {
        val sense = read("ISenseVoltage")
        val battery = read("batt_vol")
        val temp = read("batt_temp")
        return listOf(
            "Status   ${File("$DIR/status").takeIf { it.canRead() }?.readText()?.trim() ?: "?"}",
            "Charger  ${read("ChargerVoltage") ?: "?"} mV",
            "Sense    ${sense ?: "?"} mV",
            "Battery  ${battery ?: "?"} mV",
            "Sense-Bat ${if (sense != null && battery != null) sense - battery else "?"} mV",
            "Temp     ${temp?.let { String.format(Locale.US, "%.1f", it / 10.0) } ?: "?"} C",
            "Level    ${read("capacity") ?: "?"} %",
            "Limit    ${limitText()}",
        ).joinToString("\n")
    }

    private fun limitText(): String = when (val ma = ChargeSpeed.applied) {
        null -> "not set by the app"
        -1 -> "none"
        else -> "$ma mA"
    }

    private fun read(name: String): Int? = try {
        File("$DIR/$name").readText().trim().toIntOrNull()
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val DIR = "/sys/class/power_supply/battery"
    }
}
