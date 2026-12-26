package com.hespek.wifiradar

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

fun dbm(r: Int) = r.toString().replace("-", "\u2212")

/** Small helpers so every page uses the same sizes and colours as the radar page. */
abstract class Page(protected val a: Activity, protected val box: LinearLayout) {
    protected val dp = a.resources.displayMetrics.density
    protected fun px(v: Int) = (v * dp).toInt()

    /** Why WiFi can't be read right now (no permission, Location off, WiFi off), or null when all is well. */
    var problem: String? = null
    private var shownProblem: String? = null
    protected fun changed() = (problem != shownProblem).also { shownProblem = problem }

    /** Screen readers announce changes to this text. */
    protected fun TextView.live() = apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    protected fun Button.enable(on: Boolean) { isEnabled = on; alpha = if (on) 1f else 0.5f }

    abstract fun render(aps: Collection<Ap>, own: Ap?)

    protected fun card(raised: Boolean = false) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(if (raised) R.drawable.card_track else R.drawable.card)
        setPadding(px(16), px(16), px(16), px(16))
        box.addView(this, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
    }

    protected fun LinearLayout.text(s: CharSequence, size: Float = 14f, color: Int = R.color.dim, bold: Boolean = false, top: Int = 0) =
        TextView(a).apply {
            text = s; textSize = size; setTextColor(a.getColor(color)); setLineSpacing(0f, 1.2f)
            if (bold) setTypeface(null, Typeface.BOLD)
        }.also { addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(top) }) }

    protected fun button(s: String, primary: Boolean = false, click: (Button) -> Unit) = Button(a).apply {
        text = s; isAllCaps = false; textSize = 15f; stateListAnimator = null; minWidth = 0; minimumWidth = 0; minHeight = px(48); minimumHeight = px(48)
        setPadding(px(14), 0, px(14), 0)
        style(primary); setOnClickListener { click(this) }
    }

    protected fun Button.style(primary: Boolean) {
        setBackgroundResource(if (primary) R.drawable.btn_primary else R.drawable.btn)
        setTextColor(if (primary) 0xFF03140A.toInt() else a.getColor(R.color.ink))
        setTypeface(null, if (primary) Typeface.BOLD else Typeface.NORMAL)
    }

    /** Full width, at least 48dp tall, taller when the text is large. */
    protected fun LinearLayout.wide(b: View, top: Int = 12) = addView(b, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(top) })

    protected fun LinearLayout.finding(f: Finding) {
        val (mark, col) = when (f.level) { Level.GOOD -> "✓" to 0xFF5CF59A; Level.NOTE -> "i" to 0xFFA3C4B1; Level.WARN -> "!" to 0xFFFFCF5A }
        val row = LinearLayout(a).apply { setPadding(0, px(12), 0, 0) }
        row.addView(TextView(a).apply {
            text = mark; textSize = 17f; gravity = Gravity.CENTER_HORIZONTAL; setTextColor(col.toInt()); setTypeface(null, Typeface.BOLD)
            contentDescription = when (f.level) { Level.GOOD -> "Good"; Level.NOTE -> "Note"; Level.WARN -> "Warning" }
        }, LinearLayout.LayoutParams(px(28), WRAP))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        t.text(f.title, 16f, R.color.ink, bold = true)
        t.text(f.detail, 14f, top = 2)
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(row)
    }
}

/** Walk map: your path coloured by signal, and where the router probably is. */
class WalkPage(a: Activity, box: LinearLayout, private val hasCompass: Boolean, private val sensors: (Boolean) -> Unit) : Page(a, box) {
    private val prefs = a.getSharedPreferences("walk", Activity.MODE_PRIVATE)
    var map = WalkMap.parse(prefs.getString("map", null)) ?: WalkMap(); private set
    var walking = false; private set
    internal var paused = prefs.getBoolean("paused", false); private set
    private var detector = StepDetector()
    private var lastRssi: Int? = null
    private var lastAt = 0L
    private var own: Ap? = null
    private val view = WalkView(a)
    private val msg: TextView
    private val stats: TextView
    private val go: Button
    private val second: Button

