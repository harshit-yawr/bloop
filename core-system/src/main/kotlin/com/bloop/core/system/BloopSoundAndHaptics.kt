package com.bloop.core.system

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.bloop.core.data.BloopStore

/**
 * Lightweight optional SoundPool UI chimes + gentle VibrationEffect haptics.
 * Both are OFF by default so Bloop stays whisper-quiet until opted in.
 */
class BloopSoundAndHaptics(
    context: Context,
    private val store: BloopStore
) {
    private val soundPool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    private val sfxBloop = runCatching { soundPool.load(context, R.raw.sfx_bloop, 1) }.getOrDefault(0)
    private val sfxWater = runCatching { soundPool.load(context, R.raw.sfx_water, 1) }.getOrDefault(0)
    private val sfxBloom = runCatching { soundPool.load(context, R.raw.sfx_bloom, 1) }.getOrDefault(0)
    private val sfxSnap = runCatching { soundPool.load(context, R.raw.sfx_snap, 1) }.getOrDefault(0)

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
    }
}
