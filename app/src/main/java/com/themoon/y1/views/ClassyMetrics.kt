package com.themoon.y1.views

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Classy UI metrics for the 480 x 360 screen, in dp (1 dp = 1 px on the Y2).
 *
 * Values derived from classic screen dimensions scaled for high fidelity.
 * This object has no Android dependencies, so the layout maths can be unit-tested.
 */
object ClassyMetrics {
    // Status bar: 20 px base, including a 1 px dark line at the bottom.
    const val STATUS_BAR_HEIGHT = 30
    const val STATUS_BAR_RULE = 1
    const val STATUS_TITLE_SP = 19f
    const val STATUS_PADDING_LEFT = 10
    const val STATUS_PADDING_RIGHT = 6
    // All status bar items share one box with the capitals of the text: 14 px = the cap height of the
    // 19 px title font (Nimbus Sans Bold, 13.85 px), so the space above and below the ink is the same
    // for the text, the icons and the battery. The ink of each icon goes from the top row to the bottom
    // row of the box (StatusIcons, ClassyPlayStateView).
    const val STATUS_ICON_HEIGHT = 14
    // Round shapes (headphones, Wi-Fi, Bluetooth) look smaller than flat ones of the same height, as the
    // round letters of a font. They go 1 px above the box (optical overshoot); the bottom stays on the box.
    const val STATUS_ROUND_ICON_HEIGHT = STATUS_ICON_HEIGHT + 1
    // The battery has a 2 px outline at this size (BatteryIconView.setThinOutline), so the digits stay legible.
    // Its thin grey outline looks shorter than the bold blue icons: it goes 1 px above and below the box
    // (optical overshoot), on the same centre line.
    const val BATTERY_WIDTH = 30
    const val BATTERY_OVERSHOOT = 1
    const val BATTERY_HEIGHT = STATUS_ICON_HEIGHT + 2 * BATTERY_OVERSHOOT
    const val PLAY_ICON_WIDTH = 12
    // Space between the ink of two items (5 px between the play icon and the battery).
    const val STATUS_ITEM_GAP = 8

    // Lists: 25 px rows, cap height 11, text at x = 7 base.
    const val ROW_HEIGHT = 38
    const val LIST_TEXT_SP = 23f
    // The value at the right of a setting row: bold, cap height 9 to 10 (14 px here), in the value colour.
    const val VALUE_TEXT_SP = 19f
    const val ROW_PADDING_LEFT = 10
    const val ROW_PADDING_RIGHT = 12
    /** Space between the title of a row and the text at its right end ([ListItemViewFactory.createTextPairRow]). */
    const val ROW_TEXT_GAP = 8
    const val CHEVRON_WIDTH = 10
    const val CHEVRON_HEIGHT = 16
    const val CHEVRON_STROKE = 3
    const val PANE_WIDTH = 240

    // Now Playing.
    const val ART_LEFT = 15
    const val ART_TOP = 52
    const val ART_SIZE = 204
    const val REFLECTION_HEIGHT = 30
    const val TEXT_LEFT = 240
    const val TEXT_RIGHT_PADDING = 10
    const val NP_TITLE_SP = 23f
    const val NP_DETAIL_SP = 19f
    const val NP_TITLE_BASELINE = 106
    const val NP_ARTIST_BASELINE = 133
    const val NP_ALBUM_BASELINE = 160
    const val NP_RATING_CENTRE = 181
    const val NP_RATING_HEIGHT = 14
    const val NP_COUNT_BASELINE = 214
    /** Play On: the speaker name, one line under the count. */
    const val NP_PLAY_ON_BASELINE = 241
    // Shuffle and repeat icons, right-aligned under the status bar as in Apple's iPod classic Now Playing image:
    // glyphs 13-14 px tall from y 24, shuffle in x 268..287 and repeat in x 293..311 (8 px from the edge).
    // Each glyph is centred in a slot as wide as the iPod's; the one that shows alone takes the right slot.
    const val MODE_ICON_TOP = 36
    const val MODE_ICON_HEIGHT = 20
    const val MODE_ICON_SLOT = 30
    const val MODE_ICON_GAP = 7
    const val MODE_ICON_RIGHT = 12
    const val PROGRESS_LEFT = 87
    const val PROGRESS_TOP = 309
    const val PROGRESS_WIDTH = 306
    const val PROGRESS_HEIGHT = 21
    // Shuffle and Repeat selectors of the bottom row, as the Shuffle selector of the iPod classic (video of a 6G:
    // glyph in x 33..54, box in x 69..269 and y 202..224, centred on the progress bar; the text has the size of the times)
    const val SELECTOR_GLYPH_CENTRE = 65
    const val SELECTOR_GLYPH_HEIGHT = 22
    const val SELECTOR_LEFT = 104
    const val SELECTOR_TOP = 303
    const val SELECTOR_WIDTH = 300
    const val SELECTOR_HEIGHT = 33
    const val SELECTOR_RADIUS = 5
    // Longer texts (other languages): the box grows to this width, then the text gets smaller
    const val SELECTOR_MAX_WIDTH = 348
    const val SELECTOR_MIN_SPACE = 8
    const val TIME_SP = 19f
    const val TIME_LEFT = 33
    const val TIME_RIGHT = 455
    // Time labels are taller than the bar and centred on it, so their caps can be centred exactly.
    const val TIME_BOX_HEIGHT = 41
    // Scrub diamond: centred on the end of the fill and on the bar centre line, 2 px above and below the bar.
    // Height - bar height is even, so the diamond centre is exactly on the bar centre.
    const val SCRUB_DIAMOND_WIDTH = 22
    const val SCRUB_DIAMOND_HEIGHT = 25