    init {
        val c = card()
        c.text("Walk map", 20f, R.color.ink, bold = true)
        msg = c.text("", 16f, R.color.ink, bold = true, top = 6).live()
        c.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
        stats = c.text("", 14f, top = 6)
        go = button("Start walking", primary = true) { if (walking) stop() else if (paused) resume() else askThenStart() }
        second = button("I'm in…") { if (walking) pickRoom() else askThenStart() }
        val row = LinearLayout(a)
        row.addView(second, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(8) })
        row.addView(go, LinearLayout.LayoutParams(0, WRAP, 1f))
        c.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
        c.text("Works on one floor at a time. The path is drawn from your steps and the compass, so it's a sketch, not a floor plan.", 13f, R.color.dim3, top = 10)
        show()
    }

    private fun askThenStart() {
        if (map.steps == 0) start()
        else AlertDialog.Builder(a).setMessage("Start a new walk? It replaces the map you have now.")
            .setPositiveButton("New walk") { _, _ -> start() }.setNegativeButton("Keep this map", null).show()
    }

    fun start() {
        val o = own
        if (!hasCompass || problem != null || o == null) { show(); return }
        map = WalkMap().apply { ssid = o.ssid }
        resume()
    }

    private fun resume() {
        if (problem != null) { show(); return }
        detector = StepDetector(); lastRssi = null; lastAt = 0
        walking = true; paused = false; sensors(true); show()
    }

    fun stop() = halt(false)

    /** Steps can't be counted while the app is in the background. */
    fun pause() = halt(true)

    private fun halt(byLeaving: Boolean) {
        if (!walking) return
        walking = false; paused = byLeaving; sensors(false); save(); show()
    }

    private fun save() = prefs.edit().putString("map", map.toJson()).putBoolean("paused", paused).apply()

    private fun pickRoom() {
        val names = ROOMS.toTypedArray()
        AlertDialog.Builder(a).setTitle("Which room are you in?").setItems(names) { _, i -> label(names[i]) }
            .setNegativeButton("Cancel", null).show()
    }

    internal fun label(name: String) { map.label(name); show() }

    fun onAccel(x: Float, y: Float, z: Float, ms: Long) { if (walking && detector.add(x, y, z, ms)) onStep() }

    internal fun onStep() {
        map.step(view.heading ?: return)
        show()
    }

    fun onHeading(h: Float) { view.heading = h; if (walking) view.invalidate() }

    /** On the network being mapped? Mesh units and a router's other band share its name but not its address. */
    private fun sameNetwork(o: Ap) = if (map.ssid.isEmpty()) map.samples.none { it.bssid != o.bssid && it.rssi != null } else o.ssid == map.ssid || o.ssid.isEmpty()

    /** Once a second. Android refreshes this reading every ~3 s, so only a changed (or 3 s old) one is new. */
    fun onTick(now: Long) {
        if (!walking || problem != null) return
        val o = own
        if (o != null && !sameNetwork(o)) return
        if (o?.rssi == lastRssi && now - lastAt < 3000) return
        lastRssi = o?.rssi; lastAt = now
        map.sample(o?.rssi, o?.bssid.orEmpty())
        if (map.samples.size % 10 == 0) save()          // survive the app being closed mid-walk
        show()
    }

    override fun render(aps: Collection<Ap>, own: Ap?) {
        val had = this.own?.bssid; this.own = own
        if (had != own?.bssid || changed()) show()
    }

    private fun show() {
        val (fix, words) = map.verdict()
        val o = own
        view.map = map; view.fix = fix; view.walking = walking; view.invalidate()
        val ready = hasCompass && problem == null
        go.text = if (walking) "Finish" else if (paused) "Resume" else if (map.steps > 0) "New walk" else "Start walking"
        go.enable(walking || (ready && (paused || o != null)))
        second.text = if (walking) "I'm in…" else "New walk"
        second.visibility = if (walking || paused) View.VISIBLE else View.GONE
        stats.visibility = if (map.steps > 0) View.VISIBLE else View.GONE
        stats.text = "${map.ssid.ifEmpty { "Hidden network" }} · ${map.steps} steps, about ${map.metres.roundToInt()} m" +
            if (map.accessPoints > 1) " · used ${map.accessPoints} access points" else ""
        val rooms = map.roomSummary()
        msg.text = when {
            !hasCompass -> "This phone has no compass, so it can't draw a map."
            problem != null -> problem
            walking && o == null -> "No WiFi here. That's marked with a cross. Keep walking."
            walking && o != null && !sameNetwork(o) -> "Your phone joined ${o.label}. Switch back to ${map.ssid} to go on."
            walking && fix == null -> words
            walking -> "$words Tap I'm in… in each room to name it."
            paused -> "Paused, because you left the app. Go back to where the arrow is, then tap Resume."
            map.steps == 0 && o == null -> "Connect to your WiFi first. The map follows the network you're on."
            map.steps == 0 -> "Walk through your home to see where the signal is strong, where it dies, and roughly where the router is."
            else -> listOfNotNull(rooms, if (fix != null) words.replace(Regex(", roughly .*"), ".") else null).joinToString(" ")
                .ifEmpty { "Walk finished. The router's spot isn't clear from this one: try a longer walk through more rooms." }
        }
        view.contentDescription = "Map of your walk. " + listOfNotNull(rooms, msg.text).distinct().joinToString(" ")
    }
}

