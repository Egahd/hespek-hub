package com.hespek.wifiradar

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Over-the-air updates from the repo's "wifi-radar-latest" GitHub release (same scheme as Present).
 * CI publishes version.json next to WiFiRadar.apk; we compare its build number with ours,
 * stream the APK into a PackageInstaller session and let Android install it.
 */
object Updater {
    const val BASE = "https://github.com/Egahd/hespek-hub/releases/download/wifi-radar-latest/"
    const val APK = "WiFiRadar.apk"
    private const val PREFS = "radar_update"
    private const val AUTO_CHECK_EVERY_MS = 10L * 60 * 1000

    data class Info(val code: Int, val name: String, val notes: String)

    /** Parses version.json; returns it only if it's newer than [currentCode]. */
    fun parse(json: String, currentCode: Int): Info? {
        val o = JSONObject(json)
        val info = Info(o.getInt("versionCode"), o.optString("versionName"), o.optString("notes"))
        return if (info.code > currentCode) info else null
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Cache-Control", "no-cache")
        }

    /** Newer release or null if up to date. Throws on network errors. Call off the main thread. */
    fun checkBlocking(): Info? {
        val conn = open(BASE + "version.json?t=" + System.currentTimeMillis())
        try {
            if (conn.responseCode != 200) error("Update server returned ${conn.responseCode}")
            return parse(conn.inputStream.bufferedReader().readText(), BuildConfig.VERSION_CODE)
        } finally {
            conn.disconnect()
        }
    }

    /** True unless a check succeeded in the last 10 minutes, so a new release shows up soon after opening the app. */
    fun dueForAutoCheck(c: Context): Boolean {
        val last = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("last_check_ok", 0L)
        return System.currentTimeMillis() - last !in 0 until AUTO_CHECK_EVERY_MS
    }

    /** Call only after the server answered: a failed check must not delay the next one. */
    fun markChecked(c: Context) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("last_check_ok", System.currentTimeMillis()).apply()

    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun allowInstallIntent(c: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))

    /** Plain download link, as a fallback if the in-app install is blocked. */
    fun browserIntent() = Intent(Intent.ACTION_VIEW, Uri.parse(BASE + APK))

    /** Last failed in-app install, only if it was for a version newer than this one. */
    fun lastError(c: Context): String? {
        val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (sp.getInt("error_code", 0) > BuildConfig.VERSION_CODE) sp.getString("last_error", null) else null
    }

    /** Downloads the APK straight into an install session, then asks Android to install it. Blocking. */
    fun installBlocking(c: Context, code: Int, onProgress: (Float) -> Unit) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("pending_code", code).remove("last_error").putInt("error_code", 0).apply()
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            val conn = open(BASE + APK)
            try {
                if (conn.responseCode != 200) error("Download failed (${conn.responseCode})")
                val total = conn.contentLengthLong
                session.openWrite("wifiradar.apk", 0, if (total > 0) total else -1).use { out ->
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
            val status = PendingIntent.getBroadcast(c, 7, Intent(c, UpdateReceiver::class.java), flags)
            session.commit(status.intentSender)
        } catch (e: Exception) {
            session.abandon()
            throw e
        } finally {
            session.close()
        }
    }

    internal fun saveError(c: Context, msg: String) {
        val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        sp.edit().putString("last_error", msg).putInt("error_code", sp.getInt("pending_code", 0)).apply()
    }
}

/** Receives the install result; opens Android's confirm screen when it asks for one. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit   // Android restarts the app on the new version
            else -> Updater.saveError(context,
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Update failed")
        }
    }
}
