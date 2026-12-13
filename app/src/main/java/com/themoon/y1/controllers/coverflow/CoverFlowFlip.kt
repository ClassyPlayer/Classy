package com.themoon.y1.controllers.coverflow

/**
 * The track panel of Cover Flow and the turn that opens it, as on the iPod classic: the centre cover turns about
 * its vertical axis and grows; from its edge on, its back shows, which is the panel with the tracks of the album.
 *
 * Values from photos and a 30 fps video of an iPod classic 6G (320 x 240), scaled by 1.5 for the 480 x 360 screen
 * (values in dp; 1 dp = 1 px on the Y2). No Android dependencies.
 */
object CoverFlowFlip {
    // Panel: 256 px wide on the iPod, from 8 px below the status bar to the bottom of the screen.
    const val PANEL_WIDTH = 384
    const val PANEL_TOP = 12

    // Header: 44 px on the iPod. Album (bold, cap 11), then artist (bold, cap 9), baselines below the panel top.
    const val HEADER_HEIGHT = 66
    const val HEADER_TITLE_SIZE = 23f
    const val HEADER_TITLE_BASELINE = 30
    const val HEADER_ARTIST_SIZE = 19f
    const val HEADER_ARTIST_BASELINE = 56

    // Rows: 24 px on the iPod (7 rows below a 20 px status bar), text bold with cap 9, 13 px from the panel sides.
    const val ROW_HEIGHT = 36
    const val ROW_TEXT_SIZE = 19f
    const val TEXT_INSET = 19

    /** Time (ms) of the full turn: 8 frames of the iPod video. */
    const val TURN_MS = 270L

    /** The turn shows the panel from this progress (the cover is on its edge). */
    const val EDGE = 0.5f

    /** The album text below the cover is gone at this progress, before the panel covers it. */
    const val TEXT_GONE = 0.25f

    /** Height of the panel in an area [areaHeight] tall (the screen below the status bar). */
    fun panelHeight(areaHeight: Int): Int = (areaHeight - PANEL_TOP).coerceAtLeast(HEADER_HEIGHT + ROW_HEIGHT)

    /** Full rows of the panel in an area [areaHeight] tall. */
    fun rows(areaHeight: Int): Int = (panelHeight(areaHeight) - HEADER_HEIGHT) / ROW_HEIGHT

    /**
     * Progress of the turn (0 = the cover, 1 = the panel) at the part [t] (0 to 1) of its time, from [from] to [to]:
     * fast at the start, slow at the end, as on the iPod (the cover is on its edge after 2 of 8 frames).
     */
    fun progress(from: Float, to: Float, t: Float): Float {
        val rest = 1f - t.coerceIn(0f, 1f)
        return from + (to - from) * (1f - rest * rest)
    }

    /** Time (ms) of a turn over [distance] of the progress (a turn that starts part of the way is shorter). */
    fun durationMs(distance: Float): Long = Math.round(TURN_MS * Math.abs(distance).coerceAtMost(1f)).toLong().coerceAtLeast(1L)

    /** True when the turn shows the panel at [progress], false when it shows the cover. */
    fun showsPanel(progress: Float): Boolean = progress >= EDGE

    /** rotationY of the cover at [progress]: 0 down to -90 (its left edge goes away), where it is on its edge. */
    fun coverAngle(progress: Float): Float = -180f * progress.coerceIn(0f, 1f)

    /** rotationY of the panel at [progress]: the same turn seen from the back, 90 (on its edge) down to 0. */
    fun panelAngle(progress: Float): Float = 180f - 180f * progress.coerceIn(0f, 1f)

    /** Opacity of the album text below the cover at [progress]. */
    fun textLevel(progress: Float): Float = (1f - progress / TEXT_GONE).coerceIn(0f, 1f)

    /** The value between [a] (progress 0) and [b] (progress 1). */
    fun between(a: Float, b: Float, progress: Float): Float = a + (b - a) * progress
}
