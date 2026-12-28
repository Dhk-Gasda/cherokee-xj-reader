package com.example.agenticcar.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Beeps on the alarm volume, which keeps sounding when the phone is on silent, and vibrates.
 * Music is lowered while a beep plays.
 */
@Singleton
class AlarmSounder @Inject constructor(@ApplicationContext private val context: Context) {

    private val audio = context.getSystemService(AudioManager::class.java)

    /** Below a third of the scale an alarm is easily lost under engine and road noise. */
    val volumeLow: Boolean
        get() = audio.getStreamVolume(AudioManager.STREAM_ALARM) * 3 < audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)

    /** Plays one burst and returns when it is over. */
    suspend fun play(level: AlertLevel) {
        val beeps = if (level == AlertLevel.CRITICAL) 6 else 3
        val onMs = if (level == AlertLevel.CRITICAL) 220 else 350
        val offMs = if (level == AlertLevel.CRITICAL) 110L else 250L
        val tone = if (level == AlertLevel.CRITICAL) ToneGenerator.TONE_CDMA_HIGH_L else ToneGenerator.TONE_CDMA_MED_L
        vibrate(level)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            .build()
        audio.requestAudioFocus(focus)
        var generator: ToneGenerator? = null
        try {
            generator = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
            repeat(beeps) {
                generator.startTone(tone, onMs)
                delay(onMs + offMs)
            }
        } catch (e: RuntimeException) {
            // ToneGenerator throws when the audio system is out of tracks. The vibration and the
            // on-screen warning still work, and the next burst tries again.
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "Alarm tone failed", e)
        } finally {
            generator?.release()
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private fun vibrate(level: AlertLevel) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        val pattern = if (level == AlertLevel.CRITICAL) longArrayOf(0, 600, 150, 600, 150, 600) else longArrayOf(0, 350, 250, 350)
        runCatching { vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1)) }
    }

    private companion object {
        const val TAG = "AlarmSounder"
    }
}
