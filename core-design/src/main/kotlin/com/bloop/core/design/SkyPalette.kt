package com.bloop.core.design

enum class SkyPhase(val label: String) {
    DAWN("Dawn"),
    DAY("Day"),
    SUNSET("Sunset"),
    NIGHT("Night")
}

enum class Season(val label: String) {
    SPRING("Spring"),
    SUMMER("Summer"),
    AUTUMN("Autumn"),
    WINTER("Winter")
}

enum class WeatherCondition(val label: String) {
    CLEAR("Clear"),
    CLOUDY("Cloudy"),
    RAIN("Rain"),
    SNOW("Snow"),
    STORM("Storm")
}

data class SkyGradient(
    val topColor: Int,
    val bottomColor: Int,
    val groundColor: Int,
    val accentColor: Int,
    val isDark: Boolean
)

object SkyPalette {
    fun forPhase(phase: SkyPhase, weather: WeatherCondition = WeatherCondition.CLEAR): SkyGradient {
        val base = when (phase) {
            SkyPhase.DAWN -> SkyGradient(
                topColor = 0xFF6B7AB8.toInt(),
                bottomColor = 0xFFFFCFB3.toInt(),
                groundColor = 0xFFC5E8B7.toInt(),
                accentColor = 0xFFFFD88A.toInt(),
                isDark = false
            )
            SkyPhase.DAY -> SkyGradient(
                topColor = 0xFF8FD0FA.toInt(),
                bottomColor = 0xFFDFF4FF.toInt(),
                groundColor = 0xFFB5ECBA.toInt(),
                accentColor = 0xFFFFE57F.toInt(),
                isDark = false
            )
            SkyPhase.SUNSET -> SkyGradient(
                topColor = 0xFF634D91.toInt(),
                bottomColor = 0xFFFFAE87.toInt(),
                groundColor = 0xFFA2C9A2.toInt(),
                accentColor = 0xFFFFC26F.toInt(),
                isDark = false
            )
            SkyPhase.NIGHT -> SkyGradient(
                topColor = 0xFF141C3A.toInt(),
                bottomColor = 0xFF2B3B6E.toInt(),
                groundColor = 0xFF1D4043.toInt(),
                accentColor = 0xFFFFF1B8.toInt(),
                isDark = true
            )
        }
        return when (weather) {
            WeatherCondition.CLOUDY -> base.copy(
                topColor = BloopColors.blend(base.topColor, 0xFF7B879B.toInt(), 0.35f),
                bottomColor = BloopColors.blend(base.bottomColor, 0xFFB8C2D1.toInt(), 0.35f)
            )
            WeatherCondition.RAIN -> base.copy(
                topColor = BloopColors.blend(base.topColor, 0xFF475772.toInt(), 0.45f),
                bottomColor = BloopColors.blend(base.bottomColor, 0xFF7E92AE.toInt(), 0.45f),
                isDark = base.isDark || phase == SkyPhase.SUNSET
            )
            WeatherCondition.STORM -> base.copy(
                topColor = BloopColors.blend(base.topColor, 0xFF23283D.toInt(), 0.65f),
                bottomColor = BloopColors.blend(base.bottomColor, 0xFF4C5775.toInt(), 0.55f),
                isDark = true
            )
            WeatherCondition.SNOW -> base.copy(
                topColor = BloopColors.blend(base.topColor, 0xFF8EA8C6.toInt(), 0.25f),
                bottomColor = BloopColors.blend(base.bottomColor, 0xFFE8F3FC.toInt(), 0.35f),
                groundColor = 0xFFEAF3FC.toInt()
            )
            WeatherCondition.CLEAR -> base
        }
    }
}