val ROOMS = listOf("Living room", "Kitchen", "Bedroom", "Second bedroom", "Office", "Bathroom", "Hallway", "Garden")

/** Rooms: measure each room once, compare them, get advice. */
class RoomsPage(a: Activity, box: LinearLayout, private val report: () -> String) : Page(a, box) {
    private val prefs = a.getSharedPreferences("rooms", Activity.MODE_PRIVATE)
    var rooms: List<Room> = Rooms.parse(prefs.getString("rooms", null)); private set
    private var own: Ap? = null
    private var home: String? = rooms.maxByOrNull { it.at }?.ssid      // the network being measured, also while out of its reach
    private var measuring: String? = null
    private var ticks = 0
    private var band = ""
    private val got = ArrayList<Int?>()
    private val name: EditText
    private val go: Button
    private val bar: ProgressBar
    private val msg: TextView
    private val listCard: LinearLayout

    init {
        val c = card()
        c.text("Rooms", 20f, R.color.ink, bold = true)
        c.text("Stand where you use your WiFi, name the spot and measure. Do each room, then see which one needs help.", 14f, top = 4)
        name = EditText(a).apply {
            hint = "Room name"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> start(text.toString()); true }
            setBackgroundResource(R.drawable.input); setPadding(px(12), 0, px(12), 0); textSize = 16f
            setTextColor(a.getColor(R.color.ink)); setHintTextColor(a.getColor(R.color.dim3)); isSingleLine = true
            minHeight = px(48)          // after isSingleLine, which resets it
        }
        c.wide(name)
        val chips = LinearLayout(a)
        for (n in ROOMS)
            chips.addView(button(n) { name.setText(n); name.setSelection(n.length) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = px(8) })
        c.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })
        go = button("Measure here", primary = true) { start(name.text.toString()) }
        c.wide(go)
        bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = SECONDS; progressTintList = ColorStateList.valueOf(a.getColor(R.color.phos)); visibility = View.GONE
        }
        c.addView(bar, LinearLayout.LayoutParams(MATCH, px(8)).apply { topMargin = px(12) })
        msg = c.text("", 16f, R.color.ink, top = 8).live().apply { visibility = View.GONE }
        listCard = card()
        showList()
    }

    private fun say(s: String?) { msg.text = s; msg.visibility = if (s == null) View.GONE else View.VISIBLE }

    fun start(room: String) {
        if (measuring != null) return
        problem?.let { return say(it) }
        if (home == null) return say("Connect to your WiFi first.")
        if (room.isBlank()) return say("Give this spot a name first.")
        (a.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(name.windowToken, 0)
        name.clearFocus()
        measuring = room.trim(); ticks = 0; got.clear()
        bar.progress = 0; bar.visibility = View.VISIBLE; go.enable(false)
        say(if (own == null) "You're not on WiFi here. Waiting to see if your phone can connect…" else "Measuring $measuring… stay where you are.")
        box.requestRectangleOnScreen(android.graphics.Rect(0, 0, 1, 1))
    }

    fun cancel() { measuring?.let { name.setText(it); finish("Stopped because you left the app. Tap Measure here to start $it again.") } }

    private fun finish(words: String) { measuring = null; bar.visibility = View.GONE; go.enable(true); say(words) }

    fun onTick() {
        val room = measuring ?: return
        problem?.let { return finish(it) }
        val o = own
        if (o != null && o.ssid != home) return finish("Your phone joined ${o.label} instead. Switch back and measure again.")
        ticks++; bar.progress = ticks
        if (ticks > SETTLE) got += o?.rssi        // the first seconds may still show the previous spot
        if (o != null) band = o.band
        if (ticks < SECONDS) return
        val live = got.filterNotNull()
        // off WiFi for most of the time means it doesn't work here, and that's a result worth keeping
        val avg = if (live.size * 2 < got.size) NO_SIGNAL else live.average()
        rooms = Rooms.add(rooms, room, home!!, if (avg <= NO_SIGNAL) "" else band, avg, System.currentTimeMillis())
        save(); name.setText(""); box.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        finish("$room: " + if (avg <= NO_SIGNAL) "no connection. Saved as a dead spot." else "${qualityWord(avg).lowercase()} signal, saved.")
    }

    private fun save() { prefs.edit().putString("rooms", Rooms.toJson(rooms)).apply(); showList() }

    override fun render(aps: Collection<Ap>, own: Ap?) {
        this.own = own
        if (own != null && measuring == null && own.ssid != home) { home = own.ssid; showList() }
    }

    private fun showList() {
        val l = listCard; l.removeAllViews()
        l.visibility = if (rooms.isEmpty()) View.GONE else View.VISIBLE
        if (rooms.isEmpty()) return
        val current = rooms.filter { it.ssid == home }
        Rooms.advice(current)?.let { l.text(it, 16f, R.color.ink, bold = true) }
        for (r in current + rooms.filter { it.ssid != home }) {
            val head = LinearLayout(a).apply { gravity = Gravity.BOTTOM; setPadding(0, px(18), 0, 0) }
            head.addView(TextView(a).apply { text = r.name; textSize = 17f; setTextColor(a.getColor(R.color.ink)); setTypeface(null, Typeface.BOLD) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            head.addView(TextView(a).apply { text = if (r.dead) "No signal" else qualityWord(r.avg); textSize = 16f; setTextColor(signalColor(r.avg)); setTypeface(null, Typeface.BOLD) })
            l.addView(head)
            l.addView(ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = quality(r.avg); progressTintList = ColorStateList.valueOf(signalColor(r.avg))
                progressBackgroundTintList = ColorStateList.valueOf(a.getColor(R.color.line2)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(MATCH, px(8)).apply { topMargin = px(6); bottomMargin = px(6) })
            l.text(Rooms.goodFor(r), 14f)
            Rooms.change(r)?.let { l.text(it, 14f, R.color.ink) }
            l.text(listOfNotNull(if (r.ssid != home) r.ssid.ifEmpty { "Hidden network" } else null, if (r.dead) null else "${dbm(r.avg.roundToInt())} dBm on ${r.band}",
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(r.at)) + if (Rooms.outdated(r, rooms)) " (older reading)" else "").joinToString(" · "), 13f, R.color.dim3, top = 2)
            val acts = LinearLayout(a)
            if (r.ssid == home) acts.addView(button("Measure again") { start(r.name) }.apply { contentDescription = "Measure ${r.name} again" }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = px(8) })
            acts.addView(button("Remove") { ask("Remove ${r.name}?") { rooms = rooms.filterNot { it === r }; save() } }.apply { contentDescription = "Remove ${r.name}" })
            l.addView(acts, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })
        }
        l.wide(button("Share these results") {
            a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report()), "Share WiFi results"))
        }, top = 20)
    }

    private fun ask(q: String, yes: () -> Unit) {
        AlertDialog.Builder(a).setMessage(q).setPositiveButton("Remove") { _, _ -> yes() }.setNegativeButton("Keep", null).show()
    }

    companion object { const val SECONDS = 12; const val SETTLE = 3 }
}

