package com.hespek.wifiradar

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Counts steps from raw accelerometer readings (so no extra permission is needed).
 * A step is a dip followed by a bump in total acceleration, at most ~3 per second.
 */
class StepDetector {
    private var fast = 0.0
    private var slow = 0.0
    private var started = false
    private var armed = false
    private var lastStep = -10_000L

    fun add(x: Float, y: Float, z: Float, ms: Long): Boolean {
        val m = sqrt((x * x + y * y + z * z).toDouble())
        if (!started) { fast = m; slow = m; started = true; return false }
        fast += 0.3 * (m - fast)
        slow += 0.02 * (m - slow)
        val v = fast - slow
        if (v < -0.4) armed = true
        if (armed && v > 0.6 && ms - lastStep > 330) {
            armed = false; lastStep = ms
            return true
        }
        return false
    }
}

/** Where the router probably is: metres east/north of the start, and how unsure we are. */
class RouterFix(val x: Double, val y: Double, val radius: Double)

/**
 * Dead reckoning: every step moves you [STRIDE] metres the way the compass says you're facing.
 * Signal readings are pinned to where you were, which gives a heat map and an estimate of the router's position.
 */
class WalkMap {
    class P(val x: Double, val y: Double)
    /** [rssi] is null where the phone had no connection; [bssid] is the access point it was using. */
    class Sample(val x: Double, val y: Double, val rssi: Int?, val bssid: String = "")
    /** "I'm in the kitchen": readings from number [from] on belong to this room. */
    class Label(val name: String, val x: Double, val y: Double, val from: Int)

    val trail = arrayListOf(P(0.0, 0.0))
    val samples = ArrayList<Sample>()
    val labels = ArrayList<Label>()
    var ssid = ""
    var steps = 0; private set
    val here: P get() = trail.last()
    val metres: Double get() = steps * STRIDE

    fun step(headingDeg: Float) {
        val a = Math.toRadians(headingDeg.toDouble())
        trail.add(P(here.x + STRIDE * sin(a), here.y + STRIDE * cos(a)))
        steps++
    }

    fun sample(rssi: Int?, bssid: String = "") { samples.add(Sample(here.x, here.y, rssi, bssid)) }

    fun label(name: String) {
        if (labels.lastOrNull()?.from == samples.size) labels.removeAt(labels.lastIndex)     // changed their mind
        labels.add(Label(name, here.x, here.y, samples.size))
    }

    /** Average level per named room, best first. Spots without a connection count as [NO_SIGNAL]. */
    fun roomLevels(): List<Pair<String, Double>> = labels.mapIndexed { i, l ->
        l.name to samples.subList(l.from, labels.getOrNull(i + 1)?.from ?: samples.size)
    }.groupBy({ it.first }, { it.second }).mapNotNull { (n, s) ->
        s.flatten().takeIf { it.isNotEmpty() }?.let { v -> n to v.map { it.rssi?.toDouble() ?: NO_SIGNAL }.average() }
    }.sortedByDescending { it.second }

    fun roomSummary(): String? {
        val r = roomLevels()
        if (r.size < 2) return null
        val w = r.last()
        return "Weakest: ${w.first} (${if (w.second < -90) "no usable signal" else qualityWord(w.second).lowercase()}). Strongest: ${r.first().first}."
    }

    /** Only one access point's readings can point at one place, so use the one heard most. */
    private val main: List<Sample> get() = samples.filter { it.rssi != null }.groupBy { it.bssid }.values.maxByOrNull { it.size }.orEmpty()
    val accessPoints: Int get() = samples.filter { it.rssi != null }.distinctBy { it.bssid }.size
    private fun spread() = main.let { m -> if (m.isEmpty()) 0 else m.maxOf { it.rssi!! } - m.minOf { it.rssi!! } }

    fun toJson(): String = JSONObject().put("ssid", ssid).put("steps", steps)
        .put("trail", JSONArray().apply { trail.forEach { put(JSONArray().put(it.x).put(it.y)) } })
        .put("samples", JSONArray().apply { samples.forEach { put(JSONArray().put(it.x).put(it.y).put(it.rssi ?: 0).put(it.bssid)) } })
        .put("labels", JSONArray().apply { labels.forEach { put(JSONArray().put(it.name).put(it.x).put(it.y).put(it.from)) } })
        .toString()

