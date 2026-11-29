package com.hespek.present

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            Weekly.schedule(context)
            Bedtime.schedule(context)
            Watchdog.schedule(context)
            PresenceWidget.refresh(context)
        } catch (_: Exception) {
        }
        if (Prefs.isEnabled(context)) {
            try {
                GuardService.start(context)
            } catch (_: Exception) {
            }
        }
    }
}
