package com.bloop.core.design

/**
 * Shared pure-ARGB color tokens usable by BOTH pure Android Views (:overlay-engine, zero Compose)
 * and Jetpack Compose (:app). Aligned with Mimo's cozy day/night palette + OLED island tokens.
 */
object BloopColors {
    // Companion App Day (warm paper sanctuary)
    const val DAY_BG_CANVAS: Int = 0xFFFBF7EE.toInt()
    const val DAY_BG_SURFACE: Int = 0xFFFFFDF8.toInt()
    const val DAY_BG_ELEVATED: Int = 0xFFF0EDFF.toInt()
    const val DAY_INK_PRIMARY: Int = 0xFF28233C.toInt()
    const val DAY_INK_MUTED: Int = 0xFF7A758E.toInt()
    const val DAY_BORDER: Int = 0xFFEBE6DF.toInt()
    const val DAY_ACCENT_VIOLET: Int = 0xFF5D38FD.toInt()

    // Companion App Night (TRUE OLED PURE BLACK)
    const val NIGHT_BG_CANVAS: Int = 0xFF000000.toInt()
    const val NIGHT_BG_SURFACE: Int = 0xFF0D0E12.toInt()
    const val NIGHT_BG_ELEVATED: Int = 0xFF171921.toInt()
    const val NIGHT_INK_PRIMARY: Int = 0xFFF8F9FD.toInt()
    const val NIGHT_INK_MUTED: Int = 0xFF949BB0.toInt()
    const val NIGHT_BORDER: Int = 0xFF232734.toInt()
    const val NIGHT_ACCENT_VIOLET: Int = 0xFF8F75FF.toInt()

    // Shared Accents
    const val FOCUS_MINT: Int = 0xFF34D399.toInt()
    const val FOCUS_MINT_BRIGHT: Int = 0xFF8CF2C4.toInt()
    const val HYDRATE_SKY: Int = 0xFF4CC9F0.toInt()
    const val HYDRATE_SKY_NIGHT: Int = 0xFF66D9FF.toInt()
    const val ALERT_CORAL: Int = 0xFFEE5A5A.toInt()
    const val GLOW_AMBER: Int = 0xFFFFC86E.toInt()
    const val SOFT_BLUSH: Int = 0xFFF9A8B8.toInt()

    // OLED Dynamic Island & Super-Deck
    const val ISLAND_CORE: Int = 0xFF06070A.toInt()
    const val ISLAND_SURFACE: Int = 0xFF101218.toInt()
    const val ISLAND_TILE: Int = 0xFF181C26.toInt()
    const val ISLAND_TILE_ACTIVE: Int = 0xFF242A3A.toInt()
    const val ISLAND_BORDER: Int = 0x1FFFFFFF
    const val ISLAND_BORDER_STRONG: Int = 0x38FFFFFF
    const val ISLAND_TEXT: Int = 0xFFF6F7FB.toInt()
    const val ISLAND_TEXT_MUTED: Int = 0xFF9AA3B8.toInt()

    // Calendar Pastel Wedges (Radial "Follow My Day" Clock)
    val CALENDAR_PASTELS: IntArray = intArrayOf(
        0xFFE8E0FE.toInt(), // Lavender
        0xFFD2F7D6.toInt(), // Mint
        0xFFD3E7FE.toInt(), // Soft Blue
        0xFFFDE2CD.toInt(), // Peach
        0xFFFDD7E4.toInt(), // Pink
        0xFFFDF2C7.toInt(), // Butter Yellow
        0xFFCBF6EE.toInt(), // Aqua
        0xFFE2E2E6.toInt(), // Warm Grey
        0xFFD5DAFE.toInt(), // Periwinkle
        0xFFFDC5C5.toInt(), // Coral Pastel
        0xFFEAF7C8.toInt(), // Pale Lime
        0xFFFBF4E6.toInt()  // Cream
    )

    fun withAlpha(color: Int, alpha01: Float): Int {
        val a = (alpha01.coerceIn(0f, 1f) * 255f).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    fun blend(from: Int, to: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        val a = (((from ushr 24) and 0xFF) + (((to ushr 24) and 0xFF) - ((from ushr 24) and 0xFF)) * t).toInt()
        val r = (((from ushr 16) and 0xFF) + (((to ushr 16) and 0xFF) - ((from ushr 16) and 0xFF)) * t).toInt()
        val g = (((from ushr 8) and 0xFF) + (((to ushr 8) and 0xFF) - ((from ushr 8) and 0xFF)) * t).toInt()
        val b = ((from and 0xFF) + ((to and 0xFF) - (from and 0xFF)) * t).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
