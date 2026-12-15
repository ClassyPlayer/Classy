package com.themoon.y1.managers

import android.content.SharedPreferences
import com.themoon.y1.Prefs

/**
 * The Shuffle setting, as on the iPod classic: Off, Songs (the songs of the queue in random order) or Albums (the
 * albums of the queue in random order, each album in its order).
 *
 * Two prefs hold it: [Prefs.SHUFFLE] (on or off, as before Albums was added) and [Prefs.SHUFFLE_ALBUMS] (by album
 * when on).
 */
object ShuffleMode {
    const val OFF = 0
    const val SONGS = 1
    const val ALBUMS = 2

    /** The texts of the modes, by mode. */
    val LABELS = arrayOf("Off", "Songs", "Albums")

    fun of(on: Boolean, byAlbum: Boolean): Int = if (!on) OFF else if (byAlbum) ALBUMS else SONGS

    fun get(prefs: SharedPreferences): Int = of(Prefs.SHUFFLE.get(prefs), Prefs.SHUFFLE_ALBUMS.get(prefs))

    /** Stores [mode]. Off keeps the kind (Songs or Albums) that was on. */
    fun set(prefs: SharedPreferences, mode: Int) {
        val edit = prefs.edit().putBoolean(Prefs.SHUFFLE.key, mode != OFF)
        if (mode != OFF) edit.putBoolean(Prefs.SHUFFLE_ALBUMS.key, mode == ALBUMS)
        edit.apply()
    }
}
