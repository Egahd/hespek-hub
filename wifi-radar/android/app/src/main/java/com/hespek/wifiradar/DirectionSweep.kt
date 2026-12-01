package com.hespek.wifiradar

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Body-shadow direction finding.
 *
 * Hold the phone in front of you and turn a full circle. Your body (mostly water)
 * absorbs WiFi, so the signal is strongest when you FACE the router and weakest
 * when it's behind you. We bucket (compass heading, signal) samples into sectors
 * and take a power-weighted circular mean of the strongest ones.
 */
class DirectionSweep(val bins: Int = 8) {
    private val sum = DoubleArray(bins)
    private val count = IntArray(bins)
    val width = 360f / bins

    fun binOf(heading: Float): Int {
        val h = ((heading % 360f) + 360f) % 360f
        return ((h + width / 2) / width).toInt() % bins
    }

    /** Adds a sample; returns true if this sample covered a new sector. */
    fun add(heading: Float, rssi: Int): Boolean {
        val b = binOf(heading)
        val isNew = count[b] == 0
        sum[b] += rssi; count[b]++
        return isNew
    }

    fun mean(i: Int): Double? = if (count[i] > 0) sum[i] / count[i] else null
    val covered: Int get() = count.count { it > 0 }
    fun isCovered(i: Int) = count[i] > 0

    class Result(val bearing: Float, val spreadDb: Double, val confidence: String)

    fun result(): Result? {
        if (covered < bins / 2) return null
        val means = (0 until bins).mapNotNull { i -> mean(i)?.let { i to it } }
        val max = means.maxOf { it.second }
        val min = means.minOf { it.second }
        var x = 0.0; var y = 0.0
        for ((i, m) in means) {
            if (m < max - 6) continue                       // only the strong lobe
            val w = 10.0.pow((m - max) / 10)                // linear power weight
            val a = Math.toRadians((i * width).toDouble())
            x += w * cos(a); y += w * sin(a)
        }
        val bearing = ((Math.toDegrees(atan2(y, x)).toFloat() % 360f) + 360f) % 360f
        val spread = max - min
        val conf = when {
            spread >= 8 && covered >= bins - 2 -> "HIGH"
            spread >= 4 -> "MEDIUM"
            else -> "LOW"
        }
        return Result(bearing, spread, conf)
    }
}

fun compassName(deg: Float): String {
    val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return names[(((deg % 360 + 360) % 360 + 22.5f) / 45f).toInt() % 8]
}

/** Signed difference target - heading in -180..180 (positive = turn right). */
fun angleDiff(target: Float, heading: Float): Float = ((target - heading + 540f) % 360f) - 180f

fun turnText(target: Float, heading: Float): String {
    val d = angleDiff(target, heading)
    val n = abs(d).roundToInt()
    return when {
        abs(d) <= 20 -> "▲ STRAIGHT AHEAD"
        abs(d) >= 160 -> "▼ BEHIND YOU, TURN AROUND"
        d > 0 -> "↻ TURN RIGHT $n°"
        else -> "↺ TURN LEFT $n°"
    }
}

/**
 * Compass heading of "straight ahead, away from you" for a phone held at ANY tilt.
 * [r] is the 3x3 device-to-world rotation matrix (rows: East, North, Up).
 * We add the phone's top edge (+Y) and the direction its back faces (-Z): when it's
 * flat the top points ahead, when it's upright the back does, and when tilted both do.
 * Returns null if the phone is held in a way that has no clear "ahead".
 */
fun headingFromRotation(r: FloatArray): Float? {
    val east = r[1] - r[2]
    val north = r[4] - r[5]
    if (hypot(east, north) < 0.3f) return null
    return ((Math.toDegrees(atan2(east.toDouble(), north.toDouble())).toFloat()) + 360f) % 360f
}
