package com.hespek.wifiradar

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** One measured spot. [prev]/[prevBand] are the reading before the latest one, to show if a change helped. */
class Room(val name: String, val ssid: String, val band: String, val avg: Double, val prev: Double?, val prevBand: String, val at: Long) {
    /** The phone couldn't hold a connection here: the most important result there is. */
    val dead get() = avg <= NO_SIGNAL
}

object Rooms {
    private const val STALE = 10 * 60_000L

    fun parse(json: String?): List<Room> = runCatching {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Room(o.getString("name"), o.optString("ssid"), o.optString("band"), o.getDouble("avg"),
                if (o.has("prev")) o.getDouble("prev") else null, o.optString("prevBand"), o.optLong("at"))
        }
    }.getOrDefault(emptyList())

    fun toJson(rooms: List<Room>): String = JSONArray().apply {
        rooms.forEach { r ->
            put(JSONObject().put("name", r.name).put("ssid", r.ssid).put("band", r.band).put("avg", r.avg).put("at", r.at)
                .apply { r.prev?.let { put("prev", it).put("prevBand", r.prevBand) } })
        }
    }.toString()

    /** Adds a reading; the same room on the same network is replaced and remembers its old value. */
    fun add(rooms: List<Room>, name: String, ssid: String, band: String, avg: Double, at: Long): List<Room> {
        fun same(r: Room) = r.name.equals(name, ignoreCase = true) && r.ssid == ssid
        val old = rooms.firstOrNull(::same)
        return (rooms.filterNot(::same) + Room(name, ssid, band, avg, old?.avg, old?.band.orEmpty(), at)).sortedByDescending { it.avg }
    }

    fun goodFor(r: Room): String = when {
        r.dead -> "No connection here"
        r.avg > -60 -> "Good for 4K video, calls and gaming"
        r.avg > -70 -> "Fine for HD video and calls"
        r.avg > -80 -> "Patchy: slow pages, calls may drop"
        else -> "Barely usable: likely to disconnect"
    }

    /** What changed since last time, or null when there's nothing to compare. */
    fun change(r: Room): String? {
        val p = r.prev ?: return null
        val was = p <= NO_SIGNAL
        val d = r.avg - p
        return when {
            was && r.dead -> "Still no connection"
            was -> "Better: it had no connection before"
            r.dead -> "Worse: it had a connection before"
            r.band != r.prevBand -> "Now on ${r.band}, was ${r.prevBand}, so not a like-for-like comparison"
            abs(d) < 3 -> "Same as before"
            else -> "${abs(d).roundToInt()} dB ${if (d > 0) "better" else "worse"} than before"
        }
    }

    /** Readings from before you last re-measured a room: they may not hold if the router moved. */
    fun outdated(r: Room, rooms: List<Room>): Boolean = rooms.any { it.ssid == r.ssid && it.prev != null && it.at - r.at > STALE }

    /** Null while there is nothing to say. Expects rooms of one network. */
    fun advice(rooms: List<Room>): String? {
        if (rooms.isEmpty()) return null
        val best = rooms.maxBy { it.avg }; val worst = rooms.minBy { it.avg }
        val words = when {
            worst.dead && rooms.size == 1 -> "No connection in ${worst.name}. Now measure the room next to it, then the one with the router."
            rooms.size == 1 -> "Now measure another room to compare."
            worst.avg > -60 -> "The signal is strong in every spot. If one still feels slow, open Check while you're there."
            worst.avg > -70 -> "The signal is good enough everywhere; ${worst.name} is the weakest. If it still feels slow, open Check while you're there."
            best.avg <= -70 -> "Every spot is weak. Measure right next to the router: if that's weak too, the router may be the problem."
            else -> (if (worst.dead) "${worst.name} has no connection. " else "${worst.name} is the weakest spot. ") +
                "Move the router toward it, or put a mesh unit or extender about halfway between ${best.name} and ${worst.name}. Then measure again."
        }
        return if (rooms.any { outdated(it, rooms) }) "$words\n\nSome readings are older. If you moved the router, measure those rooms again too." else words
    }
}
