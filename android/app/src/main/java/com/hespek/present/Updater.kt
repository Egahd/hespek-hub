package com.hespek.present

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Over-the-air updates from the repo's "present-latest" GitHub release.
 * CI publishes version.json next to the APKs; we compare its build number with ours,
 * download the matching APK (full or lite) and hand it to Android's PackageInstaller.
 */
object Updater {
    private const val BASE = "https://github.com/Egahd/hespek-hub/releases/download/present-latest/"
    private const val CHECK_EVERY_MS = 24L * 3600 * 1000

    data class Info(val code: Int, val name: String, val notes: String)

    private fun apkName() = if (BuildConfig.FLAVOR == "full") "Present.apk" else "Present-lite.apk"

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Cache-Control", "no-cache")
        }

    /** Returns the newer release, or null if we're up to date. Throws on network errors. */
    fun checkBlocking(): Info? {
        val conn = open(BASE + "version.json?t=" + System.currentTimeMillis())
        try {
            if (conn.responseCode != 200) error("Update server returned ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val info = Info(json.getInt("versionCode"), json.optString("versionName"), json.optString("notes"))
            return if (info.code > BuildConfig.VERSION_CODE) info else null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun check(): Info? = withContext(Dispatchers.IO) { checkBlocking() }

    /** The APK's public download link, for installing through the browser if the in-app install is blocked. */
    fun browserIntent() = Intent(Intent.ACTION_VIEW, Uri.parse(BASE + apkName()))

    /** Last failed in-app install, only if it's about a version newer than this one. */
    fun lastError(c: Context): String? {
        val sp = c.getSharedPreferences("present_update", Context.MODE_PRIVATE)
        return if (sp.getInt("error_code", 0) > BuildConfig.VERSION_CODE) sp.getString("last_error", null) else null
    }

    /** Android needs "Install unknown apps" allowed for Present before it can update itself. */
    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun allowInstallIntent(c: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))

    /** Downloads the APK straight into an install session, then asks Android to install it. */
    suspend fun install(c: Context, code: Int, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        c.getSharedPreferences("present_update", Context.MODE_PRIVATE).edit()
            .putInt("pending_code", code).remove("last_error").putInt("error_code", 0).apply()
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            val conn = open(BASE + apkName())
            try {
                if (conn.responseCode != 200) error("Download failed (${conn.responseCode})")
                val total = conn.contentLengthLong
                session.openWrite("present.apk", 0, if (total > 0) total else -1).use { out ->
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total)
                        }
                        session.fsync(out)
                    }
                }
            } finally {
                conn.disconnect()
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val status = PendingIntent.getBroadcast(c, 4, Intent(c, UpdateReceiver::class.java), flags)
            session.commit(status.intentSender)
        } catch (e: Exception) {
            session.abandon()
            throw e
        } finally {
            session.close()
        }
    }

    /** Background check (at most daily); posts a notification if there's something new. */
    fun maybeCheckInBackground(c: Context) {
        val sp = c.getSharedPreferences("present_update", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - sp.getLong("last_check", 0L) < CHECK_EVERY_MS) return
        sp.edit().putLong("last_check", now).apply()
        Thread {
            try {
                val info = checkBlocking() ?: return@Thread
                if (sp.getInt("notified_code", 0) == info.code || !Perms.hasNotifications(c)) return@Thread
                sp.edit().putInt("notified_code", info.code).apply()
                val nm = c.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(
                    c, 5, Intent(c, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                nm.notify(
                    43,
                    NotificationCompat.Builder(c, "updates")
                        .setSmallIcon(R.drawable.ic_launcher_fg)
                        .setContentTitle("Present update available")
                        .setContentText(info.notes.ifBlank { "Tap to update to ${info.name}" })
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build(),
                )
            } catch (_: Exception) {
            }
        }.start()
    }
}

/** Receives the install result; asks the user to confirm when Android requires it. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the app restarts on the new version
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Update failed"
                val sp = context.getSharedPreferences("present_update", Context.MODE_PRIVATE)
                sp.edit().putString("last_error", msg).putInt("error_code", sp.getInt("pending_code", 0)).apply()
            }
        }
    }
}
