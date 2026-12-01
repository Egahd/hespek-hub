package com.hespek.wifiradar

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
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
import android.hardware.Sensor
import android.hardware.SensorManager
import android.widget.Button
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.random.Random
import org.robolectric.shadows.ShadowWifiInfo
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {

    private fun result(ssid: String, bssid: String, level: Int, freq: Int, caps: String) = ScanResult().apply {
        @Suppress("DEPRECATION")
        SSID = ssid
        BSSID = bssid; this.level = level; frequency = freq; capabilities = caps
        timestamp = SystemClock.elapsedRealtime() * 1000
    }

    @Test
    fun scansRendersAndTracks() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)
        shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).setLocationEnabled(true)

        val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val sw = shadowOf(wifi)
        @Suppress("DEPRECATION") wifi.isWifiEnabled = true
        sw.setScanResults(listOf(
            result("HomeNet_5G", "aa:bb:cc:00:00:01", -44, 5180, "[RSN-SAE-CCMP][ESS]"),
            result("HomeNet", "aa:bb:cc:00:00:02", -52, 2437, "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"),
            result("TP-Link_8A2C", "10:20:30:40:50:60", -67, 2412, "[WPA2-PSK-CCMP][ESS]"),
            result("", "de:ad:be:ef:00:01", -71, 5745, "[WPA2-PSK-CCMP][ESS]"),
            result("Cafe Free WiFi", "22:33:44:55:66:77", -83, 2462, "[ESS]"),
            result("DIRECT-HP Printer", "66:55:44:33:22:11", -58, 2437, "[WPA2-PSK-CCMP][ESS][P2P]"),
        ))
        val info = ShadowWifiInfo.newInstance()
        shadowOf(info).setBSSID("aa:bb:cc:00:00:02")
        shadowOf(info).setRssi(-50)
        sw.setConnectionInfo(info)

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(4) { ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }

        val list = activity.findViewById<LinearLayout>(R.id.list)
        assertEquals(6, list.childCount)
        assertTrue(activity.findViewById<TextView>(R.id.status).text.startsWith("6 networks"))

        // tap the connected network -> tracker opens with live readings
        (0 until list.childCount).map { list.getChildAt(it) }
            .first { v -> (v as LinearLayout).let { ((it.getChildAt(1) as LinearLayout).getChildAt(0) as TextView).text.contains("HomeNet") && !((it.getChildAt(1) as LinearLayout).getChildAt(0) as TextView).text.contains("5G") } }
            .performClick()
        repeat(5) {
            shadowOf(info).setRssi(-50 + it * 2)     // walking closer
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        }
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.track).visibility)
        assertEquals("HomeNet", activity.findViewById<TextView>(R.id.tName).text.toString())
        assertTrue(activity.findViewById<TextView>(R.id.tTrend).text.contains("WARMER"))

        shot(activity, "android-screenshot.png")
    }

    private fun shot(activity: MainActivity, name: String) {
        val root = activity.findViewById<View>(R.id.root)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(0xFF04120A.toInt()); root.draw(this) }
        val out = File(System.getProperty("screenshotDir") ?: "build", name)
        out.parentFile?.mkdirs()
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SCREENSHOT ${out.absolutePath}")
    }

    @Test
    fun sweepFindsBearingWithNoise() {
        val rnd = Random(1)
        for (target in listOf(0f, 60f, 135f, 250f, 330f)) {
            val s = DirectionSweep()
            var h = 0f
            while (h < 380f) {                       // one slow full turn, ~1 sample / 4 degrees
                val body = 9 * cos(Math.toRadians((h - target).toDouble()))
                s.add(h % 360f, (-62 + body + rnd.nextDouble(-3.0, 3.0)).roundToInt())
                h += 4f
            }
            val r = s.result()!!
            assertTrue("target $target got ${r.bearing}", kotlin.math.abs(angleDiff(r.bearing, target)) <= 15f)
            assertEquals("HIGH", r.confidence)
        }
        assertEquals("▲ STRAIGHT AHEAD", turnText(10f, 355f))
        assertEquals("↻ TURN RIGHT 40°", turnText(60f, 20f))
        assertEquals("↺ TURN LEFT 90°", turnText(270f, 0f))
        assertEquals("NE", compassName(50f))
    }

    @Test
    fun directionFinderEndToEnd() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)
        shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).setLocationEnabled(true)
        shadowOf(app.getSystemService(Context.SENSOR_SERVICE) as SensorManager)
            .addSensor(ShadowSensor.newInstance(Sensor.TYPE_ROTATION_VECTOR))

        val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION") wifi.isWifiEnabled = true
        shadowOf(wifi).setScanResults(listOf(
            result("HomeNet", "aa:bb:cc:00:00:02", -55, 2437, "[RSN-PSK-CCMP][ESS]"),
            result("TP-Link_8A2C", "10:20:30:40:50:60", -67, 2412, "[WPA2-PSK-CCMP][ESS]"),
            result("Neighbour_5G", "de:ad:be:ef:00:01", -74, 5745, "[RSN-SAE-CCMP][ESS]"),
            result("Cafe Free WiFi", "22:33:44:55:66:77", -83, 2462, "[ESS]"),
        ))
        val info = ShadowWifiInfo.newInstance()
        shadowOf(info).setBSSID("aa:bb:cc:00:00:02")
        shadowOf(info).setRssi(-55)
        shadowOf(wifi).setConnectionInfo(info)

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun face(deg: Float) = repeat(25) { activity.onHeading(deg) }
        face(0f)
        repeat(2) { ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }

        val list = activity.findViewById<LinearLayout>(R.id.list)
        list.getChildAt(0).performClick()                    // HomeNet (strongest)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val find = activity.findViewById<Button>(R.id.findDir)
        assertEquals(View.VISIBLE, find.visibility)
        find.performClick()

        // router is at 60 degrees: turn a full circle, body shadow shapes the signal
        val rnd = Random(3)
        var h = 0f
        while (activity.findViewById<View>(R.id.sweepCard).visibility == View.VISIBLE &&
            activity.findViewById<TextView>(R.id.sweepMsg).text.startsWith("TURN SLOWLY") && h < 720f) {
            face(h % 360f)
            val body = 8 * cos(Math.toRadians((h - 60f).toDouble()))
            shadowOf(info).setRssi((-60 + body + rnd.nextDouble(-2.0, 2.0)).roundToInt())
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            h += 6f
        }
        // now face 20 degrees: router should be ~40 degrees to the right
        face(20f)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val msg = activity.findViewById<TextView>(R.id.sweepMsg).text.toString()
        println("SWEEP RESULT: $msg | " + activity.findViewById<TextView>(R.id.sweepSub).text)
        assertTrue(msg, msg.startsWith("↻ TURN RIGHT"))
        val deg = Regex("(\\d+)°").find(msg)!!.groupValues[1].toInt()
        assertTrue("turn $deg", deg in 25..55)
        assertTrue(activity.findViewById<TextView>(R.id.tDir).text.contains("TURN RIGHT"))
        shot(activity, "android-direction.png")
    }

    @Test
    fun updaterComparesVersions() {
        val json = """{"versionCode": 7, "versionName": "1.3.7", "notes": "Faster scans"}"""
        val info = Updater.parse(json, currentCode = 3)!!
        assertEquals(7, info.code); assertEquals("1.3.7", info.name); assertEquals("Faster scans", info.notes)
        assertEquals(null, Updater.parse(json, currentCode = 7))
        assertEquals(null, Updater.parse(json, currentCode = 9))
    }

    @Test
    fun updateCardShows() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.NEARBY_WIFI_DEVICES)
        shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).setLocationEnabled(true)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.showUpdate(Updater.Info(7, "1.3.7", "Direction finder is more accurate near walls"))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.updCard).visibility)
        assertTrue(activity.findViewById<TextView>(R.id.updTitle).text.contains("1.3.7"))
        assertTrue(activity.findViewById<TextView>(R.id.version).text.startsWith("WiFi Radar v"))
        shot(activity, "android-update.png")
    }

    @Test
    fun scanPacing() {
        assertEquals(31_000L, scanInterval(throttleOn = true, fast = false))
        assertEquals(31_000L, scanInterval(throttleOn = true, fast = true))   // never burst past the limit
        assertEquals(10_000L, scanInterval(throttleOn = false, fast = false))
        assertEquals(2_500L, scanInterval(throttleOn = false, fast = true))
        // 31 s spacing never puts 5 scans inside any 2-minute window
        val times = (0 until 20).map { it * 31_000L }
        assertTrue(times.indices.all { i -> times.count { it in times[i] until times[i] + 120_000L } <= 4 })
    }

    @Test
    fun distanceModel() {
        assertEquals(2.2, estimateDistance(-50.0, 2437), 0.1)
        assertEquals(21.5, estimateDistance(-80.0, 2437), 0.5)
        assertEquals("WPA2/WPA3", securityOf("[RSN-PSK+SAE-CCMP][ESS]"))
        assertEquals("Open", securityOf("[ESS]"))
        assertEquals(36, freqToChannel(5180))
        assertEquals(6, freqToChannel(2437))
    }
}
