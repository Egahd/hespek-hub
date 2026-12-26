package com.hespek.wifiradar

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class Level { GOOD, NOTE, WARN }
class Finding(val level: Level, val title: String, val detail: String)

object Safety {
    /** What can be told from the scan alone. It can't prove a network is safe. */
    fun check(aps: Collection<Ap>, own: Ap?): List<Finding> {
        val out = ArrayList<Finding>()
        if (own == null) out += Finding(Level.NOTE, "Not connected to WiFi", "Connect to your network to check it.")
        else {
            out += when (own.security) {
                "Open" -> Finding(Level.WARN, "This network has no password", "Fine for browsing in most apps, but anyone can join. If it's your own router, set a password (WPA2 or WPA3).")
                "WEP" -> Finding(Level.WARN, "Very old security (WEP)", "WEP can be broken in minutes. Switch the router to WPA2 or WPA3.")
                "WPA" -> Finding(Level.WARN, "Old security (WPA)", "Switch the router to WPA2 or WPA3.")
                "WPA2" -> Finding(Level.GOOD, "Protected with WPA2", "Safe with a long password. If your router offers WPA3, it's stronger.")
                "" -> Finding(Level.NOTE, "Security not known yet", "Waiting for the next scan.")
                else -> Finding(Level.GOOD, "Protected with ${own.security}", "This is modern, strong security.")
            }
            if (own.wps) out += Finding(Level.NOTE, "WPS is on", "The one-button or PIN way to join. Nothing urgent, but some routers' PINs can be guessed, so turn WPS off if you never use it.")
            val twins = if (own.ssid.isEmpty() || own.security in listOf("Open", "OWE", "")) emptyList()
                else aps.filter { it !== own && it.ssid == own.ssid && it.security == "Open" }
            if (twins.isNotEmpty()) out += Finding(Level.WARN, "A copy of your network has no password",
                "Another access point is called \u201c${own.ssid}\u201d but is open. Usually that's an extender without a password. If you don't have one, don't join it: it could be an imitation.")
        }
        val open = aps.count { it !== own && it.security == "Open" }
        if (open > 0) out += Finding(Level.NOTE, "$open open network${if (open == 1) "" else "s"} nearby", "That's common. If you join one, avoid pages without a lock in the address bar.")
        return out
    }
}

/** Times are milliseconds, null when nothing answered. Loss is 0..1. [names]: website names can be looked up. */
class NetResult(val routerMs: Double?, val routerLoss: Double, val netMs: Double?, val netLoss: Double, val mbps: Double?,
                val linkMbps: Int, val names: Boolean = true, val rssi: Int? = null)

object NetCheck {
    /** Is it the WiFi or the internet? */
    fun verdict(r: NetResult): Finding {
        val netUp = r.netMs != null || r.mbps != null
        return when {
            !netUp && r.routerMs != null -> Finding(Level.WARN, "The internet is down, not your WiFi", "Your router answers but nothing beyond it does. Restart the router; if that doesn't help, contact your provider.")
            !netUp -> Finding(Level.WARN, "Nothing answered", "Neither the router nor the internet replied. Move closer to the router and try again. If you're next to it, restart it.")
            !r.names -> Finding(Level.WARN, "Websites can't be found", "You're online, but looking up website names fails, so pages won't open. Restart the router. If you use a private DNS or a VPN, turn it off and test again.")
            r.routerMs != null && (r.routerMs > 40 || r.routerLoss > 0.15) -> Finding(Level.WARN, "Your WiFi is the slow part", "The link between you and the router is delayed or losing data. Move closer, or look at the Rooms and Channels tabs.")
            r.netLoss > 0.15 || (r.netMs ?: 0.0) - (r.routerMs ?: 0.0) > 120 -> Finding(Level.WARN, "The internet connection is the slow part", "The delay happens beyond your router. Moving around the house won't fix it.")
            r.mbps == null -> Finding(Level.NOTE, "Connected, but the download test failed", "Your router and the internet answer, but nothing could be downloaded. Test again. If it keeps failing, restart the router.")
            (r.rssi ?: 0) <= -70 -> Finding(Level.NOTE, "It works, but the signal here is weak", "Speed and calls may come and go. Measure this spot in Rooms to see how it compares.")
            r.mbps < 25 -> Finding(Level.NOTE, "It works, but downloads are slow", "Run the test again next to the router. If it's still slow there, the internet connection is the limit.")
            r.routerMs == null -> Finding(Level.GOOD, "Your internet connection looks fine", "Your router doesn't answer pings, so the WiFi part couldn't be tested on its own.")
            else -> Finding(Level.GOOD, "WiFi and internet both look fine", "Quick answers from your router and from the internet.")
        }
    }

