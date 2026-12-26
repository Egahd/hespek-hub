package com.hespek.wifiradar

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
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
 * Which way you're walking. Indoors the compass is pulled off by metal and appliances, differently in every
 * spot, while the gyroscope feels turns precisely but doesn't know north. So turns come from the gyroscope,
 * and the compass only sets the overall direction, averaged over the last [MEMORY] steps.
 */
class WalkHeading {
    private var x = 0.0; private var y = 0.0; private var n = 0

    /** Once per step: [compass] and [gyro] headings in degrees. Returns the direction of this step. */
    fun step(compass: Float, gyro: Float?): Float {
        if (gyro == null) return compass
        n++
        val w = 1.0 / minOf(n, MEMORY); val d = Math.toRadians((compass - gyro).toDouble())
        x += w * (cos(d) - x); y += w * (sin(d) - y)
        return now(gyro)!!
    }

    fun now(gyro: Float?): Float? = if (gyro == null || n == 0) null
        else ((gyro + Math.toDegrees(atan2(y, x)).toFloat()) % 360f + 360f) % 360f

    private companion object { const val MEMORY = 60 }
}

/**
 * Every step moves you one [stride] the way you're facing, and signal readings are pinned to where you were.
 * Small errors add up along the way, so each time you say "I'm back here" the whole path is straightened.
 */
class WalkMap {
    class P(val x: Double, val y: Double)
    /** [rssi] is null where the phone had no connection; [bssid] is the access point it was using; taken after step [at]. */
    class Sample(var x: Double, var y: Double, val rssi: Int?, val bssid: String, val at: Int)
    /** "I'm in the kitchen", said after step [at]. [back]: a return to a room named before. */
    class Label(val name: String, var x: Double, var y: Double, val at: Int, val back: Boolean = false)
    /** The spots after steps [from] and [to] are the same place. A room is less exact than the start. */
    private class Link(val from: Int, val to: Int, val room: Boolean)

    private val raw = arrayListOf(P(0.0, 0.0))          // in steps, uncorrected
    private val links = ArrayList<Link>()
    val trail = arrayListOf(P(0.0, 0.0))                 // in metres, straightened
    val samples = ArrayList<Sample>()
    val labels = ArrayList<Label>()
    var ssid = ""
    var stride = STRIDE; set(v) { field = v; layout() }
    val steps: Int get() = raw.size - 1
    val here: P get() = trail.last()
    val metres: Double get() = steps * stride
    val returns: Int get() = links.size

    fun step(headingDeg: Float) {
        val a = Math.toRadians(headingDeg.toDouble())
        raw.add(P(raw.last().x + sin(a), raw.last().y + cos(a)))
        trail.add(P(here.x + stride * sin(a), here.y + stride * cos(a)))
    }

    fun sample(rssi: Int?, bssid: String = "") { samples.add(Sample(here.x, here.y, rssi, bssid, steps)) }

    /** A room not named before. A second "Bedroom" becomes "Bedroom 2". */
    fun label(name: String) {
        undo()
        val used = labels.map { it.name }
        val free = if (name !in used) name else (2..99).map { "$name $it" }.first { it !in used }
        labels.add(Label(free, here.x, here.y, steps))
    }

    /** Back in a room named earlier. */
    fun back(name: String) {
        undo()
        val first = labels.firstOrNull { it.name == name } ?: return
        labels.add(Label(name, here.x, here.y, steps, back = true))
        if (steps - first.at >= 4) { links.add(Link(first.at, steps, true)); layout() }
    }

    fun backAtStart() {
        if (steps < 4 || links.any { !it.room && it.to == steps }) return
        links.add(Link(0, steps, false)); layout()
    }

    /** Two rooms named without taking a step: the second one replaces the first. */
    private fun undo() {
        if (labels.lastOrNull()?.at != steps) return
        labels.removeAt(labels.lastIndex)
        if (links.removeAll { it.room && it.to == steps }) layout()
    }

    /**
     * Finds the smallest change to the steps that brings every pair of linked spots together (least squares).
     * Each link shifts all steps inside its loop equally; the shifts are solved together because loops overlap.
     */
    private fun layout() {
        val n = links.size
        val m = Array(n) { i -> DoubleArray(n + 2) { j ->
            val l = links[i]
            when {
                j < n -> maxOf(0, minOf(l.to, links[j].to) - maxOf(l.from, links[j].from)).toDouble() + if (i != j) 0.0 else if (l.room) 12.0 else 1.0
                j == n -> (raw[l.from].x - raw[l.to].x) * stride
                else -> (raw[l.from].y - raw[l.to].y) * stride
            }
        } }
        for (c in 0 until n) {                               // Gauss-Jordan; the added 12 or 1 keeps it solvable
            val p = (c until n).maxByOrNull { abs(m[it][c]) }!!
            m[c] = m[p].also { m[p] = m[c] }
            for (r in 0 until n) if (r != c) { val f = m[r][c] / m[c][c]; for (k in c until n + 2) m[r][k] -= f * m[c][k] }
        }
        for (k in raw.indices) {
            var x = raw[k].x * stride; var y = raw[k].y * stride
            links.forEachIndexed { i, l ->
                val inside = (k - l.from).coerceIn(0, l.to - l.from)
                x += m[i][n] / m[i][i] * inside; y += m[i][n + 1] / m[i][i] * inside
            }
            trail[k] = P(x, y)
        }
        samples.forEach { it.x = trail[it.at].x; it.y = trail[it.at].y }
        labels.forEach { it.x = trail[it.at].x; it.y = trail[it.at].y }
    }

