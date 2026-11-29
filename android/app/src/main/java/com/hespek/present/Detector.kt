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

    /** Called on every foreground change and on the service's tick (for passes and limits running out). */
    @Synchronized
    fun evaluate(c: Context) {
        if (!Prefs.isEnabled(c) || !Perms.hasOverlay(c)) return
        val fg = current ?: return
        if (fg == c.packageName || fg !in Prefs.guarded(c)) return
        // Shorts/Reels-only apps open freely; the accessibility service pauses just the feed.
        if (PresenceAccessibility.running && fg in Prefs.shortsOnly(c) && fg in PresenceAccessibility.SHORTS_VIEWS) return

        val now = System.currentTimeMillis()
        val pass = Prefs.passUntil(c, fg)
        val focus = Prefs.inFocus(c)
        val bed = Prefs.inBedtime(c)
        val over = Allowance.exceeded(c, fg)

        if (now < pass) {
            // Inside a pass: only interrupt if focus hours began during an open-ended session,
            // or the daily allowance just ran out (once per day).
            val focusStarted = (focus || bed) && pass == SESSION
            val allowanceHit = over && !Prefs.overNotified(c, fg)
            if (!focusStarted && !allowanceHit) return
        }
        if (now - lastGate < 1_500) return
        lastGate = now

        val mode = when {
            focus -> GateActivity.MODE_FOCUS
            bed -> GateActivity.MODE_BEDTIME
            over -> GateActivity.MODE_ALLOWANCE
            pass in 1 until SESSION && now - pass < 90_000 -> GateActivity.MODE_TIME_UP
            else -> GateActivity.MODE_NORMAL
        }
        if (over) Prefs.setOverNotified(c, fg)
        Prefs.setPassUntil(c, fg, 0L)
        c.startActivity(
            Intent(c, GateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(GateActivity.EXTRA_PKG, fg)
                .putExtra(GateActivity.EXTRA_MODE, mode)
        )
    }

    /** The short-video player is on screen in a Shorts/Reels-only app. */
    @Synchronized
    fun onShorts(c: Context, pkg: String) {
        if (!Prefs.isEnabled(c) || !Perms.hasOverlay(c)) return
        val now = System.currentTimeMillis()
        val key = "shorts:$pkg"
        if (now < Prefs.passUntil(c, key)) return
        if (now - lastGate < 2_500) return
        lastGate = now
        Prefs.setPassUntil(c, key, 0L)
        c.startActivity(
            Intent(c, GateActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(GateActivity.EXTRA_PKG, pkg)
                .putExtra(GateActivity.EXTRA_MODE, GateActivity.MODE_SHORTS)
        )
    }

    private fun keyboard(c: Context): String? =
        Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
}
