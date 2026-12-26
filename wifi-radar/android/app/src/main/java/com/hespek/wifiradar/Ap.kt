package com.hespek.wifiradar

import java.security.MessageDigest
import kotlin.math.log10
import kotlin.math.pow

/** One WiFi access point (a router / hotspot radio) seen by the scanner. */
class Ap(val bssid: String) {
    var ssid = ""
    var rssi = -100
    var smooth = -100.0
    var freq = 0
    var security = ""
    var width = 20           // MHz the network occupies
    var center = 0           // MHz, middle of what it occupies
        get() = if (field > 0) field else freq
    var wps = false

    /** From a ScanResult: [kind] is its CHANNEL_WIDTH_* constant, the others its centre frequencies. */
    fun setSpan(kind: Int, center0: Int, center1: Int) {
        width = when (kind) { 1 -> 40; 2, 4 -> 80; 3 -> 160; 5 -> 320; else -> 20 }
        // 160 MHz routers may report the middle of the first 80 MHz half as center0 and the whole as center1
        center = when { kind == 0 -> freq; kind == 3 && center1 > 0 -> center1; center0 > 0 -> center0; else -> freq }
    }
    var connected = false
    var lastScanTs = 0L      // ScanResult.timestamp (µs since boot) of the newest result merged
    var lastSeen = 0L        // elapsedRealtime ms
    val history = ArrayDeque<Int>()
    val angle: Float = stableAngle(bssid)
    var bearing: Float? = null          // measured with the direction finder (compass degrees)
    var bearingConfidence = ""

    fun add(level: Int, now: Long) {
        rssi = level
        smooth = if (history.isEmpty()) level.toDouble() else 0.6 * smooth + 0.4 * level
        history.addLast(level)
        while (history.size > 40) history.removeFirst()
        lastSeen = now
    }

    val distance: Double get() = estimateDistance(smooth, freq)
    val channel: Int? get() = freqToChannel(freq)
    val band: String get() = when {
        freq == 0 -> "?"
        freq < 3000 -> "2.4 GHz"
        freq < 5925 -> "5 GHz"
        else -> "6 GHz"
    }
    val label: String get() = ssid.ifEmpty { "Hidden network" }
}

/**
 * Rough distance in metres via the log-distance path-loss model:
 * ~-40 dBm at 1 m on 2.4 GHz, a little less on higher bands, exponent 3
 * (typical home/office). Walls and bodies swing this a lot - it's a guide.
 */
fun estimateDistance(rssi: Double, freq: Int, n: Double = 3.0): Double {
    val f = if (freq > 0) freq else 2437
    val ref = -40 - 20 * log10(f / 2437.0)
    val d = 10.0.pow((ref - rssi) / (10 * n))
    return d.coerceIn(0.5, 100.0)
}

fun freqToChannel(f: Int): Int? = when {
    f == 2484 -> 14
    f in 2412..2472 -> (f - 2407) / 5
    f in 5160..5885 -> (f - 5000) / 5
    f in 5955..7115 -> (f - 5950) / 5
    else -> null
}

/** 0..100 signal quality for -95..-30 dBm. */
fun quality(rssi: Double): Int = ((rssi + 95) * 100 / 65).toInt().coerceIn(0, 100)

/** Stands in for a signal level where the phone had no connection at all. */
const val NO_SIGNAL = -100.0

fun signalColor(rssi: Double): Int = when {
    rssi > -60 -> 0xFF5CF59A.toInt()
    rssi > -70 -> 0xFFFFCF5A.toInt()      // same steps as qualityWord
    else -> 0xFFFF7A66.toInt()
}

/** Plain word for a signal level. */
fun qualityWord(rssi: Double): String = when {
    rssi > -50 -> "Excellent"
    rssi > -60 -> "Good"
    rssi > -70 -> "Fair"
    rssi > -80 -> "Weak"
    else -> "Very weak"
}

/** WiFi gives no bearing, so give every AP a fixed one derived from its MAC. */
fun stableAngle(key: String): Float {
    val h = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
    val v = ((h[0].toInt() and 0xFF) shl 8) or (h[1].toInt() and 0xFF)
    return v / 65535f * 360f
}

fun securityOf(caps: String): String {
    val sae = "SAE" in caps
    val wpa2 = "RSN" in caps || "WPA2" in caps
    return when {
        sae && "PSK" in caps -> "WPA2/WPA3"
        sae -> "WPA3"
        "EAP" in caps -> "Enterprise"
        wpa2 -> "WPA2"
        "WPA" in caps -> "WPA"
        "WEP" in caps -> "WEP"
        "OWE" in caps -> "OWE"
        else -> "Open"
    }
}

/**
 * Milliseconds between WiFi scan requests.
 * With Android's scan throttle on (4 scans per 2 minutes) we space scans evenly
 * at 31 s instead of bursting 4 and then stalling ~90 s. With it off we scan
 * every 10 s, or every 2.5 s while tracking a network we can't read live.
 */
fun scanInterval(throttleOn: Boolean, fast: Boolean): Long = when {
    throttleOn -> 31_000L
    fast -> 2_500L
    else -> 10_000L
}
