package com.hespek.present

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.util.Calendar

/** A reflection on the last 7 days, shown in Insights and sent as a Sunday-evening notification. */
object Weekly {
    data class Summary(
        val attempts: Int,
        val back: Int,
        val opened: Int,
        val topApp: String?,
        val topAppAttempts: Int,
        val peakHour: Int?,
        val bestDay: String?,
    ) {
        val backPct: Int? get() = if (back + opened == 0) null else back * 100 / (back + opened)
    }

    fun summary(c: Context): Summary {
        val since = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        val week = Prefs.events(c).filter { it.time >= since }
        val attempts = week.filter { it.kind == Prefs.ATTEMPT }
        val top = attempts.groupingBy { it.pkg }.eachCount().maxByOrNull { it.value }
        val cal = Calendar.getInstance()
        val peak = attempts.groupingBy { cal.timeInMillis = it.time; cal.get(Calendar.HOUR_OF_DAY) }
            .eachCount().maxByOrNull { it.value }?.key
        val dayFmt = java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault())
        val best = week.filter { it.kind == Prefs.BACK }
            .groupingBy { dayFmt.format(it.time) }.eachCount().maxByOrNull { it.value }?.key
        return Summary(
            attempts = attempts.size,
            back = week.count { it.kind == Prefs.BACK },
            opened = week.count { it.kind == Prefs.OPENED },
            topApp = top?.key?.let { GateActivity.appLabel(c, it) },
            topAppAttempts = top?.value ?: 0,
            peakHour = peak,
            bestDay = best,
        )
    }

    /** Plain-language sentences for the reflection card / notification. */
    fun lines(s: Summary): List<String> {
        if (s.attempts == 0) return listOf("A quiet week — no pauses at all. Either you're doing great, or Present isn't switched on.")
        val out = mutableListOf<String>()
        out += "You reached for a feed ${s.attempts} time${if (s.attempts == 1) "" else "s"} and planted ${s.back} instead" +
            (s.backPct?.let { " ($it%)." } ?: ".")
        if (s.topApp != null) out += "${s.topApp} pulled hardest: ${s.topAppAttempts} attempt${if (s.topAppAttempts == 1) "" else "s"}."
        if (s.peakHour != null) out += "Your riskiest hour was around ${"%02d".format(s.peakHour)}:00 — plan something real for then."
        if (s.bestDay != null) out += "${s.bestDay} was your most present day."
        return out
    }

    /** Share sheet with this week's summary, for sending to an accountability buddy. */
    fun shareIntent(c: Context): Intent {
        val buddy = Prefs.buddy(c)
        val text = (if (buddy.isNotBlank()) "Hey $buddy, my week with Present:\n" else "My week with Present:\n") +
            lines(summary(c)).joinToString("\n") { "• $it" } +
            "\nStreak: ${Prefs.streak(c)} good day(s)" +
            (Streak.baselineMinutes(c)?.let { base -> Allowance.totalGuardedMinutes(c)?.let { t -> "\nFeeds today: $t min (I started at $base min/day)" } } ?: "")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        return Intent.createChooser(send, if (buddy.isNotBlank()) "Send your week to $buddy" else "Share your week")
    }

    private const val CHANNEL = "weekly"

    /** Schedules the next Sunday 19:00 reflection (inexact; no special permission needed). */
    fun schedule(c: Context) {
        val next = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY)
            set(Calendar.HOUR_OF_DAY, 19); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.WEEK_OF_YEAR, 1)
        }
        val am = c.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending(c))
    }

    private fun pending(c: Context) = PendingIntent.getBroadcast(
        c, 2, Intent(c, WeeklyReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun notify(c: Context) {
        if (!Perms.hasNotifications(c)) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Weekly reflection", NotificationManager.IMPORTANCE_DEFAULT))
        val s = summary(c)
        val text = lines(s).joinToString(" ")
        val open = PendingIntent.getActivity(
            c, 3, Intent(c, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, "insights"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Your week, honestly")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply {
                val buddy = Prefs.buddy(c)
                if (buddy.isNotBlank()) {
                    addAction(
                        0, "Send to $buddy",
                        PendingIntent.getActivity(c, 9, shareIntent(c), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                    )
                }
            }
            .build()
        nm.notify(42, n)
    }
}

class WeeklyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            Weekly.notify(context)
        } catch (_: Exception) {
        }
        Weekly.schedule(context)
    }
}
