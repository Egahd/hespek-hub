package com.hespek.present

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Single source of truth for "what app is in front right now".
 * Fed instantly by [PresenceAccessibility] when enabled, otherwise by
 * [GuardService]'s usage-stats polling. Decides when to show the pause.
 */
object Detector {
    /** Pass value meaning "until you leave the app" (one-sec style continue). */
    const val SESSION = Long.MAX_VALUE

    @Volatile var current: String? = null
        private set
    private var lastGate = 0L

    private val ignored = setOf("com.android.systemui", "android", "com.android.permissioncontroller")

    @Synchronized
    fun onForeground(c: Context, pkg: String) {
        if (pkg in ignored || pkg == keyboard(c)) return
        if (pkg == current) return
        val prev = current
        current = pkg
        // Leaving a guarded app ends a "this session" pass. Our own pause screen doesn't count as leaving.
        if (prev != null && pkg != c.packageName && Prefs.passUntil(c, prev) == SESSION) {
            Prefs.setPassUntil(c, prev, 0L)
        }
        evaluate(c)
    }

    /** Called on every foreground change and on the service's tick (for timed passes running out). */
    @Synchronized
    fun evaluate(c: Context) {
        if (!Prefs.isEnabled(c) || !Perms.hasOverlay(c)) return
        val fg = current ?: return
        if (fg == c.packageName || fg !in Prefs.guarded(c)) return

        val now = System.currentTimeMillis()
        val pass = Prefs.passUntil(c, fg)
        if (now < pass) return
        if (now - lastGate < 1_500) return
        lastGate = now

        val timeUp = pass in 1 until SESSION && now - pass < 90_000
        Prefs.setPassUntil(c, fg, 0L)
        c.startActivity(
            Intent(c, GateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(GateActivity.EXTRA_PKG, fg)
                .putExtra(GateActivity.EXTRA_TIME_UP, timeUp)
        )
    }

    private fun keyboard(c: Context): String? =
        Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
}
