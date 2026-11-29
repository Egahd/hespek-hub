package com.hespek.present

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Haptics and little sounds for wins. Respects the user's switch and the phone's silent mode. */
object Feedback {
    private fun vibrator(c: Context): Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        c.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    /** A crisp tick for button presses. */
    fun tick(c: Context) {
        if (!Prefs.haptics(c)) return
        val v = vibrator(c) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 29) v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            else v.vibrate(VibrationEffect.createOneShot(10, 60))
        } catch (_: Exception) {
        }
    }

    /** A happy double-tap and a chime for a win; a bigger flourish for a level-up. */
    fun win(c: Context, big: Boolean) {
        if (Prefs.haptics(c)) {
            vibrator(c)?.let { v ->
                try {
                    val pattern = if (big) longArrayOf(0, 30, 60, 30, 60, 60) else longArrayOf(0, 25, 70, 40)
                    val amps = if (big) intArrayOf(0, 140, 0, 180, 0, 255) else intArrayOf(0, 120, 0, 200)
                    v.vibrate(VibrationEffect.createWaveform(pattern, amps, -1))
                } catch (_: Exception) {
                }
            }
        }
        if (Prefs.sounds(c)) {
            val audio = c.getSystemService(AudioManager::class.java)
            if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
            try {
                val mp = MediaPlayer.create(
                    c, if (big) R.raw.levelup else R.raw.win,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                    audio.generateAudioSessionId(),
                ) ?: return
                mp.setVolume(0.6f, 0.6f)
                mp.setOnCompletionListener { it.release() }
                mp.start()
            } catch (_: Exception) {
            }
        }
    }
}
