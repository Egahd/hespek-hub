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

    protected fun LinearLayout.finding(f: Finding, big: Boolean = false) {
        val (mark, col) = when (f.level) { Level.GOOD -> "✓" to 0xFF5CF59A; Level.NOTE -> "i" to 0xFFA3C4B1; Level.WARN -> "!" to 0xFFFFCF5A }
        val row = LinearLayout(a).apply { setPadding(0, px(12), 0, 0) }
        row.addView(TextView(a).apply {
            text = mark; textSize = 17f; gravity = Gravity.CENTER_HORIZONTAL; setTextColor(col.toInt()); setTypeface(null, Typeface.BOLD)
            contentDescription = when (f.level) { Level.GOOD -> "Good"; Level.NOTE -> "Note"; Level.WARN -> "Warning" }
        }, LinearLayout.LayoutParams(px(28), WRAP))
        val t = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        t.text(f.title, if (big) 20f else 16f, R.color.ink, bold = true)
        t.text(f.detail, 14f, top = 2)
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(row)
    }
}

/** Walk map: your path coloured by signal, and the strongest spot on it. */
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
    private val send: Button
    private val sendNote: TextView
    private val log = StringBuilder()          // raw readings of the last walk, only ever shared by hand
    private var skip = false
    private var compass: Float? = null
    private var turn: Float? = null            // from the gyroscope: precise, but relative
    private var facing = WalkHeading()
    /** Counting steps over a known distance, to learn this person's step length; null when not. */
    internal var counting: Int? = null; private set
    private val measure: Button
    private val stride get() = prefs.getFloat("stride", WalkMap.STRIDE.toFloat()).toDouble()

    init {
        val c = card()
        c.text("Walk map", 20f, R.color.ink, bold = true)
        msg = c.text("", 16f, R.color.ink, bold = true, top = 6).live()
        c.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
        stats = c.text("", 14f, top = 6)
        go = button("Start walking", primary = true) { if (counting != null) askDistance() else if (walking) askThenStop() else if (paused) resume() else askThenStart() }
        second = button("I'm in…") { if (counting != null) endCount() else if (walking) pickRoom() else askThenStart() }
        val row = LinearLayout(a)
        row.addView(second, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = px(8) })
        row.addView(go, LinearLayout.LayoutParams(0, WRAP, 1f))
        c.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
        c.text("Works on one floor at a time. The path is drawn from your steps and turns, so it's a sketch, not a floor plan.", 13f, R.color.dim3, top = 10)
        measure = button("Measure my step length") {
            AlertDialog.Builder(a).setTitle("Measure your step length")
                .setMessage("Pick a stretch you know the length of. 10 m or more is best: a 5 m hallway there and back counts as 10. Tap Start, walk it at your normal pace, then tap Done.")
                .setPositiveButton("Start") { _, _ -> startCount() }.setNegativeButton("Cancel", null).show()
        }
        c.wide(measure)
        send = button("Share walk recording") {
            a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,
                "WiFi Radar walk: ${map.steps} steps counted. My real step count: ___\nStep length ${"%.2f".format(java.util.Locale.ROOT, map.stride)} m\n$log"), "Share walk recording"))
        }
        c.wide(send)
        sendNote = c.text("Helps improve step counting. It holds motion, compass and signal numbers: no network names, no location.", 13f, R.color.dim3, top = 6)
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
        map = WalkMap().apply { ssid = o.ssid; stride = this@WalkPage.stride }; log.clear()
        resume()
    }

    private fun resume() {
        if (problem != null) { show(); return }
        detector = StepDetector(); facing = WalkHeading(); turn = null; lastRssi = null; lastAt = 0
        walking = true; paused = false; sensors(true); show()
    }

    fun stop() = halt(false)

    /** Steps can't be counted while the app is in the background. */
    fun pause() { endCount(); halt(true) }

    private fun askThenStop() {
        if (map.steps < 20) return stop()
        AlertDialog.Builder(a).setTitle("Are you back where you started?")
            .setMessage("If you're on the same spot, the map can correct itself.")
            .setPositiveButton("Yes, same spot") { _, _ -> backAtStart(); stop() }
            .setNegativeButton("No") { _, _ -> stop() }.setNeutralButton("Keep walking", null).show()
    }

    internal fun startCount() {
        if (walking || !hasCompass) return
        detector = StepDetector(); counting = 0; sensors(true); show()
    }

    private fun endCount() {
        if (counting == null) return
        counting = null; sensors(false); show()
    }

    private fun askDistance() {
        val n = counting ?: return
        endCount()
        if (n < 8) { AlertDialog.Builder(a).setMessage("Only $n steps were counted. Try a longer stretch.").setPositiveButton("OK", null).show(); return }
        val field = EditText(a).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; hint = "Metres, for example 10" }
        AlertDialog.Builder(a).setTitle("$n steps. How far did you walk?").setView(field)
            .setPositiveButton("Save") { _, _ -> learnStride(field.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0, n) }
            .setNegativeButton("Cancel", null).show()
    }

    /** Also covers steps the counter misses or adds: it's metres per counted step. */
    internal fun learnStride(metres: Double, steps: Int): Boolean {
        val s = metres / steps
        val ok = s in 0.3..1.1
        if (ok) {
            prefs.edit().putFloat("stride", s.toFloat()).apply()
            map.stride = s; save(); show()
        }
        AlertDialog.Builder(a).setMessage(if (ok) "Saved: about ${(s * 100).roundToInt()} cm per step. Your current map was resized to match."
            else "$metres m in $steps steps doesn't look right, so nothing was changed. Check the distance and try again.").setPositiveButton("OK", null).show()
        return ok
    }

    private fun halt(byLeaving: Boolean) {
        if (!walking) return
        walking = false; paused = byLeaving; sensors(false); save(); show()
    }

    private fun save() = prefs.edit().putString("map", map.toJson()).putBoolean("paused", paused).apply()

    /** What the picker offers: words to show, and what they do. Returning to a place is what straightens the map. */
    internal fun choices(): List<Pair<String, () -> Unit>> {
        val known = map.places().map { it.name }
        val start = if (map.steps >= 10) listOf("Back at the start" to { backAtStart() }) else emptyList()
        return start + known.map { "Back in $it" to { map.back(it); marked() } } +
            ROOMS.map { (if (it in known) "Another ${it.lowercase()}" else it) to { label(it) } }
    }

    private fun pickRoom() {
        val c = choices()
        AlertDialog.Builder(a).setTitle("Where are you?").setItems(c.map { it.first }.toTypedArray()) { _, i -> c[i].second() }
            .setNegativeButton("Cancel", null).show()
    }

    internal fun label(name: String) { map.label(name); show() }
    internal fun backAtStart() { map.backAtStart(); marked() }
    private fun marked() { note("b${map.steps}"); save(); show() }

    fun onAccel(x: Float, y: Float, z: Float, ms: Long) {
        if (counting != null) { if (detector.add(x, y, z, ms)) { counting = counting!! + 1; show() }; return }
        if (!walking) return
        skip = !skip
        if (skip) note(((kotlin.math.sqrt(x * x + y * y + z * z)) * 100).roundToInt().toString())
        if (detector.add(x, y, z, ms)) { note("s"); onStep() }
    }

    private fun note(v: String) { if (log.length < 60_000) log.append(v).append(',') }       // a few minutes; share sheets refuse much more

    internal fun onStep() {
        map.step(facing.step(compass ?: return, turn))
        show()
    }

    fun onHeading(h: Float) { compass = h; turned() }
    fun onTurn(h: Float) { turn = h; turned() }
    private fun turned() { view.heading = (if (walking) facing.now(turn) else null) ?: compass; if (walking) view.invalidate() }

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
        note("r${o?.rssi ?: 0}"); note("h${compass?.roundToInt()}"); turn?.let { note("g${it.roundToInt()}") }
        if (map.samples.size % 10 == 0) save()          // survive the app being closed mid-walk
        show()
    }

    override fun render(aps: Collection<Ap>, own: Ap?) {
        val had = this.own?.bssid; this.own = own
        if (had != own?.bssid || changed()) show()
    }

    private fun show() {
        val best = map.strongest()
        val o = own
        view.map = map; view.walking = walking; view.invalidate()
        val ready = hasCompass && problem == null
        go.text = if (counting != null) "Done" else if (walking) "Finish" else if (paused) "Resume" else if (map.steps > 0) "New walk" else "Start walking"
        go.enable(counting != null || walking || (ready && (paused || o != null)))
        second.text = if (counting != null) "Cancel" else if (walking) "I'm in…" else "New walk"
        second.visibility = if (counting != null || walking || paused) View.VISIBLE else View.GONE
        measure.visibility = if (!hasCompass || walking || paused || counting != null) View.GONE else View.VISIBLE
        stats.visibility = if (map.steps > 0) View.VISIBLE else View.GONE
        stats.text = "${map.ssid.ifEmpty { "Hidden network" }} · ${map.steps} steps, about ${map.metres.roundToInt()} m" +
            (if (map.accessPoints > 1) " · used ${map.accessPoints} access points" else "") +
            (if (map.returns > 0) " · straightened" else "")
        val rooms = map.summary()
        val share = !walking && !paused && counting == null && log.isNotEmpty()
        send.visibility = if (share) View.VISIBLE else View.GONE; sendNote.visibility = send.visibility
        msg.text = when {
            !hasCompass -> "This phone has no compass, so it can't draw a map."
            counting != null -> "Walk at your normal pace, holding the phone as you would for a map. $counting steps so far."
            problem != null -> problem
            walking && o == null -> "No WiFi here. That's marked with a cross. Keep walking."
            walking && o != null && !sameNetwork(o) -> "Your phone joined ${o.label}. Switch back to ${map.ssid} to go on."
            walking && map.steps < 10 -> "Walk slowly through your home. Hold the phone flat, pointing the way you walk."
            walking && map.labels.isNotEmpty() && map.returns == 0 -> "Each time you pass a room again, tap I'm in… and choose Back in. That straightens the map."
            walking -> "Tap I'm in… in each room to name it. Go everywhere you use WiFi, then tap Finish."
            paused -> "Paused, because you left the app. Go back to where the arrow is, then tap Resume."
            map.steps == 0 && o == null -> "Connect to your WiFi first. The map follows the network you're on."
            map.steps == 0 -> "Walk through your home to see where the signal is strong, and where it dies."
            else -> listOfNotNull(rooms, if (best != null) "The strongest spot is usually near the router or an extender." else null).joinToString(" ")
                .ifEmpty { "Walk finished. It was too short to show much: try a longer one." }
        }
        view.contentDescription = "Map of your walk. " + listOfNotNull(rooms, msg.text).distinct().joinToString(" ")
    }
}