/** Channels: who shares the air with you, and whether to move. */
class ChannelsPage(a: Activity, box: LinearLayout) : Page(a, box) {
    private var band: String? = null
    private var aps: Collection<Ap> = emptyList()
    private var own: Ap? = null
    private val advice: TextView
    private val how: TextView
    private val view = ChannelView(a)
    private val tabs = LinearLayout(a)
    private val loads: LinearLayout

    init {
        val c = card()
        c.text("Channels", 20f, R.color.ink, bold = true)
        advice = c.text("", 16f, R.color.ink, bold = true, top = 6)
        how = c.text("", 14f, top = 6)
        c.text("For the best answer, stand next to your router.", 14f, top = 6)
        c.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
        c.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })
        c.text("Each hump is a network: taller is stronger, wider uses more of the band. Humps that overlap yours slow each other down.", 13f, R.color.dim3, top = 8)
        loads = card()
        for (b in Channels.BANDS) tabs.addView(button(b) { band = b; draw() }.apply { tag = b },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(if (b == Channels.BANDS.last()) 0 else 8) })
    }

    override fun render(aps: Collection<Ap>, own: Ap?) { this.aps = aps; this.own = own; draw() }

    private fun draw() {
        val b = band ?: own?.band?.takeIf { it in Channels.BANDS } ?: "2.4 GHz"
        for (i in 0 until tabs.childCount) (tabs.getChildAt(i) as Button).apply {
            isActivated = tag == b; isSelected = tag == b
            setTextColor(a.getColor(if (tag == b) R.color.phos else R.color.ink))
        }
        view.band = b; view.aps = aps.toList(); view.invalidate()
        advice.text = if (problem != null) problem else if (aps.isEmpty()) "Scanning…" else if (aps.none { it.band == b }) "No $b networks here." else Channels.advice(aps, b, own)
        val h = Channels.howTo(advice.text.toString())
        how.text = h; how.visibility = if (h == null) View.GONE else View.VISIBLE
        view.contentDescription = "Chart of ${aps.count { it.band == b }} networks on $b. ${advice.text}"
        val ls = Channels.loads(aps, b, own)
        loads.removeAllViews()
        loads.visibility = if (ls.isEmpty()) View.GONE else View.VISIBLE
        if (ls.isEmpty()) return
        loads.text("How busy each channel is", 16f, R.color.ink, bold = true)
        val top = ls.maxOf { it.load }.coerceAtLeast(1.0)
        for (l in ls) {
            val row = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, 0) }
            row.addView(TextView(a).apply { text = l.label; textSize = 15f; setTextColor(a.getColor(R.color.ink)) }, LinearLayout.LayoutParams(px(76), WRAP))
            row.addView(ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = (l.load / top * 100).roundToInt()
                progressTintList = ColorStateList.valueOf(a.getColor(R.color.dim)); progressBackgroundTintList = ColorStateList.valueOf(a.getColor(R.color.line2))
            }, LinearLayout.LayoutParams(0, px(8), 1f))
            row.addView(TextView(a).apply {
                text = if (l.count == 0) "free" else "${l.count} network${if (l.count == 1) "" else "s"}"
                textSize = 14f; gravity = Gravity.END; setTextColor(a.getColor(R.color.dim))
            }, LinearLayout.LayoutParams(px(96), WRAP))
            loads.addView(row)
        }
        if (b == "5 GHz") loads.text("52–144 are shared with weather and airport radar, so routers sometimes have to jump off them.", 13f, R.color.dim3, top = 12)
    }
}

