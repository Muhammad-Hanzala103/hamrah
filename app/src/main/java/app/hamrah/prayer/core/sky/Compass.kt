// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.sky

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** The arithmetic of the Qibla compass, apart from any sensor. All angles in degrees. */
object Compass {
    /** Within this many degrees the phone counts as facing the Qibla. */
    const val ALIGNED = 4.0

    fun normalize(angle: Double): Double = ((angle % 360.0) + 360.0) % 360.0

    /** The only place where the declination is added; [declination] is positive towards the east. */
    fun trueHeading(magnetic: Double, declination: Double): Double = normalize(magnetic + declination)

    /** The short way from [heading] to [bearing]: positive to the right, from -180 up to 180. */
    fun turn(bearing: Double, heading: Double): Double = normalize(bearing - heading + 180.0) - 180.0

    /**
     * Where the upper edge of the picture points, from magnetic north. [rotation] is the matrix of the sensors, which
     * turns directions of the phone into east, north and up; [quarterTurns] tells how the picture is turned on the
     * screen, as in Surface.ROTATION_*. Null while that edge points straight up or down.
     */
    fun heading(rotation: FloatArray, quarterTurns: Int): Double? {
        val (x, y) = when (Math.floorMod(quarterTurns, 4)) {
            1 -> 1 to 0
            2 -> 0 to -1
            3 -> -1 to 0
            else -> 0 to 1
        }
        val east = rotation[0] * x + rotation[1] * y
        val north = rotation[3] * x + rotation[4] * y
        return if (hypot(east, north) < 0.1f) null else normalize(Math.toDegrees(atan2(east, north).toDouble()))
    }

    fun isAligned(turn: Double) = abs(turn) <= ALIGNED

    /** Moves a part of the way towards a new value, across north too. */
    fun smooth(old: Double?, new: Double, share: Double = 0.2): Double =
        if (old == null) normalize(new) else normalize(old + share * turn(new, old))

    /** The magnetic field of the earth is between 22 and 67 microtesla; anything else is a magnet or metal nearby. */
    fun isDisturbed(x: Float, y: Float, z: Float): Boolean =
        hypot(hypot(x.toDouble(), y.toDouble()), z.toDouble()) !in 20.0..70.0

    /** Degrees by which the phone is tilted away from lying flat, from the measured gravity. */
    fun tilt(x: Float, y: Float, z: Float): Double {
        val all = sqrt((x * x + y * y + z * z).toDouble())
        return if (all == 0.0) 0.0 else Math.toDegrees(kotlin.math.acos((z / all).coerceIn(-1.0, 1.0)))
    }
}