package com.themoon.y1.navigation

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.themoon.y1.DeviceModel
import com.themoon.y1.MainActivity
import com.themoon.y1.Prefs
import com.themoon.y1.core.ApiCompat
import com.themoon.y1.games.WheelGeometry
import com.themoon.y1.games.WheelPads
import com.themoon.y1.views.ListGlide
import kotlin.math.abs

/**
 * The wheel from its touch pads (the controller's test mode, /proc/tpd_testAdcCh, as the games use it) instead of
 * its step keys. Settings → Click Wheel → Wheel Mode: Classic (the step keys), Smooth (fallback without the angle),
 * Quick or Fine (the default with the angle: [FineRows]; Cover Flow too, through [FineWheel]); the rows a
 * turn come from [WheelPads.geometry]: Y2 9, 10 and 15 (15 pads), Y1 8, 8 and 16 (8 pads). On the Y1 the file comes
 * from the Classy ROM (a kernel module and the Classy wheel firmware); there the controller keeps its step keys in the
 * test mode, and [filterKey] drops them while the thumb is on the pads. A turn moves the same rows in all menus and lists, with no speed-up: the letter
 * jump is the fast way through a long list. A value ([WheelKind.VALUE]: volume, sliders, Cover Flow, pages) and the
 * letters ([WheelKind.LETTERS]) get 10 steps a turn.
 *
 * A poll thread reads the mask ([WheelProc.Reader]: every [IDLE_POLL_MS] with no thumb, [TOUCH_POLL_MS] with a thumb),
 * decodes it to a position (30 a turn, [PadDecoder]), follows it ([PadFollower]: a dead band of one position, the lift,
 * another finger), and posts whole positions to the main thread. There a [RowCounter] makes rows (the same positions for
 * each row, counted again at each touch and reversal), and each row becomes a wheel key (DPAD_LEFT / DPAD_RIGHT, with
 * [SCAN_CODE]) for the screen. While a row is sent, [stepSpeed] gives the wheel speed to the letter jump and
 * [stepMayWrap] stops a turn at the list end. The screen hears each touch and lift ([com.themoon.y1.controllers.ScreenController.onWheelTouch]).
 *
 * - The test mode repeats the last real step key at each mask change: [filterKey] drops the wheel's own step keys. A
 *   step key with no pad in the mask means that the controller went back to steps (after a screen-on): arm it again
 *   ([TestModeGuard]), and with no thumb in the positions either the key acts as a normal step.
 * - A ring button touches the pads up to ~100 ms before its key: no move in the first [HOLD_MS] of a touch, nor before
 *   it moved [SLOP_POSITIONS]. A button key drops the moves until [AFTER_BUTTON_MS] after its release; then the thumb
 *   that stays on the wheel starts a new touch.
 * - The moves of the last [LIFT_GUARD_MS] before a lift are dropped (a lifting thumb rolls). One read with no pad in a
 *   fast slide is not a lift ([PadFollower.LIFT_MS]): its moves stay.
 * - Off with the screen off, in the app's own screen-off, outside the app, and during a game (the game owns the test mode).
 *
 * On a Y2 with the Classy wheel firmware (tools/y2_wheel), the poll reads the controller's own angle
 * ([WheelProc.ANGLE], [PadAngle]: 600 steps a turn) instead of the mask, and counts in 600 fine positions a turn
 * (20 for each mask position): the rows need the same turn as before, but each row starts and ends at a finer place, and
 * a reversal needs less travel. The test mode stays on (the firmware computes the angle in it, and it stops the steps).
 */
object PadWheel {
    /** Settings → Click Wheel → Wheel Mode; the index is the pref value. */
    val MODE_LABELS = WheelMode.LABELS

    /** The modes of this player: Fine needs the controller's own angle ([WheelProc.ANGLE]). */
    fun modeLabels(): Array<String> = WheelMode.labels(WheelProc.ANGLE.exists())

