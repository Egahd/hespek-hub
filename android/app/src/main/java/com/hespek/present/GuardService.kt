package com.hespek.present

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Watches which app is in the foreground (via Usage Access) and, when a guarded
 * app opens without an active pass, puts the mindful pause screen in front of it.
 */
class GuardService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var usm: UsageStatsManager
    private lateinit var power: PowerManager
    private var lastQuery = 0L

    private val tick = object : Runnable {
        override fun run() {
            try {
                check()
            } catch (_: Exception) {
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        power = getSystemService(Context.POWER_SERVICE) as PowerManager
        goForeground()
        lastQuery = System.currentTimeMillis() - 60_000
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private var lastBeat = 0L

    private fun check() {
        if (!Prefs.isEnabled(this)) {
            stopSelf()
            return
        }
        val now0 = System.currentTimeMillis()
        if (now0 - lastBeat > 20_000) {
            lastBeat = now0
            Watchdog.beat(this)
            Streak.markActive(this)
        }
        if (!power.isInteractive) return
        Updater.maybeCheckInBackground(this)

        // In instant mode the accessibility service reports changes; we only tick for timers.
        if (!PresenceAccessibility.running && Perms.hasUsage(this)) {
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(lastQuery, now)
            val e = UsageEvents.Event()
            var latest: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                @Suppress("DEPRECATION")
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) latest = e.packageName
            }
            // Small overlap so late-written events are not missed.
            lastQuery = now - 2_000
            latest?.let { Detector.onForeground(this, it) }
        }
        Detector.evaluate(this)
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Presence guard", NotificationManager.IMPORTANCE_MIN)
                    .apply { description = "Keeps Present watching for mindless opens" }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val back = Prefs.get(this, Prefs.kBack())
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle("Present is on")
            .setContentText(if (back == 0) "Your attention is yours." else "You chose real life $back× today 🌱")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    companion object {
        private const val CHANNEL = "guard"
        private const val NOTIF_ID = 7
        private const val POLL_MS = 700L

        fun start(c: Context) {
            if (!Perms.ready(c)) return
            if (!Prefs.isEnabled(c)) return
            ContextCompat.startForegroundService(c, Intent(c, GuardService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, GuardService::class.java))
        }
    }
}
