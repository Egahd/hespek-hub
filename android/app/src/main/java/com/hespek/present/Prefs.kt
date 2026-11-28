package com.hespek.present

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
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

    fun choseLife(c: Context, pkg: String? = null) {
        inc(c, kBack())
        inc(c, K_BACK_TOTAL)
        if (pkg != null) log(c, pkg, BACK)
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

    /** Consecutive days (ending today or yesterday) where you stepped away at least once. */
    fun streak(c: Context): Int {
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val cal = java.util.Calendar.getInstance()
        if (get(c, kBack(fmt.format(cal.time))) == 0) cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        var n = 0
        while (get(c, kBack(fmt.format(cal.time))) > 0 && n < 3650) {
            n++
            cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        }
        return n
    }
}