    /** Fine: the highlight follows the thumb between the rows and snaps to a row at the lift ([FineRows]). */
    private const val FINE_MODE = WheelMode.FINE
    private const val FINE_PER_TURN = 10
    /** From this thumb speed (turns a second) a Fine step jumps. */
    private const val FINE_JUMP_TURNS = 3.5
    /** Jumping stops only under this speed, so a thumb near one speed does not switch to and fro. */
    private const val FINE_SLIDE_TURNS = 2.5
    private var fineJumps = false
    /** Fine: the travel before the first move of a touch, in angle positions (7°; the other modes: 24°). */
    private const val FINE_SLOP_POSITIONS = 12
    /** This touch moves a Fine list: its highlight starts at its row and does not jump by the travel before. */
    @Volatile
    private var followsThumb = false
    /** The number of the last touch, and of the last one that [followsThumb] is set for (a busy main thread is late). */
    @Volatile
    private var touchNo = 0
    @Volatile
    private var seenTouchNo = 0

    /**
     * Rows a turn for each mode ([WheelGeometry.perTurn]; Classic: the step keys). Only a rate that divides the
     * positions gives the same turn for each row: on the Y2 (30 positions) with 20, two rows came close together at
     * each third position.
     */
    private val PER_TURN: IntArray get() = WheelPads.geometry.perTurn
    const val DEFAULT_MODE = WheelMode.DEFAULT

    /** No thumb: a short spike of the wheel's own key must be seen (re-arm check); the chip updates every 8–10 ms. */
    private const val IDLE_POLL_MS = 8L
    private const val TOUCH_POLL_MS = 4L
    private const val TICK_MS = 250L
    private const val HOLD_MS = 120L
    /**
     * The letter jump uses the speed over this time, from the times of the position changes ([PadSpeed]): over a
     * fixed window one position more or less changed the speed by 8–16 %.
     */
    private const val SPEED_WINDOW_MS = 160L
    private const val SPEED_MIN_SPAN_MS = 100L
    /** The arm at a screen-on can come before the controller is ready: arm again after this time. */
    private const val SCREEN_ON_REARM_MS = 1000L
    /** The moves wait this long; the moves in the last [LIFT_GUARD_MS] before a lift are dropped. */
    private const val LIFT_GUARD_MS = 40L
    /** The moves stay dropped this long after a ring button is released. */
    private const val AFTER_BUTTON_MS = 80L
    /** A button press drops the moves at most this long, also when its release does not come. */
    private const val BUTTON_MAX_MS = 3000L
    /** With Wheel Loop Scroll On, a turn stops at the list end; it wraps on a new touch or after this time at the end. */
    private const val WRAP_PAUSE_MS = 300L
    /** At most this many rows from one batch (after a long main-thread stall). */
    private const val MAX_BATCH_ROWS = 30
    /** Time limit of the screen lock of [keepScreenOn]: longer than its renewal (1 s). */
    private const val SCREEN_LOCK_MS = 2000L
    const val SCAN_CODE = 0x7f01

    /** True while the pad wheel reads the pads (the test mode is on). */
    val isActive: Boolean get() = thread != null

    /** Positions a turn of the moves that the poll sends: [PadAngle.POSITIONS] with the angle, else the mask's. */
    @Volatile
    private var positionsPerTurn = PadDecoder.POSITIONS
    private val main = Handler(Looper.getMainLooper())

    private var activity: MainActivity? = null

    @Volatile
    private var thread: Thread? = null
    /** Uptime until which the moves are dropped (a ring button press); the touch starts again after it. */
    @Volatile
    private var cancelUntilMs = 0L
    private var cancelKey = 0
    @Volatile
    private var lastThumbMs = 0L
    /** Turns a second of the touch (clockwise positive), for the letter jump; 0 with no thumb. */
    @Volatile
    private var speed = 0.0

    // The moves from the poll thread, not yet taken by the main thread
    private val moveLock = Any()
    private var queuedPositions = 0
    private var queuedTouch = 0
    /** The thumb speed of the queued move: a lift sets [speed] to 0 before a late move runs. */
    private var queuedSpeed = 0.0
    private var moveSpeed = 0.0 // main thread: of the move that runs
    private var movePosted = false
    private val takeMoves = Runnable {
        val positions: Int
        val touch: Int
        synchronized(moveLock) {
            positions = queuedPositions
            touch = queuedTouch
            moveSpeed = queuedSpeed
            queuedPositions = 0
            movePosted = false
        }
        onMove(positions, touch)
    }

