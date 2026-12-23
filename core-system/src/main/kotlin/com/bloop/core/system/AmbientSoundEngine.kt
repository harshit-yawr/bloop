package com.bloop.core.system

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.BloopStore
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Kotlin zero-asset, zero-network ambient focus soundscape synthesizer.
 * Streams soft low-CPU 22.05kHz PCM loops for Rain, Brown Noise, Campfire, and Evening Wind.
 */
class AmbientSoundEngine(
    private val store: BloopStore,
    private val onModeChanged: (AmbientSoundMode) -> Unit
) {
    @Volatile private var running = false
    @Volatile private var activeMode: AmbientSoundMode = AmbientSoundMode.OFF
    @Volatile private var volume01: Float = store.current.ambientVolume.coerceIn(5, 100) / 100f
    private var worker: Thread? = null
    private var track: AudioTrack? = null

    val currentMode: AmbientSoundMode get() = activeMode

    fun setMode(mode: AmbientSoundMode) {
        store.update { it.copy(ambientSound = mode) }
        if (mode == AmbientSoundMode.OFF) {
            stop()
            return
        }
        volume01 = store.current.ambientVolume.coerceIn(5, 100) / 100f
        if (running && activeMode == mode) {
            return
        }
        stopWorkerOnly()
        activeMode = mode
        onModeChanged(mode)
        running = true
        worker = thread(name = "BloopAmbient", isDaemon = true, priority = Thread.MIN_PRIORITY + 1) {
            streamLoop(mode)
        }
    }

    fun toggle(mode: AmbientSoundMode) {
        setMode(if (activeMode == mode) AmbientSoundMode.OFF else mode)
    }

    fun setVolumePercent(percent: Int) {
        val safe = percent.coerceIn(5, 100)
        volume01 = safe / 100f
        store.update { it.copy(ambientVolume = safe) }
        runCatching { track?.setVolume(volume01) }
    }

    fun stop() {
        stopWorkerOnly()
        if (activeMode != AmbientSoundMode.OFF) {
            activeMode = AmbientSoundMode.OFF
            store.update { it.copy(ambientSound = AmbientSoundMode.OFF) }
            onModeChanged(AmbientSoundMode.OFF)
        }
    }

    private fun stopWorkerOnly() {
        running = false
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        worker?.interrupt()
        worker = null
    }

    private fun streamLoop(mode: AmbientSoundMode) {
        val sr = SAMPLE_RATE
        val minBuf = AudioTrack.getMinBufferSize(
            sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sr / 4)
        val at = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: run {
            running = false
            activeMode = AmbientSoundMode.OFF
            onModeChanged(AmbientSoundMode.OFF)
            return
        }

        track = at
        runCatching {
            at.setVolume(volume01)
            at.play()
        }

        val chunk = ShortArray(CHUNK_SAMPLES)
        val rng = Random(System.nanoTime())
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
        var brown = 0.0
        var lp = 0.0
        var crackle = 0.0
        var phase = 0.0

        while (running && activeMode == mode && !Thread.currentThread().isInterrupted) {
            for (i in 0 until CHUNK_SAMPLES) {
                val white = rng.nextDouble(-1.0, 1.0)
                val sample = when (mode) {
                    AmbientSoundMode.RAIN -> {
                        // Soft pink noise + gentle rolling drizzle swell
                        b0 = 0.997 * b0 + white * 0.029
                        b1 = 0.985 * b1 + white * 0.032
                        b2 = 0.950 * b2 + white * 0.048
                        val pink = (b0 + b1 + b2 + white * 0.08) * 0.42
                        phase += 0.000045
                        val swell = 0.82 + 0.18 * sin(phase * 2.0 * PI)
                        lp += 0.24 * (pink - lp)
                        lp * swell * 1.15
                    }
                    AmbientSoundMode.BROWN_NOISE -> {
                        brown = (brown + 0.02 * white) / 1.02
                        brown * 2.4
                    }
                    AmbientSoundMode.CAMPFIRE -> {
                        // Low warm ember rumble + occasional gentle snap/pop
                        brown = (brown + 0.018 * white) / 1.018
                        if (rng.nextDouble() < 0.0014) {
                            crackle = rng.nextDouble(0.25, 0.72)
                        } else {
                            crackle *= 0.982
                        }
                        val hiss = white * 0.015
                        (brown * 1.7 + crackle * white * 0.8 + hiss) * 0.85
                    }
                    AmbientSoundMode.WIND -> {
                        // Slow breathing low-pass breeze
                        phase += 0.000028
                        val breath = 0.14 + 0.18 * (0.5 + 0.5 * sin(phase * 2.0 * PI))
                        val cutoff = 0.025 + 0.08 * breath
                        lp += cutoff * (white - lp)
                        lp * (0.65 + 1.35 * breath) * 1.5
                    }
                    AmbientSoundMode.OFF -> 0.0
                }
                val clamped = (sample * Short.MAX_VALUE * 0.55).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                chunk[i] = clamped.toShort()
            }
            val written = runCatching { at.write(chunk, 0, CHUNK_SAMPLES) }.getOrDefault(-1)
            if (written < 0) break
        }
    }

    companion object {
        const val SAMPLE_RATE = 22_050
        private const val CHUNK_SAMPLES = 2_048

        /** Pure helper for unit tests verifying mode labels and volume clamping. */
        fun normalizeVolume(percent: Int): Int = percent.coerceIn(5, 100)
    }
}
