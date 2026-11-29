package com.themoon.y1.games

import com.themoon.y1.navigation.PadDecoder
import com.themoon.y1.navigation.PadFollower
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The touch pads of one player's wheel, and how [com.themoon.y1.navigation.PadWheel] counts their positions.
 * [padAtTop]: the pad (fractions between pads) at 12 o'clock (Menu); the pads are even round the wheel.
 * [perTurn]: rows a turn for each Wheel Mode (Classic: the step keys); each rate except Classic divides the positions.
 * [valuePositions]: positions for each step of a value and of the letters. [slopPositions]: travel before the first
 * move of a touch. [jumpPositions]: a larger change between two reads is another finger, after a read with no pad.
 */
class WheelGeometry(
    val pads: Int,
    val padAtTop: Double,
    val perTurn: IntArray,
    val valuePositions: Int,
    val slopPositions: Int,
    val jumpPositions: Int,
)

/**
 * Where a finger rests on the wheel, from the mask of its touch pads ([WheelSensor] reads it), and the ring math of the
 * wheel (for the pad mask and for the controller's angle, [com.themoon.y1.navigation.PadAngle]).
 *
 * Bit i of the mask is pad i; the pads run clockwise, [PAD_AT_TOP] at 12 o'clock. A finger covers 1 to 5 neighbouring
 * pads: their circular centre is where it rests, in steps of half a pad.
 */
object WheelPads {
    /**
     * The Y2: 15 pads (30 positions a turn, 12° each), on an even grid: Menu, Next, Play/Pause and Previous are at pads
     * 3.75, 7.5, 11.25 and 15 (0), and at 50, 100, 150 and 200 (0) on the controller's angle (pad × 200 / 15).
     * Thumb taps on the four buttons gave pads 4, 7.5, 11 and 15 and angles 53, 104, 146 and 198 (tools/y2_wheel), but a
     * thumb touches off the centre of its tip (a fingertip at 3 o'clock gives about 97): these are not used.
     */
    val Y2 = WheelGeometry(15, 3.75, intArrayOf(9, 10, 15), valuePositions = 3, slopPositions = 2, jumpPositions = 4)

    /**
     * The Y1 with the Classy wheel firmware: 8 pads (16 positions a turn, 22.5° each). Pad 2 is at 12 o'clock: checked
     * with taps at 12, 3, 6 and 9 o'clock in Settings → Developer → Wheel Test. Its step keys give 8 rows a turn.
     */
    val Y1 = WheelGeometry(8, 2.0, intArrayOf(8, 8, 16), valuePositions = 2, slopPositions = 1, jumpPositions = 2)

    /** The wheel of this player ([use] at the start of the app); the Y2 until then. */
    @Volatile
    var geometry: WheelGeometry = Y2
        private set

    /** Uses the wheel of the player [model] (`Build.MODEL`). */
    fun useFor(model: String?) = use(if (com.themoon.y1.DeviceModel.isY1(model)) Y1 else Y2)

    fun use(g: WheelGeometry) {
        geometry = g
    }

    val PADS: Int get() = geometry.pads
    val MASK: Int get() = (1 shl PADS) - 1
    val PAD_AT_TOP: Double get() = geometry.padAtTop

    /** Clockwise turns from 12 o'clock, in [0, 1); null with no finger. */
    fun turns(mask: Int): Double? {
        var x = 0.0
        var y = 0.0
        for (pad in 0 until PADS) {
            if (mask shr pad and 1 == 0) continue
            val a = 2 * PI * pad / PADS
            x += cos(a)
            y += sin(a)
        }
        if (hypot(x, y) < 1e-6) return null
        return padTurns(atan2(y, x) / (2 * PI) * PADS)
    }

    /** Where [pad] (a pad number, fractions between pads) is on the wheel: clockwise turns from 12 o'clock, in [0, 1). */
    fun padTurns(pad: Double): Double = wrap((pad - PAD_AT_TOP) / PADS)

    /**
     * [turns] as a position of a ring of [perTurn] (0 at 12 o'clock), to the nearest; a half rounds up. On the Y2 each
     * half pad is half way between two positions (Menu is at pad 3.75): the small margin rounds them all up, as the
     * float error is not the same for each.
     */
    fun position(turns: Double, perTurn: Int): Int = floor(turns * perTurn + 0.5 + 1e-9).toInt().mod(perTurn)

    /** The shortest way from position [from] to [to] of a ring of [perTurn]: within -[perTurn] / 2 + 1..[perTurn] / 2. */
    fun shortest(from: Int, to: Int, perTurn: Int): Int {
        val d = (to - from).mod(perTurn)
        return if (d > perTurn / 2) d - perTurn else d
    }

    /** [turns] as the core's touch angle: the counter-clockwise byte ring of the iPod wheel (Right = 0, Top = 64). */
    fun guestAngle(turns: Double): Int = ((0.25 - turns) * 256).roundToInt() and 0xff

    /** [turns] into [0, 1). */
    fun wrap(turns: Double): Double = turns - floor(turns)
}

/**
 * One finger on the wheel, from the positions of [WheelSensor] (one per poll, from a
 * [com.themoon.y1.navigation.PadSource]: the controller's angle or the pad mask, as in the menus), as game input:
 * - the turn as [GameInput.Wheel] at [DETENTS_PER_TURN] detents a turn, like the iPod wheel;
 * - where the finger rests as [GameInput.WheelTouch] (null when it lifts).
 *
 * The positions are followed as in the menus ([PadFollower]: the dead band, the lift time, a jump is another finger).
 */
class WheelTracker(private val follower: PadFollower) {
    private var detents = 0.0
    private var sentAngle: Int? = null

    /** The followed position, for [com.themoon.y1.navigation.PadSource.read] (two fingers: the one near it). */
    val near: Int get() = if (follower.touching) follower.raw else PadDecoder.NONE

    /** One read: [pos] (or [PadDecoder.NONE]) at [timeMs]. */
    fun onPosition(pos: Int, timeMs: Long): List<GameInput> {
        val event = follower.read(pos, timeMs)
        if (event == PadFollower.LIFT) return lift()
        if (!follower.touching) return emptyList()
        val out = ArrayList<GameInput>(2)
        if (event == PadFollower.RESTART) detents = 0.0
        if (event == PadFollower.MOVE) {
            detents += follower.step * DETENTS_PER_TURN.toDouble() / follower.positionsPerTurn
            // The core moves whole detents (2 per unit of delta): keep the rest for the next move
            val whole = detents.toInt()
            if (whole != 0) {
                detents -= whole
                out += GameInput.Wheel(whole / 2f)
            }
        }
        val angle = WheelPads.guestAngle(follower.position.toDouble() / follower.positionsPerTurn)
        if (angle != sentAngle) {
            sentAngle = angle
            out += GameInput.WheelTouch(angle)
        }
        return out
    }

    /** The finger left (or the wheel stops sensing): forget it. */
    fun lift(): List<GameInput> {
        val wasTouching = sentAngle != null
        follower.reset()
        detents = 0.0
        sentAngle = null
        return if (wasTouching) listOf(GameInput.WheelTouch(null)) else emptyList()
    }

    companion object {
        const val DETENTS_PER_TURN = 96
    }
}