    // The touch and lift events for the screen (one post each, no allocation)
    @Volatile
    private var touchEventMs = 0L
    private val touchDown = Runnable {
        val a = activity ?: return@Runnable
        val n = touchNo
        val screen = a.getActiveScreenController()
        val kind = screen?.wheelKind() ?: WheelKind.LIST
        followsThumb = mode(a) == FINE_MODE &&
            (kind == WheelKind.LIST || (kind == WheelKind.VALUE && screen?.fineWheel() != null))
        seenTouchNo = n
        screen?.onWheelTouch(true, touchEventMs)
    }
    @Volatile
    private var liftEventMs = 0L
    /** The touch id of the last lift. */
    @Volatile
    private var liftTouch = 0
    private val lift = Runnable {
        // A later touch can have moved before this lift runs: its row stays
        if (rowsTouch <= liftTouch) settleFine()
        activity?.getActiveScreenController()?.onWheelTouch(false, liftEventMs)
    }

    // Main thread
    private val rows = RowCounter()
    private val fine = FineRows(object : FineRows.Target {
        override fun step(direction: Int): FineRows.Step {
            ListGlide.fine = null
            RowFocus.atEnd = false
            ListGlide.fineStep = true
            fineJumps = abs(moveSpeed) >= if (fineJumps) FINE_SLIDE_TURNS else FINE_JUMP_TURNS
            ListGlide.fineFast = fineJumps
            try {
                // Fine never loops round a list end: the highlight cannot follow the thumb there
                countedStep(direction, canWrap = false)
            } finally {
                ListGlide.fineStep = false
            }
            ListGlide.fine?.unscroll()
            return when {
                // The letter jump started: the rest was counted for rows, one letter is enough
                activity?.getActiveScreenController()?.wheelKind() == WheelKind.LETTERS -> FineRows.Step.NONE
                ListGlide.fine?.isHeld == true -> FineRows.Step.HELD
                RowFocus.atEnd -> FineRows.Step.NONE
                else -> FineRows.Step.MOVED
            }
        }

        override fun isHeld(): Boolean {
            val glide = ListGlide.fine ?: return false
            if (glide.isHeld) return true
            glide.land {} // its list does not show any more: nothing waits there when it comes back
            return false
        }

        override fun follow(progress: Float) {
            ListGlide.fine?.follow(progress)
        }

        override fun aligned() {
            // The highlight is at its row: end the glide before the click, the rows show themselves again
            ListGlide.fine?.cancel()
            activity?.clickFeedback()
        }

        override fun land() {
            ListGlide.fine?.land { activity?.clickFeedback() }
        }
    })

    /** The screen that is not a list whose steps [screenFine] counts (Cover Flow), or null. */
    private var fineWheel: FineWheel? = null

    /** Wheel Mode Fine on a [FineWheel] screen: as [fine] for a list. */
    private val screenFine = FineRows(object : FineRows.Target {
        override fun step(direction: Int): FineRows.Step {
            if (fineWheel == null) return FineRows.Step.NONE
            fineJumps = abs(moveSpeed) >= if (fineJumps) FINE_SLIDE_TURNS else FINE_JUMP_TURNS
            fineScreenFast = fineJumps
            fineScreenResult = FineRows.Step.NONE
            isFineScreenStep = true
            try {
                // A wheel key, as all steps: the sleep timer or the screen-off can take it (then it is NONE)
                countedStep(direction, canWrap = false)
            } finally {
                isFineScreenStep = false
            }
            // No step (a timer took the key, a letter jump started): the screen does not wait between two steps
            if (fineScreenResult == FineRows.Step.NONE && fineWheel?.isHeld() == true) fineWheel?.land()
            return fineScreenResult
        }

        override fun isHeld(): Boolean = fineWheel?.isHeld() == true

        override fun follow(progress: Float) {
            fineWheel?.follow(progress)
        }

        override fun aligned() {
            fineWheel?.aligned()
        }

        override fun land() {
            fineWheel?.land()
        }
    })

    /** True while a Fine step goes to a [FineWheel] screen as a wheel key: the screen calls [fineStepDone]. */
    var isFineScreenStep = false
        private set

