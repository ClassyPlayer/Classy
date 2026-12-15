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
        if (row === shown) {
            // A change with no push (a new track) while the push to this row runs: the push ends now
            if (!animate && leaving != null) finish()
            return
        }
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
        shown?.let { stop(it) }
        if (old != null) place(old, false)
    }

    /**
     * Stops the animations of [row] and puts it at its place. The stop also ends a fade of the row (the fade of Now
     * Playing after Cover Flow, PlayerController.fadeInAroundArt): the row gets its full alpha, not the alpha of
     * the moment.
     */
    private fun stop(row: View) {
        row.animate().cancel()
        row.translationX = 0f
        row.alpha = 1f
    }

    private fun place(row: View, show: Boolean) {
        stop(row)
        val visibility = if (show) View.VISIBLE else View.INVISIBLE
        if (row.visibility != visibility) row.visibility = visibility
    }

    companion object {
        const val DURATION_MS = 230L
    }
}
