package com.themoon.y1.controllers.coverflow

/**
 * The rows of the Cover Flow track panel ([CoverFlowPanel]): the selected track, and the track that the top row
 * shows. The highlight moves in the [visible] rows; from the top or the bottom row, the tracks move one row.
 * No Android dependencies.
 */
class CoverFlowPanelRows(val visible: Int) {
    init {
        require(visible > 0)
    }

    /** The number of tracks. */
    var count = 0
        private set

    /** The selected track. */
    var selected = 0
        private set

    /** The track that the top row shows. */
    var first = 0
        private set

    /** A new album of [count] tracks, with [selected] in view. */
    fun reset(count: Int, selected: Int = 0) {
        this.count = count.coerceAtLeast(0)
        this.selected = selected.coerceIn(0, (this.count - 1).coerceAtLeast(0))
        first = 0
        keepInView()
    }

    /**
     * One wheel step in [direction]. At an end of the list, the selection goes round to the other end with [loop],
     * else it stays. True if the selection changed.
     */
    fun step(direction: Int, loop: Boolean): Boolean {
        if (count <= 1 || direction == 0) return false
        var next = selected + if (direction > 0) 1 else -1
        if (next !in 0 until count) {
            if (!loop) return false
            next = if (next < 0) count - 1 else 0
        }
        selected = next
        keepInView()
        return true
    }

    /** The track that row [row] shows, or -1 for a row below the last track. */
    fun trackAt(row: Int): Int = if (row in 0 until visible && first + row < count) first + row else -1

    private fun keepInView() {
        if (selected < first) first = selected
        if (selected > first + visible - 1) first = selected - visible + 1
        first = first.coerceIn(0, (count - visible).coerceAtLeast(0))
    }
}
