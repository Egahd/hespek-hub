package com.hespek.present

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.view.accessibility.AccessibilityEvent

/**
 * Optional "instant mode": the system tells us the moment a new screen opens,
 * so the pause appears before the feed has a chance to load.
 * Only window-change events are requested; screen content is never read.
 */
class PresenceAccessibility : AccessibilityService() {
    private val activityCache = HashMap<String, Boolean>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        if (Prefs.isEnabled(this)) GuardService.start(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Only count real activities, not toasts, dialogs or popups.
        if (!isActivity(pkg, cls)) return
        try {
            Detector.onForeground(this, pkg)
        } catch (_: Exception) {
        }
    }

    private fun isActivity(pkg: String, cls: String): Boolean =
        activityCache.getOrPut("$pkg/$cls") {
            try {
                packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
                true
            } catch (_: Exception) {
                false
            }
        }

    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
    }
}
