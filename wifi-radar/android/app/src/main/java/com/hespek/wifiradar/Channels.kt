package com.hespek.wifiradar

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** How crowded a piece of the band is. [load] adds up nearby networks, strong ones counting most. */
class ChannelLoad(val label: String, val lowMhz: Int, val highMhz: Int, val load: Double, val count: Int)

object Channels {
    val BANDS = listOf("2.4 GHz", "5 GHz", "6 GHz")
    private val five = listOf(Triple("36\u201348", 5170, 5250), Triple("52\u201364", 5250, 5330), Triple("100\u2013112", 5490, 5570),
        Triple("116\u2013128", 5570, 5650), Triple("132\u2013144", 5650, 5730), Triple("149\u2013161", 5735, 5815))

    private fun load(aps: List<Ap>, label: String, low: Int, high: Int): ChannelLoad {
        var sum = 0.0; var n = 0
        for (a in aps) {
            val shared = min(high, a.center + a.width / 2) - max(low, a.center - a.width / 2)
            if (shared <= 0) continue
            sum += 10.0.pow((a.smooth + 90) / 25) * shared / min(high - low, a.width); n++
        }
        return ChannelLoad(label, low, high, sum, n)
    }

    /** Networks that compete with yours: not your own, nor other access points with your network's name. */
    private fun rivals(aps: Collection<Ap>, band: String, own: Ap?) =
        aps.filter { it.band == band && it !== own && (own == null || own.ssid.isEmpty() || it.ssid != own.ssid) }

    /** The channels worth using on [band], with how busy each is. Empty for 6 GHz (rarely crowded). */
    fun loads(aps: Collection<Ap>, band: String, own: Ap?): List<ChannelLoad> {
        val r = rivals(aps, band, own)
        return when (band) {
            "2.4 GHz" -> listOf(1, 6, 11).map { ch -> val c = 2407 + 5 * ch; load(r, "$ch", c - 10, c + 10) }   // the only three that don't overlap
            "5 GHz" -> five.map { load(r, it.first, it.second, it.third) }
            else -> emptyList()
        }
    }

    const val BLIND = "No other networks are visible right now, so the channel can't be judged."

    /** How to act on [advice], or null when there's nothing to change. */
    fun howTo(advice: String): String? = if ("quieter" !in advice && "better choice" !in advice) null else
        "Easiest: restart your router. If its channel is set to Auto, it picks a quiet one. Or open the router's app or settings page, find WiFi channel, and choose the number above."

    fun advice(aps: Collection<Ap>, band: String, own: Ap?): String {
        // a failed or blocked scan looks exactly like a quiet neighbourhood
        if (own != null && aps.none { it !== own && (own.ssid.isEmpty() || it.ssid != own.ssid) }) return BLIND
        val all = loads(aps, band, own)
        if (all.isEmpty()) return "6 GHz is rarely crowded, so any channel is fine."
        // 52-144 are shared with radar (weather, airports): routers may have to leave them, so don't recommend them
        val usable = if (band == "5 GHz") listOf(all.first(), all.last()) else all
        fun number(l: ChannelLoad) = l.label.substringBefore("\u2013")          // routers ask for one number, not a block
        val mine = own?.takeIf { it.band == band }
            ?: return "Least crowded here: channel ${number(usable.minBy { it.load })}."
        val lo = mine.center - mine.width / 2; val hi = mine.center + mine.width / 2
        val now = load(rivals(aps, band, own), "", lo, hi)
        val odd = band == "2.4 GHz" && mine.channel !in listOf(1, 6, 11)
        // never "move" someone to where they already are
        val best = usable.filter { odd || it.highMhz <= lo || it.lowMhz >= hi }.minByOrNull { it.load }
            ?: return "Your router already uses every channel worth having here. Leave it."
        return when {
            now.count == 0 -> "Your channel (${mine.channel}) is all yours. Leave it."
            best.load < now.load * 0.6 -> "Your channel (${mine.channel}) is shared with ${now.count} other network${if (now.count == 1) "" else "s"}. Channel ${number(best)} is quieter."
            odd -> "Your channel (${mine.channel}) overlaps the ones on both sides. Channel ${number(best)} is a better choice."
            else -> "Your channel (${mine.channel}) is as good as any here. No need to change it."
        }
    }
}