/** Check: is it the WiFi or the internet, and is this network protected? */
class CheckPage(a: Activity, box: LinearLayout) : Page(a, box) {
    var last: NetResult? = null; private set
    private val go: Button
    private val msg: TextView
    private val result: LinearLayout
    private val safety: LinearLayout
    private var shown = ""

    init {
        val c = card()
        c.text("Is it the WiFi or the internet?", 20f, R.color.ink, bold = true)
        c.text("Tests the link to your router, then the internet beyond it.", 14f, top = 4)
        go = button("Test my connection", primary = true) { start() }
        c.wide(go)
        msg = c.text("", 14f, R.color.ink, top = 8).live().apply { visibility = View.GONE }
        result = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        c.addView(result)
        c.text("Takes about 15 seconds. It downloads up to 25 MB from Cloudflare over WiFi, never mobile data.", 13f, R.color.dim3, top = 12)
        safety = card()
    }

    private fun start() {
        val net = NetCheck.wifiNetwork(a)
        msg.visibility = View.VISIBLE
        if (net == null) { msg.text = problem ?: "You're not on WiFi. If your phone can't connect here, this spot is out of reach: measure it in Rooms."; return }
        go.enable(false); result.removeAllViews(); msg.text = "Starting…"
        val app = a.applicationContext
        Thread {
            val r = runCatching { NetCheck.run(app, net) { s -> a.runOnUiThread { msg.text = s } } }
            a.runOnUiThread {
                go.enable(true); go.text = "Test again"
                r.onSuccess { msg.visibility = View.GONE; show(it) }.onFailure { msg.text = "The test stopped unexpectedly. Try again." }
            }
        }.start()
    }