    /** The named rooms, each once. Walks saved by older versions didn't say whether a repeated name was the same room. */
    fun places(): List<Label> {
        val out = ArrayList<Pair<String, Label>>()
        for (l in labels) {
            val same = out.filter { it.first == l.name }
            if (l.back || same.any { hypot(it.second.x - l.x, it.second.y - l.y) <= SAME_ROOM }) continue
            out.add(l.name to if (same.isEmpty()) l else Label("${l.name} ${same.size + 1}", l.x, l.y, l.at))
        }
        return out.map { it.second }
    }

    private fun near(p: P): String? = (places().map { it to hypot(it.x - p.x, it.y - p.y) }.filter { it.second <= 6 }.minByOrNull { it.second }?.let { "near ${it.first.name}" }
        ?: if (hypot(p.x, p.y) <= 6) "where you started" else null)

    /** Says in words what the map shows: the same two spots, judged the same way. */
    fun summary(): String? {
        val (worst, level) = extreme(weakest = true) ?: return null
        val top = extreme(weakest = false)?.first?.let { near(it) }
        if (level > -60) return "Good signal everywhere you walked." + (top?.let { " Strongest: $it." } ?: "")
        val where = near(worst)
        val word = if (level < -90) "no usable signal" else "${qualityWord(level).lowercase()} signal"
        return "Weakest: ${where ?: "the spot with the red ring"}, $word." +
            if (top == null) " Strongest: the spot with the white ring." else if (top != where) " Strongest: $top." else ""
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

    fun toJson(): String = JSONObject().put("ssid", ssid).put("stride", stride)
        .put("raw", JSONArray().apply { raw.forEach { put(JSONArray().put(it.x).put(it.y)) } })
        .put("samples", JSONArray().apply { samples.forEach { put(JSONArray().put(it.at).put(it.rssi ?: 0).put(it.bssid)) } })
        .put("labels", JSONArray().apply { labels.forEach { put(JSONArray().put(it.name).put(it.at).put(it.back)) } })
        .put("links", JSONArray().apply { links.forEach { put(JSONArray().put(it.from).put(it.to).put(it.room)) } })
        .toString()

    companion object {
        const val SAME_ROOM = 5.0        // metres
        const val STRIDE = 0.65          // until you measure your own

        fun parse(json: String?): WalkMap? = runCatching {
            val o = JSONObject(json ?: return null)
            fun rows(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
            fun P(a: JSONArray, scale: Double) = P(a.getDouble(0) / scale, a.getDouble(1) / scale)
            WalkMap().apply {
                ssid = o.getString("ssid"); raw.clear()
                if (o.has("raw")) {
                    rows("raw").forEach { raw.add(P(it, 1.0)) }
                    rows("samples").forEach { samples.add(Sample(0.0, 0.0, it.getInt(1).takeIf { r -> r < 0 }, it.getString(2), it.getInt(0))) }
                    rows("labels").forEach { labels.add(Label(it.getString(0), 0.0, 0.0, it.getInt(1), it.getBoolean(2))) }
                    rows("links").forEach { links.add(Link(it.getInt(0), it.getInt(1), it.getBoolean(2))) }
                } else {                 // up to 1.4.11: positions in metres instead of step numbers
                    rows("trail").forEach { raw.add(P(it, STRIDE)) }
                    var i = 0
                    fun at(x: Double, y: Double) = (i until raw.size).first { hypot(raw[it].x * STRIDE - x, raw[it].y * STRIDE - y) < 0.01 }.also { i = it }
                    rows("samples").forEach { samples.add(Sample(0.0, 0.0, it.getInt(2).takeIf { r -> r < 0 }, it.getString(3), at(it.getDouble(0), it.getDouble(1)))) }
                    i = 0
                    rows("labels").forEach { labels.add(Label(it.getString(0), 0.0, 0.0, at(it.getDouble(1), it.getDouble(2)))) }
                }
                trail.clear(); trail.addAll(raw)
                stride = o.optDouble("stride", STRIDE)       // lays everything out
            }.takeIf { it.raw.isNotEmpty() }
        }.getOrNull()
    }
}