    private val rtt = Regex("time[=<]\\s*([0-9.]+)\\s*ms")
    fun parsePing(out: String): List<Double> = rtt.findAll(out).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toList()
    fun median(v: List<Double>): Double? = if (v.isEmpty()) null else v.sorted()[v.size / 2]

    private const val TRIES = 10

    /** Tied to the WiFi interface: with a dead internet line Android may have moved everything else to mobile data. */
    private fun ping(ip: String, iface: String): List<Double> {
        val p = ProcessBuilder("/system/bin/ping", "-I", iface, "-c", "$TRIES", "-i", "0.2", "-W", "1", ip).redirectErrorStream(true).start()
        try {
            if (!p.waitFor(8, TimeUnit.SECONDS)) p.destroy()
            return parsePing(p.inputStream.bufferedReader().readText())
        } finally { p.destroy() }
    }

    @Suppress("DEPRECATION")
    fun wifiNetwork(c: Context): Network? {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        }
    }

    /** Blocking, ~12 s. Everything goes over [net], so mobile data is never used. */
    @Suppress("DEPRECATION")
    fun run(c: Context, net: Network, progress: (String) -> Unit): NetResult {
        val wifi = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        progress("Asking your router…")
        val g = wifi.dhcpInfo?.gateway ?: 0
        val ip = "${g and 255}.${g shr 8 and 255}.${g shr 16 and 255}.${g shr 24 and 255}"
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val iface = cm.getLinkProperties(net)?.interfaceName ?: "wlan0"
        var gw = if (g == 0) emptyList() else runCatching { ping(ip, iface) }.getOrDefault(emptyList())
        // some phones or routers block ping: any answer on the router's web or DNS port will do
        if (gw.isEmpty() && g != 0) gw = List(TRIES) { i -> if (i % 2 == 0) 80 else 53 }.mapNotNull { knock(net, ip, it, 500) }

        progress("Asking the internet…")
        val inet = ArrayList<Double>()
        var failed = 0
        while (inet.size + failed < TRIES && failed < 4) {
            val t = knock(net, "1.1.1.1", 443, 1000)
            if (t != null) inet += t else failed++
        }
        val names = runCatching { net.getAllByName("speed.cloudflare.com").isNotEmpty() }.getOrDefault(false)

        progress("Measuring download speed…")
        val mbps = runCatching { download(net) }.getOrNull()
        val info = wifi.connectionInfo
        return NetResult(median(gw), if (gw.isEmpty()) 1.0 else 1 - gw.size.coerceAtMost(TRIES) / TRIES.toDouble(),
            median(inet), failed / (inet.size + failed).toDouble(), mbps,
            (info?.linkSpeed ?: 0).coerceAtLeast(0), names || mbps != null, info?.rssi?.takeIf { it > -127 })
    }

    /** Milliseconds until something at [ip] answers, even if only to refuse the connection. */
    private fun knock(net: Network, ip: String, port: Int, timeout: Int): Double? {
        val t = SystemClock.elapsedRealtimeNanos()
        fun ms() = (SystemClock.elapsedRealtimeNanos() - t) / 1e6
        return try {
            net.socketFactory.createSocket().use { it.connect(InetSocketAddress(ip, port), timeout) }; ms()
        } catch (e: ConnectException) { if ("ECONNREFUSED" in e.message.orEmpty()) ms() else null
        } catch (_: java.io.IOException) { null }
    }

    private fun download(net: Network): Double? {
        val conn = net.openConnection(URL("https://speed.cloudflare.com/__down?bytes=25000000")) as HttpURLConnection
        conn.connectTimeout = 5000; conn.readTimeout = 5000
        try {
            if (conn.responseCode != 200) return null
            val buf = ByteArray(64 * 1024)
            var bytes = 0L
            conn.inputStream.use { s ->
                val t0 = SystemClock.elapsedRealtimeNanos()
                var secs = 0.0
                while (secs < 6) {
                    val n = s.read(buf)
                    if (n < 0) break
                    bytes += n
                    secs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e9
                }
                return if (bytes > 100_000 && secs > 0) bytes * 8 / secs / 1e6 else null
            }
        } finally { conn.disconnect() }
    }

    fun speedText(m: Double) = if (m < 10) ((m * 10).roundToInt() / 10.0).toString() else m.roundToInt().toString()
}
