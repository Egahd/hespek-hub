package com.hespek.present

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Tiny persistence layer: settings, per-app passes and daily counters. */
object Prefs {
    val DEFAULT_APPS = setOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",      // TikTok
        "com.ss.android.ugc.trill",      // TikTok (some regions)
        "com.google.android.youtube",
        "com.twitter.android",           // X
        "com.reddit.frontpage",
        "com.facebook.katana",
        "com.snapchat.android",
        "com.pinterest",
    )

    private fun sp(c: Context): SharedPreferences =
        c.getSharedPreferences("present", Context.MODE_PRIVATE)

    fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    fun isEnabled(c: Context) = sp(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, on: Boolean) = sp(c).edit().putBoolean("enabled", on).apply()

    fun guarded(c: Context): Set<String> =
        sp(c).getStringSet("guarded", null)?.toSet() ?: DEFAULT_APPS

    fun setGuarded(c: Context, apps: Set<String>) =
        sp(c).edit().putStringSet("guarded", HashSet(apps)).apply()

    fun passUntil(c: Context, pkg: String) = sp(c).getLong("pass_$pkg", 0L)
    fun setPassUntil(c: Context, pkg: String, until: Long) =
        sp(c).edit().putLong("pass_$pkg", until).apply()

    fun get(c: Context, key: String) = sp(c).getInt(key, 0)
    fun inc(c: Context, key: String, by: Int = 1): Int {
        val v = get(c, key) + by
        sp(c).edit().putInt(key, v).apply()
        return v
    }

    // Keys
    fun kGates(day: String = today()) = "gates_$day"          // pauses shown
    fun kBack(day: String = today()) = "back_$day"            // chose life instead
    fun kMinutes(day: String = today()) = "mins_$day"         // minutes granted
    fun kOpens(pkg: String, day: String = today()) = "opens_${pkg}_$day"
    const val K_BACK_TOTAL = "back_total"

    /**
     * Counts a real turn-back from a feed app. Only a turn-back from an actual app counts, and
     * a repeat on the same app within 10 minutes doesn't count again, so the garden, the
     * streak and Insights measure behaviour, not button presses.
     */
    fun choseLife(c: Context, pkg: String) {
        val now = System.currentTimeMillis()
        val key = "cl_last_$pkg"
        val repeat = now - sp(c).getLong(key, 0L) < 10 * 60_000L
        sp(c).edit().putLong(key, now).apply()
        log(c, pkg, BACK)
        if (!repeat) {
            inc(c, kBack())
            inc(c, K_BACK_TOTAL)
        }
        PresenceWidget.refresh(c)
    }

    // ── Intervention settings
    /** "quick" = short breath then choose (one-sec style); "deep" = escalating breath + intention flow. */
    fun style(c: Context): String = sp(c).getString("style", "quick") ?: "quick"
    fun setStyle(c: Context, v: String) = sp(c).edit().putString("style", v).apply()
    fun quickSeconds(c: Context) = sp(c).getInt("quick_secs", 3)
    fun setQuickSeconds(c: Context, v: Int) = sp(c).edit().putInt("quick_secs", v).apply()
    fun askDuration(c: Context) = sp(c).getBoolean("ask_duration", false)
    fun setAskDuration(c: Context, v: Boolean) = sp(c).edit().putBoolean("ask_duration", v).apply()

    // ── Event log: "time,package,kind" lines, kept for 8 days.
    const val ATTEMPT = 'a'   // tried to open a guarded app (pause shown)
    const val OPENED = 'o'    // continued into the app
    const val BACK = 'b'      // chose not to open it

    data class Event(val time: Long, val pkg: String, val kind: Char)

    @Synchronized
    fun log(c: Context, pkg: String, kind: Char) {
        val now = System.currentTimeMillis()
        val cutoff = now - 8L * 24 * 3600 * 1000
        val kept = events(c).filter { it.time >= cutoff }
            .joinToString("\n") { "${it.time},${it.pkg},${it.kind}" }
        val line = "$now,$pkg,$kind"
        if (kind == OPENED) inc(c, "opened_${today()}")
        sp(c).edit().putString("log", if (kept.isEmpty()) line else "$kept\n$line").apply()
    }

    fun events(c: Context): List<Event> =
        (sp(c).getString("log", "") ?: "").lineSequence().mapNotNull { l ->
            val p = l.split(',')
            if (p.size == 3 && p[2].isNotEmpty()) p[0].toLongOrNull()?.let { Event(it, p[1], p[2][0]) } else null
        }.toList()

    fun attempts24h(c: Context, pkg: String): Int {
        val since = System.currentTimeMillis() - 24L * 3600 * 1000
        return events(c).count { it.pkg == pkg && it.kind == ATTEMPT && it.time >= since }
    }

    // ── Focus hours: guarded apps are blocked (hold to override) inside this window.
    fun focusOn(c: Context) = sp(c).getBoolean("focus_on", false)
    fun setFocusOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("focus_on", v).apply()
    fun focusStart(c: Context) = sp(c).getInt("focus_start", 9)     // hour 0..23
    fun focusEnd(c: Context) = sp(c).getInt("focus_end", 17)
    fun setFocusHours(c: Context, start: Int, end: Int) =
        sp(c).edit().putInt("focus_start", start).putInt("focus_end", end).apply()
    fun focusWeekdaysOnly(c: Context) = sp(c).getBoolean("focus_weekdays", true)
    fun setFocusWeekdaysOnly(c: Context, v: Boolean) = sp(c).edit().putBoolean("focus_weekdays", v).apply()

    fun inFocus(c: Context, now: Calendar = Calendar.getInstance()): Boolean {
        if (!focusOn(c)) return false
        val dow = now.get(Calendar.DAY_OF_WEEK)
        if (focusWeekdaysOnly(c) && (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY)) return false
        val h = now.get(Calendar.HOUR_OF_DAY)
        val a = focusStart(c)
        val b = focusEnd(c)
        return if (a == b) false else if (a < b) h in a until b else (h >= a || h < b)
    }

    // ── Daily allowance (minutes per app per day; 0 = no allowance)
    fun allowance(c: Context, pkg: String) = sp(c).getInt("allow_$pkg", 0)
    fun setAllowance(c: Context, pkg: String, minutes: Int) = sp(c).edit().putInt("allow_$pkg", minutes).apply()
    /** Whether we've already interrupted a session today because the allowance ran out. */
    fun overNotified(c: Context, pkg: String) = sp(c).getBoolean("over_${pkg}_${today()}", false)
    fun setOverNotified(c: Context, pkg: String) = sp(c).edit().putBoolean("over_${pkg}_${today()}", true).apply()

    // ── Plant stage, from lifetime "chose life" total.
    val STAGES = listOf("Seed", "Sprout", "Seedling", "Flowering", "Young tree", "Tree")
    private val STAGE_AT = intArrayOf(0, 1, 10, 40, 100, 250)
    fun stage(c: Context): Int {
        val t = get(c, K_BACK_TOTAL)
        return STAGE_AT.indexOfLast { t >= it }.coerceAtLeast(0)
    }
    fun nextStageAt(stage: Int): Int? = STAGE_AT.getOrNull(stage + 1)

    /** Today you let more through than you turned back (after at least 3 pauses). */
    fun wilting(c: Context): Boolean {
        val since = startOfToday()
        val today = events(c).filter { it.time >= since }
        val back = today.count { it.kind == BACK }
        val opened = today.count { it.kind == OPENED }
        return back + opened >= 3 && opened > back
    }

    fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    // ── If-then plans (implementation intentions)
    /** pkg is a package name or "any". Reads as: If I reach for {app} when {situation}, then I'll {action}. */
    data class Plan(val id: Long, val pkg: String, val situation: String, val action: String)

    fun plans(c: Context): List<Plan> = try {
        val a = JSONArray(sp(c).getString("plans", "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Plan(o.getLong("id"), o.getString("pkg"), o.getString("situation"), o.getString("action"))
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun savePlans(c: Context, plans: List<Plan>) {
        val a = JSONArray()
        plans.forEach {
            a.put(JSONObject().put("id", it.id).put("pkg", it.pkg).put("situation", it.situation).put("action", it.action))
        }
        sp(c).edit().putString("plans", a.toString()).apply()
    }

    fun addPlan(c: Context, pkg: String, situation: String, action: String) =
        savePlans(c, plans(c) + Plan(System.currentTimeMillis(), pkg, situation.trim(), action.trim()))

    fun deletePlan(c: Context, id: Long) = savePlans(c, plans(c).filter { it.id != id })

    /** A plan for this app if there is one, else a general one. */
    fun planFor(c: Context, pkg: String): Plan? {
        val all = plans(c)
        return all.filter { it.pkg == pkg }.randomOrNull() ?: all.filter { it.pkg == "any" }.randomOrNull()
    }

    // ── Appearance: "system", "light" or "dark"
    fun themeMode(c: Context): String = sp(c).getString("theme", "system") ?: "system"
    fun setThemeMode(c: Context, v: String) = sp(c).edit().putString("theme", v).apply()

    // ── Pro: feel
    fun haptics(c: Context) = sp(c).getBoolean("haptics", true)
    fun setHaptics(c: Context, v: Boolean) = sp(c).edit().putBoolean("haptics", v).apply()
    fun sounds(c: Context) = sp(c).getBoolean("sounds", true)
    fun setSounds(c: Context, v: Boolean) = sp(c).edit().putBoolean("sounds", v).apply()

    // ── Pro: strict mode (no "continue"; only a typed emergency pass, twice a day).
    // Turning it off takes 24 hours, so it's a real commitment and not a one-tap exit.
    private const val STRICT_COOLDOWN_MS = 24L * 3600 * 1000
    fun strict(c: Context): Boolean {
        if (!sp(c).getBoolean("strict", false)) return false
        val offAt = sp(c).getLong("strict_off_at", 0L)
        if (offAt in 1..System.currentTimeMillis()) {
            sp(c).edit().putBoolean("strict", false).putLong("strict_off_at", 0L).apply()
            return false
        }
        return true
    }
    /** When strict mode is set to end, or 0 if it isn't ending. */
    fun strictEndsAt(c: Context) = if (strict(c)) sp(c).getLong("strict_off_at", 0L) else 0L
    fun setStrict(c: Context, v: Boolean) {
        if (v) sp(c).edit().putBoolean("strict", true).putLong("strict_off_at", 0L).apply()
        else if (strict(c) && strictEndsAt(c) == 0L) {
            sp(c).edit().putLong("strict_off_at", System.currentTimeMillis() + STRICT_COOLDOWN_MS).apply()
        }
    }

    // ── Your aim: what you'd rather be doing with the time (shown on every pause)
    fun aim(c: Context): String = sp(c).getString("aim", "") ?: ""
    fun setAim(c: Context, v: String) = sp(c).edit().putString("aim", v).apply()
    const val EMERGENCY_PER_DAY = 2
    fun emergenciesLeft(c: Context) = EMERGENCY_PER_DAY - get(c, "emerg_${today()}")
    fun useEmergency(c: Context) = inc(c, "emerg_${today()}")

    // ── Pro: accountability buddy (we never send anything; you share via your own apps)
    fun buddy(c: Context): String = sp(c).getString("buddy", "") ?: ""
    fun setBuddy(c: Context, v: String) = sp(c).edit().putString("buddy", v.trim()).apply()

    // ── Pro (full edition): pause only Shorts/Reels inside these apps instead of the whole app
    fun shortsOnly(c: Context): Set<String> = sp(c).getStringSet("shorts_only", emptySet())?.toSet() ?: emptySet()
    fun setShortsOnly(c: Context, pkg: String, on: Boolean) {
        val s = shortsOnly(c).toMutableSet()
        if (on) s += pkg else s -= pkg
        sp(c).edit().putStringSet("shorts_only", s).apply()
    }

    // ── Daily phone goal: total minutes across guarded apps (0 = none)
    fun dailyGoal(c: Context) = sp(c).getInt("daily_goal", 0)
    fun setDailyGoal(c: Context, v: Int) = sp(c).edit().putInt("daily_goal", v).apply()

    // ── Bedtime wind-down
    fun bedtimeOn(c: Context) = sp(c).getBoolean("bed_on", false)
    fun setBedtimeOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("bed_on", v).apply()
    fun bedStart(c: Context) = sp(c).getInt("bed_start", 22)
    fun bedEnd(c: Context) = sp(c).getInt("bed_end", 7)
    fun setBedHours(c: Context, start: Int, end: Int) =
        sp(c).edit().putInt("bed_start", start).putInt("bed_end", end).apply()

    fun inBedtime(c: Context, now: Calendar = Calendar.getInstance()): Boolean {
        if (!bedtimeOn(c)) return false
        val h = now.get(Calendar.HOUR_OF_DAY)
        val a = bedStart(c)
        val b = bedEnd(c)
        return if (a == b) false else if (a < b) h in a until b else (h >= a || h < b)
    }

    // ── Phone-diet checklist
    fun checked(c: Context, id: String) = sp(c).getBoolean("guide_$id", false)
    fun setChecked(c: Context, id: String, v: Boolean) = sp(c).edit().putBoolean("guide_$id", v).apply()

    // ── Backup / restore: every stored value as JSON.
    fun exportJson(c: Context): String {
        val root = JSONObject()
        root.put("app", "present")
        root.put("version", 1)
        val data = JSONObject()
        for ((k, v) in sp(c).all) {
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            data.put(k, e)
        }
        root.put("data", data)
        return root.toString(2)
    }

    /** Replaces all data with the backup. Throws on a file that isn't a Present backup. */
    fun importJson(c: Context, json: String) {
        val root = JSONObject(json)
        require(root.optString("app") == "present") { "Not a Present backup" }
        val data = root.getJSONObject("data")
        val ed = sp(c).edit().clear()
        for (k in data.keys()) {
            val e = data.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "s" -> ed.putString(k, e.getString("v"))
                "ss" -> {
                    val a = e.getJSONArray("v")
                    ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                }
            }
        }
        ed.commit()
    }

    /** Consecutive "present days" (see [Streak]). */
    fun streak(c: Context): Int = Streak.current(c)
}
