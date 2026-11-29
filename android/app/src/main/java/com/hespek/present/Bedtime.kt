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

/** A gentle nudge when the wind-down window starts. Feeds are paused separately by the Detector. */
object Bedtime {
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = pending(c)
        if (!Prefs.bedtimeOn(c)) {
            am.cancel(pi)
            return
        }
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, Prefs.bedStart(c)); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pi)
    }

    private fun pending(c: Context) = PendingIntent.getBroadcast(
        c, 6, Intent(c, BedtimeReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun notify(c: Context) {
        if (!Perms.hasNotifications(c) || !Prefs.bedtimeOn(c)) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("bedtime", "Bedtime wind-down", NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(
            44,
            NotificationCompat.Builder(c, "bedtime")
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("🌙 Wind-down time")
                .setContentText("Feeds are paused till morning. Phone on charge outside the bedroom?")
                .setAutoCancel(true)
                .build(),
        )
    }
}

class BedtimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            Bedtime.notify(context)
        } catch (_: Exception) {
        }
        Bedtime.schedule(context)
    }
}
