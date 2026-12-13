package com.themoon.y1.controllers.coverflow

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.themoon.y1.ThemeManager
import com.themoon.y1.core.TimeFormat
import com.themoon.y1.models.SongItem
import com.themoon.y1.navigation.RowFocus
import com.themoon.y1.views.ClassyMetrics
import com.themoon.y1.views.ClassyTextView
import com.themoon.y1.views.CoverFlowLayout
import com.themoon.y1.views.ListItemViewFactory
import com.themoon.y1.views.TextMetrics

/**
 * The track panel of Cover Flow, as on the iPod classic: the centre button turns the centre cover about its
 * vertical axis, and its back is a panel with the album, the artist and the tracks with their times. The side
 * covers stay in view. Back turns the panel into the cover again. The centre button on a track turns the panel
 * back into the cover, which moves to the place of the album art on Now Playing. Geometry and timing: [CoverFlowFlip].
 *
 * The panel is one view in the Cover Flow layout, made at the first use and kept. Its rows are fixed views: a wheel
 * step moves the highlight, or sets the row texts again when the tracks move one row. During the turn the panel is
 * a hardware layer, so each frame draws one texture.
 */
internal class CoverFlowPanel(
    private val activity: Activity,
    private val layout: CoverFlowLayout,
    /** The card of the centre cover. */
    private val centreCard: () -> View?,
    /**
     * Sets the fade of the reflection under the centre cover: [topAlpha] (0 to 255) at its top, and clear from
     * [rows] px below it, in the pixels of the card ([CoverReflectionDrawable.setFade]). It starts as the Cover Flow
     * fade, over [reflectionHeight] px.
     */
    private val fadeReflection: (topAlpha: Int, rows: Float) -> Unit,
    private val reflectionHeight: Float,
    /** Shows the album text below the centre cover at this opacity. */
    private val showAlbumText: (level: Float) -> Unit,
    private val click: () -> Unit,
    /** Settings → Click Wheel → Wheel Loop Scroll, for the step now. */
    private val isLoopOn: () -> Boolean,
    /** Shows the covers at the sides at [level] of their opacity (1 = as Cover Flow shows them, 0 = hidden). */
    private val fadeSideCovers: (level: Float) -> Unit,
    /** The place of the album art on Now Playing; null when the art does not show there. */
    private val artPlace: () -> ArtPlace?,
    /**
     * The centre cover draws its picture at [size] px, for the move that shows it at that size (0: at its own size).
     * Its pixels at the end of the move are then those of the Now Playing art.
     */
    private val renderCoverAt: (size: Int) -> Unit,
    /** Reads the art of [song] as Now Playing shows it, not on the main thread. [onTrackArt] tells when it is read. */
    private val readTrackArt: (song: SongItem) -> Unit,
    /**
     * Shows on the centre card the art that was read for [song], and gives true. With no such art (or no song),
     * the card shows the cover of Cover Flow.
     */
    private val showTrackArt: (song: SongItem?) -> Boolean,
    /** Plays [songs] from [index] and opens Now Playing. */
    private val onPlay: (songs: List<SongItem>, index: Int) -> Unit,
    private val onHold: (song: SongItem) -> Unit,
) {
    /**
     * The album art of Now Playing: [left] and [top] in the Cover Flow layout, [size] (px), its tilt (about its
     * left edge; null = flat), and the reflection under it: its height (px) and its opacity at the top (0 to 1;
     * it is clear at the bottom).
     */
    class ArtPlace(
        val left: Float,
        val top: Float,
        val size: Float,
        val tilt: ClassyMetrics.ArtTilt?,
        val reflectionHeight: Float,
        val reflectionAlpha: Float
    )

    private enum class State { CLOSED, OPENING, OPEN, CLOSING, TO_PLAYER }

    private class Row(val title: TextView, val time: TextView)

    private val d = activity.resources.displayMetrics.density
    private var state = State.CLOSED

    private var panel: FrameLayout? = null
    private var builtForHeight = 0
    private var headerTitle: TextView? = null
    private var headerArtist: TextView? = null
    private var highlight: View? = null
    private var edges: Array<View> = emptyArray()
    private var rowViews: Array<Row> = emptyArray()
    private var rows = CoverFlowPanelRows(1)
    private var timeWidth = -1

    private var songs: List<SongItem> = emptyList()
    /** The card that turns: the centre card when the panel opened. */
    private var card: View? = null

    // The turn: progress 0 = the cover, 1 = the panel
    private var progress = 0f
    private var from = 0f
    private var to = 0f
    private var elapsedMs = 0L
    private var durationMs = 1L
    private var lastFrameMs = NO_TIME
    private var framePosted = false
    private val frame = Choreographer.FrameCallback { nanos -> onFrame(nanos / 1_000_000L) }

    // The move to Now Playing
    private var art: ArtPlace? = null
    /** The centre button came during the turn: the track plays when the panel is open. */
    private var selectWhenOpen = false
    /** The card has the pivot and the camera of the Now Playing art; [cardPivotX], [cardPivotY] and [cardCamera] are its own. */
    private var artPivot = false
    private var cardPivotX = 0f
    private var cardPivotY = 0f
    private var cardCamera = 0f
    /** The cover is at its place on Now Playing, and that frame was drawn. */
    private var landed = false
    /** The move changed the fade of the reflection of the card, or the opacity of the side covers. */
    private var reflectionChanged = false
    private var sideLevel = 1f
    /** Reads the art of the selected track when the selection is at rest. */
    private val artRead = Runnable { songs.getOrNull(rows.selected)?.let(readTrackArt) }

    /** True while the panel shows or turns: it has the wheel and the buttons. */
    val isActive: Boolean get() = state != State.CLOSED

    /** The selected track of the panel, or -1 when the panel does not show. */
    val selectedTrack: Int get() = if (state == State.CLOSED || songs.isEmpty()) -1 else rows.selected

    /**
     * Turns the centre cover into the panel with [songs], the tracks of [album] in album order. False when it
     * cannot open (no track, or Cover Flow has no size yet).
     */
    fun open(album: SongItem, songs: List<SongItem>): Boolean {
        val view = prepare(album, songs, 0) ?: return false
        state = State.OPENING
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        // Draws the panel into its layer now, not in the frame where the panel starts to show.
        try {
            view.buildLayer()
        } catch (_: IllegalStateException) {
        }
        start(1f)
        return true
    }

    /**
     * Shows the panel at once, with no turn and with track [selected] selected: Back came to Cover Flow from the
     * screen that the hold on that track opened.
     */
    fun show(album: SongItem, songs: List<SongItem>, selected: Int): Boolean {
        prepare(album, songs, selected) ?: return false
        state = State.OPEN
        progress = 1f
        place(1f)
        showMarquee(true)
        readArtSoon()
        return true
    }

    /** The panel with the texts of [album] and [songs], laid out, for a panel that does not show. Null: it cannot show. */
    private fun prepare(album: SongItem, songs: List<SongItem>, selected: Int): FrameLayout? {
        if (state != State.CLOSED || songs.isEmpty() || layout.width == 0 || layout.height == 0) return null
        val card = centreCard() ?: return null
        this.card = card
        this.songs = songs
        val view = ensureView()
        applyTheme()
        rows.reset(songs.size, selected)
        setTextIfChanged(headerTitle, album.album)
        setTextIfChanged(headerArtist, CoverFlowOrder.artistOf(album))
        sizeTimes()
        bindRows()
        if (view.width == 0 || view.isLayoutRequested) layOut(view, card.top)
        return view
    }

    /** Back: turns the panel into the cover again. False when the panel does not show. */
    fun close(): Boolean {
        // The move to Now Playing does not stop: Back is for Now Playing then.
        if (state == State.TO_PLAYER) return true
        if (state != State.OPEN && state != State.OPENING) return false
        selectWhenOpen = false
        // The cover is behind the panel: it is the cover of Cover Flow when it comes into view.
        layout.removeCallbacks(artRead)
        showTrackArt(null)
        state = State.CLOSING
        showMarquee(false)
        panel?.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        start(0f)
        return true
    }

    /** Closes the panel at once, with no turn (Cover Flow is made again, or goes off the screen). */
    fun reset() {
        if (framePosted) {
            framePosted = false
            Choreographer.getInstance().removeFrameCallback(frame)
        }
        layout.removeCallbacks(artRead)
        if (state == State.CLOSED) return
        state = State.CLOSED
        showTrackArt(null)
        progress = 0f
        selectWhenOpen = false
        landed = false
        art = null
        showMarquee(false)
        restoreCard()
        panel?.let {
            it.alpha = 0f
            it.translationX = 0f
            it.setLayerType(View.LAYER_TYPE_NONE, null)
        }
        showAlbumText(1f)
        songs = emptyList()
    }

    /** One wheel step. False when the panel does not show (the step is for the covers). */
    fun step(direction: Int): Boolean {
        if (state == State.CLOSED) return false
        if (state == State.CLOSING || state == State.TO_PLAYER) return true
        if (rows.step(direction, isLoopOn())) {
            bindRows()
            click()
            readArtSoon()
        } else {
            // For Wheel Mode Fine: no row to go to
            RowFocus.atEnd = true
        }
        return true
    }

    /**
     * The centre button: plays the album from the selected track. As on the iPod classic, the panel first turns
     * back into the cover, which moves to the place of the album art on Now Playing ([CoverFlowFlip.TO_PLAYER_MS]);
     * the covers at the sides go at once. Then the track starts and Now Playing shows.
     */
    fun select() {
        if (state == State.OPENING) selectWhenOpen = true
        if (state != State.OPEN || rows.selected !in songs.indices) return
        val view = panel
        val card = card
        val place = artPlace()
        if (view == null || card == null || place == null) {
            onPlay(songs, rows.selected)
            return
        }
        // The cover that moves to Now Playing is the art of the track, as Now Playing shows it (not the smaller
        // cover of Cover Flow): the picture does not change when Now Playing shows. The cover is behind the panel now.
        layout.removeCallbacks(artRead)
        songs[rows.selected].let { if (!showTrackArt(it)) readTrackArt(it) }
        renderCoverAt(Math.round(place.size))
        art = place
        state = State.TO_PLAYER
        landed = false
        showMarquee(false)
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        elapsedMs = 0L
        durationMs = CoverFlowFlip.TO_PLAYER_MS
        lastFrameMs = NO_TIME
        if (!framePosted) {
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    /**
     * The art of a track was read. The card shows it while the cover is behind the panel, or on its way to Now
     * Playing (the read started at the push of the button). A cover in view at rest does not change.
     */
    fun onTrackArt() {
        if (state == State.OPEN || (state == State.TO_PLAYER && !landed)) showTrackArt(songs.getOrNull(rows.selected))
    }

    private fun readArtSoon() {
        layout.removeCallbacks(artRead)
        layout.postDelayed(artRead, ART_READ_DELAY_MS)
    }

    /** The centre button held: the hold action of the selected track. */
    fun hold(): Boolean {
        if (state != State.OPEN) return false
        val song = songs.getOrNull(rows.selected) ?: return false
        onHold(song)
        return true
    }

    // The turn

    private fun start(target: Float) {
        from = progress
        to = target
        elapsedMs = 0L
        durationMs = CoverFlowFlip.durationMs(to - from)
        lastFrameMs = NO_TIME
        if (!framePosted) {
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    private fun onFrame(nowMs: Long) {
        framePosted = false
        if (state == State.TO_PLAYER) {
            onMoveFrame(nowMs)
            return
        }
        if (state != State.OPENING && state != State.CLOSING) return
        // A long frame does not make the turn jump: the turn takes that much longer.
        elapsedMs += if (lastFrameMs == NO_TIME) FIRST_FRAME_MS else (nowMs - lastFrameMs).coerceIn(1L, MAX_FRAME_MS)
        lastFrameMs = nowMs
        progress = CoverFlowFlip.progress(from, to, elapsedMs.toFloat() / durationMs)
        if (elapsedMs < durationMs) {
            place(progress)
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frame)
            return
        }
        progress = to
        if (state == State.OPENING) {
            state = State.OPEN
            place(1f)
            panel?.setLayerType(View.LAYER_TYPE_NONE, null)
            showMarquee(true)
            readArtSoon()
            if (selectWhenOpen) {
                selectWhenOpen = false
                select()
            }
        } else {
            reset()
        }
    }

    private fun onMoveFrame(nowMs: Long) {
        if (landed) {
            // The frame with the cover at its place was drawn. The start of the track can take some time: the cover
            // waits there alone, as on the iPod. Not at the push of the button: the start keeps the main thread for
            // about 0.1 s, and its callbacks then take a third of the frames of the move (Y2).
            val songs = songs
            val index = rows.selected
            onPlay(songs, index)
            return
        }
        elapsedMs += if (lastFrameMs == NO_TIME) FIRST_FRAME_MS else (nowMs - lastFrameMs).coerceIn(1L, MAX_FRAME_MS)
        lastFrameMs = nowMs
        landed = elapsedMs >= durationMs
        placeMove(if (landed) 1f else elapsedMs.toFloat() / durationMs)
        framePosted = true
        Choreographer.getInstance().postFrameCallback(frame)
    }

    /**
     * Puts the panel or the cover at the part [t] of the time of the move to Now Playing: the place and the size go
     * from those of the panel to those of the Now Playing art. In the first part the panel turns back into the
     * cover. Then the cover is flat: from there it has the pivot and the camera of the Now Playing art (no change
     * on the screen for a flat view) and gets its tilt, so the last frame is the art of Now Playing.
     */
    private fun placeMove(t: Float) {
        val panel = panel ?: return
        val card = card ?: return
        val art = art ?: return
        val way = CoverFlowFlip.move(t)
        val turn = CoverFlowFlip.turnBack(t)
        val sides = CoverFlowFlip.sideLevel(t)
        if (sides != sideLevel) {
            sideLevel = sides
            fadeSideCovers(sides)
        }
        val width = CoverFlowFlip.between(panel.width.toFloat(), art.size, way)
        val height = CoverFlowFlip.between(panel.height.toFloat(), art.size, way)
        val top = CoverFlowFlip.between(CoverFlowFlip.PANEL_TOP * d, art.top, way)
        val centre = CoverFlowFlip.between(layout.width / 2f, art.left + art.size / 2f, way)

        if (CoverFlowFlip.showsPanel(turn)) {
            panel.scaleX = width / panel.width
            panel.scaleY = height / panel.height
            panel.translationX = centre - (panel.left + panel.width / 2f)
            panel.translationY = top + height / 2f - (panel.top + panel.height / 2f)
            panel.rotationY = CoverFlowFlip.panelAngle(turn)
            panel.alpha = 1f
            card.alpha = 0f
            return
        }
        panel.alpha = 0f

        val coverSize = CoverFlowGeometry.COVER_SIZE * d
        // The cover is in the middle of the card, which is wider (the album text).
        val coverLeft = (card.width - coverSize) / 2f
        val tilt = art.tilt
        if (turn <= 0f && !artPivot) {
            artPivot = true
            cardPivotX = card.pivotX
            cardPivotY = card.pivotY
            cardCamera = card.cameraDistance
            card.pivotX = coverLeft
            card.pivotY = coverSize / 2f
            if (tilt != null) {
                card.cameraDistance = ClassyMetrics.cameraDistanceSetting(tilt.cameraDistancePx, activity.resources.displayMetrics.densityDpi)
            }
        }
        var scaleX = width / coverSize
        val scaleY = height / coverSize
        var angle = CoverFlowFlip.coverAngle(turn)
        // The width on the screen: the cover turns about its centre, then tilts about its left edge.
        var shown = width
        if (artPivot && tilt != null) {
            val part = CoverFlowFlip.tilt(t)
            scaleX *= CoverFlowFlip.between(1f, tilt.scaleX, part)
            angle = tilt.rotationY * part
            shown = CoverFlowFlip.projectedWidth(coverSize * scaleX, angle, tilt.cameraDistancePx)
        }
        card.scaleX = scaleX
        card.scaleY = scaleY
        card.rotationY = angle
        // The left edge of the cover on the screen: the card scales and turns about its pivot.
        card.translationX = centre - shown / 2f - card.left - card.pivotX - (coverLeft - card.pivotX) * scaleX
        card.translationY = top - card.top - card.pivotY * (1f - scaleY)
        card.alpha = 1f
        // The reflection is a part of the card: at the end it has the fade of the reflection on Now Playing
        // (the same rows of the cover, not all rows made shorter).
        reflectionChanged = true
        fadeReflection(
            Math.round(CoverFlowFlip.between(CoverFlowGeometry.REFLECTION_TOP_ALPHA.toFloat(), art.reflectionAlpha * 255f, way)),
            CoverFlowFlip.between(reflectionHeight, art.reflectionHeight * coverSize / art.size, way)
        )
    }

    /**
     * Puts the cover and the panel at [p] of the turn: both have the same place and size, between those of the
     * cover and of the panel, and are the two sides of one turn. Only the side that faces the user shows.
     */
    private fun place(p: Float) {
        val panel = panel ?: return
        val card = card ?: return
        val coverSize = CoverFlowGeometry.COVER_SIZE * d
        val width = CoverFlowFlip.between(coverSize, panel.width.toFloat(), p)
        val height = CoverFlowFlip.between(coverSize, panel.height.toFloat(), p)
        // The top, from the top of the layout
        val top = CoverFlowFlip.between(card.top.toFloat(), CoverFlowFlip.PANEL_TOP * d, p)
        val back = CoverFlowFlip.showsPanel(p)

        // The card scales about its pivot; the cover is the top of the card.
        val scaleY = height / coverSize
        card.scaleX = width / coverSize
        card.scaleY = scaleY
        card.translationY = top - card.top - card.pivotY * (1f - scaleY)
        card.rotationY = CoverFlowFlip.coverAngle(p)
        card.alpha = if (back) 0f else 1f

        // The panel scales about its centre.
        panel.scaleX = width / panel.width
        panel.scaleY = height / panel.height
        panel.translationY = top + height / 2f - (panel.top + panel.height / 2f)
        panel.rotationY = CoverFlowFlip.panelAngle(p)
        panel.alpha = if (back) 1f else 0f

        showAlbumText(CoverFlowFlip.textLevel(p))
    }

    /** The card as Cover Flow has it at the centre. */
    private fun restoreCard() {
        val card = card ?: return
        this.card = null
        renderCoverAt(0)
        if (artPivot) {
            artPivot = false
            card.pivotX = cardPivotX
            card.pivotY = cardPivotY
            card.cameraDistance = cardCamera
        }
        if (reflectionChanged) {
            reflectionChanged = false
            fadeReflection(CoverFlowGeometry.REFLECTION_TOP_ALPHA, CoverReflectionDrawable.ALL_ROWS)
        }
        if (sideLevel != 1f) {
            sideLevel = 1f
            fadeSideCovers(1f)
        }
        card.scaleX = 1f
        card.scaleY = 1f
        card.translationX = 0f
        card.translationY = 0f
        card.rotationY = 0f
        card.alpha = 1f
    }

    // The views

    private fun px(dp: Int): Int = Math.round(dp * d)

    private fun ensureView(): FrameLayout {
        panel?.let { if (builtForHeight == layout.height) return it else layout.removeView(it) }
        builtForHeight = layout.height
        val areaHeight = (layout.height / d).toInt()
        val rowCount = CoverFlowFlip.rows(areaHeight)
        rows = CoverFlowPanelRows(rowCount)
        timeWidth = -1

        // The Cover Flow layout puts the top of each child at the cover top; [place] moves the panel from there.
        val view = FrameLayout(activity)
        view.layoutParams = FrameLayout.LayoutParams(px(CoverFlowFlip.PANEL_WIDTH), px(CoverFlowFlip.panelHeight(areaHeight))).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        view.alpha = 0f
        // The same perspective as the covers
        view.cameraDistance = CoverFlowGeometry.sideTilt().cameraDistancePx * d * activity.resources.displayMetrics.densityDpi / 72f

        val inset = px(CoverFlowFlip.TEXT_INSET)
        val header = FrameLayout(activity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(HEADER_TOP, HEADER_BOTTOM))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(CoverFlowFlip.HEADER_HEIGHT))
        }
        headerTitle = headerLine(CoverFlowFlip.HEADER_TITLE_SIZE, CoverFlowFlip.HEADER_TITLE_BASELINE, HEADER_TITLE_COLOR, inset)
        headerArtist = headerLine(CoverFlowFlip.HEADER_ARTIST_SIZE, CoverFlowFlip.HEADER_ARTIST_BASELINE, HEADER_ARTIST_COLOR, inset)
        header.addView(headerTitle)
        header.addView(headerArtist)
        header.addView(View(activity).apply {
            setBackgroundColor(HEADER_LINE)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)).apply { gravity = Gravity.BOTTOM }
        })
        view.addView(header)

        // One highlight for all rows: a step moves it, and no row changes its background.
        highlight = View(activity).apply {
            background = ListItemViewFactory.createFocusedButtonBackground()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(CoverFlowFlip.ROW_HEIGHT)).apply {
                topMargin = px(CoverFlowFlip.HEADER_HEIGHT)
            }
        }
        view.addView(highlight)

        rowViews = Array(rowCount) { i ->
            val title = rowText().apply {
                ellipsize = TextUtils.TruncateAt.MARQUEE
                marqueeRepeatLimit = -1
                isHorizontalFadingEdgeEnabled = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val time = rowText().apply {
                gravity = Gravity.RIGHT
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(TIME_GAP) }
            }
            view.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(inset, 0, inset, 0)
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(CoverFlowFlip.ROW_HEIGHT)).apply {
                    topMargin = px(CoverFlowFlip.HEADER_HEIGHT + i * CoverFlowFlip.ROW_HEIGHT)
                }
                addView(title)
                addView(time)
            })
            Row(title, time)
        }

        // A thin line at each side, as on the iPod
        edges = Array(2) { i ->
            View(activity).apply {
                layoutParams = FrameLayout.LayoutParams(px(1), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    gravity = if (i == 0) Gravity.LEFT else Gravity.RIGHT
                }
            }.also { view.addView(it) }
        }

        panel = view
        layout.addView(view)
        return view
    }

    /**
     * Measures and lays out the panel now, with its top at [top] as the Cover Flow layout does: the layout pass of
     * the Cover Flow layout comes after this call, and the turn starts in this frame.
     */
    private fun layOut(view: View, top: Int) {
        val lp = view.layoutParams
        view.measure(
            View.MeasureSpec.makeMeasureSpec(lp.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(lp.height, View.MeasureSpec.EXACTLY)
        )
        val left = (layout.width - lp.width) / 2
        view.layout(left, top, left + lp.width, top + lp.height)
    }

    private fun headerLine(sizeDp: Float, baselineDp: Int, color: Int, inset: Int): TextView = PanelText().apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeDp * d)
        typeface = ThemeManager.getCustomFontBold()
        setTextColor(color)
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = inset
            rightMargin = inset
            // Without font padding, the baseline is -ascent below the top of the view.
            topMargin = Math.round(baselineDp * d + TextMetrics.of(paint).ascent)
        }
    }

    private fun rowText(): TextView = PanelText().apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, CoverFlowFlip.ROW_TEXT_SIZE * d)
        typeface = ThemeManager.getCustomFontBold()
    }

    /** The colours of the theme now (the panel is kept when the theme changes). The header is the same in each theme. */
    private fun applyTheme() {
        panel?.setBackgroundColor(ThemeManager.getOverlayBackgroundColor())
        val line = (ThemeManager.getTextColorPrimary() and 0x00FFFFFF) or EDGE_ALPHA
        for (edge in edges) edge.setBackgroundColor(line)
    }

    /** One width for all times of the album: the widest. A row then keeps its text sizes when the tracks move. */
    private fun sizeTimes() {
        val paint = rowViews.firstOrNull()?.time?.paint ?: return
        var widest = 0f
        for (song in songs) if (song.durationMs > 0) widest = Math.max(widest, paint.measureText(TimeFormat.format(song.durationMs)))
        val width = Math.ceil(widest.toDouble()).toInt()
        if (width == timeWidth) return
        timeWidth = width
        for (row in rowViews) {
            val lp = row.time.layoutParams
            lp.width = width
            row.time.layoutParams = lp
        }
    }

    /** Shows the tracks in view and the highlight. A text that did not change is not set again. */
    private fun bindRows() {
        val normal = ThemeManager.getTextColorPrimary()
        val focused = ThemeManager.getListButtonFocusedTextColor()
        for (i in rowViews.indices) {
            val row = rowViews[i]
            val track = rows.trackAt(i)
            val song = songs.getOrNull(track)
            setTextIfChanged(row.title, song?.title ?: "")
            setTextIfChanged(row.time, if (song != null && song.durationMs > 0) TimeFormat.format(song.durationMs) else "")
            val color = if (song != null && track == rows.selected) focused else normal
            if (row.title.currentTextColor != color) {
                row.title.setTextColor(color)
                row.time.setTextColor(color)
            }
        }
        highlight?.translationY = (rows.selected - rows.first) * CoverFlowFlip.ROW_HEIGHT * d
        if (state == State.OPEN) showMarquee(true)
    }

    /** A long title of the selected track moves ([on]); the other titles stay. */
    private fun showMarquee(on: Boolean) {
        for (i in rowViews.indices) {
            val selected = on && rows.trackAt(i) == rows.selected
            val title = rowViews[i].title
            if (title.isSelected != selected) title.isSelected = selected
        }
    }

    private fun setTextIfChanged(view: TextView?, text: String) {
        if (view != null && view.text.toString() != text) view.text = text
    }

    /** A panel text: its text changes with the album or at a step, so it draws into its own bitmap ([ClassyTextView]). */
    private inner class PanelText : ClassyTextView(activity) {
        init {
            ownBitmapOnly = true
            includeFontPadding = false
            isSingleLine = true
        }
    }

    private companion object {
        // The header of the iPod panel: a blue gradient with a darker line below. The artist line is white at 60 %
        // (a text view draws its colour opaque, so this is the mix with the header blue).
        const val HEADER_TOP = 0xFF4E96CC.toInt()
        const val HEADER_BOTTOM = 0xFF7EBCE6.toInt()
        const val HEADER_LINE = 0xFF6896BA.toInt()
        const val HEADER_TITLE_COLOR = 0xFFFFFFFF.toInt()
        const val HEADER_ARTIST_COLOR = 0xFFC9E2F3.toInt()

        /** Opacity of the line at each side of the panel, in the primary text colour. */
        const val EDGE_ALPHA = 0x33000000

        /** Least space (dp) between a title and its time. */
        const val TIME_GAP = 8

        /** The art of the selected track is read when the selection did not change for this time. */
        const val ART_READ_DELAY_MS = 150L

        const val FIRST_FRAME_MS = 16L
        const val MAX_FRAME_MS = 50L
        const val NO_TIME = Long.MIN_VALUE
    }
}
