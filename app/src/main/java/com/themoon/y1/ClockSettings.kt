package com.themoon.y1

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Preference keys, defaults and formatting for Settings > Date & Time. */
object ClockSettings {
    const val KEY_24_HOUR_FORMAT = "is_24h_format"
    const val DEFAULT_24_HOUR_FORMAT = true

    const val KEY_TIME_IN_TITLE = "time_in_title_bar"
    const val DEFAULT_TIME_IN_TITLE = true

    fun statusBarPattern(is24HourFormat: Boolean): String =
        if (is24HourFormat) "HH:mm" else "h:mm a"

    /**
     * Settings → Date & Time → Hour: a value of the hour (0..23) in the time format. 24 Hour: "00"..."23";
     * 12 Hour: "12 AM", "1 AM"..."11 PM", as the status bar clock shows AM and PM.
     */
    fun hourLabel(hour: Int, is24HourFormat: Boolean): String {
        if (is24HourFormat) return String.format(Locale.US, "%02d", hour)
        val h = hour % 12
        return "${if (h == 0) 12 else h} ${if (hour < 12) "AM" else "PM"}"
    }

    fun formatStatusBarTime(
        date: Date,
        is24HourFormat: Boolean,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = SimpleDateFormat(statusBarPattern(is24HourFormat), Locale.US).apply {
        this.timeZone = timeZone
    }.format(date)
}
