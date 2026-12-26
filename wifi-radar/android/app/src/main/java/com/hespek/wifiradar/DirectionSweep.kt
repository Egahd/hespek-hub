package com.hespek.wifiradar

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Body-shadow direction finding.
 *
 * Hold the phone in front of you and turn a full circle. Your body (mostly water)
 * absorbs WiFi, so the signal is strongest when you FACE the router and weakest
 * when it's behind you. We bucket (compass heading, signal) samples into sectors
 * and look for that one-sided pattern.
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

    /** [bearing] only means something when [clear]. */
    class Result(val bearing: Float, val clear: Boolean)

    /**
     * Fits "strongest one way, weakest the opposite way" to the readings, then asks whether that
     * explains them better than chance would (F-test, 5%). The plain difference between strongest
     * and weakest can't tell: eight noisy readings nearly always differ by 8 dB.
     */
    fun result(): Result? {
        if (covered < bins - 1) return null
        val pts = (0 until bins).mapNotNull { i -> mean(i)?.let { Math.toRadians((i * width).toDouble()) to it } }
        val n = pts.size
        val avg = pts.sumOf { it.second } / n
        val c = pts.sumOf { (it.second - avg) * cos(it.first) } * 2 / n
        val s = pts.sumOf { (it.second - avg) * sin(it.first) } * 2 / n
        var explained = 0.0; var left = 0.0
        for ((t, v) in pts) {
            val f = c * cos(t) + s * sin(t)
            explained += f * f; left += (v - avg - f) * (v - avg - f)
        }
        val f = (explained / 2) / (left / (n - 3) + 0.1)          // 0.1: readings are whole dB
        return Result(((Math.toDegrees(atan2(s, c)).toFloat() % 360f) + 360f) % 360f, f > 5.8)
    }
}

/**
 * Is the signal really rising (1) or falling (-1)? Android repeats each reading for ~3 s and it jitters
 * by a few dB on its own, so compare the last [window] readings with the ones before. Null: too early to say.
 */
fun trend(history: List<Int>, window: Int): Int? {
    if (history.size < 2 * window) return null
    val d = history.takeLast(window).average() - history.dropLast(window).takeLast(window).average()
    return if (d >= 5) 1 else if (d <= -5) -1 else 0
}

/** Walls make metres from signal strength wrong by half or double, so say it in words. */
fun roughDistance(m: Double): String = when {
    m < 3 -> "very close"
    m < 8 -> "nearby"
    m < 20 -> "a few rooms away"
    else -> "far away"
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
        abs(d) <= 20 -> "▲ Straight ahead"
        abs(d) >= 160 -> "▼ Behind you: turn around"
        d > 0 -> "↻ Turn right $n°"
        else -> "↺ Turn left $n°"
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