    // Album art tilt.
    const val TILT_RIGHT_EDGE_RATIO = 119f / 136f
    const val TILT_WIDTH_RATIO = 1f
    const val TILT_ANGLE_DEG = 18f

    // About pages, as on the iPod classic (photos of a 6G, x 1.5). The y values are from the top of the page, below
    // the status bar. iPod: used and free text centres x 68 and 253, y 79; bar x 14..306, y 139..157; legend y 183;
    // rows y 159.5, 177.5, 195.5; labels x 18; column 1 ends x 152, column 2 starts x 174; values of the last page
    // x 191; dots y 223, 13.3 px apart; text 13 px
    const val ABOUT_TEXT_SP = 19.5f
    const val ABOUT_NAME_SP = 34f
    const val ABOUT_HEADER_CENTRE_Y = 88
    const val ABOUT_USED_CENTRE = 102
    const val ABOUT_FREE_CENTRE = 378
    const val ABOUT_SIDE_WIDTH = 150
    const val ABOUT_LEFT = 21
    const val ABOUT_BAR_TOP = 178
    const val ABOUT_BAR_HEIGHT = 28
    const val ABOUT_PART_MIN = 4
    const val ABOUT_LEGEND_CENTRE_Y = 245
    const val ABOUT_LEGEND_SQUARE = 15
    const val ABOUT_LEGEND_GAP = 7
    const val ABOUT_LABEL_LEFT = 27
    const val ABOUT_COLUMN_1_RIGHT = 228
    const val ABOUT_COLUMN_2_LEFT = 261
    const val ABOUT_VALUE_LEFT = 286
    const val ABOUT_ROW_CENTRE_Y = 209
    const val ABOUT_ROW_PITCH = 27
    const val ABOUT_GAP = 10
    const val ABOUT_DOT_CENTRE_Y = 305
    const val ABOUT_DOT_PITCH = 20
    const val ABOUT_DOT_SIZE = 8

    /**
     * Top of the status item box. The items are centred above the 1 px line (LinearLayout gravity
     * CENTER_VERTICAL with a bottom margin of the line), which gives this value.
     */
    fun statusItemTop(): Int = (STATUS_BAR_HEIGHT - STATUS_BAR_RULE - STATUS_ICON_HEIGHT) / 2

    /** The centre line of all status bar items, from the top of the bar: the icons, the battery and the capitals. */
    fun statusCentreLine(): Float = statusItemTop() + STATUS_ICON_HEIGHT / 2f

    /**
     * Top padding that puts the centre of the capital letters on the centre of a box of [boxHeight].
     * Use with gravity TOP and includeFontPadding = false, where the baseline is at paddingTop - ascent.
     *
     * @param ascent ascent of the text layout ([TextMetrics.Values.ascent], negative).
     * @param capHeight height of "H" above the baseline.
     */
    fun capCentredPaddingTop(boxHeight: Float, ascent: Int, capHeight: Float): Int =
        (boxHeight / 2f + ascent + capHeight / 2f).roundToInt()

