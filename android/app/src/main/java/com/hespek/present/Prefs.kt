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

    fun choseLife(c: Context) {
        inc(c, kBack())
        inc(c, K_BACK_TOTAL)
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
