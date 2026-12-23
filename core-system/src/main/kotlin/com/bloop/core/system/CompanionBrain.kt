package com.bloop.core.system

import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.PersonalityMode
import com.bloop.core.design.WeatherCondition
import com.bloop.sprites.MascotState
import java.time.LocalTime

/**
 * Autonomous mood resolver translating focus, breaks, music, ambient soundscapes,
 * battery, schedule, weather, time of day, and personality into 28 animated pixel states.
 */
object CompanionBrain {
    fun isInSleepWindow(
        nowMinutes: Int,
        startMinutes: Int,
        endMinutes: Int
    ): Boolean = when {
        startMinutes == endMinutes -> false
        startMinutes < endMinutes -> nowMinutes in startMinutes until endMinutes
        else -> nowMinutes >= startMinutes || nowMinutes < endMinutes
    }

    fun resolveMascotState(
        state: IslandState,
        settings: BloopSettings,
        nowMs: Long = System.currentTimeMillis(),
        nowTime: LocalTime = LocalTime.now(),
        isDragging: Boolean = false,
        isFalling: Boolean = false,
        isWalkingRight: Boolean? = null,
        forcedNap: Boolean = false
    ): MascotState {
        if (isDragging) return MascotState.DRAG_DANGLE
        if (isFalling) return MascotState.FALL_SQUASH
        if (state.breathing.active) return MascotState.BREATHE_GUIDE
        if (nowMs < state.lastCelebrationUntilMs) return MascotState.HAPPY_JUMP
        if (nowMs < state.lastWaterSipUntilMs) return MascotState.DRINK_WATER

        if (state.device.lastChargeBurstMs > 0 && nowMs - state.device.lastChargeBurstMs < 3500L) {
            return MascotState.CHARGE_ZAP
        }

        // Manual nap overrides calm background moods without cancelling timers/music.
        if (forcedNap) return MascotState.SLEEP_BUBBLE

        if (!state.device.isCharging && state.device.batteryPercent <= 15) {
            return MascotState.BATTERY_LOW
        }

        // Body-double focus / break session
        if (state.timer.isRunning && !state.timer.isPaused && settings.focus.bodyDoubleOnIsland) {
            return if (state.timer.isBreak) MascotState.TEA_SIP else MascotState.WORK_LAPTOP
        }

        // Live music beats passive water nudge!
        if (state.media?.isPlaying == true) {
            return if (settings.personality == PersonalityMode.PLAYFUL) MascotState.DANCE_PARTY else MascotState.MUSIC_BOP
        }

        // Sleep timer gently puts Bloop in cozy sleepy mode when unwinding
        if (state.sleepTimer.isRunning && state.media?.isPlaying != true && state.ambientSound != AmbientSoundMode.OFF) {
            return MascotState.SLEEP_BUBBLE
        }

        // Cozy ambient soundscape reactions!
        when (state.ambientSound) {
            AmbientSoundMode.RAIN -> return MascotState.RAIN_UMBRELLA
            AmbientSoundMode.CAMPFIRE -> return MascotState.TEA_SIP
            AmbientSoundMode.BROWN_NOISE -> return MascotState.READ_BOOK
            AmbientSoundMode.WIND -> return MascotState.SHY_PEEK
            AmbientSoundMode.OFF -> Unit
        }

        if (state.waterDue && settings.water.persistentPrompt) {
            return MascotState.WATER_NUDGE
        }

        if (isWalkingRight == true) return MascotState.WALK_RIGHT
        if (isWalkingRight == false) return MascotState.WALK_LEFT

        // Active calendar block body-double
        val title = state.currentBlock?.title?.lowercase().orEmpty()
        if (title.isNotEmpty()) {
            when {
                title.contains("lunch") || title.contains("dinner") ||
                    title.contains("breakfast") || title.contains("eat") ||
                    title.contains("meal") || title.contains("snack") -> return MascotState.EAT_BOWL
                title.contains("read") || title.contains("notes") -> return MascotState.READ_BOOK
                title.contains("tea") || title.contains("coffee") || title.contains("chai") -> return MascotState.TEA_SIP
                title.contains("work") || title.contains("study") ||
                    title.contains("code") || title.contains("class") ||
                    title.contains("exam") || title.contains("meeting") ||
                    title.contains("revision") -> return MascotState.WORK_LAPTOP
                title.contains("gym") || title.contains("dance") -> return MascotState.DANCE_PARTY
                title.contains("sleep") || title.contains("nap") -> return MascotState.SLEEP_BUBBLE
            }
        }

        val nowMin = nowTime.hour * 60 + nowTime.minute
        if (settings.sleep.enabled && isInSleepWindow(nowMin, settings.sleep.bedtimeMinutes, settings.sleep.wakeMinutes)) {
            return MascotState.SLEEP_BUBBLE
        }

        if (state.sky.weather == WeatherCondition.RAIN || state.sky.weather == WeatherCondition.STORM) {
            return MascotState.RAIN_UMBRELLA
        }

        if (state.device.isCharging) {
            return MascotState.CHARGE_ZAP
        }

        return when {
            settings.personality == PersonalityMode.BOOKWORM && nowTime.hour in 15..22 -> MascotState.READ_BOOK
            settings.personality == PersonalityMode.SHY -> MascotState.SHY_PEEK
            nowTime.hour in 6..8 -> MascotState.YAWN_STRETCH
            nowTime.hour in 17..19 -> MascotState.TEA_SIP
            else -> MascotState.IDLE_BREATHE
        }
    }
}