    /** Top of a single-line text box (includeFontPadding = false) whose baseline is at [baseline]. */
    fun textTopForBaseline(baseline: Int, ascent: Int): Int = baseline + ascent

    /** Baseline that puts the centre of a glyph with bounds [glyphTop]..[glyphBottom] (relative to baseline) on [centre]. */
    fun baselineForGlyphCentre(centre: Int, glyphTop: Int, glyphBottom: Int): Int =
        centre - ((glyphTop + glyphBottom) / 2f).roundToInt()

    /**
     * Top margins for views stacked in a vertical LinearLayout that starts at [columnTop],
     * so that view i starts at [tops][i]. [heights][i] is the height of view i.
     */
    fun stackTopMargins(columnTop: Int, tops: IntArray, heights: IntArray): IntArray {
        require(tops.size == heights.size)
        val margins = IntArray(tops.size)
        var bottom = columnTop
        for (i in tops.indices) {
            margins[i] = tops[i] - bottom
            bottom = tops[i] + heights[i]
        }
        return margins
    }

    /** Text size that makes a glyph [targetHeight] tall, given that it is [measuredHeight] tall at [currentSize]. */
    fun scaleTextSizeToHeight(currentSize: Float, measuredHeight: Float, targetHeight: Float): Float =
        if (measuredHeight <= 0f) currentSize else currentSize * targetHeight / measuredHeight

    /**
     * View transform for the tilted album art: rotationY about the left edge (pivotX = 0, pivotY = centre),
     * with scaleX applied before the rotation and a camera at [cameraDistancePx] in front of the view.
     */
    data class ArtTilt(val rotationY: Float, val scaleX: Float, val cameraDistancePx: Float)

    /**
     * Solves the tilt that keeps the left edge [side] tall, makes the right edge [rightEdgeRatio] * [side] tall,
     * and keeps the projected width at [widthRatio] * [side].
     */
    fun artTilt(
        side: Float,
        rightEdgeRatio: Float = TILT_RIGHT_EDGE_RATIO,
        widthRatio: Float = TILT_WIDTH_RATIO,
        angleDeg: Float = TILT_ANGLE_DEG
    ): ArtTilt {
        require(side > 0f && rightEdgeRatio > 0f && rightEdgeRatio < 1f && angleDeg > 0f && angleDeg < 90f)
        val a = Math.toRadians(angleDeg.toDouble())
        val sx = widthRatio / (rightEdgeRatio * cos(a))
        val distance = sx * side * sin(a) / (1.0 / rightEdgeRatio - 1.0)
        return ArtTilt(angleDeg, sx.toFloat(), distance.toFloat())
    }

    /** Value for View.setCameraDistance(): Android puts the camera at -distance / densityDpi inches, 72 px per inch. */
    fun cameraDistanceSetting(distancePx: Float, densityDpi: Int): Float = distancePx * densityDpi / 72f

    /** Projects a point at x = [u] from the pivot (left edge); returns (projected x, vertical scale). */
    fun projectTilted(tilt: ArtTilt, u: Float): Pair<Float, Float> {
        val a = Math.toRadians(tilt.rotationY.toDouble())
        val x = tilt.scaleX * u * cos(a)
        val z = tilt.scaleX * u * sin(a)
        val k = tilt.cameraDistancePx / (tilt.cameraDistancePx + z)
        return Pair((x * k).toFloat(), k.toFloat())
    }
}

/**
 * The metrics of a list row with one line of text, in dp and sp: the height, the size of the title and of the text at
 * the right end, and the side padding. [LIST] is the row of the lists; a list in a smaller place has its own (the
 * track panel of Cover Flow).
 */
class RowMetrics(val height: Int, val textSp: Float, val valueSp: Float, val paddingLeft: Int, val paddingRight: Int) {
    companion object {
        val LIST = RowMetrics(
            ClassyMetrics.ROW_HEIGHT, ClassyMetrics.LIST_TEXT_SP, ClassyMetrics.VALUE_TEXT_SP,
            ClassyMetrics.ROW_PADDING_LEFT, ClassyMetrics.ROW_PADDING_RIGHT
        )
    }
}

/** Backward compatibility alias. */
typealias IpodClassicMetrics = ClassyMetrics
