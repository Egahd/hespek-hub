package com.hespek.wifiradar

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var wifi: WifiManager
    private val aps = HashMap<String, Ap>()
    private val ui = Handler(Looper.getMainLooper())

    private var selected: String? = null
    private var filter = ""
    private var running = false
    private var lastScanRequest = 0L
    private var throttled = false
    private var scans = 0
    private var soundOn = false
    private var tone: ToneGenerator? = null

    private lateinit var status: TextView
    private lateinit var banner: TextView
    private lateinit var radar: RadarView
    private lateinit var list: LinearLayout
    private lateinit var track: View
    private lateinit var tName: TextView
    private lateinit var tMeta: TextView
    private lateinit var tRssi: TextView
    private lateinit var tTrend: TextView
    private lateinit var tBar: ProgressBar
    private lateinit var tHint: TextView
    private lateinit var spark: SparkView
    private lateinit var soundBtn: Button

    private val dp by lazy { resources.displayMetrics.density }
    private val dimColor by lazy { getColor(R.color.dim) }
    private val inkColor by lazy { getColor(R.color.ink) }

    // ------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // handy while walking around

        wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager

        status = findViewById(R.id.status)
        banner = findViewById(R.id.banner)
        radar = findViewById(R.id.radar)
        list = findViewById(R.id.list)
        track = findViewById(R.id.track)
        tName = findViewById(R.id.tName)
        tMeta = findViewById(R.id.tMeta)
        tRssi = findViewById(R.id.tRssi)
        tTrend = findViewById(R.id.tTrend)
        tBar = findViewById(R.id.tBar)
        tHint = findViewById(R.id.tHint)
        spark = findViewById(R.id.spark)
        soundBtn = findViewById(R.id.sound)

        applyInsets()

        findViewById<TextView>(R.id.legend).text = legendText()
        radar.onSelect = { select(it) }
        findViewById<Button>(R.id.close).setOnClickListener { select(null) }
        soundBtn.setOnClickListener { toggleSound() }
        findViewById<EditText>(R.id.filter).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter = s.toString().trim().lowercase(Locale.ROOT)
                render()
            }
        })
        tBar.progressBackgroundTintList = ColorStateList.valueOf(0xFF03100A.toInt())
    }

    override fun onResume() {
        super.onResume()
        if (hasPermissions()) startScanning() else requestPermissions(neededPermissions(), REQ)
    }

    override fun onPause() {
        super.onPause()
        running = false
        ui.removeCallbacks(tick)
        ui.removeCallbacks(beep)
    }

    override fun onDestroy() {
        super.onDestroy()
        tone?.release()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (code != REQ) return
        if (hasPermissions()) startScanning()
        else showBanner(
            "WiFi Radar needs Location / Nearby devices permission. Android only shares WiFi scan " +
                "results with apps that have it. Nothing leaves your phone.\n\nTap here to open settings."
        ) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private fun neededPermissions(): Array<String> {
        val p = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) p += Manifest.permission.NEARBY_WIFI_DEVICES
        return p.toTypedArray()
    }

    private fun hasPermissions() =
        neededPermissions().filter { it != Manifest.permission.ACCESS_COARSE_LOCATION }
            .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun applyInsets() {
        val root = findViewById<View>(R.id.root)
        val pad = (16 * dp).toInt()
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int; val bottom: Int; val left: Int; val right: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                top = i.top; bottom = i.bottom; left = i.left; right = i.right
            } else {
                @Suppress("DEPRECATION")
                run { top = insets.systemWindowInsetTop; bottom = insets.systemWindowInsetBottom
                      left = insets.systemWindowInsetLeft; right = insets.systemWindowInsetRight }
            }
            v.setPadding(pad + left, pad + top, pad + right, pad + bottom)
            insets
        }
    }

    // ------------------------------------------------------------ scanning

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            update()
            ui.postDelayed(this, 1000)
        }
    }

    private fun startScanning() {
        if (running) return
        running = true
        banner.visibility = View.GONE
        ui.post(tick)
        if (soundOn) ui.post(beep)
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()

        // Ask for a fresh scan every 10 s. Android 9+ allows only 4 per 2 minutes;
        // when throttled startScan() returns false and we keep using the cached results.
        if (lastScanRequest == 0L || now - lastScanRequest > 10_000) {
            lastScanRequest = now
            @Suppress("DEPRECATION")
            val ok = try { wifi.startScan() } catch (_: SecurityException) { false }
            throttled = !ok
        }

        val results: List<ScanResult> = try { wifi.scanResults ?: emptyList() } catch (_: SecurityException) { emptyList() }
        val nowMicros = now * 1000
        var fresh = false
        for (r in results) {
            if (nowMicros - r.timestamp > 120_000_000L) continue   // stale cache entry
            val key = r.BSSID?.lowercase(Locale.ROOT) ?: continue
            val ap = aps.getOrPut(key) { Ap(key) }
            if (r.timestamp > ap.lastScanTs) {
                ap.lastScanTs = r.timestamp
                @Suppress("DEPRECATION")
                ap.ssid = (r.SSID ?: "").removeSurrounding("\"")
                ap.freq = r.frequency
                ap.security = securityOf(r.capabilities ?: "")
                ap.add(r.level, now)
                fresh = true
            }
        }
        if (fresh) scans++

        // The network you're connected to can be read live every second, no scan needed.
        aps.values.forEach { it.connected = false }
        @Suppress("DEPRECATION")
        val info = wifi.connectionInfo
        val cb = info?.bssid?.lowercase(Locale.ROOT)
        if (info != null && cb != null && cb != "02:00:00:00:00:00" && info.rssi > -127) {
            aps[cb]?.let { it.connected = true; it.add(info.rssi, now) }
        }

        aps.values.removeAll { now - it.lastSeen > 120_000 }
        updateBanner()
        render()
    }

    private fun locationOn(): Boolean {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
        else lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }

    private fun updateBanner() {
        when {
            !locationOn() -> showBanner("Turn on Location. Android hides WiFi scan results while it's off.\n\nTap here to open Location settings.") {
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            !wifi.isWifiEnabled && !wifi.isScanAlwaysAvailable -> showBanner("WiFi is off. Turn it on to scan.\n\nTap here to open WiFi settings.") {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
            else -> banner.visibility = View.GONE
        }
    }

    private fun showBanner(msg: String, onTap: (() -> Unit)? = null) {
        banner.text = msg
        banner.visibility = View.VISIBLE
        banner.setOnClickListener { onTap?.invoke() }
    }

    // ------------------------------------------------------------ rendering

    private fun visible(ap: Ap) =
        filter.isEmpty() || ap.ssid.lowercase(Locale.ROOT).contains(filter) || ap.bssid.contains(filter)

    private fun render() {
        val shown = aps.values.filter(::visible).sortedByDescending { it.smooth }
        status.text = "${aps.size} networks · ${if (throttled) "scan limited" else "scan #$scans"}"
        radar.aps = shown
        radar.selected = selected
        renderList(shown)
        renderTrack()
    }

    private fun renderList(shown: List<Ap>) {
        list.removeAllViews()
        if (shown.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (aps.isEmpty()) "Scanning…" else "No networks match the filter."
                setTextColor(dimColor); gravity = Gravity.CENTER
                setPadding(0, (20 * dp).toInt(), 0, (20 * dp).toInt())
            })
            return
        }
        for (ap in shown) list.addView(row(ap))
    }

    private fun row(ap: Ap): View {
        val col = signalColor(ap.smooth)
        val p = (10 * dp).toInt()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(p, p, p, p)
            if (ap.bssid == selected) setBackgroundResource(R.drawable.row_sel)
            setOnClickListener { select(ap.bssid) }
        }
        row.addView(TextView(this).apply {
            text = bars(ap.smooth)
            textSize = 16f
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, p, 0)
        })
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mid.addView(TextView(this).apply {
            text = (if (ap.connected) "● " else "") + ap.label
            textSize = 14.5f
            setTextColor(if (ap.ssid.isEmpty()) dimColor else inkColor)
            setTypeface(null, if (ap.ssid.isEmpty()) Typeface.ITALIC else Typeface.BOLD)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        mid.addView(TextView(this).apply {
            text = buildString {
                if (ap.connected) append("CONNECTED · ")
                append("ch ${ap.channel ?: "?"} · ${ap.band} · ${ap.security}")
            }
            textSize = 11f; typeface = Typeface.MONOSPACE; setTextColor(dimColor)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(mid, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = "${ap.rssi} dBm\n~${fmt(ap.distance)} m"
            textSize = 12.5f; typeface = Typeface.MONOSPACE
            gravity = Gravity.END; setTextColor(col)
            setPadding(p, 0, 0, 0)
        })
        return row
    }

    private fun bars(rssi: Double): CharSequence {
        val s = SpannableString("▂▄▆█")
        val n = (quality(rssi) + 24) / 25
        s.setSpan(ForegroundColorSpan(0x474DFF8F), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (n > 0) s.setSpan(ForegroundColorSpan(signalColor(rssi)), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    private fun legendText(): CharSequence {
        val txt = "●  Strong   ●  Fair   ●  Weak   ◯  Connected"
        val s = SpannableString(txt)
        val idx = listOf(txt.indexOf("●"), txt.indexOf("●", 1), txt.lastIndexOf("●"))
        listOf(0xFF4DFF8F, 0xFFFFD24D, 0xFFFF6B5A).forEachIndexed { i, c ->
            s.setSpan(ForegroundColorSpan(c.toInt()), idx[i], idx[i] + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    private fun fmt(d: Double) = if (d < 10) String.format(Locale.ROOT, "%.1f", d) else d.toInt().toString()

    // ------------------------------------------------------------ tracking

    private fun select(bssid: String?) {
        selected = if (bssid == null || bssid == selected) null else bssid
        render()
    }

    private fun renderTrack() {
        val ap = aps[selected]
        track.visibility = if (ap == null) View.GONE else View.VISIBLE
        if (ap == null) return
        val col = signalColor(ap.smooth)
        tName.text = ap.label
        tMeta.text = "${ap.bssid} · ch ${ap.channel ?: "?"} · ${ap.band} · ~${fmt(ap.distance)} m"
        tRssi.text = "${ap.rssi} dBm"
        tRssi.setTextColor(col)
        tBar.progress = quality(ap.smooth)
        tBar.progressTintList = ColorStateList.valueOf(col)
        spark.set(ap.history.toList(), col)

        val h = ap.history
        if (h.size >= 4) {
            val n = h.size
            val diff = (h[n - 1] + h[n - 2]) / 2.0 - (h[n - 3] + h[n - 4]) / 2.0
            when {
                diff > 1.5 -> { tTrend.text = "▲ GETTING WARMER"; tTrend.setTextColor(0xFF4DFF8F.toInt()) }
                diff < -1.5 -> { tTrend.text = "▼ GETTING COLDER"; tTrend.setTextColor(0xFFFF6B5A.toInt()) }
                else -> { tTrend.text = "■ STEADY"; tTrend.setTextColor(dimColor) }
            }
        } else {
            tTrend.text = "collecting readings…"; tTrend.setTextColor(dimColor)
        }

        tHint.text = when {
            ap.connected -> "Live: you're connected to this network, so the reading updates every second. " +
                "Walk slowly; the closer the number is to 0, the closer you are."
            throttled -> "Updates only every ~30 s because Android limits WiFi scans. For live tracking go to " +
                "Settings › Developer options and turn OFF “Wi-Fi scan throttling”."
            else -> "Walk slowly and watch the number. The closer it is to 0, the closer you are to the router. " +
                "Turn on sound and it beeps faster as you get closer."
        }
    }

    private fun toggleSound() {
        soundOn = !soundOn
        soundBtn.isActivated = soundOn
        soundBtn.text = if (soundOn) "🔊 Sound" else "🔈 Sound"
        soundBtn.setTextColor(if (soundOn) 0xFF02140A.toInt() else inkColor)
        ui.removeCallbacks(beep)
        if (soundOn) {
            if (tone == null) tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (_: RuntimeException) { null }
            ui.post(beep)
        }
    }

    /** Geiger-counter beeps: the stronger the signal, the faster they come. */
    private val beep = object : Runnable {
        override fun run() {
            if (!soundOn || !running) return
            val ap = aps[selected]
            var delay = 600L
            if (ap != null) {
                val q = quality(ap.smooth)
                tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
                delay = (1200 - q * 11).toLong().coerceAtLeast(100)
            }
            ui.postDelayed(this, delay)
        }
    }

    companion object { private const val REQ = 42 }
}
