package com.bloop.core.system

import com.bloop.core.data.BloopSettings
import com.bloop.core.design.Season
import com.bloop.core.design.SkyPhase
import com.bloop.core.design.WeatherCondition
import com.bloop.sprites.MascotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class CompanionBrainAndSkyTest {
    @Test
    fun manualNapOverridesFocusUntilWake() {
        val state = IslandState(timer = FocusTimerSnapshot(isRunning = true), waterDue = true)
        val settings = BloopSettings()
        assertEquals(MascotState.SLEEP_BUBBLE, CompanionBrain.resolveMascotState(state, settings, forcedNap = true))
        assertEquals(MascotState.WORK_LAPTOP, CompanionBrain.resolveMascotState(state, settings))
    }

    @Test
    fun sleepWindowHandlesMidnightWraparound() {
        assertTrue(CompanionBrain.isInSleepWindow(23 * 60 + 30, 23 * 60, 7 * 60))
        assertTrue(CompanionBrain.isInSleepWindow(2 * 60, 23 * 60, 7 * 60))
        assertFalse(CompanionBrain.isInSleepWindow(14 * 60, 23 * 60, 7 * 60))
        assertFalse(CompanionBrain.isInSleepWindow(12 * 60, 9 * 60, 9 * 60))
    }

    @Test
    fun mascotReactsToLiveEventsInPriorityOrder() {
        val s = BloopSettings()
        val noon = LocalTime.of(12, 0)
        val idle = IslandState()
        assertEquals(MascotState.IDLE_BREATHE, CompanionBrain.resolveMascotState(idle, s, nowTime = noon))
        assertEquals(MascotState.DRAG_DANGLE, CompanionBrain.resolveMascotState(idle, s, nowTime = noon, isDragging = true))
        assertEquals(MascotState.FALL_SQUASH, CompanionBrain.resolveMascotState(idle, s, nowTime = noon, isFalling = true))

        val raining = idle.copy(sky = SkySnapshot(SkyPhase.DAY, Season.SUMMER, WeatherCondition.RAIN))
        assertEquals(MascotState.RAIN_UMBRELLA, CompanionBrain.resolveMascotState(raining, s, nowTime = noon))

        val water = raining.copy(waterDue = true)
        assertEquals(MascotState.WATER_NUDGE, CompanionBrain.resolveMascotState(water, s, nowTime = noon))

        val focus = water.copy(timer = FocusTimerSnapshot(isRunning = true, remainingSeconds = 600, totalSeconds = 1500))
        assertEquals(MascotState.WORK_LAPTOP, CompanionBrain.resolveMascotState(focus, s, nowTime = noon))

        val lunch = idle.copy(currentBlock = CalendarBlock(1, "Lunch break", 0, 1000, "", 0, false))
        assertEquals(MascotState.EAT_BOWL, CompanionBrain.resolveMascotState(lunch, s, nowTime = noon))
    }

    @Test
    fun astronomicalSkyProducesValidSunTimesAndSeasons() {
        val sun = AstronomicalSky.computeSunTimes(LocalDate.of(2026, 6, 21), 28.6139, 77.2090, 5.5)
        assertTrue("Sunrise should be morning: ${sun.sunriseMinutes}", sun.sunriseMinutes in 240..480)
        assertTrue("Sunset should be evening: ${sun.sunsetMinutes}", sun.sunsetMinutes in 1050..1260)
        assertEquals(Season.SUMMER, AstronomicalSky.seasonFor(LocalDate.of(2026, 7, 15), 28.6))
        assertEquals(Season.WINTER, AstronomicalSky.seasonFor(LocalDate.of(2026, 7, 15), -33.8))
        assertEquals(Season.SPRING, AstronomicalSky.seasonFor(LocalDate.of(2026, 12, 23), 28.6, overrideId = "SPRING"))
    }

    @Test
    fun wmoWeatherCodesMapCleanly() {
        assertEquals(WeatherCondition.CLEAR, WeatherClient.wmoToCondition(0))
        assertEquals(WeatherCondition.CLOUDY, WeatherClient.wmoToCondition(3))
        assertEquals(WeatherCondition.RAIN, WeatherClient.wmoToCondition(61))
        assertEquals(WeatherCondition.SNOW, WeatherClient.wmoToCondition(73))
        assertEquals(WeatherCondition.STORM, WeatherClient.wmoToCondition(95))
    }
}
