package com.bloop.sprites

import androidx.annotation.DrawableRes

/**
 * Runtime RGB palette swap coats so ALL 20 multi-frame animations adapt to every free skin
 * with zero duplicate PNG sheets in the APK.
 */
enum class CoatPalette(
    val id: String,
    val label: String,
    val base: Int,
    val shade: Int,
    val deep: Int,
    val highlight: Int
) {
    MINT(
        id = "mint",
        label = "Seafoam Mint",
        base = 0xFF8CF2C4.toInt(),
        shade = 0xFF55D49B.toInt(),
        deep = 0xFF35B07A.toInt(),
        highlight = 0xFFD8FFEC.toInt()
    ),
    MATCHA(
        id = "matcha",
        label = "Matcha Cream",
        base = 0xFFC5E898.toInt(),
        shade = 0xFF94C864.toInt(),
        deep = 0xFF6BA042.toInt(),
        highlight = 0xFFECF9D8.toInt()
    ),
    PEACH(
        id = "peach",
        label = "Peach Mochi",
        base = 0xFFFFC9AD.toInt(),
        shade = 0xFFF29C79.toInt(),
        deep = 0xFFD67754.toInt(),
        highlight = 0xFFFFECE2.toInt()
    ),
    LAVENDER(
        id = "lavender",
        label = "Lavender Cloud",
        base = 0xFFD4C4FF.toInt(),
        shade = 0xFFA992EE.toInt(),
        deep = 0xFF8268CF.toInt(),
        highlight = 0xFFF0EBFF.toInt()
    ),
    SAKURA(
        id = "sakura",
        label = "Sakura Blush",
        base = 0xFFFFC7DB.toInt(),
        shade = 0xFFF295B8.toInt(),
        deep = 0xFFD46A92.toInt(),
        highlight = 0xFFFFEBF2.toInt()
    ),
    BUTTER(
        id = "butter",
        label = "Lemon Butter",
        base = 0xFFFFE899.toInt(),
        shade = 0xFFF0C656.toInt(),
        deep = 0xFFD19E2E.toInt(),
        highlight = 0xFFFFF8D6.toInt()
    ),
    MIDNIGHT(
        id = "midnight",
        label = "Starry Ink",
        base = 0xFF90A7E8.toInt(),
        shade = 0xFF6278BE.toInt(),
        deep = 0xFF425496.toInt(),
        highlight = 0xFFD2DCFA.toInt()
    );

    companion object {
        fun byId(id: String): CoatPalette = entries.firstOrNull { it.id == id } ?: MINT
    }
}

enum class HatAccessory(val id: String, val label: String, @DrawableRes val drawableRes: Int?) {
    NONE("none", "None", null),
    BEANIE("beanie", "Cozy Beanie", R.drawable.hat_beanie),
    WIZARD("wizard", "Star Hat", R.drawable.hat_wizard),
    GLASSES("glasses", "Round Glasses", R.drawable.hat_glasses),
    SCARF("scarf", "Berry Scarf", R.drawable.hat_scarf),
    FLOWER("flower", "Sakura Clip", R.drawable.hat_flower),
    CROWN("crown", "Tiny Crown", R.drawable.hat_crown),
    HEADPHONES("headphones", "Headphones", R.drawable.hat_headphones);

    companion object {
        fun byId(id: String): HatAccessory = entries.firstOrNull { it.id == id } ?: NONE
    }
}