    /** The thumb of this [isFineScreenStep] is too fast to follow with the eye: the step moves by itself. */
    var fineScreenFast = false
        private set
    private var fineScreenResult = FineRows.Step.NONE

    /** The [FineWheel] screen took the key of this [isFineScreenStep]. */
    fun fineStepDone(result: FineRows.Step) {
        if (isFineScreenStep) fineScreenResult = result
    }

    /** The thumb lifted, or a button: a list or screen between two steps snaps to the nearer one. */
    private fun settleFine() {
        fine.settle()
        screenFine.settle()
    }

    /** True while a Fine step moves the focus: its click comes when the highlight is aligned with the row. */
    val holdsClick: Boolean get() = ListGlide.fineStep && ListGlide.fine != null
    private var rowsTouch = -1
    private var lastKind: WheelKind? = null
    private var lastRowMs = 0L
    private var touchRows = 0
    private var sending = false
    private var sendingMayWrap = true

    /**
     * The wheel speed (turns a second, clockwise positive) while a pad-wheel row is sent to the screen; null for all
     * other keys. The letter jump starts from it ([LetterJump.Mode.onStep]).
     */
    val stepSpeed: Double? get() = if (sending) speed else null

    /**
     * False while a row is sent that would wrap round the list end in the middle of a turn: with Wheel Loop Scroll On a
     * turn stops at the end, and wraps on a new touch or after a pause ([RowFocus.isLoopOn]).
     */
    val stepMayWrap: Boolean get() = !sending || sendingMayWrap

    /** True on a Y2, or a Y1 with the Classy ROM's wheel kit, with the pad test mode: Settings shows Wheel Mode. */
    fun isSupported(): Boolean =
        (DeviceModel.isY2(Build.MODEL) || DeviceModel.isY1(Build.MODEL)) && WheelProc.TEST_MODE.exists()

    /** True on a Y1 without the pad test mode (an older ROM, or only the app updated): Settings tells how to get it. */
    fun needsFirmware(): Boolean = DeviceModel.isY1(Build.MODEL) && !WheelProc.TEST_MODE.exists()

    fun attach(activity: MainActivity) {
        this.activity = activity
        main.removeCallbacks(tick)
        main.post(tick)
    }

    /** The activity closes (only the attached one: a new one can be attached already). */
    fun detach(activity: MainActivity) {
        if (this.activity !== activity) return
        main.removeCallbacks(tick)
        stop(write = true)
        this.activity = null
    }

    /**
     * Screen on: the controller is back to steps. No arm and no poll for [TestModeGuard.SCREEN_ON_WAIT_MS] (a poll that
     * still runs stops now; the tick starts it with an arm after the wait); [start] arms again a little after its arm.
     */
    fun onScreenOn() {
        screenOnMs = SystemClock.uptimeMillis()
        // A poll that still runs (a short screen-off) reads no more in the wait; no write: the kernel's resume reset it
        stop(write = false)
        main.removeCallbacks(rearmLater)
        rearmAfterStart = true
        main.removeCallbacks(tick)
        main.post(tick)
    }

    /** Uptime of the last screen-on ([onScreenOn]); 0 before the first. */
    private var screenOnMs = 0L

    /** After a screen-on, [start] arms again [SCREEN_ON_REARM_MS] after its own arm. */
    private var rearmAfterStart = false

    /** Arms only [TestModeGuard.REARM_MIN_MS] after the last arm (a poll that started again in the delay armed too). */
    private val rearmLater = object : Runnable {
        override fun run() {
            if (thread == null) return
            val now = SystemClock.uptimeMillis()
            if (TestModeGuard.mayArm(now, TestModeGuard.lastArmMs)) arm()
            else main.postDelayed(this, TestModeGuard.REARM_MIN_MS - (now - TestModeGuard.lastArmMs))
        }
    }

    /** The wheel's files in /proc changed (new modules): read them again now, not only after the next screen-on. */
    fun reopen() {
        if (thread == null) return
        stop(write = false)
        main.removeCallbacks(tick)
        main.post(tick)
    }