val ROOMS = listOf("Living room", "Kitchen", "Bedroom", "Second bedroom", "Office", "Bathroom", "Hallway", "Garden")

/** Fix my WiFi: one tap tests the spot you're in (signal, router, internet, speed) and says what to do. Rooms are kept and compared. */
class RoomsPage(a: Activity, box: LinearLayout, private val report: () -> String) : Page(a, box) {
    private val prefs = a.getSharedPreferences("rooms", Activity.MODE_PRIVATE)
    var rooms: List<Room> = Rooms.parse(prefs.getString("rooms", null)); private set
    private var own: Ap? = null
    private var home: String? = rooms.maxByOrNull { it.at }?.ssid      // the network being measured, also while out of its reach
    private var measuring: String? = null
    private var testing = false
    private var run = 0                 // answers from an abandoned test are ignored
    private var net: NetResult? = null
    /** Runs the connection test, or returns null without WiFi. Blocking. Tests replace both. */
    internal var tester: ((String) -> Unit) -> NetResult? = { say -> NetCheck.wifiNetwork(a)?.let { NetCheck.run(a.applicationContext, it, say) } }
    internal var background: (() -> Unit) -> Unit = { Thread(it).start() }
    private var ticks = 0
    private var band = ""
    private val got = ArrayList<Int?>()
    private val name: EditText
    private val go: Button
    private val bar: ProgressBar
    private val msg: TextView
    private val listCard: LinearLayout
    private val result: LinearLayout

