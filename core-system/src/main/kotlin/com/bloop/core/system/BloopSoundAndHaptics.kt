package com.bloop.core.system

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.bloop.core.data.BloopStore

/**
 * Sub-5ms SoundPool audio chimes + crisp VibrationEffect haptic primitives.
 * UI interaction chimes honor `soundsEnabled`; incoming notification chimes honor the
 * separate `notificationSoundsEnabled` toggle + ringer mode (Silent/Vibrate) + DND + burst cooldown.
 */
class BloopSoundAndHaptics(
    context: Context,
    private val store: BloopStore
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private val soundPool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    // Separate SoundPool on USAGE_NOTIFICATION so the user's Notification volume slider controls it!
    private val notifPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    private val sfxBloop = runCatching { soundPool.load(context, R.raw.sfx_bloop, 1) }.getOrDefault(0)
    private val sfxWater = runCatching { soundPool.load(context, R.raw.sfx_water, 1) }.getOrDefault(0)
    private val sfxBloom = runCatching { soundPool.load(context, R.raw.sfx_bloom, 1) }.getOrDefault(0)
    private val sfxSnap = runCatching { soundPool.load(context, R.raw.sfx_snap, 1) }.getOrDefault(0)
    private val sfxNotifChime = runCatching { notifPool.load(context, R.raw.sfx_notif_chime, 1) }.getOrDefault(0)

    @Volatile private var lastNotifChimeMs = 0L

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }.getOrNull()

    fun playBloop() {
        playSound(sfxBloop, 0.35f)
        hapticClick()
    }

    fun playWater() {
        playSound(sfxWater, 0.38f)
        hapticClick()
    }

    fun playBloom() {
        playSound(sfxBloom, 0.40f)
        hapticConfirm()
    }

    fun playSnap() {
        playSound(sfxSnap, 0.30f)
        hapticTick()
    }

    fun playTick() {
        hapticTick()
    }

    /** Plays the soft 2-note pixel notification chime if enabled, not in Silent/Vibrate/DND, and cooled down. */
    fun playNotifChime() {
        if (!store.current.notificationSoundsEnabled || sfxNotifChime == 0) return
        val now = System.currentTimeMillis()
        if (now - lastNotifChimeMs < NOTIF_COOLDOWN_MS) return
        val ringer = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringer != AudioManager.RINGER_MODE_NORMAL) return
        val dnd = notifManager?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        if (dnd == NotificationManager.INTERRUPTION_FILTER_NONE || dnd == NotificationManager.INTERRUPTION_FILTER_ALARMS) return
        lastNotifChimeMs = now
        runCatching { notifPool.play(sfxNotifChime, 0.72f, 0.72f, 1, 0, 1.0f) }
    }

    /** Test button preview — plays the chime immediately regardless of cooldown. */
    fun previewNotifChime() {
        if (sfxNotifChime == 0) return
        runCatching { notifPool.play(sfxNotifChime, 0.75f, 0.75f, 1, 0, 1.0f) }
    }

    private fun playSound(id: Int, vol: Float) {
        if (!store.current.soundsEnabled || id == 0) return
        runCatching { soundPool.play(id, vol, vol, 1, 0, 1.0f) }
    }

    private fun hapticTick() {
        if (!store.current.hapticsEnabled) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                vibrator?.vibrate(VibrationEffect.createOneShot(12, 80))
            }
        }
    }

    private fun hapticClick() {
        if (!store.current.hapticsEnabled) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                vibrator?.vibrate(VibrationEffect.createOneShot(22, 130))
            }
        }
    }

    private fun hapticConfirm() {
        if (!store.current.hapticsEnabled) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                vibrator?.vibrate(
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f, 70)
                        .compose()
                )
            } else {
                hapticClick()
            }
        }
    }

    fun release() {
        runCatching { soundPool.release() }
        runCatching { notifPool.release() }
    }

    companion object {
        private const val NOTIF_COOLDOWN_MS = 1_500L
    }
}
