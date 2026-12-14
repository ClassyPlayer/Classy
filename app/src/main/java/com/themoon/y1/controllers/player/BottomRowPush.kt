package com.themoon.y1.controllers.player

import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * The change of the bottom row of Now Playing, as on the iPod classic: the old row goes out at the left and the new
 * row comes in from the right, in 230 ms (7 frames of the iPod video), and the move decelerates.
 *
 * The rows are in one frame at the same place. A row that does not show is INVISIBLE, not GONE: a change of the
 * row then needs no layout pass (on Android 4.4 that is the layout of the full window).
 */
internal class BottomRowPush(private val rows: List<View>) {
    private var shown: View? = null
    private var leaving: View? = null

    /** Shows [row] in place of the row that shows now. [animate]: with the push; else at once. */
    fun show(row: View, animate: Boolean) {
        if (row === shown) return
        finish()
        val old = shown
        shown = row
        val distance = row.width.toFloat()
        // On a screen that does not show (the frame of the rows; a row that waits is INVISIBLE itself), no push
        if (!animate || old == null || distance <= 0f || (row.parent as? View)?.isShown != true) {
            for (v in rows) place(v, v === row)
            return
        }
        for (v in rows) if (v !== row && v !== old) place(v, false)
        leaving = old
        row.translationX = distance
        row.visibility = View.VISIBLE
        old.animate().translationX(-distance).setDuration(DURATION_MS).setInterpolator(DecelerateInterpolator())
            .withLayer().withEndAction { if (leaving === old) { leaving = null; place(old, false) } }
        row.animate().translationX(0f).setDuration(DURATION_MS).setInterpolator(DecelerateInterpolator()).withLayer()
    }

    /** Ends a push that runs: the rows go to their end places at once. */
    fun finish() {
        val old = leaving
        leaving = null
        old?.animate()?.cancel()
        shown?.let { it.animate().cancel(); it.translationX = 0f }
        if (old != null) place(old, false)
    }

    private fun place(row: View, show: Boolean) {
        row.animate().cancel()
        row.translationX = 0f
        val visibility = if (show) View.VISIBLE else View.INVISIBLE
        if (row.visibility != visibility) row.visibility = visibility
    }

    companion object {
        const val DURATION_MS = 230L
    }
}
