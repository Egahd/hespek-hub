package com.hespek.present

import android.app.usage.UsageStatsManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Streak = consecutive "present days". A day counts when Present was watching and
 *  - you stayed within your daily goal for feed apps (if you set one), or
 *  - with no goal: you spent at least 30% less time in feeds than your first days, or
 *  - before your first days are measured: you let feeds in no more often than you turned back.
 */
object Streak {
    private fun sp(c: Context) = c.getSharedPreferences("present", Context.MODE_PRIVATE)
    private val fmt get() = SimpleDateFormat("yyyyMMdd", Locale.US)

    /** Called by the watcher: marks today as a day Present was on duty. */
    fun markActive(c: Context) {
        val key = "active_${Prefs.today()}"
        if (!sp(c).getBoolean(key, false)) sp(c).edit().putBoolean(key, true).apply()
    }

    private fun startOf(cal: Calendar): Long = (cal.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun guardedMinutes(c: Context, from: Long, to: Long): Long? {
        if (!Perms.hasUsage(c)) return null
        return try {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val stats = usm.queryAndAggregateUsageStats(from, to)
            Prefs.guarded(c).sumOf { stats[it]?.totalTimeInForeground ?: 0L } / 60_000
        } catch (_: Exception) {
            null
        }
    }

    /** true/false for a day Present watched; null if it wasn't running that day. */
    fun dayOk(c: Context, cal: Calendar): Boolean? {
        val day = fmt.format(cal.time)
        val today = day == Prefs.today()
        if (!sp(c).getBoolean("active_$day", false)) return null
        if (!today) sp(c).getInt("dayok_$day", -1).let { if (it >= 0) return it == 1 }

        val from = startOf(cal)
        val to = if (today) System.currentTimeMillis() else from + 24L * 3600 * 1000
        // A good day is judged on minutes, not taps: within your goal, or (no goal) at least
        // 30% under your starting average once that's known. Only before either exists does
        // it fall back to "let in no more often than you turned back".
        val goal = Prefs.dailyGoal(c)
        val minutes = guardedMinutes(c, from, to)
        val base = if (goal > 0) null else baselineMinutes(c)
        val ok = when {
            goal > 0 && minutes != null -> minutes <= goal
            base != null && base > 0 && minutes != null -> minutes <= base * 7 / 10
            else -> Prefs.get(c, "opened_$day") <= Prefs.get(c, Prefs.kBack(day))
        }
        // Past days are final; remember the verdict (usage history doesn't last forever).
        if (!today) sp(c).edit().putInt("dayok_$day", if (ok) 1 else 0).apply()
        return ok
    }

    /** Current streak, including today if today is going well so far. */
    fun current(c: Context): Int {
        val cal = Calendar.getInstance()
        val todayOk = dayOk(c, cal)
        if (todayOk == false) return 0
        var n = if (todayOk == true) 1 else 0
        var guard = 0
        while (guard++ < 400) {
            cal.add(Calendar.DAY_OF_YEAR, -1)
            if (dayOk(c, cal) == true) n++ else break
        }
        return n
    }

    private fun activeDays(c: Context): List<String> =
        sp(c).all.keys.filter { it.startsWith("active_") }.map { it.removePrefix("active_") }.sorted()

    /**
     * Your starting point: average minutes a day in guarded apps over your first 3 days with
     * Present on. Fixed once those days are over (so it never drifts). null until known.
     */
    fun baselineMinutes(c: Context): Long? {
        sp(c).getLong("baseline_min", -1L).let { if (it >= 0) return it }
        val days = activeDays(c).filter { it != Prefs.today() }.take(3)
        if (days.isEmpty()) return null
        val minutes = days.mapNotNull { d ->
            val cal = Calendar.getInstance().apply { time = fmt.parse(d)!! }
            val from = startOf(cal)
            guardedMinutes(c, from, from + 24L * 3600 * 1000)
        }
        if (minutes.isEmpty()) return null
        val avg = minutes.sum() / minutes.size
        if (days.size == 3) sp(c).edit().putLong("baseline_min", avg).apply()
        return avg
    }

    /** Days Present watched where you stayed in control. The garden's lasting features grow from these. */
    fun goodDays(c: Context): Int = activeDays(c).count { d ->
        val cal = Calendar.getInstance().apply { time = fmt.parse(d)!! }
        dayOk(c, cal) == true
    }
}
