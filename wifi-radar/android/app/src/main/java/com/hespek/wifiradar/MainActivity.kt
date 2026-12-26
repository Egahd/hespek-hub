package com.hespek.wifiradar

import android.Manifest
import android.app.Activity
import android.view.inputmethod.InputMethodManager
import android.view.accessibility.AccessibilityNodeInfo
import android.util.TypedValue
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : Activity(), SensorEventListener {

    private lateinit var wifi: WifiManager
    private val aps = HashMap<String, Ap>()
    private val ui = Handler(Looper.getMainLooper())

    private var selected: String? = null
    private var filter = ""
    private var sortBy = 0                  // 0 strongest, 1 name, 2 channel
    private var running = false
    private var lastScanRequest = 0L
    private var throttled = false
    private var scans = 0
    private var soundOn = false
    private var tone: ToneGenerator? = null

    // compass + direction finder
    private var sensors: SensorManager? = null
    private var rotationSensor: Sensor? = null
    private var heading: Float? = null
    private var hx = 0.0; private var hy = 0.0
    private val rotM = FloatArray(9)
    private var sweep: DirectionSweep? = null
    private var sweepBssid: String? = null
    private var sweepActive = false
    private var sweepLastScanTs = 0L
    private var sweepStartBin = 0
    private var sweepStep = 0
    private var alignedSince = 0L          // elapsedRealtime when the user started facing the target (0 = not facing it)
    private var alignValue: Int? = null    // connected RSSI when they arrived, to spot the next fresh reading
    private var lastHeadingUi = 0L

    // tabs
    private var tab = 0
    private val pages by lazy { listOf(R.id.pageRadar, R.id.pageRooms, R.id.pageWalk).map { findViewById<LinearLayout>(it) } }
    internal lateinit var walk: WalkPage
    internal lateinit var rooms: RoomsPage
    private lateinit var channels: ChannelsPage
    private lateinit var safety: SafetyPage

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
    private lateinit var tDir: TextView
    private lateinit var findDir: Button
    private lateinit var sweepCard: View
    private lateinit var sweepTitle: TextView
    private lateinit var sweepView: SweepView
    private lateinit var sweepMsg: TextView
    private lateinit var sweepSub: TextView
    private lateinit var sweepDone: Button

    private val dp by lazy { resources.displayMetrics.density }
    private val dimColor by lazy { getColor(R.color.dim) }
    private val dim3Color by lazy { getColor(R.color.dim3) }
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
        tDir = findViewById(R.id.tDir)
        findDir = findViewById(R.id.findDir)
        sweepCard = findViewById(R.id.sweepCard)
        sweepTitle = findViewById(R.id.sweepTitle)
        sweepView = findViewById(R.id.sweepView)
        sweepMsg = findViewById(R.id.sweepMsg)
        sweepSub = findViewById(R.id.sweepSub)
        sweepDone = findViewById(R.id.sweepDone)

        sensors = getSystemService(SENSOR_SERVICE) as? SensorManager
        rotationSensor = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        findDir.setOnClickListener { startSweep() }
        sweepDone.setOnClickListener { if (sweepActive) finishSweep() else startSweep() }
        findViewById<Button>(R.id.sweepCancel).setOnClickListener { closeSweep() }
        setupUpdates()
        setupTabs()
        applyInsets()

        findViewById<TextView>(R.id.legend).text = legendText()
        radar.onSelect = { select(it) }
        radar.onRange = { findViewById<TextView>(R.id.legend).text = legendText() }
        findViewById<Button>(R.id.sort).setOnClickListener {
            sortBy = (sortBy + 1) % 3
            (it as Button).text = arrayOf("Strongest first", "Name", "Channel")[sortBy]
            render()
        }
        findViewById<Button>(R.id.iTrack).setOnClickListener { aps.values.firstOrNull { a -> a.connected }?.let { a -> select(a.bssid) } }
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
        tBar.progressBackgroundTintList = ColorStateList.valueOf(getColor(R.color.well))
    }

    private fun setupTabs() {
        walk = WalkPage(this, pages[2], rotationSensor != null && sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) { on ->
            val acc = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val gyro = sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)      // turns without the compass; not every phone has it
            for (s in listOfNotNull(acc, gyro)) if (on) sensors?.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME) else sensors?.unregisterListener(this, s)
        }
        rooms = RoomsPage(this, pages[1], ::report)
        channels = ChannelsPage(this, pages[1])
        safety = SafetyPage(this, pages[1])
        val bar = findViewById<LinearLayout>(R.id.tabs)
        listOf("Radar" to R.drawable.ic_tab_radar, "Fix my WiFi" to R.drawable.ic_tab_check, "Walk map" to R.drawable.ic_tab_walk).forEachIndexed { i, (name, icon) ->
            bar.addView(TextView(this).apply {
                text = name; setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(12 * resources.configuration.fontScale, 16f) * dp); gravity = Gravity.CENTER; maxLines = 1
                setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0); compoundDrawablePadding = (2 * dp).toInt()
                setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
                isClickable = true; isFocusable = true
                setOnClickListener { showTab(i) }
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(v: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(v, info)
                        info.extras.putCharSequence("AccessibilityNodeInfo.roleDescription", "Tab ${i + 1} of 3")
                    }
                }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        // the question people open this app with, answered in one tap
        findViewById<LinearLayout>(R.id.idle).addView(Button(this).apply {
            text = "Test my WiFi here"; isAllCaps = false; textSize = 15f; stateListAnimator = null; minHeight = (48 * dp).toInt()
            setBackgroundResource(R.drawable.btn_primary); setTextColor(0xFF03140A.toInt()); setTypeface(null, Typeface.BOLD)
            setOnClickListener { showTab(1); rooms.start("") }
        }, 3, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (12 * dp).toInt() })
        showTab(0)
    }

    internal fun showTab(i: Int) {
        tab = i
        currentFocus?.let { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0); it.clearFocus() }
        pages.forEachIndexed { n, p -> p.visibility = if (n == i) View.VISIBLE else View.GONE }
        val bar = findViewById<LinearLayout>(R.id.tabs)
        for (n in 0 until bar.childCount) (bar.getChildAt(n) as TextView).apply {
            val c = getColor(if (n == i) R.color.phos else R.color.dim)
            isSelected = n == i; setTextColor(c); compoundDrawableTintList = ColorStateList.valueOf(c)
        }
        findViewById<ScrollView>(R.id.scroll).scrollTo(0, 0)
        render()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (tab != 0) showTab(0) else super.onBackPressed() }

    /** Plain-text summary for the Share button. */
    private fun report() = buildString {
        appendLine("WiFi results")
        rooms.rooms.forEach { r -> appendLine("${r.name}: " + if (r.dead) "no connection" else "${qualityWord(r.avg)}, ${r.avg.roundToInt()} dBm on ${r.band}" + (r.mbps?.let { ", ${NetCheck.speedText(it)} Mbps" } ?: "") + (if (r.verdict.isEmpty()) "" else ". ${r.verdict}")) }
    }.trim()

    override fun onResume() {
        super.onResume()
        if (hasPermissions()) startScanning() else needPermission()
        rotationSensor?.let { sensors?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        Updater.lastError(this)?.let { err ->
            if (update != null && !installing) updStatus("Last install didn't finish: $err", browser = true)
        }
        if (update == null && Updater.dueForAutoCheck(this)) checkForUpdate(manual = false)
    }

    override fun onPause() {
        super.onPause()
        running = false
        ui.removeCallbacks(tick)
        ui.removeCallbacks(beep)
        ui.removeCallbacks(sweepTick)
        walk.pause()
        rooms.cancel()
        sensors?.unregisterListener(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        tone?.release()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (code != REQ) return
        if (hasPermissions()) startScanning() else needPermission()
    }

    private var askedPermission = false

    /**
     * Explain first, ask once per launch, then only show the banner. Asking on every onResume
     * would loop: a permanently denied request closes at once and resumes the activity again.
     */
    private fun needPermission() {
        setProblem("Allow Location first, so Android lets the app see WiFi. Tap the message at the top.")
        showBanner("WiFi Radar can't see any networks yet. In Permissions, allow Location with \u201cUse precise location\u201d on" +
            (if (Build.VERSION.SDK_INT >= 33) ", and Nearby devices" else "") + ".\n\nTap here to open settings.") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        if (askedPermission) return
        askedPermission = true
        AlertDialog.Builder(this).setTitle("Let WiFi Radar see your WiFi")
            .setMessage("Android treats nearby WiFi as location information, so it will ask for Location. Choose Precise. The networks it finds stay on your phone.")
            .setPositiveButton("Continue") { _, _ -> requestPermissions(neededPermissions(), REQ) }
            .setNegativeButton("Not now", null).show()
    }

    private fun setProblem(s: String?) { listOf(walk, rooms, channels, safety).forEach { it.problem = s } }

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
        val shell = findViewById<View>(R.id.shell)
        val bar = findViewById<View>(R.id.tabs)
        val pad = (16 * dp).toInt()
        shell.setOnApplyWindowInsetsListener { _, insets ->
            val top: Int; val bottom: Int; val left: Int; val right: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                top = i.top; bottom = maxOf(i.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom); left = i.left; right = i.right
            } else {
                @Suppress("DEPRECATION")
                run { top = insets.systemWindowInsetTop; bottom = insets.systemWindowInsetBottom
                      left = insets.systemWindowInsetLeft; right = insets.systemWindowInsetRight }
            }
            shell.setPadding(0, top, 0, 0)               // not on the scrolling part, or it slides under the clock
            root.setPadding(pad + left, pad, pad + right, pad)
            bar.setPadding(left, 0, right, bottom)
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
        if (sweepActive) ui.post(sweepTick)
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()

        maybeScan(now)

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
                ap.wps = "WPS" in (r.capabilities ?: "")
                ap.setSpan(r.channelWidth, r.centerFreq0, r.centerFreq1)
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
            // after switching to another router, don't wait up to 31 s for a scan to list it
            val ap = aps.getOrPut(cb) { Ap(cb) }
            if (ap.freq == 0) ap.freq = info.frequency.coerceAtLeast(0)
            if (ap.ssid.isEmpty()) ap.ssid = info.ssid.orEmpty().takeIf { it.startsWith("\"") }.orEmpty().removeSurrounding("\"")
            ap.connected = true; ap.add(info.rssi, now)
        }

        aps.values.removeAll { now - it.lastSeen > 120_000 }
        updateBanner()
        render()
        walk.onTick(now)
        rooms.onTick()
    }

    /** Is Android's 4-scans-per-2-minutes limit active for this app? */
    private fun throttleOn(): Boolean = when {
        Build.VERSION.SDK_INT >= 30 -> try { wifi.isScanThrottleEnabled } catch (_: RuntimeException) { true }
        Build.VERSION.SDK_INT >= 28 -> true            // Android 9-10: always on, can't be queried
        else -> false                                  // Android 8: no foreground limit
    }

    /** Scan fast while tracking/sweeping a network whose signal we can't read live. */
    private fun wantsFastScan(): Boolean {
        val target = if (sweepActive) sweepBssid else selected
        val ap = aps[target] ?: return false
        return !ap.connected
    }

    private var scanEvery = 10_000L

    private fun maybeScan(now: Long) {
        scanEvery = scanInterval(throttleOn(), wantsFastScan())
        if (lastScanRequest != 0L && now - lastScanRequest < scanEvery) return
        lastScanRequest = now
        @Suppress("DEPRECATION")
        val ok = try { wifi.startScan() } catch (_: SecurityException) { false }
        throttled = !ok          // still use cached results if Android refused
    }

    private fun limited() = throttled || throttleOn()

    private fun everyText(): String =
        if (scanEvery % 1000 == 0L) "${scanEvery / 1000} s" else String.format(Locale.ROOT, "%.1f s", scanEvery / 1000.0)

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
        setProblem(when {
            !locationOn() -> "Turn on Location first. Android hides WiFi details while it's off."
            !wifi.isWifiEnabled -> "Turn on WiFi first."
            else -> null
        })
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
        status.text = "${aps.size} network${if (aps.size == 1) "" else "s"} · scan every ${everyText()}"
        radar.aps = shown
        radar.selected = selected
        radar.heading = if (shown.any { it.bearing != null }) heading else null
        renderList(shown)
        renderIdle()
        renderTrack()
        updateSweepText()
        val own = aps.values.firstOrNull { it.connected }
        walk.render(aps.values, own)
        rooms.render(aps.values, own)
        if (tab == 1) { channels.render(aps.values, own); safety.render(aps.values, own) }
    }

    private fun renderList(shown: List<Ap>) {
        list.removeAllViews()
        findViewById<TextView>(R.id.count).text = "${shown.size} network${if (shown.size == 1) "" else "s"}"
        val perCh = aps.values.mapNotNull { it.channel }.groupingBy { it }.eachCount()
        val busiest = perCh.maxByOrNull { it.value }
        findViewById<TextView>(R.id.busy).apply {
            visibility = if (busiest != null && busiest.value > 2) View.VISIBLE else View.GONE
            if (busiest != null) text = "Busiest channel: ${busiest.key} (${busiest.value} networks). A busy channel is slower."
        }
        if (shown.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (aps.isEmpty()) "Scanning for networks…" else "No networks match your search."
                setTextColor(dimColor); gravity = Gravity.CENTER; textSize = 14f
                setPadding(0, (24 * dp).toInt(), 0, (24 * dp).toInt())
            })
            return
        }
        val cmp: Comparator<Ap> = when (sortBy) {
            1 -> compareBy<Ap> { it.ssid.isEmpty() }.thenBy { it.ssid.lowercase(Locale.ROOT) }
            2 -> compareBy<Ap> { it.channel ?: 999 }.thenByDescending { it.smooth }
            else -> compareByDescending { it.smooth }
        }
        val conn = shown.filter { it.connected }
        val rest = shown.filter { !it.connected }.sortedWith(cmp)
        conn.forEach { list.addView(row(it, perCh)) }
        if (conn.isNotEmpty() && rest.isNotEmpty()) list.addView(TextView(this).apply {
            tag = "divider"; text = "Nearby"; textSize = 13f; setTextColor(dim3Color)
            setPadding((10 * dp).toInt(), (10 * dp).toInt(), 0, (4 * dp).toInt())
        })
        rest.forEach { list.addView(row(it, perCh)) }
    }

    private fun row(ap: Ap, perCh: Map<Int, Int>): View {
        val col = signalColor(ap.smooth)
        val p = (10 * dp).toInt()
        val row = LinearLayout(this).apply {
            tag = "row"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (56 * dp).toInt()
            setPadding(p, p, p, p)
            when {
                ap.bssid == selected -> setBackgroundResource(R.drawable.row_sel)
                ap.connected -> setBackgroundResource(R.drawable.row_conn)
            }
            contentDescription = "${ap.label}, ${ap.rssi} dBm, ${qualityWord(ap.smooth)}" + if (ap.connected) ", connected" else ""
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
            text = ap.label
            textSize = 15f
            setTextColor(if (ap.ssid.isEmpty()) dimColor else inkColor)
            setTypeface(null, if (ap.ssid.isEmpty()) Typeface.ITALIC else Typeface.BOLD)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        val others = (perCh[ap.channel] ?: 1) - 1
        mid.addView(TextView(this).apply {
            val base = listOf("ch ${ap.channel ?: "?"}", ap.band, ap.security).filter { it.isNotBlank() }.joinToString(" · ")
            val extra = when {
                others >= 3 -> " · busy channel"
                others > 0 -> " · $others other${if (others > 1) "s" else ""} on ch"
                else -> ""
            }
            val pre = if (ap.connected) "Connected · " else ""
            val t = SpannableString(pre + base + extra)
            if (ap.connected) {
                t.setSpan(ForegroundColorSpan(getColor(R.color.phos)), 0, pre.length - 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                t.setSpan(StyleSpan(Typeface.BOLD), 0, pre.length - 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (others >= 3) t.setSpan(ForegroundColorSpan(0xFFFFCF5A.toInt()), pre.length + base.length + 3, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = t
            textSize = 13f; setTextColor(dimColor)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(mid, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            val top = "${dbm(ap.rssi)} dBm"
            val t = SpannableString("$top\n${qualityWord(ap.smooth)} · ${roughDistance(ap.distance)}")
            t.setSpan(ForegroundColorSpan(col), 0, top.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(StyleSpan(Typeface.BOLD), 0, top.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(android.text.style.TypefaceSpan("monospace"), 0, top.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(ForegroundColorSpan(dimColor), top.length, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(RelativeSizeSpan(0.9f), top.length, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = t
            textSize = 14f
            gravity = Gravity.END
            setPadding(p, 0, 0, 0)
        })
        return row
    }

    private fun renderIdle() {
        val idle = findViewById<View>(R.id.idle)
        idle.visibility = if (aps[selected] == null) View.VISIBLE else View.GONE
        val c = aps.values.firstOrNull { it.connected }
        findViewById<TextView>(R.id.iName).text = when {
            c != null -> "${c.label} · ${dbm(c.rssi)} dBm"
            aps.isEmpty() -> "Looking for networks…"
            else -> "Not connected to WiFi"
        }
        findViewById<TextView>(R.id.iText).text = if (c != null)
            "${qualityWord(c.smooth)} signal. The test takes about 15 seconds and uses up to 25 MB of WiFi data."
        else "Tap any network on the radar or in the list to track its signal as you walk."
        findViewById<View>(R.id.iTrack).visibility = if (c != null) View.VISIBLE else View.GONE
    }

    private fun bars(rssi: Double): CharSequence {
        val s = SpannableString("▂▄▆█")
        val n = (quality(rssi) + 24) / 25
        s.setSpan(ForegroundColorSpan(0x3D78FFAA), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (n > 0) s.setSpan(ForegroundColorSpan(signalColor(rssi)), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    private fun legendText(): CharSequence {
        val txt = "●  Strong   ●  Fair   ●  Weak   ◯  Connected   ·   Range ${if (::radar.isInitialized) radar.range else 20} m"
        val s = SpannableString(txt)
        val idx = listOf(txt.indexOf("●"), txt.indexOf("●", 1), txt.lastIndexOf("●"))
        listOf(0xFF5CF59A, 0xFFFFCF5A, 0xFFFF7A66).forEachIndexed { i, c ->
            s.setSpan(ForegroundColorSpan(c.toInt()), idx[i], idx[i] + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    // ------------------------------------------------------------ tracking

    private fun select(bssid: String?) {
        selected = if (bssid == null || bssid == selected) null else bssid
        if (selected != sweepBssid) closeSweep()
        render()
    }

    // ------------------------------------------------------------ compass

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) return walk.onAccel(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000)
        if (e.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(turnM, e.values)
            headingFromRotation(turnM)?.let { onTurn(it) }
            return
        }
        if (e.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotM, e.values)
        headingFromRotation(rotM)?.let { onHeading(it) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private val turnM = FloatArray(9)
    private var tx = 0.0; private var ty = 0.0

    /** Smoothed exactly like the compass, so the two lag equally in a turn. */
    private fun onTurn(deg: Float) {
        val r = Math.toRadians(deg.toDouble())
        tx = 0.7 * tx + 0.3 * cos(r); ty = 0.7 * ty + 0.3 * sin(r)
        walk.onTurn(((Math.toDegrees(atan2(ty, tx)).toFloat() % 360f) + 360f) % 360f)
    }

    /** New compass reading (degrees, 0 = north). Smoothed on the unit circle. */
    internal fun onHeading(deg: Float) {
        val r = Math.toRadians(deg.toDouble())
        if (heading == null) { hx = cos(r); hy = sin(r) } else { hx = 0.7 * hx + 0.3 * cos(r); hy = 0.7 * hy + 0.3 * sin(r) }
        val h = ((Math.toDegrees(atan2(hy, hx)).toFloat() % 360f) + 360f) % 360f
        heading = h
        sweepView.heading = h
        walk.onHeading(h)
        if (aps.values.any { it.bearing != null }) radar.heading = h
        sweepView.invalidate()
        val now = SystemClock.uptimeMillis()
        if (now - lastHeadingUi > 150) {      // keep text updates cheap
            lastHeadingUi = now
            updateSweepText()
            aps[selected]?.bearing?.let { tDir.text = turnText(it, h) }
        }
    }

    // ------------------------------------------------------------ direction finder

    private fun startSweep() {
        val ap = aps[selected] ?: return
        if (heading == null) {
            showBanner("Waiting for the compass… move the phone in a figure-8 to calibrate it, then try again.")
            return
        }
        sweepTitle.text = ap.label
        sweepCard.visibility = View.VISIBLE
        sweepCard.post { (findViewById<ScrollView>(R.id.scroll)).smoothScrollTo(0, sweepCard.top - (12 * dp).toInt()) }

        // Without live readings a sweep would take minutes, so say so instead of starting one.
        if (!ap.connected && limited()) {
            sweep = null; sweepActive = false
            sweepView.sweep = null; sweepView.bearing = null; sweepView.sweeping = false
            sweepMsg.text = "Needs live readings"
            sweepSub.text = "Android only lets this network update every ~30 s, so finding its direction would take minutes.\n\n" +
                "Either pick the network you're connected to (it updates live), or go to Settings › Developer options " +
                "and turn OFF “Wi-Fi scan throttling”, then try again."
            sweepDone.text = "Try again"
            return
        }

        val s = DirectionSweep()
        sweep = s
        sweepBssid = ap.bssid
        sweepActive = true
        sweepStartBin = s.binOf(heading!!)
        sweepStep = 0
        alignedSince = 0L
        sweepLastScanTs = ap.lastScanTs
        sweepView.sweep = s
        sweepView.bearing = null
        sweepView.sweeping = true
        sweepDone.text = "Done"
        updateSweepText()
        ui.removeCallbacks(sweepTick)
        ui.post(sweepTick)
    }

    /** The direction (compass degrees) the user should face for the current step. */
    internal fun sweepTarget(): Float? {
        val s = sweep ?: return null
        if (!sweepActive) return null
        return ((sweepStartBin + sweepStep) % s.bins) * s.width
    }

    private fun connectedRssi(): Int? {
        @Suppress("DEPRECATION")
        val r = wifi.connectionInfo?.rssi
        return if (r != null && r > -127) r else null
    }

    /**
     * Guided sweep: face each of 8 directions in turn and hold still until a FRESH
     * reading arrives. Stale readings were the problem with a continuous spin:
     * Android only refreshes signal strength every few seconds.
     */
    private val sweepTick = object : Runnable {
        override fun run() {
            if (!sweepActive || !running) return
            val s = sweep; val ap = aps[sweepBssid]; val h = heading; val target = sweepTarget()
            if (s != null && ap != null && h != null && target != null) {
                val now = SystemClock.elapsedRealtime()
                if (abs(angleDiff(target, h)) > 22f) {
                    alignedSince = 0L                       // turned away: start this direction over
                    sweepView.hold = 0f
                } else {
                    if (alignedSince == 0L) {
                        alignedSince = now
                        alignValue = connectedRssi()
                        if (!ap.connected) forceScan(now)
                    }
                    val held = now - alignedSince
                    var level: Int? = null
                    if (ap.connected) {
                        val v = connectedRssi()
                        // a changed value means Android took a new reading after we arrived;
                        // otherwise its ~3 s refresh has certainly happened by 3.5 s
                        if (v != null && ((v != alignValue && held >= 800) || held >= 3500)) level = v
                        sweepView.hold = (held / 3500f).coerceAtMost(1f)
                    } else {
                        val r = try { wifi.scanResults } catch (_: SecurityException) { null }
                            ?.firstOrNull { it.BSSID.equals(ap.bssid, ignoreCase = true) }
                        if (r != null && r.timestamp > sweepLastScanTs && r.timestamp / 1000 >= alignedSince) {
                            sweepLastScanTs = r.timestamp; level = r.level
                        }
                        if (level == null && held > 8000) { forceScan(now); alignedSince = now }  // retry a lost scan
                        sweepView.hold = (held / 4000f).coerceAtMost(0.95f)
                    }
                    if (level != null) {
                        s.add(target, level)
                        sweepStep++
                        alignedSince = 0L
                        sweepView.hold = 0f
                        sweepView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        if (sweepStep >= s.bins) { finishSweep(); return }
                    }
                }
                sweepView.target = sweepTarget()
                sweepView.invalidate()
                updateSweepText()
            }
            ui.postDelayed(this, 200)
        }
    }

    private fun forceScan(now: Long) {
        lastScanRequest = now
        @Suppress("DEPRECATION")
        throttled = !(try { wifi.startScan() } catch (_: SecurityException) { false })
    }

    private fun finishSweep() {
        val s = sweep ?: return
        val ap = aps[sweepBssid]
        val res = s.result()
        if (res == null) {
            sweepSub.text = "Do at least ${s.bins - 1} directions first (${s.covered}/${s.bins})."
            return
        }
        sweepActive = false
        ui.removeCallbacks(sweepTick)
        ap?.bearing = if (res.clear) res.bearing else null         // no arrow is better than a wrong one
        sweepView.sweeping = false
        sweepView.target = null
        sweepView.hold = 0f
        sweepView.bearing = if (res.clear) res.bearing else null
        sweepView.invalidate()
        sweepDone.text = "Sweep again"
        updateSweepText()
        sweepCard.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        render()
    }

    private fun closeSweep() {
        sweepActive = false
        ui.removeCallbacks(sweepTick)
        sweepBssid = null
        if (::sweepCard.isInitialized) sweepCard.visibility = View.GONE
    }

    private fun updateSweepText() {
        if (sweepCard.visibility != View.VISIBLE) return
        val s = sweep ?: return
        val h = heading ?: return
        val ap = aps[sweepBssid]
        if (sweepActive) {
            val t = sweepTarget() ?: return
            val step = "${sweepStep + 1}/${s.bins}"
            sweepMsg.text = if (alignedSince != 0L) "Hold still…  ·  step $step"
                else turnText(t, h).replace("Straight ahead", "Almost there") + "  ·  step $step"
            sweepSub.text = "Hold the phone in front of your chest (any angle) and turn your whole body to face the arrow. " +
                "When it says hold still, wait for the click. Your body blocks WiFi, so the signal is strongest when you face the router."
        } else {
            val b = ap?.bearing
            if (b == null) {
                sweepMsg.text = "No clear direction"
                sweepSub.text = "The signal was too even as you turned, so any arrow would be a guess. Walls reflect WiFi. Move a few metres and sweep again."
                return
            }
            sweepMsg.text = turnText(b, h)
            val diff = abs(angleDiff(b, h)).roundToInt()
            sweepSub.text = "Router is probably ${compassName(b)} of you (${b.roundToInt()}°).\n" +
                (if (diff <= 20) "Walk this way and watch the dBm climb. " else "") +
                "After you move a few metres, sweep again for a fresh fix."
        }
    }

    private fun renderTrack() {
        val ap = aps[selected]
        track.visibility = if (ap == null) View.GONE else View.VISIBLE
        if (ap == null) return
        val col = signalColor(ap.smooth)
        findViewById<TextView>(R.id.tLabel).text = if (ap.connected) "Tracking your connection" else "Tracking"
        tName.text = ap.label
        tMeta.text = listOf(ap.bssid, "ch ${ap.channel ?: "?"}", ap.band, ap.security).filter { it.isNotBlank() }.joinToString(" · ")
        val num = dbm(ap.rssi)
        tRssi.text = SpannableString("$num dBm").apply {
            setSpan(RelativeSizeSpan(0.4f), num.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tRssi.setTextColor(col)
        findViewById<TextView>(R.id.tQual).text = SpannableString("${qualityWord(ap.smooth)}\nProbably ${roughDistance(ap.distance)}").apply {
            val n = qualityWord(ap.smooth).length
            setSpan(ForegroundColorSpan(col), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(dimColor), n, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tBar.progress = quality(ap.smooth)
        tBar.progressTintList = ColorStateList.valueOf(col)
        spark.set(ap.history.toList(), col)

        when (trend(ap.history.toList(), if (ap.connected) 9 else 3)) {
            1 -> { tTrend.text = "▲ Signal rising: keep going this way"; tTrend.setTextColor(0xFF5CF59A.toInt()) }
            -1 -> { tTrend.text = "▼ Signal falling: try another way"; tTrend.setTextColor(0xFFFF7A66.toInt()) }
            0 -> { tTrend.text = "— Steady"; tTrend.setTextColor(dimColor) }
            else -> { tTrend.text = "Collecting readings…"; tTrend.setTextColor(dimColor) }
        }

        val b = ap.bearing
        val hd = heading
        tDir.visibility = if (b != null && hd != null) View.VISIBLE else View.GONE
        if (b != null && hd != null) tDir.text = turnText(b, hd)
        findDir.visibility = if (rotationSensor != null) View.VISIBLE else View.GONE
        findDir.text = if (b == null) "Find direction" else "Find direction again"

        tHint.text = when {
            ap.connected -> "Live reading, updated every second. Walk slowly: the closer the number gets to 0, the closer you are."
            limited() -> "Updates every ~30 s because Android limits apps to 4 WiFi scans per 2 minutes. " +
                "For updates every 2.5 s go to Settings › Developer options and turn OFF “Wi-Fi scan throttling”."
            wantsFastScan() -> "Fast scan: updating every ${everyText()} while you track this network. " +
                "Walk slowly; the closer the number is to 0, the closer you are."
            else -> "Walk slowly and watch the number. The closer it is to 0, the closer you are to the router. " +
                "Turn on sound and it beeps faster as you get closer."
        }
    }

    private fun toggleSound() {
        soundOn = !soundOn
        soundBtn.isActivated = soundOn
        soundBtn.text = if (soundOn) "Sound on" else "Sound"
        soundBtn.setTextColor(if (soundOn) getColor(R.color.phos) else inkColor)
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

    // ------------------------------------------------------------ over-the-air updates

    private var update: Updater.Info? = null
    private var installing = false
    private lateinit var updCard: View
    private lateinit var updGo: Button
    private lateinit var checkBtn: Button

    private fun setupUpdates() {
        updCard = findViewById(R.id.updCard)
        updGo = findViewById(R.id.updGo)
        checkBtn = findViewById(R.id.checkUpd)
        findViewById<TextView>(R.id.version).text = "WiFi Radar v${BuildConfig.VERSION_NAME}"
        announceIfUpdated()
        findViewById<ProgressBar>(R.id.updProgress).progressTintList = ColorStateList.valueOf(getColor(R.color.phos))
        checkBtn.setOnClickListener { checkForUpdate(manual = true) }
        findViewById<Button>(R.id.updLater).setOnClickListener { updCard.visibility = View.GONE }
        updGo.setOnClickListener { startUpdate() }
    }

    private fun checkForUpdate(manual: Boolean) {
        checkBtn.isEnabled = false
        checkBtn.text = "Checking…"
        Thread {
            val result = runCatching { Updater.checkBlocking() }
            ui.post {
                checkBtn.isEnabled = true
                checkBtn.text = "Check for updates"
                result.onSuccess { info ->
                    // an update found but not installed yet is offered again next time the app opens
                    if (info == null) Updater.markChecked(this)
                    if (info != null) showUpdate(info)
                    else if (manual) checkBtn.text = "Up to date"
                }.onFailure {
                    if (manual) checkBtn.text = "Offline? Try again"
                }
            }
        }.start()
    }

    /** After an over-the-air update, confirm it once so you know it worked. */
    private fun announceIfUpdated() {
        val sp = getSharedPreferences("radar_update", MODE_PRIVATE)
        val previous = sp.getInt("last_run_code", 0)
        sp.edit().putInt("last_run_code", BuildConfig.VERSION_CODE).apply()
        if (previous in 1 until BuildConfig.VERSION_CODE) {
            findViewById<TextView>(R.id.version).text = "WiFi Radar v${BuildConfig.VERSION_NAME} · just updated"
            android.widget.Toast.makeText(this, "Updated to v${BuildConfig.VERSION_NAME}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    internal fun showUpdate(info: Updater.Info) {
        update = info
        updCard.visibility = View.VISIBLE
        findViewById<TextView>(R.id.updTitle).text = "Update available: v${info.name.ifBlank { info.code.toString() }}"
        findViewById<TextView>(R.id.updNotes).text = info.notes.ifBlank { "A newer version of WiFi Radar is ready." }
        updGo.text = "Update now"
        findViewById<View>(R.id.updStatus).visibility = View.GONE
    }

    private fun updStatus(msg: String, browser: Boolean = false) {
        val t = findViewById<TextView>(R.id.updStatus)
        t.text = msg
        t.visibility = View.VISIBLE
        if (browser) {
            updGo.text = "Download in browser"
            updGo.setOnClickListener { runCatching { startActivity(Updater.browserIntent()) } }
        }
    }

    private fun startUpdate() {
        val info = update ?: return
        if (installing) return
        if (!Updater.canInstall(this)) {
            updStatus("Allow WiFi Radar to install updates (one-time), then come back and tap Update now.")
            runCatching { startActivity(Updater.allowInstallIntent(this)) }
            return
        }
        installing = true
        updGo.isEnabled = false
        val bar = findViewById<ProgressBar>(R.id.updProgress)
        bar.visibility = View.VISIBLE
        bar.progress = 0
        updStatus("Downloading…")
        Thread {
            val result = runCatching {
                Updater.installBlocking(this, info.code) { p -> ui.post { bar.progress = (p * 100).toInt() } }
            }
            ui.post {
                installing = false
                updGo.isEnabled = true
                bar.visibility = View.GONE
                result.onSuccess { updStatus("Installing… confirm on Android's screen if it asks.") }
                    .onFailure { e ->
                        updGo.setOnClickListener { startUpdate() }
                        updStatus("Couldn't update in the app (${e.message ?: "network error"}). You can download it in your browser instead.", browser = true)
                    }
            }
        }.start()
    }

    companion object { private const val REQ = 42 }
}
