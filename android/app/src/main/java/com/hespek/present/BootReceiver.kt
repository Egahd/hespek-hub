package com.hespek.present

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs.isEnabled(context)) {
            try {
                GuardService.start(context)
            } catch (_: Exception) {
            }
        }
    }
}
