package com.hespek.wifiradar

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot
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
        if (v < -0.25) armed = true
        if (armed && v > 0.35 && ms - lastStep > 330) {
            armed = false; lastStep = ms
            return true
        }
        return false
    }
}

/**
 * Dead reckoning: every step moves you [STRIDE] metres the way the compass says you're facing.
 * Signal readings are pinned to where you were, which shows good, weak and dead areas.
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

    /**
     * The named rooms. Tapping "Bedroom" twice in one spot is one bedroom; tapping it in two places far
     * apart is two, and averaging them would hide the bad one.
     */
    fun places(): List<Label> {
        val out = ArrayList<Pair<String, Label>>()
        for (l in labels) {
            val same = out.filter { it.first == l.name }
            if (same.any { hypot(it.second.x - l.x, it.second.y - l.y) <= SAME_ROOM }) continue
            out.add(l.name to if (same.isEmpty()) l else Label("${l.name} ${same.size + 1}", l.x, l.y, l.from))
        }
        return out.map { it.second }
    }

    private fun near(p: P): String? = places().map { it to hypot(it.x - p.x, it.y - p.y) }.filter { it.second <= 6 }.minByOrNull { it.second }?.first?.name

    /** Says in words what the map shows: the same two spots, judged the same way. */
    fun summary(): String? {
        val (worst, level) = extreme(weakest = true) ?: return null
        val top = extreme(weakest = false)?.first?.let { near(it) }
        if (level > -60) return "Good signal everywhere you walked." + (top?.let { " Strongest near $it." } ?: "")
        val where = near(worst)
        val word = if (level < -90) "no usable signal" else "${qualityWord(level).lowercase()} signal"
        return "Weakest: ${where?.let { "near $it" } ?: "the spot marked on the map"}, $word." +
            if (top != null && top != where) " Strongest: near $top." else ""
    }

    val accessPoints: Int get() = samples.filter { it.rssi != null }.distinctBy { it.bssid }.size

    /**
     * The best or worst place by average over a 2 m circle, so one odd reading doesn't decide it.
     * (Readings come every second, up to 1.5 m apart.) No connection counts as [NO_SIGNAL].
     */
    private fun extreme(weakest: Boolean): Pair<P, Double>? {
        if (steps < 10 || samples.none { it.rssi != null }) return null
        val spots = samples.mapNotNull { s ->
            samples.filter { hypot(it.x - s.x, it.y - s.y) <= 2.0 }.takeIf { it.size >= 2 }
                ?.let { n -> P(s.x, s.y) to n.map { it.rssi?.toDouble() ?: NO_SIGNAL }.average() }
        }
        return if (weakest) spots.minByOrNull { it.second } else spots.maxByOrNull { it.second }
    }

    fun strongest(): P? = extreme(weakest = false)?.first
    /** Null when even the weakest spot is good. */
    fun weakest(): P? = extreme(weakest = true)?.takeIf { it.second <= -60 }?.first

    fun toJson(): String = JSONObject().put("ssid", ssid).put("steps", steps)
        .put("trail", JSONArray().apply { trail.forEach { put(JSONArray().put(it.x).put(it.y)) } })
        .put("samples", JSONArray().apply { samples.forEach { put(JSONArray().put(it.x).put(it.y).put(it.rssi ?: 0).put(it.bssid)) } })
        .put("labels", JSONArray().apply { labels.forEach { put(JSONArray().put(it.name).put(it.x).put(it.y).put(it.from)) } })
        .toString()

    companion object {
        const val SAME_ROOM = 5.0        // metres; also absorbs the drift of a path made from steps
        const val STRIDE = 0.65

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
    }
}
