package com.hespek.present

import android.app.usage.UsageStatsManager
import android.content.Context

/** Today's minutes in each app, from Usage Access. Cached briefly because it's called on every tick. */
object Allowance {
    private var cache: Map<String, Long> = emptyMap()
    private var cachedAt = 0L

    fun usedMinutes(c: Context, pkg: String): Long? {
        if (!Perms.hasUsage(c)) return null
        val now = System.currentTimeMillis()
        if (now - cachedAt > 20_000) {
            cache = try {
                val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
                usm.queryAndAggregateUsageStats(Prefs.startOfToday(), now)
                    .mapValues { it.value.totalTimeInForeground }
            } catch (_: Exception) {
                emptyMap()
            }
            cachedAt = now
        }
        return (cache[pkg] ?: 0L) / 60_000
    }

    /** Today's minutes across all guarded apps (for the daily goal). */
    fun totalGuardedMinutes(c: Context): Long? {
        val guarded = Prefs.guarded(c)
        var total = 0L
        for (p in guarded) total += usedMinutes(c, p) ?: return null
        return total
    }

    fun overDailyGoal(c: Context): Boolean {
        val goal = Prefs.dailyGoal(c)
        if (goal <= 0) return false
        return (totalGuardedMinutes(c) ?: return false) >= goal
    }

    /** True when this app has an allowance and today's use has reached it. */
    fun exceeded(c: Context, pkg: String): Boolean {
        val limit = Prefs.allowance(c, pkg)
        if (limit <= 0) return false
        val used = usedMinutes(c, pkg) ?: return false
        return used >= limit
    }
}