    internal fun show(r: NetResult) {
        last = r; result.removeAllViews()
        result.finding(NetCheck.verdict(r))
        for ((k, v) in lines(r)) {
            val row = LinearLayout(a).apply { setPadding(px(28), px(8), 0, 0) }
            row.addView(TextView(a).apply { text = k; textSize = 14f; setTextColor(a.getColor(R.color.dim)) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(TextView(a).apply { text = v; textSize = 15f; setTextColor(a.getColor(R.color.ink)); setTypeface(null, Typeface.BOLD) })
            result.addView(row)
        }
    }

    fun lines(r: NetResult): List<Pair<String, String>> {
        fun ms(v: Double?, loss: Double) = if (v == null) "no answer" else "${v.roundToInt().coerceAtLeast(1)} ms" + if (loss > 0.05) ", ${(loss * 100).roundToInt()}% lost" else ""
        return listOfNotNull("Router delay" to ms(r.routerMs, r.routerLoss), "Internet delay" to ms(r.netMs, r.netLoss),
            "Download" to (r.mbps?.let { "about ${NetCheck.speedText(it)} Mbps" } ?: "couldn't measure"),
            r.rssi?.let { "Signal here" to "${qualityWord(it.toDouble())}, ${dbm(it)} dBm" })
    }

    override fun render(aps: Collection<Ap>, own: Ap?) {
        val f = problem?.let { listOf(Finding(Level.NOTE, "Can't check yet", it)) } ?: Safety.check(aps, own)
        val key = f.joinToString { it.title + it.detail }
        if (key == shown) return
        shown = key; safety.removeAllViews()
        safety.text("Is this network protected?", 20f, R.color.ink, bold = true)
        f.forEach { safety.finding(it) }
        safety.text("Based on what the networks announce about themselves. It can't check your password or your router's software.", 13f, R.color.dim3, top = 14)
    }
}
