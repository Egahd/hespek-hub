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

        // screenshot of the whole scrollable content
        val root = activity.findViewById<View>(R.id.root)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(0xFF04120A.toInt()); root.draw(this) }
        val out = File(System.getProperty("screenshotDir") ?: "build", "android-screenshot.png")
        out.parentFile?.mkdirs()
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SCREENSHOT ${out.absolutePath}")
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
