package com.bloop.core.system

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.SystemClock
import com.bloop.core.data.ChimeTone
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

    private val app = context.applicationContext
    private val notifAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val notifPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(notifAttributes)
        .build()

    private val sfxBloop = runCatching { soundPool.load(context, R.raw.sfx_bloop, 1) }.getOrDefault(0)
    private val sfxWater = runCatching { soundPool.load(context, R.raw.sfx_water, 1) }.getOrDefault(0)
    private val sfxBloom = runCatching { soundPool.load(context, R.raw.sfx_bloom, 1) }.getOrDefault(0)
    private val sfxSnap = runCatching { soundPool.load(context, R.raw.sfx_snap, 1) }.getOrDefault(0)
    private val resources = mapOf(
        ChimeTone.PIXEL to R.raw.sfx_notif_chime,
        ChimeTone.DROP to R.raw.sfx_notif_drop,
        ChimeTone.STAR to R.raw.sfx_notif_star
    )
    private val samples = resources.mapValues { (_, res) ->
        runCatching { notifPool.load(app, res, 1) }.getOrDefault(0)
    }
    private var lastNotifChimeMs: Long? = null
    private var previewStream = 0
    private var fallback: MediaPlayer? = null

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

    enum class ChimeResult(val message: String?) {
        PLAYED(null), SKIPPED(null),
        BACKUP("Phone tone unavailable. Playing Pixel instead."),
        QUIET("Phone is in silent or vibrate mode"),
        DND("Do Not Disturb is on"),
        MUTED("Turn up Android notification volume"),
        SILENT_TONE("Android’s default notification sound is set to Silent"),
        FAILED("Couldn’t play the chime. Check sound output.")
    }

    fun playNotifChime(): ChimeResult = playChime(preview = false)

    fun previewNotifChime(): ChimeResult = playChime(preview = true)

    @Synchronized
    private fun playChime(preview: Boolean): ChimeResult {
        val settings = store.current
        val now = SystemClock.elapsedRealtime()
        if (!preview && (!settings.notificationSoundsEnabled ||
                lastNotifChimeMs?.let { now - it < NOTIF_COOLDOWN_MS } == true)) {
            return ChimeResult.SKIPPED
        }
        if (audioManager?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return ChimeResult.QUIET
        if (notifManager?.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            return ChimeResult.DND
        }
        if (audioManager.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) return ChimeResult.MUTED

        val tone = settings.notificationTone
        val gain = settings.notificationVolume.coerceIn(10, 100) / 100f
        if (previewStream != 0) notifPool.stop(previewStream)
        previewStream = 0
        fallback?.release()
        fallback = null
        if (tone == ChimeTone.PHONE) {
            val uri = settings.phoneNotificationUri?.let { Uri.parse(it) }
                ?.takeIf { it.scheme == "content" && it.authority == "media" }
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (RingtoneManager.isDefault(uri) &&
                runCatching { RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_NOTIFICATION) == null }.getOrDefault(false)
            ) return ChimeResult.SILENT_TONE
            val phone = runCatching { MediaPlayer.create(app, uri, null, notifAttributes, 0) }.getOrNull()
            if (startPlayer(phone, gain)) {
                if (!preview) lastNotifChimeMs = now
                return ChimeResult.PLAYED
            }
        }
        val builtIn = if (tone == ChimeTone.PHONE) ChimeTone.PIXEL else tone
        val sample = samples.getValue(builtIn)
        val stream = if (sample == 0) 0 else runCatching {
            notifPool.play(sample, gain, gain, 1, 0, 1f)
        }.getOrDefault(0)
        // SoundPool.load is asynchronous. A first arrival can beat sample decoding.
        if (stream == 0 && !playFallback(resources.getValue(builtIn), gain)) return ChimeResult.FAILED
        if (preview) previewStream = stream else lastNotifChimeMs = now
        return if (tone == ChimeTone.PHONE) ChimeResult.BACKUP else ChimeResult.PLAYED
    }

    private fun playFallback(res: Int, gain: Float): Boolean {
        val player = runCatching { MediaPlayer.create(app, res, notifAttributes, 0) }.getOrNull() ?: return false
        return startPlayer(player, gain)
    }

    private fun startPlayer(player: MediaPlayer?, gain: Float): Boolean {
        player ?: return false
        fallback = player
        return runCatching {
            player.setVolume(gain, gain)
            player.setOnCompletionListener { clearFallback(it) }
            player.setOnErrorListener { mp, _, _ -> clearFallback(mp); true }
            player.start()
            true
        }.getOrElse {
            clearFallback(player)
            false
        }
    }

    @Synchronized
    private fun clearFallback(player: MediaPlayer) {
        if (fallback === player) {
            player.release()
            fallback = null
        }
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

    @Synchronized
    fun release() {
        fallback?.let { clearFallback(it) }
        runCatching { soundPool.release() }
        runCatching { notifPool.release() }
    }

    companion object {
        private const val NOTIF_COOLDOWN_MS = 1_500L
    }
}
