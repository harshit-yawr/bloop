package com.bloop.core.system

import com.bloop.core.design.Season
import com.bloop.core.design.SkyPhase
import java.time.LocalDate
import java.time.LocalTime
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure offline astronomical sunrise/sunset & hemisphere season calculation.
 * Works with zero GPS permissions and zero network calls.
 */
object AstronomicalSky {
    data class SunTimes(val sunriseMinutes: Int, val sunsetMinutes: Int)

    fun computeSunTimes(
        date: LocalDate = LocalDate.now(),
        latitude: Double = 28.6139,
        longitude: Double = 77.2090,
        tzOffsetHours: Double = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 3_600_000.0
    ): SunTimes {
        val n = date.dayOfYear.toDouble()
        val declRad = Math.toRadians(23.44 * sin(2.0 * PI * (n - 81.0) / 365.0))
        val latRad = Math.toRadians(latitude.coerceIn(-66.0, 66.0))
        val cosH = (-sin(latRad) * sin(declRad) / (cos(latRad) * cos(declRad))).coerceIn(-1.0, 1.0)
        val halfDayHours = Math.toDegrees(acos(cosH)) / 15.0

        // Equation of time approximation (minutes)
        val b = 2.0 * PI * (n - 81.0) / 364.0
        val eotMinutes = 9.87 * sin(2 * b) - 7.53 * cos(b) - 1.5 * sin(b)
        val solarNoonMinutes = 720.0 - 4.0 * longitude - eotMinutes + tzOffsetHours * 60.0

        val sunrise = (solarNoonMinutes - halfDayHours * 60.0).toInt().coerceIn(120, 660)
        val sunset = (solarNoonMinutes + halfDayHours * 60.0).toInt().coerceIn(900, 1380)
        return SunTimes(sunrise, sunset)
    }

    fun skyPhaseAt(
        time: LocalTime = LocalTime.now(),
        sun: SunTimes = computeSunTimes()
    ): SkyPhase {
        val m = time.hour * 60 + time.minute
        return when {
            m in (sun.sunriseMinutes - 40)..(sun.sunriseMinutes + 60) -> SkyPhase.DAWN
            m in (sun.sunsetMinutes - 60)..(sun.sunsetMinutes + 35) -> SkyPhase.SUNSET
            m > (sun.sunriseMinutes + 60) && m < (sun.sunsetMinutes - 60) -> SkyPhase.DAY
            else -> SkyPhase.NIGHT
        }
    }

    fun seasonFor(
        date: LocalDate = LocalDate.now(),
        latitude: Double = 28.6139,
        overrideId: String? = null
    ): Season {
        if (!overrideId.isNullOrBlank()) {
            Season.entries.firstOrNull { it.name.equals(overrideId, ignoreCase = true) }?.let { return it }
        }
        val month = date.monthValue
        val north = when (month) {
            3, 4, 5 -> Season.SPRING
            6, 7, 8 -> Season.SUMMER
            9, 10, 11 -> Season.AUTUMN
            else -> Season.WINTER
        }
        return if (latitude >= 0) north else when (north) {
            Season.SPRING -> Season.AUTUMN
            Season.SUMMER -> Season.WINTER
            Season.AUTUMN -> Season.SPRING
            Season.WINTER -> Season.SUMMER
        }
    }
}
