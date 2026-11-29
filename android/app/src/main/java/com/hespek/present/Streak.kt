package com.hespek.present

import android.app.usage.UsageStatsManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Streak = consecutive "present days". A day counts when Present was watching and
 *  - you stayed within your daily goal for feed apps (if you set one), or
 *  - with no goal: you let feeds in no more often than you turned back.
 * A day where you never reached for a feed at all counts too.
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
        val goal = Prefs.dailyGoal(c)
        val minutes = if (goal > 0) guardedMinutes(c, from, to) else null
        val ok = if (goal > 0 && minutes != null) {
            minutes <= goal
        } else {
            Prefs.get(c, "opened_$day") <= Prefs.get(c, Prefs.kBack(day))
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
}
