package com.themoon.y1.views

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * The "Subpixel Text" setting (Settings → Display, off by default): letter edges drawn on the red, green and blue
 * stripes of the screen ([ClassyTextView], [LcdFilter]). Sharper to some, fringed to others, so it is a choice.
 */
object SubpixelText {
    const val PREF_KEY = "subpixel_text"
    const val DEFAULT = false
    private const val PREFS_NAME = "AppPrefs"

    /** Reads the setting at start. */
    fun load(context: Context) = ClassyTextView.setSubpixel(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(PREF_KEY, DEFAULT)
    )

    /** Reads the setting again (after a change or Reset All Settings) and draws all text of [activity] again. */
    fun reload(activity: Activity) {
        load(activity)
        redraw(activity.window.decorView)
    }

    /** Each view keeps its own drawing (display list) on the GPU: all must be drawn again, not only the root. */
    private fun redraw(v: View) {
        v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) redraw(v.getChildAt(i))
    }
}
