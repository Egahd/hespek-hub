package com.hespek.present

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat

/**
 * Keeps the watcher alive. Samsung and others kill background apps; when that happens
 * the pause silently stops. Every ~15 minutes we check the watcher's heartbeat, restart
 * it if it's gone, and tell the user if Android won't let us.
 */
object Watchdog {
    private const val ALIVE_MS = 90_000L
    private const val NOTIF_ID = 45

    private fun sp(c: Context) = c.getSharedPreferences("present_watchdog", Context.MODE_PRIVATE)

    /** Called from the watcher's loop (throttled there). */
    fun beat(c: Context) {
        sp(c).edit().putLong("beat", System.currentTimeMillis()).apply()
    }

    fun lastBeat(c: Context) = sp(c).getLong("beat", 0L)
    fun alive(c: Context) = System.currentTimeMillis() - lastBeat(c) < ALIVE_MS

    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        am.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            PendingIntent.getBroadcast(
                c, 7, Intent(c, WatchdogReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
    }

    fun check(c: Context) {
        if (!Prefs.isEnabled(c) || !Perms.ready(c)) {
            clear(c)
            return
        }
        if (alive(c)) {
            sp(c).edit().putLong("restart_tried", 0L).apply()
            clear(c)
            return
        }
        // Not alive: try to bring it back.
        val failedBefore = sp(c).getLong("restart_tried", 0L) > 0L
        val started = try {
            GuardService.start(c)
            true
        } catch (_: Exception) {
            false   // e.g. Android refused a background start
        }
        sp(c).edit().putLong("restart_tried", System.currentTimeMillis()).apply()
        // Only nag when the screen is on (heartbeats pause in deep sleep) and a restart
        // was refused or didn't take since the last check.
        val screenOn = c.getSystemService(PowerManager::class.java).isInteractive
        if (screenOn && (!started || failedBefore)) notifyStopped(c)
    }

    private fun notifyStopped(c: Context) {
        if (!Perms.hasNotifications(c)) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("watchdog", "Present stopped", NotificationManager.IMPORTANCE_HIGH))
        val battery = Perms.ignoresBatteryLimits(c)
        val open = PendingIntent.getActivity(
            c, 8, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(
            NOTIF_ID,
            NotificationCompat.Builder(c, "watchdog")
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("⚠️ Present stopped watching")
                .setContentText(
                    if (battery) "Your phone closed it in the background. Tap to switch it back on."
                    else "Your phone put it to sleep. Tap, then set Battery to Unrestricted."
                )
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun clear(c: Context) {
        c.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            Watchdog.check(context)
        } catch (_: Exception) {
        }
    }
}
