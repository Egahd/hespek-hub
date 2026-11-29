package com.hespek.present

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * Full edition only. Two jobs:
 *  1. Instant pause: tells the Detector the moment a new screen opens.
 *  2. Shorts/Reels-only mode: in apps where you chose it, watches for the short-video
 *     player's view and pauses only that (best effort: apps rename their views sometimes).
 * It looks for specific view IDs only; it never reads text or what you type.
 */
class PresenceAccessibility : AccessibilityService() {
    private val activityCache = HashMap<String, Boolean>()
    private var lastShortsCheck = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        instance = this
        if (Prefs.isEnabled(this)) GuardService.start(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        try {
            when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    val cls = event.className?.toString()
                    if (cls != null && isActivity(pkg, cls)) Detector.onForeground(this, pkg)
                    checkShorts(pkg)
                }
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> checkShorts(pkg)
            }
        } catch (_: Exception) {
        }
    }

    private fun checkShorts(pkg: String) {
        val ids = SHORTS_VIEWS[pkg] ?: return
        if (pkg !in Prefs.shortsOnly(this) || pkg !in Prefs.guarded(this)) return
        val now = System.currentTimeMillis()
        if (now - lastShortsCheck < 600) return
        lastShortsCheck = now
        val root = rootInActiveWindow ?: return
        val found = ids.any { id ->
            val nodes = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
            val hit = nodes.any { it.isVisibleToUser }
            nodes.forEach { it.recycleCompat() }
            hit
        }
        if (found) Detector.onShorts(this, pkg)
    }

    @Suppress("DEPRECATION")
    private fun android.view.accessibility.AccessibilityNodeInfo.recycleCompat() {
        if (android.os.Build.VERSION.SDK_INT < 33) recycle()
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
        instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
        @Volatile private var instance: PresenceAccessibility? = null

        /** View IDs of the short-video players (as of late 2026; best effort). */
        val SHORTS_VIEWS = mapOf(
            "com.google.android.youtube" to listOf("reel_recycler", "reel_player_page_container", "reel_watch_player"),
            "com.instagram.android" to listOf("clips_viewer_view_pager", "clips_viewer_pager", "clips_video_container"),
        )

        /** Leaves Shorts/Reels by pressing Back, so you stay in the app's normal screens. */
        fun backOut() {
            val s = instance ?: return
            Handler(Looper.getMainLooper()).postDelayed({ s.performGlobalAction(GLOBAL_ACTION_BACK) }, 350)
        }
    }
}
