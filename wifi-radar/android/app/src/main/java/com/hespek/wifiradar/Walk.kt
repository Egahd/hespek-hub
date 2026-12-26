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

    val accessPoints: Int get() = samples.filter { it.rssi != null }.distinctBy { it.bssid }.size

    /** The place with the best average over a 2 m circle, so one lucky reading doesn't win. (Readings come every second, up to 1.5 m apart.) */
    fun strongest(): P? {
        if (steps < 10) return null
        val live = samples.filter { it.rssi != null }
        return live.mapNotNull { s ->
            live.filter { hypot(it.x - s.x, it.y - s.y) <= 2.0 }.takeIf { it.size >= 2 }?.let { s to it.map { n -> n.rssi!! }.average() }
        }.maxByOrNull { it.second }?.first?.let { P(it.x, it.y) }
    }

    fun toJson(): String = JSONObject().put("ssid", ssid).put("steps", steps)
        .put("trail", JSONArray().apply { trail.forEach { put(JSONArray().put(it.x).put(it.y)) } })
        .put("samples", JSONArray().apply { samples.forEach { put(JSONArray().put(it.x).put(it.y).put(it.rssi ?: 0).put(it.bssid)) } })
        .put("labels", JSONArray().apply { labels.forEach { put(JSONArray().put(it.name).put(it.x).put(it.y).put(it.from)) } })
        .toString()

    companion object {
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
