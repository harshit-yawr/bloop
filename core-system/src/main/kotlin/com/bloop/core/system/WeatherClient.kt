package com.bloop.core.system

import com.bloop.core.data.WeatherConfig
import com.bloop.core.data.WeatherMode
import com.bloop.core.design.WeatherCondition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

@Serializable
private data class OpenMeteoResponse(
    @SerialName("current_weather") val currentWeather: OpenMeteoCurrent? = null
)

@Serializable
private data class OpenMeteoCurrent(
    val temperature: Double = 0.0,
    val weathercode: Int = 0
)

/**
 * Optional zero-API-key Open-Meteo client with 2-hour cache and silent offline sky fallback.
 */
class WeatherClient {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cachedAtMs: Long = 0L
    @Volatile private var cachedCondition: WeatherCondition = WeatherCondition.CLEAR
    @Volatile private var cachedTempC: Int? = null
    @Volatile private var cachedKey: String = ""

    suspend fun fetchSky(config: WeatherConfig, forceRefresh: Boolean = false): SkySnapshot {
        val phase = AstronomicalSky.skyPhaseAt(
            sun = AstronomicalSky.computeSunTimes(latitude = config.latitude, longitude = config.longitude)
        )
        val season = AstronomicalSky.seasonFor(
            latitude = config.latitude,
            overrideId = config.seasonOverride
        )

        if (config.mode == WeatherMode.OFFLINE_SKY) {
            return SkySnapshot(phase, season, WeatherCondition.CLEAR, null, config.cityName, false)
        }

        val key = "${"%.2f".format(config.latitude)}:${"%.2f".format(config.longitude)}"
        val now = System.currentTimeMillis()
        if (!forceRefresh && key == cachedKey && now - cachedAtMs < CACHE_TTL_MS && cachedTempC != null) {
            return SkySnapshot(phase, season, cachedCondition, cachedTempC, config.cityName, true)
        }

        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val url = URL(
                    "https://api.open-meteo.com/v1/forecast" +
                        "?latitude=${config.latitude}&longitude=${config.longitude}" +
                        "&current_weather=true&timezone=auto"
                )
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    json.decodeFromString<OpenMeteoResponse>(body).currentWeather
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

        if (fetched != null) {
            cachedCondition = wmoToCondition(fetched.weathercode)
            cachedTempC = fetched.temperature.toInt()
            cachedAtMs = now
            cachedKey = key
            return SkySnapshot(phase, season, cachedCondition, cachedTempC, config.cityName, true)
        }

        return SkySnapshot(phase, season, cachedCondition, cachedTempC, config.cityName, cachedTempC != null)
    }

    companion object {
        private const val CACHE_TTL_MS = 2 * 60 * 60_000L

        fun wmoToCondition(code: Int): WeatherCondition = when (code) {
            0, 1 -> WeatherCondition.CLEAR
            2, 3, 45, 48 -> WeatherCondition.CLOUDY
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherCondition.RAIN
            71, 73, 75, 77, 85, 86 -> WeatherCondition.SNOW
            95, 96, 99 -> WeatherCondition.STORM
            else -> WeatherCondition.CLEAR
        }
    }
}