    /** Forgets the thumb between two rows (no snap, no click): the highlight goes to the focused row. */
    private fun dropFine() {
        ListGlide.fine?.land {}
        ListGlide.fine = null // no reference to a list that may be gone
        fine.reset()
        fineWheel?.drop()
        fineWheel = null
        screenFine.reset()
    }

    private fun arm() {
        TestModeGuard.arm()
    }

    private val tick = object : Runnable {
        override fun run() {
            val a = activity ?: return
            val run = shouldRun(a)
            if (run && thread == null) start() else if (!run && thread != null) stop(write = !isGame(a))
            if (ApiCompat.isInteractive(a)) main.postDelayed(this, TICK_MS)
        }
    }

    /** True while Wheel Mode is Fine: its lists never loop round an end. */
    fun isFine(prefs: android.content.SharedPreferences): Boolean =
        WheelMode.isFine(Prefs.WHEEL_MODE.get(prefs), WheelProc.ANGLE.exists())

    /**
     * The mode of the wheel now. While a poll runs, the angle counts only when that poll reads it: the module can load
     * under a poll that reads the mask, and Fine needs the angle's positions (until [reopen]).
     */
    private fun mode(a: MainActivity): Int {
        val hasAngle = if (isActive) positionsPerTurn == PadAngle.POSITIONS else WheelProc.ANGLE.exists()
        return WheelMode.resolve(Prefs.WHEEL_MODE.get(a.prefs), hasAngle)
    }

    private fun isGame(a: MainActivity): Boolean =
        a.getActiveScreenController() is com.themoon.y1.controllers.games.GamePlayerController

    private fun shouldRun(a: MainActivity): Boolean = mode(a) != 0 && isSupported() && a.hasWindowFocus() &&
        ApiCompat.isInteractive(a) && !a.isFakeScreenOff && !isGame(a) &&
        TestModeGuard.screenOnWaitDone(SystemClock.uptimeMillis(), screenOnMs)

    private fun start() {
        if (!TestModeGuard.arm()) return
        thread = Thread({ poll() }, "PadWheel").also { it.start() }
        if (rearmAfterStart) {
            rearmAfterStart = false
            main.removeCallbacks(rearmLater)
            main.postDelayed(rearmLater, SCREEN_ON_REARM_MS)
        }
    }

    private fun stop(write: Boolean) {
        val t = thread ?: return
        thread = null
        t.interrupt()
        try {
            t.join(100)
        } catch (_: InterruptedException) {}
        if (write) WheelProc.setTestMode(false)
        speed = 0.0
        rows.reset()
        dropFine()
    }

