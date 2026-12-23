package com.bloop.core.system

import com.bloop.core.data.BloopSettings
import com.bloop.core.data.PersonalityMode
import com.bloop.core.design.WeatherCondition
import com.bloop.sprites.MascotState
import java.time.LocalTime

/**
 * Rich autonomous resolver translating phone signals, battery, schedule, weather, time of day,
 * and Bloop's 8 personalities into 28 animated pixel states.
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

        // High-priority live phone events
        if (state.activeCall != null || state.activeAlarm != null) return MascotState.CALL_RING
        if (state.activeOtp != null) return MascotState.OTP_SPARKLE
        if (state.device.lastChargeBurstMs > 0 && nowMs - state.device.lastChargeBurstMs < 3500L) {
            return MascotState.CHARGE_ZAP
        }

        // A manual nap overrides background activities without stopping them.
        if (forcedNap) return MascotState.SLEEP_BUBBLE

        // Low-battery tired mood (when not charging!)
        if (!state.device.isCharging && state.device.batteryPercent <= 15) {
            return MascotState.BATTERY_LOW
        }

        // Body-double focus timer
        if (state.timer.isRunning && !state.timer.isPaused && settings.focus.bodyDoubleOnIsland) {
            return MascotState.WORK_LAPTOP
        }

        // Music bopping (Playful dances!) — live music beats passive water nudge!
        if (state.media?.isPlaying == true) {
            return if (settings.personality == PersonalityMode.PLAYFUL) MascotState.DANCE_PARTY else MascotState.MUSIC_BOP
        }

        // Persistent water nudge (only when calm/no active music!)
        if (state.waterDue && settings.water.persistentPrompt) {
            return MascotState.WATER_NUDGE
        }

        // Recent comms waves
        val topChat = state.chats.firstOrNull()
        if (topChat != null && nowMs - topChat.timestampMs < 8_000L) return MascotState.MSG_WAVE
        val topMail = state.emails.firstOrNull()
        if (topMail != null && nowMs - topMail.timestampMs < 8_000L) return MascotState.MAIL_PEEK

        // Walking override (summoned pet roam)
        if (isWalkingRight == true) return MascotState.WALK_RIGHT
        if (isWalkingRight == false) return MascotState.WALK_LEFT

        // Active calendar block body-double!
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

        // Sleep schedule
        val nowMin = nowTime.hour * 60 + nowTime.minute
        if (settings.sleep.enabled && isInSleepWindow(nowMin, settings.sleep.bedtimeMinutes, settings.sleep.wakeMinutes)) {
            return MascotState.SLEEP_BUBBLE
        }

        // Live rain / storm umbrella
        if (state.sky.weather == WeatherCondition.RAIN || state.sky.weather == WeatherCondition.STORM) {
            return MascotState.RAIN_UMBRELLA
        }

        // Steady charging indicator when calm (still respects sleep window above!)
        if (state.device.isCharging) {
            return MascotState.CHARGE_ZAP
        }

        // Cozy personality & time-of-day charm
        return when {
            settings.personality == PersonalityMode.BOOKWORM && nowTime.hour in 15..22 -> MascotState.READ_BOOK
            settings.personality == PersonalityMode.SHY -> MascotState.SHY_PEEK
            nowTime.hour in 6..8 -> MascotState.YAWN_STRETCH
            nowTime.hour in 17..19 -> MascotState.TEA_SIP
            else -> MascotState.IDLE_BREATHE
        }
    }
}
