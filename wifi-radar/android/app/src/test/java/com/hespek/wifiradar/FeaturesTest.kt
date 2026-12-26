package com.hespek.wifiradar

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowWifiInfo
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FeaturesTest {
    private fun ap(ssid: String, bssid: String, freq: Int, level: Int, sec: String = "WPA2", on: Boolean = false) =
        Ap(bssid).apply { this.ssid = ssid; this.freq = freq; security = sec; connected = on; add(level, 0) }

    // ---- walk map
    private fun level(x: Double, y: Double, rx: Double, ry: Double, rnd: Random) =
        (-42 - 30 * log10(maxOf(1.0, hypot(x - rx, y - ry))) + rnd.nextDouble(-4.0, 4.0)).roundToInt()

    private fun walk(legs: List<Pair<Float, Int>>, rx: Double, ry: Double, seed: Int) = WalkMap().apply {
        val rnd = Random(seed); var n = 0
        for ((h, count) in legs) repeat(count) { step(h); if (n++ % 2 == 0) sample(level(here.x, here.y, rx, ry, rnd)) }
    }

    @Test fun marksTheStrongestSpotNotOneLuckyReading() {
        var near = 0
        for (seed in 1..30) {
            val m = walk(listOf(0f to 14, 90f to 14, 180f to 14, 270f to 14, 45f to 14), 6.0, 3.0, seed)
            val p = m.strongest()!!
            if (hypot(p.x - 6, p.y - 3) < 4) near++
        }
        assertTrue("$near of 30", near >= 27)
        assertNull(WalkMap().apply { repeat(5) { step(0f); sample(-50) } }.strongest())
        assertNull(WalkMap().apply { repeat(20) { step(0f); sample(null) } }.strongest())
    }

    @Test fun countsStepsNotStandingStill() {
        val rnd = Random(4)
        fun steps(amp: Double, hz: Double): Int {
            val d = StepDetector(); var n = 0
            for (i in 0 until 50 * 20) {                       // 20 s at 50 Hz
                val t = i / 50.0
                val z = 9.81 + amp * sin(2 * PI * hz * t) + rnd.nextDouble(-0.3, 0.3)
                if (d.add(0.2f, 0.4f, z.toFloat(), (t * 1000).toLong())) n++
            }
            return n
        }
        assertTrue(steps(2.5, 1.8) in 32..38)                  // 36 real steps
        assertTrue(steps(1.8, 1.4) in 25..30)                  // slow: 28
        assertTrue("gentle ${steps(0.8, 1.8)}", steps(0.8, 1.8) in 32..38)      // phone held steady
        assertEquals(0, steps(0.0, 1.0))
    }

    // ---- rooms
    @Test fun roomsRememberTheOldReadingAndGiveAdvice() {
        var r = Rooms.add(emptyList(), "Kitchen", "Home", "5 GHz", -78.0, 1)
        r = Rooms.add(r, "Lounge", "Home", "5 GHz", -48.0, 2)
        assertTrue(Rooms.advice(r)!!.startsWith("Kitchen is the weakest"))
        r = Rooms.add(r, "kitchen", "Home", "5 GHz", -62.0, 3)
        assertEquals(2, r.size)
        assertEquals(-78.0, r.first { it.name == "kitchen" }.prev!!, 0.0)
        assertTrue(Rooms.advice(r)!!.contains("good enough everywhere"))
        assertEquals("Signal stronger than before, by 16 dB", Rooms.change(r.first { it.name == "kitchen" }))
        assertEquals(r.map { it.name to it.avg }, Rooms.parse(Rooms.toJson(r)).map { it.name to it.avg })
        assertTrue(Rooms.parse("broken").isEmpty())
    }

    @Test fun slowInternetIsNotBlamedOnTheRooms() {
        val slow = NetCheck.verdict(NetResult(4.0, 0.0, 20.0, 0.0, 6.0, true, -48))
        var r = Rooms.add(emptyList(), "Lounge", "Home", "5 GHz", -48.0, 1, 6.0, slow)
        r = Rooms.add(r, "Bedroom", "Home", "5 GHz", -78.0, 2, 3.0, null)
        assertTrue(Rooms.advice(r)!!, Rooms.advice(r)!!.contains("internet connection is the slow part"))
        assertEquals(Cause.INTERNET, Rooms.parse(Rooms.toJson(r)).first().cause)
        // normal wobble isn't progress
        r = Rooms.add(r, "Lounge", "Home", "5 GHz", -44.0, 3)
        assertTrue(Rooms.change(r.first())!!.contains("about the same"))
    }

    @Test fun deadRoomIsTheWorstResultNotAnError() {
        var r = Rooms.add(emptyList(), "Lounge", "Home", "5 GHz", -48.0, 1)
        r = Rooms.add(r, "Bedroom", "Home", "", NO_SIGNAL, 2)
        assertTrue(Rooms.advice(r)!!, Rooms.advice(r)!!.startsWith("Bedroom has no connection"))
        // after moving the router: better, and the untouched room is flagged as older
        r = Rooms.add(r, "Bedroom", "Home", "2.4 GHz", -66.0, 3_600_000)
        assertTrue(Rooms.change(r.last())!!.startsWith("Better"))
        assertTrue(Rooms.outdated(r.first(), r)); assertFalse(Rooms.outdated(r.last(), r))
        // a different band isn't a like-for-like comparison
        r = Rooms.add(r, "Lounge", "Home", "2.4 GHz", -40.0, 3_600_001)
        assertTrue(Rooms.change(r.first())!!.contains("not a like-for-like"))
    }

    @Test fun walkKeepsDeadSpotsRoomsAndMeshReadings() {
        val m = WalkMap().apply { ssid = "Home" }
        m.label("Lounge"); repeat(6) { m.step(0f); m.sample(-50, "a") }
        m.label("Hall"); m.label("Bedroom")                      // tapped the wrong room, then the right one
        repeat(4) { m.step(0f); m.sample(-72, "b") }; repeat(8) { m.step(0f); m.sample(null) }
        assertEquals(2, m.accessPoints)
        assertEquals("Weakest: near Bedroom, no usable signal. Strongest: near Lounge.", m.summary())
        val c = WalkMap.parse(m.toJson())!!
        assertEquals(m.toJson(), c.toJson()); assertEquals(18, c.steps); assertEquals(m.summary(), c.summary()); assertNull(c.samples.last().rssi)
        assertNull(WalkMap.parse("broken")); assertNull(WalkMap.parse(null))
    }

    /** From the first real walk: two bedrooms were averaged into one "good" one, hiding the weak patch the map showed. */
    @Test fun twoBedroomsAreNotOne() {
        val m = WalkMap()
        m.label("Bedroom"); repeat(3) { m.step(180f); m.sample(-66) }
        m.back("Bedroom"); repeat(3) { m.step(180f); m.sample(-67) }           // same room again
        repeat(20) { m.step(0f); m.sample(-55) }
        m.label("Bedroom"); repeat(4) { m.step(0f); m.sample(-44) }
        assertEquals(listOf("Bedroom", "Bedroom 2"), m.places().map { it.name })
        assertEquals("Weakest: near Bedroom, fair signal. Strongest: near Bedroom 2.", m.summary())
        assertTrue(WalkMap().apply { repeat(12) { step(0f); sample(-50) } }.summary()!!.startsWith("Good signal everywhere"))
        // strongest spot far from any named room, as on the second real walk
        val n = WalkMap().apply { repeat(4) { step(0f); sample(-40) }; repeat(16) { step(0f); sample(-55) }; label("Bedroom"); repeat(4) { step(0f); sample(-66) } }
        assertEquals("Weakest: near Bedroom, fair signal. Strongest: where you started.", n.summary())
        val v = WalkView(RuntimeEnvironment.getApplication()).apply { map = m; heading = 30f }
        v.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), 0); v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
        File(System.getProperty("screenshotDir") ?: "build", "walk-two-bedrooms.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(0, v.overlaps())
    }

    /**
     * Walks round a flat with realistic faults and returns the average distance (m) from the true path:
     * the compass is pulled by up to 35 degrees depending on where you stand, the gyroscope drifts 2 degrees a minute.
     */
    private fun wander(seed: Int, useGyro: Boolean, useReturns: Boolean): Double {
        val r = Random(seed); val a = r.nextDouble(6.28); val b = r.nextDouble(6.28); val start = r.nextDouble(360.0)
        val fuse = WalkHeading(); val m = WalkMap(); var x = 0.0; var y = 0.0; var n = 0; val truth = arrayListOf(0.0 to 0.0)
        for (lap in 0..1) for ((h, count) in listOf(0 to 14, 90 to 20, 180 to 14, 270 to 20)) {
            repeat(count) {
                x += 0.65 * sin(Math.toRadians(h.toDouble())); y += 0.65 * cos(Math.toRadians(h.toDouble())); truth.add(x to y); n++
                val compass = h + 25 * sin(x / 2.5 + a) + 10 * sin(y / 2 + b) + r.nextDouble(-6.0, 6.0)
                val gyro = h + start + n * 0.55 / 60 * 2 * (if (seed % 2 == 0) 1 else -1) + r.nextDouble(-4.0, 4.0)
                m.step(fuse.step(compass.toFloat(), if (useGyro) gyro.toFloat() else null))
            }
            if (h == 90) if (lap == 0) m.label("Kitchen") else if (useReturns) m.back("Kitchen")
            if (h == 270 && useReturns) m.backAtStart()
        }
        return m.trail.zip(truth).map { (p, t) -> hypot(p.x - t.first, p.y - t.second) }.average()
    }

    @Test fun gyroAndReturnsStraightenTheMap() {
        fun avg(g: Boolean, b: Boolean) = (1..200).map { wander(it, g, b) }.average()
        val old = avg(false, false); val gyro = avg(true, false); val returns = avg(false, true); val both = avg(true, true)
        println("WALK ERROR m: compass %.2f, gyro %.2f, returns %.2f, both %.2f".format(old, gyro, returns, both))
        assertTrue("$old $gyro $returns $both", both < old * 0.7 && both <= gyro && returns < old)
    }

    @Test fun returningBringsTheRoomsTogether() {
        val m = WalkMap()
        m.label("Bedroom")
        for (h in listOf(0f, 95f, 190f, 285f)) repeat(12) { m.step(h); m.sample(-50) }     // a square that doesn't close
        val gap = hypot(m.here.x, m.here.y)
        m.back("Bedroom")
        assertTrue(hypot(m.here.x, m.here.y) < gap * 0.3)
        m.backAtStart()
        assertTrue(hypot(m.here.x, m.here.y) < 0.1)
        assertEquals(m.here.x, m.samples.last().x, 1e-9)                   // readings move with the path
        assertEquals(listOf("Bedroom"), m.places().map { it.name })
        m.step(0f); m.label("Bedroom")                                     // "Another bedroom"
        assertEquals(listOf("Bedroom", "Bedroom 2"), m.places().map { it.name })
        val c = WalkMap.parse(m.toJson())!!
        assertEquals(m.here.y, c.here.y, 1e-9); assertEquals(2, c.returns)
        // tapping the wrong room and correcting it without moving undoes the first one
        val w = WalkMap(); w.label("Office"); repeat(30) { w.step(it * 5f) }
        val x = w.here.x; w.back("Office"); w.label("Kitchen")
        assertEquals(x, w.here.x, 1e-9); assertEquals(0, w.returns)
        // a different step length resizes the walk
        val before = w.here.x; w.stride = 0.5
        assertEquals(before * 0.5 / 0.65, w.here.x, 1e-9); assertEquals(15.0, w.metres, 1e-9)
    }

    @Test fun walksSavedByOlderVersionsStillOpen() {
        val old = """{"ssid":"Home","steps":3,"trail":[[0,0],[0,0.65],[0,1.3],[0.65,1.3]],"samples":[[0,0.65,-50,"a"],[0.65,1.3,0,""]],"labels":[["Kitchen",0,1.3,1]]}"""
        val m = WalkMap.parse(old)!!
        assertEquals(3, m.steps); assertEquals(0.65, m.here.x, 1e-9)
        assertEquals(1.3, m.places().single().y, 1e-9); assertEquals(3, m.samples.last().at); assertNull(m.samples.last().rssi)
    }

    // ---- channels
    @Test fun channelAdvice() {
        val own = ap("Home", "a", 2437, -50, on = true)
        val busy = listOf(own, ap("N1", "b", 2437, -55), ap("N2", "c", 2437, -60), ap("N3", "d", 2412, -85))
        assertTrue(Channels.advice(busy, "2.4 GHz", own).contains("Channel 11 is quieter"))
        val quiet = ap("Z", "z", 5180, -80)
        assertTrue(Channels.advice(listOf(own, quiet), "2.4 GHz", own).contains("all yours"))
        assertEquals(Channels.BLIND, Channels.advice(listOf(own), "2.4 GHz", own))          // a failed scan is not a quiet street
        // your own mesh/extender with the same name isn't a rival
        assertTrue(Channels.advice(listOf(own, quiet, ap("Home", "e", 2437, -50)), "2.4 GHz", own).contains("all yours"))
        // a 160 MHz router is never told to move to a channel it already covers
        val big = ap("Home", "g", 5180, -50, on = true).apply { setSpan(3, 5210, 5250) }
        val near = ap("N", "h", 5260, -45).apply { setSpan(2, 5290, 0) }
        val far = ap("F", "i", 5745, -40).apply { setSpan(2, 5775, 0) }
        assertFalse(Channels.advice(listOf(big, near, far), "5 GHz", big).contains("Channel 36"))
        assertTrue(Channels.advice(listOf(big, near), "5 GHz", big).contains("Channel 149 is quieter"))
        // an 80 MHz network on 36 occupies the whole 36-48 block
        val wide = ap("W", "f", 5180, -50).apply { setSpan(2, 5210, 0) }
        assertEquals(1, Channels.loads(listOf(wide), "5 GHz", null).first().count)
        assertEquals(5170..5250, (wide.center - wide.width / 2)..(wide.center + wide.width / 2))
        assertTrue(Channels.advice(listOf(wide), "5 GHz", null).contains("149"))
    }

    // ---- checks
    @Test fun safetyFindings() {
        val own = ap("Home", "a", 2437, -50, on = true)
        assertEquals(Level.GOOD, Safety.check(listOf(own), own).first().level)
        val fake = ap("Home", "b", 2412, -60, "Open")
        assertTrue(Safety.check(listOf(own, fake), own).any { it.level == Level.WARN && "copy" in it.title })
        val open = ap("Cafe", "c", 2437, -50, "Open", true)
        assertEquals(Level.WARN, Safety.check(listOf(open), open).first().level)
        assertFalse(Safety.check(listOf(open), open).any { "nearby" in it.title })
    }

    @Test fun connectionVerdicts() {
        fun v(gw: Double?, gl: Double, net: Double?, mb: Double?, names: Boolean = true, rssi: Int = -50) =
            NetCheck.verdict(NetResult(gw, gl, net, 0.0, mb, names, rssi))
        assertTrue(v(4.0, 0.0, null, null).title.contains("internet is down"))
        assertTrue(v(4.0, 0.0, 15.0, null, names = false).title.contains("Websites can't be found"))
        assertTrue(v(4.0, 0.0, 15.0, null).title.contains("download test failed"))
        assertEquals(Cause.NONE, v(90.0, 0.0, 120.0, 300.0).cause)            // slow ping, fast downloads: nothing is wrong
        assertEquals(Cause.WIFI, v(90.0, 0.0, 120.0, 8.0).cause)
        assertEquals(Cause.WIFI, v(4.0, 0.0, 15.0, 8.0, rssi = -78).cause)
        assertEquals(Cause.INTERNET, v(4.0, 0.0, 15.0, 8.0).cause)
        assertEquals(Cause.INTERNET, v(null, 1.0, 15.0, 8.0).cause)
        assertEquals(listOf(3.21, 12.0), NetCheck.parsePing("64 bytes from 10.0.0.1: icmp_seq=1 ttl=64 time=3.21 ms\n64 bytes: time=12.0 ms\nrtt min/avg/max/mdev = 1/2/3/4 ms"))
    }

    // ---- on screen
    private fun texts(v: View): String = when (v) {
        is TextView -> v.text.toString() + "\n"
        is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }
        else -> ""
    }

    @Test fun everyTabWorks() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)
        shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).setLocationEnabled(true)
        shadowOf(app.getSystemService(Context.SENSOR_SERVICE) as SensorManager).apply {
            addSensor(ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR)); addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        }
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION") wifi.isWifiEnabled = true
        @Suppress("DEPRECATION")
        fun res(s: String, b: String, l: Int, f: Int, c: String) = ScanResult().apply { SSID = s; BSSID = b; level = l; frequency = f; capabilities = c; timestamp = SystemClock.elapsedRealtime() * 1000 }
        fun scan() = shadowOf(wifi).setScanResults(listOf(
            res("HomeNet", "aa:bb:cc:00:00:02", -52, 2437, "[RSN-PSK-CCMP][ESS][WPS]"), res("HomeNet", "aa:bb:cc:00:00:03", -63, 5180, "[RSN-PSK-CCMP][ESS]"),
            res("TP-Link_8A2C", "10:20:30:40:50:60", -57, 2437, "[WPA2-PSK-CCMP][ESS]"), res("Vodafone-7F21", "10:20:30:40:50:61", -66, 2437, "[WPA2-PSK-CCMP][ESS]"),
            res("Neighbour", "10:20:30:40:50:62", -74, 2412, "[RSN-SAE-CCMP][ESS]"), res("Cafe Free WiFi", "22:33:44:55:66:77", -83, 2462, "[ESS]")))
        scan()
        val info = ShadowWifiInfo.newInstance()
        shadowOf(info).setBSSID("aa:bb:cc:00:00:02"); shadowOf(info).setRssi(-52)
        shadowOf(wifi).setConnectionInfo(info)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun wait(s: Long) = ShadowLooper.idleMainLooper(s, TimeUnit.SECONDS)
        fun page(id: Int) = activity.findViewById<View>(id)
        fun face(d: Float) = repeat(25) { activity.onHeading(d) }
        wait(2)

        // walk map: a loop around a home with the router at 6 m east, 3 m north
        activity.showTab(2); face(0f); shot(activity, "tab-walk-start.png")
        activity.walk.start(); activity.walk.label("Living room")
        val rnd = Random(2)
        // once around the home, then through the middle of it
        for ((h, n) in listOf(0f to 14, 90f to 14, 180f to 14, 270f to 14, 45f to 14)) { face(h); if (h == 90f) activity.walk.label("Kitchen"); if (h == 180f) activity.walk.label("Office"); repeat(n) {
            activity.walk.onStep()
            val p = activity.walk.map.here
            shadowOf(info).setRssi(level(p.x, p.y, 6.0, 3.0, rnd)); wait(1)
        } }
        assertEquals(70, activity.walk.map.steps)
        assertNotNull(activity.walk.map.strongest())
        shot(activity, "tab-walk.png")
        val offered = activity.walk.choices().map { it.first }
        assertTrue("$offered", offered.containsAll(listOf("Back at the start", "Back in Kitchen", "Another kitchen", "Bedroom")))

        // the bedroom: the phone hops to another access point of the same network, then loses it altogether
        face(270f); activity.walk.label("Bedroom")
        shadowOf(info).setBSSID("aa:bb:cc:00:00:03"); shadowOf(info).setSSID("\"HomeNet\"")
        repeat(4) { activity.walk.onStep(); shadowOf(info).setRssi(-74 - it); wait(1) }
        shadowOf(info).setBSSID(null)
        repeat(5) { activity.walk.onStep(); wait(3) }
        assertTrue(texts(page(R.id.pageWalk)).contains("No WiFi here"))
        assertNull(activity.walk.map.samples.last().rssi)
        // a phone call: paused, saved, and it can go on
        activity.walk.pause()
        assertTrue(texts(page(R.id.pageWalk)).contains("Resume"))
        assertEquals(activity.walk.map.steps, WalkMap.parse(app.getSharedPreferences("walk", 0).getString("map", null))!!.steps)
        shot(activity, "tab-walk-paused.png")
        activity.walk.javaClass.getDeclaredMethod("resume").apply { isAccessible = true }.invoke(activity.walk); activity.walk.stop()
        assertTrue(texts(page(R.id.pageWalk)), texts(page(R.id.pageWalk)).contains("Weakest: near Kitchen, no usable signal"))
        shot(activity, "tab-walk-done.png")
        // step length: leaving the app ends the count; nonsense is refused
        activity.walk.startCount(); assertEquals(0, activity.walk.counting)
        assertTrue(texts(page(R.id.pageWalk)).contains("0 steps so far")); shot(activity, "tab-walk-measure.png")
        activity.walk.pause(); assertNull(activity.walk.counting)
        assertFalse(activity.walk.learnStride(0.0, 20)); assertTrue(activity.walk.learnStride(10.0, 20))
        assertEquals(activity.walk.map.steps * 0.5, activity.walk.map.metres, 1e-6)
        shadowOf(info).setBSSID("aa:bb:cc:00:00:02"); wait(2)

        activity.showTab(1)
        activity.rooms.background = { it() }
        activity.rooms.tester = { NetResult(6.0, 0.0, 18.0, 0.0, 84.0) }
        for ((n, l) in listOf("Living room" to -48, "Kitchen" to -64, "Bedroom" to -77)) {
            shadowOf(info).setRssi(l); wait(2); activity.rooms.start(n); wait(14)
        }
        assertEquals(listOf("Living room", "Kitchen", "Bedroom"), activity.rooms.rooms.map { it.name })
        assertEquals(-77.0, activity.rooms.rooms.last().avg, 0.01)
        shadowOf(info).setRssi(-66); activity.rooms.start("Bedroom"); wait(14)
        assertTrue(texts(page(R.id.pageRooms)).contains("Signal stronger than before, by 11 dB"))
        shot(activity, "tab-rooms.png")
        assertTrue(texts(page(R.id.pageRooms)).contains("All good here"))
        shadowOf(info).setBSSID(null); wait(2)
        activity.rooms.start("Garden"); wait(14)
        assertTrue(activity.rooms.rooms.last().dead)
        assertTrue(texts(page(R.id.pageRooms)).contains("Garden has no connection"))
        shot(activity, "tab-rooms-dead.png")
        shadowOf(info).setBSSID("aa:bb:cc:00:00:02")

        scan(); shadowOf(info).setRssi(-52); wait(6)
        activity.rooms.start(""); wait(14)                       // one tap, no name needed
        assertTrue(activity.rooms.rooms.any { it.name == "Spot 1" })
        val fix = texts(page(R.id.pageRooms))
        assertTrue(fix, fix.contains("Channel 11 is quieter"))
        assertTrue(fix.contains("WPS is on"))
        shot(activity, "tab-fix-top.png")
        whole(activity, "tab-fix-all.png")
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertEquals(View.VISIBLE, page(R.id.pageRadar).visibility)
        shot(activity, "tab-radar.png")
        assertFalse(activity.isFinishing)
    }

    @Test fun refusingPermissionAsksOnlyOnce() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing); dialog.dismiss()
        repeat(3) { c.pause().resume() }
        assertTrue(dialog === org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
        val a = c.get()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.banner).visibility)
        a.showTab(1); a.rooms.start("Kitchen")
        assertTrue(texts(a.findViewById(R.id.pageRooms)).contains("Allow Location first"))
        assertTrue(a.rooms.rooms.isEmpty())
    }

    @Test @Config(fontScale = 2f) fun largeTextStillFits() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)
        shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).setLocationEnabled(true)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.showTab(1); shot(a, "large-rooms.png")
        fun small(v: View): List<String> = when {
            !v.isShown -> emptyList()
            v is ViewGroup -> (0 until v.childCount).flatMap { small(v.getChildAt(it)) }
            (v is android.widget.Button || v is android.widget.EditText) && v.height < 43 * a.resources.displayMetrics.density -> listOf("${(v as TextView).text}${v.hint}: ${v.height}")
            else -> emptyList()
        }
        assertEquals(emptyList<String>(), small(a.findViewById(R.id.pageRooms)))
    }

    private fun whole(activity: MainActivity, name: String) {
        val v = activity.findViewById<View>(R.id.root)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(0xFF050F0A.toInt()); v.draw(this) }
        File(System.getProperty("screenshotDir") ?: "build", name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(activity: MainActivity, name: String) {
        ShadowLooper.idleMainLooper()
        val v = activity.findViewById<View>(R.id.shell)
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(0xFF050F0A.toInt()); v.draw(this) }
        File(System.getProperty("screenshotDir") ?: "build", name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