    init {
        val c = card()
        c.text("Fix my WiFi", 20f, R.color.ink, bold = true)
        c.text("Go where it's bad and tap Test here. Then test the room with the router, and compare.", 14f, top = 4)
        name = EditText(a).apply {
            hint = "Room name (optional)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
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
        go = button("Test here", primary = true) { start(name.text.toString()) }
        c.wide(go)
        bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = SECONDS; progressTintList = ColorStateList.valueOf(a.getColor(R.color.phos)); visibility = View.GONE
        }
        c.addView(bar, LinearLayout.LayoutParams(MATCH, px(8)).apply { topMargin = px(12) })
        msg = c.text("", 16f, R.color.ink, top = 8).live().apply { visibility = View.GONE }
        result = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        c.addView(result)
        c.text("Takes about 15 seconds. Move the phone around a little meanwhile. Each test downloads up to 25 MB from Cloudflare over WiFi, never mobile data.", 13f, R.color.dim3, top = 12)
        listCard = card()
        showList()
    }

    private fun say(s: String?) { msg.text = s; msg.visibility = if (s == null) View.GONE else View.VISIBLE }

    fun start(room: String) {
        if (measuring != null) return
        problem?.let { return say(it) }
        if (home == null) return say("Connect to your WiFi first.")
        (a.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(name.windowToken, 0)
        name.clearFocus()
        measuring = room.trim().ifEmpty { "Spot ${(1..99).first { n -> rooms.none { it.name == "Spot $n" } }}" }
        ticks = 0; got.clear(); net = null; result.removeAllViews()
        bar.progress = 0; bar.visibility = View.VISIBLE; go.enable(false)
        say(if (own == null) "You're not on WiFi here. Waiting to see if your phone can connect…" else "Testing $measuring…")
        box.requestRectangleOnScreen(android.graphics.Rect(0, 0, 1, 1))
        if (own == null) return
        testing = true
        val mine = ++run
        background {
            val r = runCatching { tester { s -> a.runOnUiThread { if (run == mine && measuring != null) this.say(s) } } }.getOrNull()
            a.runOnUiThread { if (run == mine) { net = r; testing = false } }
        }
    }

    fun cancel() { measuring?.let { name.setText(it); finish("Stopped because you left the app. Tap Test here to start $it again.") } }

    private fun finish(words: String) { measuring = null; testing = false; run++; bar.visibility = View.GONE; go.enable(true); say(words) }

    fun onTick() {
        val room = measuring ?: return
        problem?.let { return finish(it) }
        val o = own
        if (o != null && o.ssid != home) return finish("Your phone joined ${o.label} instead. Switch back and test again.")
        ticks++; bar.progress = ticks
        if (ticks > SETTLE) got += o?.rssi        // the first seconds may still show the previous spot
        if (o != null) band = o.band
        if (ticks < SECONDS || (testing && ticks < GIVE_UP)) return
        val live = got.filterNotNull()
        // off WiFi for most of the time means it doesn't work here, and that's a result worth keeping
        val avg = if (live.size * 2 < got.size) NO_SIGNAL else live.average()
        val dead = avg <= NO_SIGNAL
        val r = net?.takeIf { !dead }
        // judge by the whole 12 seconds, not the one moment the test ended
        val found = r?.let { NetCheck.verdict(NetResult(it.routerMs, it.routerLoss, it.netMs, it.netLoss, it.mbps, it.names, avg.roundToInt())) }
        rooms = Rooms.add(rooms, room, home!!, if (avg <= NO_SIGNAL) "" else band, avg, System.currentTimeMillis(), net?.mbps, found)
        save(); name.setText(""); box.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        finish("$room is saved below.")
        result.finding(found ?: if (dead) Finding(Level.WARN, "No connection here", "This is a dead spot. Test the next rooms to see where the signal ends.")
            else if (avg > -70) Finding(Level.NOTE, "The signal is good here", "The internet test couldn't run, so this is about the signal only.")
            else Finding(Level.WARN, "The signal is weak here", "The internet test couldn't run, so this is about the signal only."), big = true)
        if (r != null) for ((k, v) in lines(r) + ("Signal" to "${qualityWord(avg)}, ${dbm(avg.roundToInt())} dBm")) {
            val row = LinearLayout(a).apply { setPadding(px(28), px(8), 0, 0) }
            row.addView(TextView(a).apply { text = k; textSize = 14f; setTextColor(a.getColor(R.color.dim)) }, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(TextView(a).apply { text = v; textSize = 15f; setTextColor(a.getColor(R.color.ink)); setTypeface(null, Typeface.BOLD) })
            result.addView(row)
        }
    }

    private fun lines(r: NetResult): List<Pair<String, String>> {
        fun ms(v: Double?, loss: Double) = if (v == null) "no answer" else "${v.roundToInt().coerceAtLeast(1)} ms" + if (loss > 0.05) ", ${(loss * 100).roundToInt()}% lost" else ""
        return listOf("Download" to (r.mbps?.let { "about ${NetCheck.speedText(it)} Mbps" } ?: "couldn't measure"),
            "Router delay" to ms(r.routerMs, r.routerLoss), "Internet delay" to ms(r.netMs, r.netLoss))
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
            l.text(listOfNotNull(if (r.ssid != home) r.ssid.ifEmpty { "Hidden network" } else null, if (r.dead) null else "${dbm(r.avg.roundToInt())} dBm on ${r.band}", r.mbps?.let { "${NetCheck.speedText(it)} Mbps" },
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(r.at)) + if (Rooms.outdated(r, rooms)) " (older reading)" else "").joinToString(" · "), 13f, R.color.dim3, top = 2)
            val acts = LinearLayout(a)
            if (r.ssid == home) acts.addView(button("Test again") { start(r.name) }.apply { contentDescription = "Test ${r.name} again" }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = px(8) })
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

    companion object { const val SECONDS = 12; const val SETTLE = 3; const val GIVE_UP = 40 }
}

/** Router channel: one line of advice; the chart is there for whoever wants it. */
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
        c.text("Router channel", 20f, R.color.ink, bold = true)
        advice = c.text("", 16f, R.color.ink, bold = true, top = 6)
        how = c.text("", 14f, top = 6)
        val more = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        c.wide(button("Show details") { b -> val open = more.visibility != View.VISIBLE; more.visibility = if (open) View.VISIBLE else View.GONE; b.text = if (open) "Hide details" else "Show details" })
        c.addView(more)
        more.text("For the best answer, stand next to your router.", 14f, top = 12)
        more.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })
        more.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })
        more.text("Each hump is a network: taller is stronger, wider uses more of the band. Humps that overlap yours slow each other down.", 13f, R.color.dim3, top = 8)
        loads = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        more.addView(loads, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(16) })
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

/** Is this network protected? */
class SafetyPage(a: Activity, box: LinearLayout) : Page(a, box) {
    private val safety = card()
    private var shown = ""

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
