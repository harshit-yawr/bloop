package com.bloop.core.system

import android.graphics.Bitmap
import android.media.session.MediaController
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.design.Season
import com.bloop.core.design.SkyPhase
import com.bloop.core.design.WeatherCondition

data class MediaSnapshot(
    val sessionTag: String,
    val packageName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val sampledAtMs: Long,
    val canSeek: Boolean,
    val accentColor: Int,
    val albumArt: Bitmap?,
    val controller: MediaController?
) {
    fun estimatedPositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (!isPlaying) return positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val elapsed = (nowMs - sampledAtMs).coerceAtLeast(0L)
        return (positionMs + elapsed).let { if (durationMs > 0) it.coerceAtMost(durationMs) else it }
    }
}

data class CalendarBlock(
    val id: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val location: String,
    val colorArgb: Int,
    val allDay: Boolean
)

data class DeviceStatus(
    val batteryPercent: Int = 80,
    val isCharging: Boolean = false,
    val isFastCharging: Boolean = false,
    val temperatureC: Float = 0f,
    val powerSaveMode: Boolean = false,
    val lastChargeBurstMs: Long = 0L,
    val bluetoothBannerText: String? = null,
    val bluetoothBannerUntilMs: Long = 0L,
    val isScreenOn: Boolean = true,
    val isLocked: Boolean = false,
    val torchOn: Boolean = false,
    val ringerMode: Int = 2, // AudioManager.RINGER_MODE_NORMAL
    val volumePercent: Int = 60,
    val brightnessPercent: Int = 50,
    val rotationLocked: Boolean = false,
    val foregroundPackage: String = "",
    val audioOutputLabel: String = "Audio"
)

data class FocusTimerSnapshot(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isStopwatch: Boolean = false,
    val label: String = "Focus",
    val remainingSeconds: Int = 0,
    val elapsedSeconds: Int = 0,
    val totalSeconds: Int = 0,
    val startedAtMs: Long = 0L,
    val pomodoroPhase: String = "FOCUS", // FOCUS | SHORT_BREAK | LONG_BREAK
    val pomodoroCycleIndex: Int = 0 // 0..3
) {
    val isBreak: Boolean get() = pomodoroPhase == "SHORT_BREAK" || pomodoroPhase == "LONG_BREAK"

    val progress01: Float
        get() = when {
            isStopwatch -> ((elapsedSeconds % 60) / 60f).coerceIn(0f, 1f)
            totalSeconds <= 0 -> 0f
            else -> (1f - remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f)
        }

    fun formatted(): String {
        val sec = (if (isStopwatch) elapsedSeconds else remainingSeconds).coerceAtLeast(0)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun compactFormatted(): String {
        val sec = (if (isStopwatch) elapsedSeconds else remainingSeconds).coerceAtLeast(0)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%dh%02d".format(h, m) else "%02d:%02d".format(m, s)
    }
}

data class SleepTimerSnapshot(
    val isRunning: Boolean = false,
    val remainingSeconds: Int = 0,
    val totalSeconds: Int = 0
) {
    val progress01: Float
        get() = if (totalSeconds <= 0) 0f else (1f - remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f)

    fun compactFormatted(): String {
        val m = (remainingSeconds / 60).coerceAtLeast(0)
        val s = (remainingSeconds % 60).coerceAtLeast(0)
        return "%02d:%02d".format(m, s)
    }
}

enum class BreathingPhase(val label: String, val durationSec: Int) {
    INHALE("Breathe in", 4),
    HOLD("Hold gently", 4),
    EXHALE("Breathe out", 4)
}

data class BreathingSnapshot(
    val active: Boolean = false,
    val phase: BreathingPhase = BreathingPhase.INHALE,
    val cycleIndex: Int = 0,
    val totalCycles: Int = 5,
    val phaseProgress01: Float = 0f
)

data class SkySnapshot(
    val phase: SkyPhase = SkyPhase.DAY,
    val season: Season = Season.WINTER,
    val weather: WeatherCondition = WeatherCondition.CLEAR,
    val temperatureC: Int? = null,
    val cityLabel: String = "",
    val isLiveWeather: Boolean = false
)

/** Top-level immutable summary rendered by the collapsed Dynamic Island pill. */
sealed interface IslandHeadline {
    data object Idle : IslandHeadline
    data class Focus(val timer: FocusTimerSnapshot) : IslandHeadline
    data class Breathing(val snapshot: BreathingSnapshot) : IslandHeadline
    data class Media(val snapshot: MediaSnapshot) : IslandHeadline
    data class Ambient(val mode: AmbientSoundMode) : IslandHeadline
    data class SleepTimer(val snapshot: SleepTimerSnapshot) : IslandHeadline
    data class UpcomingEvent(val block: CalendarBlock, val minutesUntil: Int) : IslandHeadline
    data class Charging(val percent: Int) : IslandHeadline
    data class Bluetooth(val text: String) : IslandHeadline
    data object WaterDue : IslandHeadline
}

data class IslandState(
    val headline: IslandHeadline = IslandHeadline.Idle,
    val media: MediaSnapshot? = null,
    val mediaSessions: List<MediaSnapshot> = emptyList(),
    val ambientSound: AmbientSoundMode = AmbientSoundMode.OFF,
    val sleepTimer: SleepTimerSnapshot = SleepTimerSnapshot(),
    val calendarBlocks: List<CalendarBlock> = emptyList(),
    val currentBlock: CalendarBlock? = null,
    val upcomingBlock: Pair<CalendarBlock, Int>? = null,
    val device: DeviceStatus = DeviceStatus(),
    val timer: FocusTimerSnapshot = FocusTimerSnapshot(),
    val waterDue: Boolean = false,
    val breathing: BreathingSnapshot = BreathingSnapshot(),
    val sky: SkySnapshot = SkySnapshot(),
    val lastCelebrationUntilMs: Long = 0L,
    val lastWaterSipUntilMs: Long = 0L
)