    /**
     * A key from MainActivity.dispatchKeyEvent, before all else. True = drop it: a step key of the wheel (the repeat
     * of the test mode). A step key with no pad in the mask is a real step: arm again ([TestModeGuard]); with no thumb
     * in the positions either, it acts as a normal step (on the Y2 the angle still moves the rows). Also while Wheel
     * Test or a game has the test mode ([TestModeGuard.isHeld]): there the key goes on as it is.
     */
    fun filterKey(event: KeyEvent): Boolean {
        if (event.scanCode == SCAN_CODE) return false
        val code = event.keyCode
        val step = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
        if (thread == null) {
            if (step && event.action == KeyEvent.ACTION_DOWN && TestModeGuard.isHeld && event.device?.name == "mtk-tpd") {
                val keyMs = event.eventTime
                main.postDelayed({ if (TestModeGuard.isHeld) TestModeGuard.checkStep(keyMs) }, TestModeGuard.CHECK_MS)
            }
            return false
        }
        if (event.device?.name != "mtk-tpd") return false
        if (step) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val delta = if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                val keyMs = event.eventTime
                // The repeat comes up to ~20 ms before the poll reads its mask: decide a little later
                main.postDelayed({
                    if (thread != null && TestModeGuard.checkStep(keyMs) &&
                        lastThumbMs < keyMs - TestModeGuard.REAL_STEP_MS) sendStep(delta)
                }, TestModeGuard.CHECK_MS)
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            // A push between two rows acts on the nearer one
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) settleFine()
            return false
        }
        // A ring button (not the centre): its press touched the pads; no moves until just after its release
        val now = SystemClock.uptimeMillis()
        if (event.action == KeyEvent.ACTION_DOWN) {
            cancelKey = code
            cancelUntilMs = now + BUTTON_MAX_MS
            dropMoves()
        } else if (event.action == KeyEvent.ACTION_UP && code == cancelKey) {
            cancelUntilMs = now + AFTER_BUTTON_MS
            dropMoves()
        }
        return false
    }

    // --- poll thread ---

    private fun poll() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        PadDecoder.prepare()
        val geometry = WheelPads.geometry
        val source = PadSource.open()
        positionsPerTurn = source.positionsPerTurn
        val follower = source.follower()
        val padSpeed = PadSpeed(source.positionsPerTurn, source.stepPositions)
        var touch = 0 // touch id: the main thread counts rows again for each touch
        var touchMs = 0L
        var travel = 0 // since the touch (or the button restart)
        var held = 0 // moves not sent yet (hold time, slop)
        var released = false
        val pendingMs = LongArray(64)
        val pendingMove = IntArray(64)
        var pending = 0
        source.use {
            while (thread === Thread.currentThread()) {
                val pos = source.read(if (follower.touching) follower.raw else PadDecoder.NONE)
                val now = SystemClock.uptimeMillis()
                when (follower.read(pos, now)) {
                    PadFollower.LIFT -> {
                        // The lift: drop the moves of the thumb's last LIFT_GUARD_MS (a lifting thumb rolls)
                        pending = 0
                        speed = 0.0
                        liftEventMs = now
                        liftTouch = touch
                        main.post(lift)
                    }
                    PadFollower.TOUCH -> {
                        touch++
                        touchMs = now
                        travel = 0
                        held = 0
                        released = false
                        pending = 0
                        padSpeed.reset()
                        touchEventMs = now
                        touchNo++
                        main.post(touchDown)
                    }
                    PadFollower.RESTART -> {
                        // Another finger (or the thumb came back somewhere else): follow it from here, with no move
                        touch++
                        travel = 0
                        held = 0
                        pending = 0
                        padSpeed.reset()
                    }
                    PadFollower.MOVE -> {
                        travel += follower.step
                        held += follower.step
                        padSpeed.change(now, follower.followed)
                    }
                }
                if (pos != PadDecoder.NONE) {
                    lastThumbMs = now
                    speed = padSpeed.turnsPerSecond(now, SPEED_WINDOW_MS, SPEED_MIN_SPAN_MS)
                    if (now < cancelUntilMs) {
                        // A button press: the thumb that stays starts a new touch after it (hold time and slop again)
                        touchMs = now
                        travel = 0
                        held = 0
                        released = false
                        pending = 0
                        touch++
                    } else {
                        val slop = if (followsThumb) FINE_SLOP_POSITIONS else geometry.slopPositions * source.scale
                        if (!released && seenTouchNo == touchNo && now - touchMs >= HOLD_MS && abs(travel) >= slop) {
                            released = true
                            // Fine: sent at once, the travel so far shows as a jump of the highlight
                            if (followsThumb) held = 0
                        }
                        if (released && held != 0) {
                            if (pending == pendingMs.size) pending-- // cannot happen at 4 ms polls; keep the newest
                            pendingMs[pending] = now
                            pendingMove[pending] = held
                            pending++
                            held = 0
                        }
                    }
                }
                // The moves older than LIFT_GUARD_MS go; not during a read with no pad (it can be the start of a lift)
                if (follower.touching && !follower.afterZero && pending > 0) {
                    var move = 0
                    var sent = 0
                    while (sent < pending && now - pendingMs[sent] >= LIFT_GUARD_MS) move += pendingMove[sent++]
                    if (sent > 0) {
                        System.arraycopy(pendingMs, sent, pendingMs, 0, pending - sent)
                        System.arraycopy(pendingMove, sent, pendingMove, 0, pending - sent)
                        pending -= sent
                        queueMove(move, touch)
                    }
                }
                try {
                    Thread.sleep(if (follower.touching) TOUCH_POLL_MS else IDLE_POLL_MS)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private fun queueMove(positions: Int, touch: Int) {
        if (positions == 0) return
        synchronized(moveLock) {
            if (queuedTouch != touch) {
                queuedPositions = 0
                queuedTouch = touch
            }
            queuedPositions += positions
            queuedSpeed = speed
            if (!movePosted) {
                movePosted = true
                main.post(takeMoves)
            }
        }
    }

    // --- main thread ---

    private fun dropMoves() {
        synchronized(moveLock) { queuedPositions = 0 }
        rows.reset()
        settleFine()
    }

    private fun onMove(positions: Int, touch: Int) {
        val a = activity ?: return
        if (thread == null || SystemClock.uptimeMillis() < cancelUntilMs) return
        val kind = a.getActiveScreenController()?.wheelKind() ?: WheelKind.LIST
        if (touch != rowsTouch) {
            rows.reset()
            settleFine()
            fineJumps = false // a new touch jumps only from the full speed again
            rowsTouch = touch
            touchRows = 0
        }
        if (kind != lastKind) {
            rows.reset()
            dropFine()
            lastKind = kind
        }
        val perTurn = positionsPerTurn
        val mode = mode(a)
        val k = if (kind != WheelKind.LIST) WheelPads.geometry.valuePositions * (perTurn / PadDecoder.POSITIONS)
        else perTurn / (if (mode == FINE_MODE) FINE_PER_TURN else PER_TURN[mode])
        if (kind == WheelKind.LIST && mode == FINE_MODE) {
            fine.move(positions.coerceIn(-MAX_BATCH_ROWS * k, MAX_BATCH_ROWS * k), k)
            return
        }
        if (kind == WheelKind.VALUE && mode == FINE_MODE) {
            val w = a.getActiveScreenController()?.fineWheel()
            if (w != null) {
                if (w !== fineWheel) {
                    dropFine()
                    fineWheel = w
                }
                screenFine.move(positions.coerceIn(-MAX_BATCH_ROWS * k, MAX_BATCH_ROWS * k), k)
                return
            }
        }
        val n = rows.add(positions, k).coerceIn(-MAX_BATCH_ROWS, MAX_BATCH_ROWS)
        val delta = Integer.signum(n)
        repeat(abs(n)) {
            countedStep(delta)
            // The letter jump started (or ended) at this row: the rest was counted at the other rate
            if (a.getActiveScreenController()?.wheelKind() != kind) {
                rows.reset()
                return
            }
        }
    }

    /** One row of a turn: with its wheel speed and whether it may wrap round the list end. */
    private fun countedStep(delta: Int, canWrap: Boolean = true) {
        val now = SystemClock.uptimeMillis()
        sending = true
        sendingMayWrap = canWrap && (touchRows == 0 || now - lastRowMs >= WRAP_PAUSE_MS)
        try {
            sendStep(delta)
        } finally {
            sending = false
        }
        lastRowMs = now
        touchRows++
    }

    /** Sends one wheel step to the screen, as a key of the wheel. */
    private fun sendStep(delta: Int) {
        val a = activity ?: return
        val now = SystemClock.uptimeMillis()
        keepScreenOn(a, now)
        val code = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, SCAN_CODE, 0,
            InputDevice.SOURCE_KEYBOARD)
        a.dispatchKeyEvent(down)
        a.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
    }

    private var screenLock: PowerManager.WakeLock? = null
    private var lastScreenLockMs = 0L

    /**
     * The steps do not go through Android's input, so Android does not see user activity, and the screen dims and goes
     * off while the thumb scrolls. A screen-bright wake lock with a time limit, renewed at most once a second, keeps the
     * screen bright (and makes a dimmed screen bright again). Its release (ON_AFTER_RELEASE) starts the screen timeout
     * again, as after a key. Not a dim lock released at once: Android 4.4 then keeps a dimmed screen dim.
     */
    @Suppress("DEPRECATION") // SCREEN_BRIGHT_WAKE_LOCK: the only screen lock without a window flag (API 19)
    private fun keepScreenOn(a: MainActivity, now: Long) {
        if (now - lastScreenLockMs < 1000) return
        lastScreenLockMs = now
        try {
            val lock = screenLock ?: (a.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE, "Y1:PadWheel")
                .also {
                    it.setReferenceCounted(false)
                    screenLock = it
                }
            lock.acquire(SCREEN_LOCK_MS)
        } catch (_: Exception) {
        }
    }
}