    /**
     * Tries every spot on a grid and asks how well "signal fades with distance from here" explains the
     * readings. The answer is the average of all plausible spots; if they're far apart (for example after
     * walking one straight line, where left and right look the same) the radius comes out large.
     */
    fun locate(): RouterFix? {
        // average readings taken within the same square metre, so standing still doesn't count as evidence
        val cells = main.groupBy { it.x.roundToInt() to it.y.roundToInt() }.values
            .map { c -> Triple(c.map { it.x }.average(), c.map { it.y }.average(), c.map { it.rssi!! }.average()) }
        if (cells.size < 5) return null
        val x0 = cells.minOf { it.first } - MARGIN; val x1 = cells.maxOf { it.first } + MARGIN
        val y0 = cells.minOf { it.second } - MARGIN; val y1 = cells.maxOf { it.second } + MARGIN
        val stepM = max(0.5, max(x1 - x0, y1 - y0) / 70)
        val n = cells.size
        val mr = cells.sumOf { it.third } / n
        val l = DoubleArray(n)
        val gx = ArrayList<Double>(); val gy = ArrayList<Double>(); val cost = ArrayList<Double>()
        var x = x0
        while (x <= x1) {
            var y = y0
            while (y <= y1) {
                var ml = 0.0
                for (i in 0 until n) {
                    val c = cells[i]
                    l[i] = -10 * log10(sqrt((c.first - x) * (c.first - x) + (c.second - y) * (c.second - y) + 1.0))
                    ml += l[i] / n
                }
                var sxx = 0.0; var sxy = 0.0
                for (i in 0 until n) { sxx += (l[i] - ml) * (l[i] - ml); sxy += (l[i] - ml) * (cells[i].third - mr) }
                val k = (if (sxx > 1e-9) sxy / sxx else 3.0).coerceIn(1.8, 4.5)      // how fast it fades
                val a = mr - k * ml                                                  // level at 1 m
                var sse = 0.0
                for (i in 0 until n) { val e = cells[i].third - a - k * l[i]; sse += e * e }
                gx.add(x); gy.add(y)
                cost.add(sse / (2 * SIGMA * SIGMA) + (a + 42) * (a + 42) / (2 * 10.0 * 10.0))
                y += stepM
            }
            x += stepM
        }
        val low = cost.min()
        var w = 0.0; var sx = 0.0; var sy = 0.0
        val ws = DoubleArray(cost.size) { exp(low - cost[it]) }
        for (i in ws.indices) { w += ws[i]; sx += ws[i] * gx[i]; sy += ws[i] * gy[i] }
        val cx = sx / w; val cy = sy / w
        var v = 0.0
        for (i in ws.indices) v += ws[i] * ((gx[i] - cx) * (gx[i] - cx) + (gy[i] - cy) * (gy[i] - cy))
        return RouterFix(cx, cy, max(MIN_RADIUS, sqrt(v / w)))
    }

    /** True while the whole path stays within 2 m of the line from the start to its farthest point. */
    private fun straight(): Boolean {
        val far = trail.maxBy { hypot(it.x, it.y) }
        val len = hypot(far.x, far.y)
        return len < 1 || trail.all { kotlin.math.abs(it.x * far.y - it.y * far.x) / len < 2 }
    }

    /** What to tell the user, and the fix if it's good enough to draw. */
    fun verdict(): Pair<RouterFix?, String> {
        if (steps < 10) return null to "Walk slowly through your home. Hold the phone flat, pointing the way you walk."
        if (spread() < 8) return null to "The signal has barely changed so far. Walk to rooms nearer to and farther from the router."
        val f = locate() ?: return null to "Keep walking. A few more readings are needed."
        if (f.radius > MAX_RADIUS) return null to
            if (straight()) "Several places still fit. Turn a corner: one straight line can't tell left from right."
            else "Getting closer, but several places still fit. Walk through rooms you haven't crossed yet, and past the strongest spot."
        val d = hypot(f.x - here.x, f.y - here.y).roundToInt()
        return f to "${if (accessPoints > 1) "The router or extender you used most" else "The router"} is probably somewhere in the white circle, roughly $d m from you."
    }

    companion object {
        const val STRIDE = 0.65
        const val MAX_RADIUS = 4.5
        const val MIN_RADIUS = 2.5          // walls and step counting are never better than this

        fun parse(json: String?): WalkMap? = runCatching {
            val o = JSONObject(json ?: return null)
            fun rows(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
            WalkMap().apply {
                ssid = o.getString("ssid"); steps = o.getInt("steps"); trail.clear()
                rows("trail").forEach { trail.add(P(it.getDouble(0), it.getDouble(1))) }
                rows("samples").forEach { samples.add(Sample(it.getDouble(0), it.getDouble(1), it.getInt(2).takeIf { r -> r < 0 }, it.getString(3))) }
                rows("labels").forEach { labels.add(Label(it.getString(0), it.getDouble(1), it.getDouble(2), it.getInt(3))) }
            }.takeIf { it.trail.isNotEmpty() && it.labels.all { l -> l.from <= it.samples.size } }
        }.getOrNull()
        private const val MARGIN = 10.0
        private const val SIGMA = 4.0
    }
}
