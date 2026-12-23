package com.bloop.sprites

import androidx.annotation.DrawableRes
import com.bloop.core.design.Season

enum class MascotState(
    @param:DrawableRes val sheetRes: Int,
    val frameCount: Int,
    val fps: Float,
    val loop: Boolean,
    val mirroredForLeft: Boolean = false
) {
    IDLE_BREATHE(R.drawable.bloop_sheet_idle_breathe, 4, 4f, true),
    BLINK(R.drawable.bloop_sheet_blink, 3, 8f, false),
    WALK_RIGHT(R.drawable.bloop_sheet_walk_right, 4, 8f, true),
    WALK_LEFT(R.drawable.bloop_sheet_walk_right, 4, 8f, true, mirroredForLeft = true),
    TURN_PIVOT(R.drawable.bloop_sheet_turn_pivot, 2, 10f, false),
    SLEEP_BUBBLE(R.drawable.bloop_sheet_sleep_bubble, 6, 4f, true),
    EAT_BOWL(R.drawable.bloop_sheet_eat_bowl, 4, 5f, true),
    WORK_LAPTOP(R.drawable.bloop_sheet_work_laptop, 4, 6f, true),
    DRINK_WATER(R.drawable.bloop_sheet_drink_water, 4, 7f, false),
    WATER_NUDGE(R.drawable.bloop_sheet_water_nudge, 4, 4.5f, true),
    BREATHE_GUIDE(R.drawable.bloop_sheet_breathe_guide, 6, 0.5f, true),
    MUSIC_BOP(R.drawable.bloop_sheet_music_bop, 4, 8f, true),
    CALL_RING(R.drawable.bloop_sheet_call_ring, 4, 10f, true),
    MAIL_PEEK(R.drawable.bloop_sheet_mail_peek, 4, 7f, false),
    MSG_WAVE(R.drawable.bloop_sheet_msg_wave, 4, 7f, false),
    OTP_SPARKLE(R.drawable.bloop_sheet_otp_sparkle, 4, 8f, true),
    CHARGE_ZAP(R.drawable.bloop_sheet_charge_zap, 4, 8f, true),
    FOCUS_CELEBRATE(R.drawable.bloop_sheet_focus_celebrate, 5, 8f, false),
    RAIN_UMBRELLA(R.drawable.bloop_sheet_rain_umbrella, 4, 6f, true),
    DRAG_DANGLE(R.drawable.bloop_sheet_drag_dangle, 4, 8f, true),
    FALL_SQUASH(R.drawable.bloop_sheet_fall_squash, 4, 12f, false),
    // Expansion pack (8 new cozy states -> 28 total!)
    HAPPY_JUMP(R.drawable.bloop_sheet_happy_jump, 5, 9f, false),
    SHY_PEEK(R.drawable.bloop_sheet_shy_peek, 4, 4.5f, true),
    YAWN_STRETCH(R.drawable.bloop_sheet_yawn_stretch, 4, 5f, false),
    TEA_SIP(R.drawable.bloop_sheet_tea_sip, 4, 4.5f, true),
    READ_BOOK(R.drawable.bloop_sheet_read_book, 4, 4.5f, true),
    SPARKLE_WAVE(R.drawable.bloop_sheet_sparkle_wave, 4, 7f, false),
    BATTERY_LOW(R.drawable.bloop_sheet_battery_low, 4, 4f, true),
    DANCE_PARTY(R.drawable.bloop_sheet_dance_party, 4, 8f, true);

    val frameDurationMs: Long
        get() = (1000f / fps.coerceAtLeast(0.2f)).toLong().coerceAtLeast(40L)

    val totalDurationMs: Long
        get() = frameDurationMs * frameCount
}

enum class BloopPixelIcon(@param:DrawableRes val drawableRes: Int) {
    HOME(R.drawable.ic_px_home),
    DECK(R.drawable.ic_px_deck),
    CLOCK(R.drawable.ic_px_clock),
    GARDEN(R.drawable.ic_px_garden),
    STUDIO(R.drawable.ic_px_studio),
    CHAT(R.drawable.ic_px_chat),
    MAIL(R.drawable.ic_px_mail),
    MUSIC(R.drawable.ic_px_music),
    WATER(R.drawable.ic_px_water),
    FOCUS(R.drawable.ic_px_focus),
    TORCH(R.drawable.ic_px_torch),
    NOTE(R.drawable.ic_px_note),
    SUMMON(R.drawable.ic_px_summon),
    SHIELD(R.drawable.ic_px_shield),
    PALETTE(R.drawable.ic_px_palette),
    BELL(R.drawable.ic_px_bell)
}

enum class BloopFxParticle(@param:DrawableRes val drawableRes: Int) {
    HEART(R.drawable.fx_heart),
    SPARKLE(R.drawable.fx_sparkle),
    STAR(R.drawable.fx_star),
    NOTE(R.drawable.fx_note),
    DROPLET(R.drawable.fx_droplet),
    ZZZ(R.drawable.fx_zzz),
    PETAL(R.drawable.fx_petal),
    CONFETTI(R.drawable.fx_confetti)
}

enum class SanctuaryProp(@param:DrawableRes val drawableRes: Int) {
    MUG(R.drawable.prop_mug),
    LAMP(R.drawable.prop_lamp),
    MUSHROOM(R.drawable.prop_mushroom),
    CUSHION(R.drawable.prop_cushion),
    BIRDHOUSE(R.drawable.prop_birdhouse),
    MAILBOX(R.drawable.prop_mailbox)
}

enum class GardenFlowerKind(val id: String, val label: String, @param:DrawableRes val drawableRes: Int) {
    SPROUT("sprout", "Sprout", R.drawable.flower_sprout),
    DAISY("daisy", "Daisy", R.drawable.flower_daisy),
    TULIP("tulip", "Tulip", R.drawable.flower_tulip),
    LAVENDER("lavender", "Lavender", R.drawable.flower_lavender),
    SUNFLOWER("sunflower", "Sunflower", R.drawable.flower_sunflower),
    SAKURA("sakura", "Sakura", R.drawable.flower_sakura),
    MOONFLOWER("moonflower", "Moonflower", R.drawable.flower_moonflower);

    companion object {
        fun fromFocusMinutes(minutes: Int): GardenFlowerKind = when {
            minutes >= 50 -> MOONFLOWER
            minutes >= 40 -> SAKURA
            minutes >= 25 -> SUNFLOWER
            minutes >= 20 -> LAVENDER
            minutes >= 15 -> TULIP
            minutes >= 5 -> DAISY
            else -> SPROUT
        }

        fun byId(id: String): GardenFlowerKind =
            entries.firstOrNull { it.id == id } ?: DAISY
    }
}

@DrawableRes
fun Season.treeDrawableRes(): Int = when (this) {
    Season.SPRING -> R.drawable.tree_spring
    Season.SUMMER -> R.drawable.tree_summer
    Season.AUTUMN -> R.drawable.tree_autumn
    Season.WINTER -> R.drawable.tree_winter
}
