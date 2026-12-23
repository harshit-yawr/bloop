package com.bloop.overlay

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.DeckPage
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.design.PixelDigitFont
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.BreathingPhase
import com.bloop.core.system.IslandState
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.PixelSpritePainter
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Calm, spacious, liquid-glass 4-page Super-Deck renderer:
 *  - PULSE: Live companion hero + daily rhythm strip + instant 1-tap care actions
 *  - MEDIA: Center-cropped album art, scrub seekbar, vector transport & Sleep Timer
 *  - DAY: Radial clock w/ live progress ring + Focus/Stopwatch/Pomodoro/Breathing hero + Hydration | Breathe
 *  - TOOLS: Torch/Sound/Rotate/Network toggles, Volume/Light sliders, Ambient Soundscapes, Pinned Apps
 *
 * Zero Jetpack Compose imports.
 */
class SuperDeckRenderer(
    private val context: Context,
    private val hub: BloopSystemHub,
    private val onRequestCollapse: () -> Unit,
    private val onRequestSummonToggle: () -> Unit
) {
    private data class HitTarget(val rect: RectF, val action: () -> Unit)

    private val hitTargets = ArrayList<HitTarget>(40)
    private val iconCache = HashMap<String, Drawable?>()
    private var pressedIndex: Int = -1

    private val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT
        typeface = BloopTypefaces.fredokaBold(context)
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT
        typeface = BloopTypefaces.montserratSemiBold(context)
    }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT_MUTED
        typeface = BloopTypefaces.montserratMedium(context)
    }
    private val chipPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT
        typeface = BloopTypefaces.montserratBold(context)
        textAlign = Paint.Align.CENTER
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pixelPaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = false }
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()
    private val tmpPath = Path()
    private val spritePainter = PixelSpritePainter()

    private var seekBarRect: RectF? = null
    private var volumeBarRect: RectF? = null
    private var brightnessBarRect: RectF? = null

    fun onPressDown(x: Float, y: Float) {
        pressedIndex = -1
        for (i in hitTargets.lastIndex downTo 0) {
            if (hitTargets[i].rect.contains(x, y)) {
                pressedIndex = i
                break
            }
        }
    }

    fun clearPress() {
        pressedIndex = -1
    }

    fun handleTap(x: Float, y: Float): Boolean {
        pressedIndex = -1
        for (i in hitTargets.lastIndex downTo 0) {
            val t = hitTargets[i]
            if (t.rect.contains(x, y)) {
                hub.soundAndHaptics.playTick()
                t.action()
                return true
            }
        }
        return false
    }

    fun isPointOnSlider(x: Float, y: Float): Boolean =
        (seekBarRect?.contains(x, y) == true) ||
            (volumeBarRect?.contains(x, y) == true) ||
            (brightnessBarRect?.contains(x, y) == true)

    fun handleHorizontalDrag(x: Float, y: Float, state: IslandState): Boolean {
        val seek = seekBarRect
        val media = state.media
        if (seek != null && media != null && media.canSeek && media.durationMs > 0 && seek.contains(x, y)) {
            val frac = ((x - seek.left) / seek.width().coerceAtLeast(1f)).coerceIn(0f, 1f)
            hub.mediaBridge.seekTo((frac * media.durationMs).toLong())
            return true
        }
        val vol = volumeBarRect
        if (vol != null && vol.contains(x, y)) {
            val pct = (((x - vol.left) / vol.width().coerceAtLeast(1f)) * 100f).toInt().coerceIn(0, 100)
            hub.deviceMonitor.setVolumePercent(pct)
            return true
        }
        val bri = brightnessBarRect
        if (bri != null && bri.contains(x, y)) {
            val pct = (((x - bri.left) / bri.width().coerceAtLeast(1f)) * 100f).toInt().coerceIn(5, 100)
            hub.deviceMonitor.setBrightnessPercent(pct)
            return true
        }
        return false
    }

    fun draw(
        canvas: Canvas,
        bounds: RectF,
        pages: List<DeckPage>,
        animatedPagePos: Float,
        activePageIndex: Int,
        state: IslandState,
        mascotState: MascotState,
        spriteFrame: Int,
        alpha01: Float,
        density: Float,
        isSummoned: Boolean,
        onSelectPage: (Int) -> Unit
    ) {
        hitTargets.clear()
        seekBarRect = null
        volumeBarRect = null
        brightnessBarRect = null
        if (alpha01 <= 0.04f || pages.isEmpty()) return

        val save = canvas.saveLayerAlpha(bounds, (alpha01 * 255).toInt().coerceIn(0, 255))
        val pad = 16f * density
        val topY = bounds.top + 12f * density
        val barH = 32f * density

        val closeSz = barH
        val closeRect = RectF(bounds.right - pad - closeSz, topY, bounds.right - pad, topY + barH)
        val summonW = 68f * density
        val summonRect = RectF(closeRect.left - 6f * density - summonW, topY, closeRect.left - 6f * density, topY + barH)

        // Spacious 4-tab sliding liquid segmented capsule!
        val tabsLeft = bounds.left + pad
        val tabsRight = summonRect.left - 8f * density
        val segRect = RectF(tabsLeft, topY, tabsRight, topY + barH)
        fillPaint.color = 0x1AFFFFFF
        canvas.drawRoundRect(segRect, barH * 0.5f, barH * 0.5f, fillPaint)

        val segInnerW = (segRect.width() - 6f * density).coerceAtLeast(10f)
        val tabW = segInnerW / pages.size
        val clampedPos = animatedPagePos.coerceIn(-0.18f, (pages.size - 1) + 0.18f)

        val pillL = segRect.left + 3f * density + clampedPos * tabW
        val stretch = (abs(clampedPos - activePageIndex) * 8f * density).coerceAtMost(10f * density)
        fillPaint.color = BloopColors.NIGHT_ACCENT_VIOLET
        canvas.drawRoundRect(
            pillL - stretch * 0.4f, segRect.top + 3f * density,
            pillL + tabW + stretch * 0.4f, segRect.bottom - 3f * density,
            (barH - 6f * density) * 0.5f, (barH - 6f * density) * 0.5f,
            fillPaint
        )

        chipPaint.textSize = 10.2f * density
        pages.forEachIndexed { idx, p ->
            val rLeft = segRect.left + 3f * density + idx * tabW
            val tRect = RectF(rLeft, segRect.top, rLeft + tabW, segRect.bottom)
            val closeness = (1f - abs(clampedPos - idx)).coerceIn(0f, 1f)
            chipPaint.color = BloopColors.blend(BloopColors.ISLAND_TEXT_MUTED, 0xFFFFFFFF.toInt(), closeness)
            canvas.drawText(p.label, tRect.centerX(), tRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
            addHit(tRect) { onSelectPage(idx) }
        }

        // Summon / Dock pill
        drawPillButton(
            canvas, summonRect,
            if (isSummoned) "Dock" else "Summon",
            if (isSummoned) 0x33FFFFFF else BloopColors.FOCUS_MINT_BRIGHT,
            if (isSummoned) 0xFFFFFFFF.toInt() else BloopColors.ISLAND_CORE,
            density
        ) {
            onRequestCollapse()
            onRequestSummonToggle()
        }

        // Collapse chevron circle
        val closeIdx = hitTargets.size
        val closeScale = if (pressedIndex == closeIdx) 0.90f else 1f
        val cs = canvas.save()
        canvas.scale(closeScale, closeScale, closeRect.centerX(), closeRect.centerY())
        fillPaint.color = 0x1AFFFFFF
        canvas.drawCircle(closeRect.centerX(), closeRect.centerY(), closeSz * 0.5f, fillPaint)
        strokePaint.color = BloopColors.ISLAND_TEXT_MUTED
        strokePaint.strokeWidth = 2f * density
        val ch = 4.2f * density
        tmpPath.reset()
        tmpPath.moveTo(closeRect.centerX() - ch, closeRect.centerY() + 1.6f * density)
        tmpPath.lineTo(closeRect.centerX(), closeRect.centerY() - 2.6f * density)
        tmpPath.lineTo(closeRect.centerX() + ch, closeRect.centerY() + 1.6f * density)
        canvas.drawPath(tmpPath, strokePaint)
        canvas.restoreToCount(cs)
        addHit(closeRect) { onRequestCollapse() }

        val contentTop = topY + barH + 12f * density
        val contentBottom = bounds.bottom - 14f * density
        val contentLeft = bounds.left + pad
        val contentRight = bounds.right - pad
        val contentW = (contentRight - contentLeft).coerceAtLeast(100f)

        val clipSave = canvas.save()
        canvas.clipRect(contentLeft - 2f * density, contentTop - 2f * density, contentRight + 2f * density, contentBottom + 2f * density)
        val safeIdx = activePageIndex.coerceIn(0, pages.lastIndex)
        canvas.translate((safeIdx - animatedPagePos) * (contentW * 0.35f), 0f)

        when (pages[safeIdx]) {
            DeckPage.PULSE -> drawPulsePage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, mascotState, spriteFrame, density, onSelectPage, pages)
            DeckPage.MEDIA -> drawMediaPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, mascotState, spriteFrame, density)
            DeckPage.DAY -> drawDayPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, mascotState, spriteFrame, density)
            DeckPage.TOOLS -> drawToolsPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, density, isSummoned)
        }
        canvas.restoreToCount(clipSave)
        canvas.restoreToCount(save)
    }

    // =========================================================================
    // 1. PULSE — Living Companion Hub, Daily Rhythm & Quick Actions
    // =========================================================================
    private fun drawPulsePage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, mascotState: MascotState, frame: Int, dp: Float,
        onSelectPage: (Int) -> Unit, pages: List<DeckPage>
    ) {
        val settings = hub.repository.store.current
        val snap = hub.repository.snapshot.value
        val coat = CoatPalette.byId(settings.coatId)
        val hat = HatAccessory.byId(settings.hatId)
        val totalW = r - l

        // Row 1: Hero Live Card (76dp)
        val heroH = 76f * dp
        drawCardSurface(canvas, l, t, r, t + heroH, 20f * dp, 0x18FFFFFF, dp)

        val avSz = 56f * dp
        tmpRect2.set(l + 12f * dp, t + (heroH - avSz) * 0.5f, l + 12f * dp + avSz, t + (heroH + avSz) * 0.5f)
        fillPaint.color = 0x14FFFFFF
        canvas.drawRoundRect(tmpRect2, 16f * dp, 16f * dp, fillPaint)
        spritePainter.drawMascotFrame(canvas, hub.spriteCache, mascotState, frame, coat, hat, tmpRect2)

        val tx = tmpRect2.right + 12f * dp
        val actionW = 72f * dp
        val tw = (r - tx - actionW - 18f * dp).coerceAtLeast(60f * dp)

        when {
            state.breathing.active -> {
                drawHeading(canvas, state.breathing.phase.label, tx, t + 30f * dp, tw, 15.5f * dp, BloopColors.HYDRATE_SKY_NIGHT)
                drawText(canvas, "Cycle ${state.breathing.cycleIndex + 1} of ${state.breathing.totalCycles}", tx, t + 49f * dp, tw, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                drawPillButton(canvas, RectF(r - actionW - 10f * dp, t + 24f * dp, r - 10f * dp, t + 52f * dp), "Stop", 0x26FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                    hub.timerEngine.stopBreathing()
                }
            }
            state.timer.isRunning -> {
                val ft = state.timer
                val acc = if (ft.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
                drawHeading(canvas, ft.formatted(), tx, t + 31f * dp, tw, 18f * dp, acc)
                drawText(canvas, if (ft.isStopwatch) "Stopwatch running" else "${ft.label} · ${if (ft.isPaused) "Paused" else "Live"}", tx, t + 49f * dp, tw, 10.2f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                drawPillButton(canvas, RectF(r - actionW - 10f * dp, t + 24f * dp, r - 10f * dp, t + 52f * dp), if (ft.isPaused) "Resume" else "Pause", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
                    hub.timerEngine.pauseOrResume()
                }
            }
            state.media?.isPlaying == true -> {
                val m = state.media!!
                drawHeading(canvas, m.title, tx, t + 30f * dp, tw, 14.5f * dp, 0xFFFFFFFF.toInt())
                drawText(canvas, "♪ ${m.artist}", tx, t + 48f * dp, tw, 10.5f * dp, m.accentColor, false)
                drawPillButton(canvas, RectF(r - actionW - 10f * dp, t + 24f * dp, r - 10f * dp, t + 52f * dp), "Pause", 0xFFFFFFFF.toInt(), BloopColors.ISLAND_CORE, dp) {
                    hub.mediaBridge.togglePlayPause()
                }
            }
            state.ambientSound != AmbientSoundMode.OFF -> {
                drawHeading(canvas, "${state.ambientSound.label} Sound", tx, t + 30f * dp, tw, 15f * dp, BloopColors.FOCUS_MINT_BRIGHT)
                drawText(canvas, state.ambientSound.tagline, tx, t + 48f * dp, tw, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                drawPillButton(canvas, RectF(r - actionW - 10f * dp, t + 24f * dp, r - 10f * dp, t + 52f * dp), "Mute", 0x26FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                    hub.ambientEngine.stop()
                }
            }
            state.upcomingBlock != null -> {
                val (blk, mins) = state.upcomingBlock!!
                drawHeading(canvas, blk.title, tx, t + 30f * dp, tw, 14.5f * dp, BloopColors.GLOW_AMBER)
                drawText(canvas, "Starts in ${mins} min", tx, t + 48f * dp, tw, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                drawPillButton(canvas, RectF(r - actionW - 10f * dp, t + 24f * dp, r - 10f * dp, t + 52f * dp), "Focus", BloopColors.FOCUS_MINT_BRIGHT, BloopColors.ISLAND_CORE, dp) {
                    hub.timerEngine.start(25, blk.title.take(18))
                }
            }
            else -> {
                val hour = LocalTime.now().hour
                val greet = when (hour) {
                    in 5..11 -> "Good morning"
                    in 12..16 -> "Good afternoon"
                    in 17..21 -> "Good evening"
                    else -> "Quiet hours"
                }
                val sub = if (state.device.isCharging) {
                    "${state.device.batteryPercent}% charging · ${state.sky.phase.label}"
                } else {
                    "${state.sky.phase.label} · ${state.sky.season.label}" + (state.sky.temperatureC?.let { " · ${it}°C" } ?: "")
                }
                drawHeading(canvas, greet, tx, t + 30f * dp, tw, 15.5f * dp, 0xFFFFFFFF.toInt())
                drawText(canvas, sub, tx, t + 48f * dp, tw, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                drawPillButton(canvas, RectF(r - actionW - 10f * dp, t + 24f * dp, r - 10f * dp, t + 52f * dp), "25m", BloopColors.FOCUS_MINT_BRIGHT, BloopColors.ISLAND_CORE, dp) {
                    hub.timerEngine.start(25, "Focus")
                }
            }
        }

        // Row 2: Daily Rhythm 4-Tile Bento Summary (46dp)
        val midTop = t + heroH + 9f * dp
        val midH = 44f * dp
        val gap = 7f * dp
        val cardW = (totalW - gap * 3f) / 4f
        val dayIdx = pages.indexOf(DeckPage.DAY).takeIf { it >= 0 } ?: 0
        drawMiniStatTile(canvas, RectF(l, midTop, l + cardW, midTop + midH), "${snap.todayFocusMinutes}m", "Focus", BloopColors.FOCUS_MINT_BRIGHT, dp) {
            onSelectPage(dayIdx)
        }
        drawMiniStatTile(canvas, RectF(l + (cardW + gap), midTop, l + cardW * 2 + gap, midTop + midH), "${snap.todayWaterGlasses}/${settings.water.dailyGoalGlasses}", "Water", BloopColors.HYDRATE_SKY_NIGHT, dp) {
            hub.timerEngine.confirmWater()
        }
        drawMiniStatTile(canvas, RectF(l + (cardW + gap) * 2, midTop, l + cardW * 3 + gap * 2, midTop + midH), "${snap.todayHabitsDone}/${snap.habits.size}", "Habits", BloopColors.NIGHT_ACCENT_VIOLET, dp) {
            onSelectPage(dayIdx)
        }
        drawMiniStatTile(canvas, RectF(l + (cardW + gap) * 3, midTop, r, midTop + midH), "${snap.focusStreakDays}d", "Streak", BloopColors.GLOW_AMBER, dp) {
            onSelectPage(dayIdx)
        }

        // Row 3: 4 Quick Care & Capture Pills (bottom)
        val qTop = midTop + midH + 9f * dp
        val qH = (b - qTop).coerceIn(28f * dp, 38f * dp)
        val qw = (totalW - gap * 3f) / 4f
        drawPillButton(canvas, RectF(l, qTop, l + qw, qTop + qH), "Stopwatch", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.22f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
            hub.timerEngine.startStopwatch("Stopwatch")
        }
        drawPillButton(canvas, RectF(l + (qw + gap), qTop, l + qw * 2 + gap, qTop + qH), "Water +1", BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.24f), BloopColors.HYDRATE_SKY_NIGHT, dp) {
            hub.timerEngine.confirmWater()
        }
        drawPillButton(canvas, RectF(l + (qw + gap) * 2, qTop, l + qw * 3 + gap * 2, qTop + qH), "Breathe", 0x22FFFFFF, 0xFFFFFFFF.toInt(), dp) {
            hub.timerEngine.startBreathing()
        }
        drawPillButton(canvas, RectF(l + (qw + gap) * 3, qTop, r, qTop + qH), "+ Note", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
            InlineReplyActivity.launchNote(context)
            onRequestCollapse()
        }
    }

    // =========================================================================
    // 2. MEDIA — Vibrant Album Art, Scrub Seekbar, Transport & Sleep Timer
    // =========================================================================
    private fun drawMediaPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, mascotState: MascotState, frame: Int, dp: Float
    ) {
        val m = state.media
        if (m == null) {
            drawCardSurface(canvas, l, t, r, b, 22f * dp, 0x14FFFFFF, dp)
            val cx = (l + r) * 0.5f
            val cy = (t + b) * 0.42f
            tmpRect2.set(cx - 30f * dp, cy - 30f * dp, cx + 30f * dp, cy + 30f * dp)
            spritePainter.drawMascotFrame(
                canvas, hub.spriteCache, mascotState, frame,
                CoatPalette.byId(hub.repository.store.current.coatId),
                HatAccessory.byId(hub.repository.store.current.hatId),
                tmpRect2
            )
            chipPaint.color = BloopColors.ISLAND_TEXT_MUTED
            chipPaint.textSize = 11f * dp
            canvas.drawText("Play music or start a soundscape below", cx, cy + 44f * dp, chipPaint)
            drawSleepTimerStrip(canvas, l + 16f * dp, b - 34f * dp, r - 16f * dp, b - 10f * dp, state, dp)
            return
        }

        val tintBg = BloopColors.blend(0xFF0A0C12.toInt(), m.accentColor, 0.30f)
        drawCardSurface(canvas, l, t, r, b, 22f * dp, tintBg, dp)

        val artSz = 58f * dp
        val artRect = RectF(l + 14f * dp, t + 12f * dp, l + 14f * dp + artSz, t + 12f * dp + artSz)
        if (m.albumArt != null && !m.albumArt!!.isRecycled) {
            val bmp = m.albumArt!!
            val save = canvas.save()
            tmpPath.reset()
            tmpPath.addRoundRect(artRect, 15f * dp, 15f * dp, Path.Direction.CW)
            canvas.clipPath(tmpPath)
            val bw = bmp.width.toFloat().coerceAtLeast(1f)
            val bh = bmp.height.toFloat().coerceAtLeast(1f)
            val scale = maxOf(artRect.width() / bw, artRect.height() / bh)
            val dw = bw * scale
            val dh = bh * scale
            tmpRect2.set(artRect.centerX() - dw * 0.5f, artRect.centerY() - dh * 0.5f, artRect.centerX() + dw * 0.5f, artRect.centerY() + dh * 0.5f)
            canvas.drawBitmap(bmp, null, tmpRect2, null)
            canvas.restoreToCount(save)
        } else {
            fillPaint.color = m.accentColor
            canvas.drawRoundRect(artRect, 15f * dp, 15f * dp, fillPaint)
            spritePainter.drawMascotFrame(
                canvas, hub.spriteCache, MascotState.MUSIC_BOP, frame,
                CoatPalette.byId(hub.repository.store.current.coatId), HatAccessory.NONE, artRect
            )
        }
        addHit(artRect) { hub.mediaBridge.openSourceApp(); onRequestCollapse() }

        val tx = artRect.right + 12f * dp
        val tw = r - tx - (if (m.isPlaying) 112f else 68f) * dp
        drawHeading(canvas, m.title, tx, t + 32f * dp, tw, 15f * dp, 0xFFFFFFFF.toInt())
        drawText(canvas, m.artist, tx, t + 50f * dp, tw, 11f * dp, BloopColors.ISLAND_TEXT_MUTED, false)

        if (m.isPlaying) {
            fillPaint.color = m.accentColor
            val eqBaseX = r - 102f * dp
            val eqCy = t + 28f * dp
            val tSec = android.os.SystemClock.uptimeMillis() / 160.0
            for (i in 0 until 4) {
                val barH = (4f + abs(sin(tSec + i * 1.15)).toFloat() * 11f) * dp
                canvas.drawRoundRect(eqBaseX + i * 4.5f * dp, eqCy - barH * 0.5f, eqBaseX + i * 4.5f * dp + 2.6f * dp, eqCy + barH * 0.5f, 2f * dp, 2f * dp, fillPaint)
            }
        }

        drawPillButton(canvas, RectF(r - 60f * dp, t + 14f * dp, r - 14f * dp, t + 38f * dp), state.device.audioOutputLabel, 0x26FFFFFF, 0xFFFFFFFF.toInt(), dp) {
            hub.mediaBridge.openOutputSwitcher()
        }
        if (state.mediaSessions.size > 1) {
            drawPillButton(canvas, RectF(r - 60f * dp, t + 43f * dp, r - 14f * dp, t + 65f * dp), "Next ${state.mediaSessions.size}", 0x1EFFFFFF, 0xFFFFFFFF.toInt(), dp) {
                hub.mediaBridge.cycleSession(1)
            }
        }

        // Scrub Seekbar
        val pos = m.estimatedPositionMs()
        val seekY = t + 82f * dp
        val seekRect = RectF(l + 16f * dp, seekY - 12f * dp, r - 16f * dp, seekY + 14f * dp)
        seekBarRect = seekRect
        val frac = if (m.durationMs > 0) (pos.toFloat() / m.durationMs).coerceIn(0f, 1f) else 0f
        fillPaint.color = 0x2BFFFFFF
        canvas.drawRoundRect(seekRect.left, seekY, seekRect.right, seekY + 5f * dp, 3f * dp, 3f * dp, fillPaint)
        fillPaint.color = m.accentColor
        val fillX = seekRect.left + seekRect.width() * frac
        canvas.drawRoundRect(seekRect.left, seekY, fillX.coerceAtLeast(seekRect.left + 6f * dp), seekY + 5f * dp, 3f * dp, 3f * dp, fillPaint)
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(fillX, seekY + 2.5f * dp, 5.5f * dp, fillPaint)
        drawText(canvas, formatMmSs(pos), seekRect.left, seekY + 16f * dp, 48f * dp, 9f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
        drawText(canvas, formatMmSs(m.durationMs), seekRect.right - 32f * dp, seekY + 16f * dp, 42f * dp, 9f * dp, BloopColors.ISLAND_TEXT_MUTED, false)

        // Transport Controls
        val cy = t + 120f * dp
        val cx = (l + r) * 0.5f
        drawPillButton(canvas, RectF(cx - 130f * dp, cy - 13f * dp, cx - 92f * dp, cy + 13f * dp), "-15", 0x1AFFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp) {
            hub.mediaBridge.seekTo((pos - 15_000L).coerceAtLeast(0L))
        }
        drawVectorCircleBtn(canvas, cx - 60f * dp, cy, 17f * dp, 0x20FFFFFF, dp, "prev") { hub.mediaBridge.previous() }
        drawVectorCircleBtn(canvas, cx, cy, 20f * dp, 0xFFFFFFFF.toInt(), dp, if (m.isPlaying) "pause" else "play") { hub.mediaBridge.togglePlayPause() }
        drawVectorCircleBtn(canvas, cx + 60f * dp, cy, 17f * dp, 0x20FFFFFF, dp, "next") { hub.mediaBridge.next() }
        drawPillButton(canvas, RectF(cx + 92f * dp, cy - 13f * dp, cx + 130f * dp, cy + 13f * dp), "+15", 0x1AFFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp) {
            hub.mediaBridge.seekTo((pos + 15_000L).coerceAtMost(m.durationMs.coerceAtLeast(pos + 15_000L)))
        }

        // Bottom Sleep Timer Strip (auto-pauses music & soundscapes!)
        drawSleepTimerStrip(canvas, l + 16f * dp, b - 28f * dp, r - 16f * dp, b - 7f * dp, state, dp)
    }

    private fun drawSleepTimerStrip(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, state: IslandState, dp: Float) {
        if (state.sleepTimer.isRunning) {
            val midY = (t + b) * 0.5f + 3.5f * dp
            drawText(canvas, "Sleep timer · pauses audio in ${state.sleepTimer.compactFormatted()}", l, midY, r - l - 68f * dp, 9.5f * dp, BloopColors.NIGHT_ACCENT_VIOLET, true)
            drawPillButton(canvas, RectF(r - 58f * dp, t, r, b), "Cancel", BloopColors.withAlpha(BloopColors.ALERT_CORAL, 0.34f), 0xFFFFFFFF.toInt(), dp) {
                hub.timerEngine.cancelSleepTimer()
            }
        } else {
            val midY = (t + b) * 0.5f + 3.5f * dp
            drawText(canvas, "Sleep:", l, midY, 44f * dp, 9.2f * dp, BloopColors.ISLAND_TEXT_MUTED, true)
            var x = l + 42f * dp
            val gap = 6f * dp
            val pw = ((r - x - gap * 3f) / 4f).coerceAtLeast(36f * dp)
            for (min in listOf(15, 30, 45, 60)) {
                drawPillButton(canvas, RectF(x, t, x + pw, b), "${min}m", 0x1EFFFFFF, 0xFFFFFFFF.toInt(), dp) {
                    hub.timerEngine.startSleepTimer(min)
                }
                x += pw + gap
            }
        }
    }

    // =========================================================================
    // 3. DAY — Radial Dial, Focus/Stopwatch/Pomodoro/Breathing & Hydration
    // =========================================================================
    private fun drawDayPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, mascotState: MascotState, frame: Int, dp: Float
    ) {
        val h = b - t
        val totalW = r - l
        val snap = hub.repository.snapshot.value
        val settings = hub.repository.store.current
        val coat = CoatPalette.byId(settings.coatId)
        val hat = HatAccessory.byId(settings.hatId)

        val dialColW = min(116f * dp, totalW * 0.37f)
        val dialSize = min(dialColW - 4f * dp, h - 54f * dp).coerceAtLeast(82f * dp)
        val rad = dialSize * 0.5f
        val cx = l + dialColW * 0.5f
        val cy = t + rad + 4f * dp

        val innerRad = rad - 6.5f * dp
        fillPaint.color = 0x13FFFFFF
        canvas.drawCircle(cx, cy, innerRad, fillPaint)

        val zone = ZoneId.systemDefault()
        val now = LocalTime.now(zone)
        val nowMs = System.currentTimeMillis()
        tmpRect.set(cx - innerRad + 2.5f * dp, cy - innerRad + 2.5f * dp, cx + innerRad - 2.5f * dp, cy + innerRad - 2.5f * dp)
        for (blk in state.calendarBlocks) {
            val st = Instant.ofEpochMilli(blk.startMs).atZone(zone).toLocalTime()
            val en = Instant.ofEpochMilli(blk.endMs).atZone(zone).toLocalTime()
            val startMin = (st.hour % 12) * 60 + st.minute
            val endMin = (en.hour % 12) * 60 + en.minute
            val startAng = -90f + (startMin / 720f) * 360f
            val sweep = (((endMin - startMin + 720) % 720).coerceAtLeast(20)) / 720f * 360f
            val isNow = nowMs in blk.startMs..blk.endMs
            fillPaint.color = BloopColors.withAlpha(blk.colorArgb, if (isNow) 0.94f else 0.62f)
            canvas.drawArc(tmpRect, startAng, sweep, true, fillPaint)
            strokePaint.color = 0x4406070A
            strokePaint.strokeWidth = 1f * dp
            canvas.drawArc(tmpRect, startAng, sweep, true, strokePaint)
        }

        for (i in 0 until 12) {
            val ang = Math.toRadians(-90.0 + i * 30.0)
            val isMajor = i % 3 == 0
            val rOuter = innerRad - 1.5f * dp
            val rInner = rOuter - (if (isMajor) 5.5f else 3f) * dp
            strokePaint.color = if (isMajor) 0x66FFFFFF else 0x26FFFFFF
            strokePaint.strokeWidth = (if (isMajor) 1.5f else 1f) * dp
            canvas.drawLine(
                cx + cos(ang).toFloat() * rInner, cy + sin(ang).toFloat() * rInner,
                cx + cos(ang).toFloat() * rOuter, cy + sin(ang).toFloat() * rOuter,
                strokePaint
            )
        }

        val handAng = Math.toRadians((-90f + ((now.hour % 12) * 60 + now.minute) / 720f * 360f).toDouble())
        val tipX = cx + cos(handAng).toFloat() * (innerRad - 5f * dp)
        val tipY = cy + sin(handAng).toFloat() * (innerRad - 5f * dp)
        strokePaint.color = BloopColors.FOCUS_MINT_BRIGHT
        strokePaint.strokeWidth = 2.2f * dp
        canvas.drawLine(cx, cy, tipX, tipY, strokePaint)
        fillPaint.color = BloopColors.withAlpha(BloopColors.FOCUS_MINT_BRIGHT, 0.30f)
        canvas.drawCircle(tipX, tipY, 5f * dp, fillPaint)
        fillPaint.color = BloopColors.FOCUS_MINT_BRIGHT
        canvas.drawCircle(tipX, tipY, 2.4f * dp, fillPaint)

        strokePaint.strokeWidth = 3.2f * dp
        strokePaint.color = 0x1EFFFFFF
        canvas.drawCircle(cx, cy, rad - 1.6f * dp, strokePaint)
        tmpRect.set(cx - rad + 1.6f * dp, cy - rad + 1.6f * dp, cx + rad - 1.6f * dp, cy + rad - 1.6f * dp)
        when {
            state.breathing.active -> {
                strokePaint.color = BloopColors.HYDRATE_SKY_NIGHT
                canvas.drawArc(tmpRect, -90f, state.breathing.phaseProgress01.coerceIn(0f, 1f) * 360f, false, strokePaint)
            }
            state.timer.isRunning -> {
                strokePaint.color = when {
                    state.timer.isPaused || state.timer.isBreak -> BloopColors.GLOW_AMBER
                    else -> BloopColors.FOCUS_MINT_BRIGHT
                }
                canvas.drawArc(tmpRect, -90f, state.timer.progress01.coerceIn(0f, 1f) * 360f, false, strokePaint)
            }
        }

        val hubR = 19.5f * dp
        fillPaint.color = BloopColors.ISLAND_CORE
        canvas.drawCircle(cx, cy, hubR, fillPaint)
        strokePaint.color = 0x2AFFFFFF
        strokePaint.strokeWidth = 1f * dp
        canvas.drawCircle(cx, cy, hubR, strokePaint)
        val sprHalf = 15.5f * dp
        tmpRect2.set(cx - sprHalf, cy - sprHalf, cx + sprHalf, cy + sprHalf)
        spritePainter.drawMascotFrame(canvas, hub.spriteCache, mascotState, frame, coat, hat, tmpRect2)

        val capTop = (cy + rad + 10f * dp).coerceAtMost(b - 42f * dp)
        val capH = 22f * dp
        val (capLabel, capBg, capFg) = when {
            state.breathing.active -> Triple(
                "Calm ${state.breathing.cycleIndex + 1}/${state.breathing.totalCycles}",
                BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.24f),
                BloopColors.HYDRATE_SKY_NIGHT
            )
            state.timer.isRunning -> Triple(
                when {
                    state.timer.isBreak -> "Break"
                    state.timer.isStopwatch -> "Stopwatch"
                    else -> state.timer.label
                },
                BloopColors.withAlpha(if (state.timer.isPaused || state.timer.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT, 0.20f),
                if (state.timer.isPaused || state.timer.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
            )
            state.upcomingBlock != null -> Triple(
                "${state.upcomingBlock!!.first.title} · ${state.upcomingBlock!!.second}m",
                BloopColors.withAlpha(BloopColors.GLOW_AMBER, 0.22f),
                BloopColors.GLOW_AMBER
            )
            state.currentBlock != null -> Triple(
                state.currentBlock!!.title,
                BloopColors.withAlpha(BloopColors.NIGHT_ACCENT_VIOLET, 0.26f),
                0xFFFFFFFF.toInt()
            )
            else -> Triple("Open day", 0x56080A10, BloopColors.ISLAND_TEXT_MUTED)
        }
        tmpRect.set(l, capTop, l + dialColW, capTop + capH)
        fillPaint.color = capBg
        canvas.drawRoundRect(tmpRect, capH * 0.5f, capH * 0.5f, fillPaint)
        chipPaint.textSize = 9.2f * dp
        chipPaint.color = capFg
        val ellCap = TextUtils.ellipsize(capLabel, chipPaint, (dialColW - 12f * dp).coerceAtLeast(24f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(ellCap, cx, tmpRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)

        val streakText = if (snap.focusStreakDays > 0) "${snap.focusStreakDays}d streak · ${snap.todayFocusMinutes}m" else "${snap.todayFocusMinutes}m focused today"
        chipPaint.textSize = 8.4f * dp
        chipPaint.color = if (snap.focusStreakDays > 0) BloopColors.GLOW_AMBER else BloopColors.ISLAND_TEXT_MUTED
        canvas.drawText(TextUtils.ellipsize(streakText, chipPaint, dialColW, TextUtils.TruncateAt.END).toString(), cx, capTop + capH + 13f * dp, chipPaint)

        // Right column
        val rx = l + dialColW + 12f * dp
        val rw = r - rx

        if (state.breathing.active) {
            drawCardSurface(canvas, rx, t, r, b, 20f * dp, BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.16f), dp)
            strokePaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.34f)
            strokePaint.strokeWidth = 1f * dp
            tmpRect.set(rx, t, r, b)
            canvas.drawRoundRect(tmpRect, 20f * dp, 20f * dp, strokePaint)

            fillPaint.color = BloopColors.HYDRATE_SKY_NIGHT
            canvas.drawCircle(rx + 17f * dp, t + 18f * dp, 3f * dp, fillPaint)
            drawText(canvas, "BREATHING · 1 MIN", rx + 25f * dp, t + 21f * dp, rw - 92f * dp, 8.4f * dp, BloopColors.HYDRATE_SKY_NIGHT, true)

            val orbFrac = when (state.breathing.phase) {
                BreathingPhase.INHALE -> 0.42f + 0.58f * state.breathing.phaseProgress01
                BreathingPhase.HOLD -> 1.0f
                BreathingPhase.EXHALE -> 1.0f - 0.58f * state.breathing.phaseProgress01
            }
            val cueText = when (state.breathing.phase) {
                BreathingPhase.INHALE -> "Slow steady inhale"
                BreathingPhase.HOLD -> "Soften your shoulders"
                BreathingPhase.EXHALE -> "Long easy exhale"
            }
            val orbR = (11f + 13f * orbFrac) * dp
            val orbCx = r - 40f * dp
            val orbCy = t + h * 0.50f
            fillPaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.14f)
            canvas.drawCircle(orbCx, orbCy, orbR + 9f * dp, fillPaint)
            fillPaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.30f)
            canvas.drawCircle(orbCx, orbCy, orbR + 4f * dp, fillPaint)
            fillPaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.72f)
            canvas.drawCircle(orbCx, orbCy, orbR, fillPaint)

            strokePaint.color = 0x24FFFFFF
            strokePaint.strokeWidth = 2.4f * dp
            canvas.drawCircle(orbCx, orbCy, 31f * dp, strokePaint)
            strokePaint.color = BloopColors.HYDRATE_SKY_NIGHT
            tmpRect.set(orbCx - 31f * dp, orbCy - 31f * dp, orbCx + 31f * dp, orbCy + 31f * dp)
            canvas.drawArc(tmpRect, -90f, state.breathing.phaseProgress01.coerceIn(0f, 1f) * 360f, false, strokePaint)

            val textW = (rw - 82f * dp).coerceAtLeast(60f * dp)
            drawHeading(canvas, state.breathing.phase.label, rx + 14f * dp, t + 56f * dp, textW, 16.5f * dp, 0xFFFFFFFF.toInt())
            drawText(canvas, cueText, rx + 14f * dp, t + 74f * dp, textW, 10.2f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
            drawText(canvas, "Cycle ${state.breathing.cycleIndex + 1} of ${state.breathing.totalCycles}", rx + 14f * dp, t + 92f * dp, textW, 9.6f * dp, BloopColors.HYDRATE_SKY_NIGHT, true)
            drawPillButton(canvas, RectF(rx + 14f * dp, b - 38f * dp, rx + 94f * dp, b - 12f * dp), "Stop", 0x28FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                hub.timerEngine.stopBreathing()
            }
            return
        }

        val timerH = 108f * dp
        if (state.timer.isRunning) {
            val ft = state.timer
            val accent = if (ft.isPaused || ft.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
            val cardBg = BloopColors.blend(0xFF141821.toInt(), if (ft.isPaused || ft.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT, 0.14f)
            drawCardSurface(canvas, rx, t, r, t + timerH, 18f * dp, cardBg, dp)
            strokePaint.color = BloopColors.withAlpha(accent, 0.36f)
            strokePaint.strokeWidth = 1f * dp
            tmpRect.set(rx, t, r, t + timerH)
            canvas.drawRoundRect(tmpRect, 18f * dp, 18f * dp, strokePaint)

            fillPaint.color = accent
            canvas.drawCircle(rx + 14f * dp, t + 15f * dp, 3f * dp, fillPaint)
            val modeLbl = when {
                ft.isBreak -> if (ft.pomodoroPhase == "LONG_BREAK") "LONG BREAK" else "SHORT BREAK"
                ft.isStopwatch -> "STOPWATCH ↑"
                else -> ft.label.uppercase()
            }
            drawText(canvas, modeLbl, rx + 21f * dp, t + 18f * dp, rw - 88f * dp, 8.4f * dp, accent, true)

            if (settings.focus.pomodoroEnabled && !ft.isStopwatch) {
                // 4-cycle Pomodoro indicator dots
                for (i in 0 until 4) {
                    val dx = r - 56f * dp - (3 - i) * 7.5f * dp
                    fillPaint.color = if (i <= ft.pomodoroCycleIndex) accent else 0x2EFFFFFF
                    canvas.drawCircle(dx, t + 15f * dp, 2.3f * dp, fillPaint)
                }
            }

            val statusLbl = if (ft.isPaused) "PAUSED" else "LIVE"
            val stPillRect = RectF(r - 48f * dp, t + 7.5f * dp, r - 10f * dp, t + 22f * dp)
            fillPaint.color = BloopColors.withAlpha(accent, 0.22f)
            canvas.drawRoundRect(stPillRect, stPillRect.height() * 0.5f, stPillRect.height() * 0.5f, fillPaint)
            chipPaint.textSize = 7.4f * dp
            chipPaint.color = accent
            canvas.drawText(statusLbl, stPillRect.centerX(), stPillRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)

            tmpRect.set(rx + 12f * dp, t + 27f * dp, r - 12f * dp, t + 60f * dp)
            fillPaint.color = 0x38000000
            canvas.drawRoundRect(tmpRect, 11f * dp, 11f * dp, fillPaint)
            pixelPaint.color = accent
            PixelDigitFont.drawCentered(canvas, ft.compactFormatted(), tmpRect.centerX(), tmpRect.top + 7f * dp, 3.8f * dp, pixelPaint)

            val barL = rx + 12f * dp
            val barR = r - 12f * dp
            val barY = t + 65.5f * dp
            val barH = 4f * dp
            fillPaint.color = 0x22FFFFFF
            canvas.drawRoundRect(barL, barY, barR, barY + barH, barH * 0.5f, barH * 0.5f, fillPaint)
            val fillW = ((barR - barL) * ft.progress01.coerceIn(0f, 1f)).coerceAtLeast(barH)
            fillPaint.color = accent
            canvas.drawRoundRect(barL, barY, barL + fillW, barY + barH, barH * 0.5f, barH * 0.5f, fillPaint)

            val bw = (rw - 28f * dp) / 3f
            val by = t + 75.5f * dp
            val btnH = 25.5f * dp
            drawPillButton(canvas, RectF(rx + 9f * dp, by, rx + 9f * dp + bw, by + btnH), if (ft.isPaused) "Resume" else "Pause", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
                hub.timerEngine.pauseOrResume()
            }
            if (ft.isStopwatch || ft.isBreak) {
                drawPillButton(canvas, RectF(rx + 14f * dp + bw, by, rx + 14f * dp + bw * 2, by + btnH), if (ft.isBreak) "Skip" else "Finish", BloopColors.withAlpha(accent, 0.28f), accent, dp) {
                    hub.timerEngine.completeNow()
                }
            } else {
                drawPillButton(canvas, RectF(rx + 14f * dp + bw, by, rx + 14f * dp + bw * 2, by + btnH), "+5m", 0x24FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                    hub.timerEngine.addMinutes(5)
                }
            }
            drawPillButton(canvas, RectF(rx + 19f * dp + bw * 2, by, r - 9f * dp, by + btnH), "End", BloopColors.withAlpha(BloopColors.ALERT_CORAL, 0.36f), 0xFFFFFFFF.toInt(), dp) {
                hub.timerEngine.cancel()
            }
        } else {
            drawCardSurface(canvas, rx, t, r, t + timerH, 18f * dp, 0x16FFFFFF, dp)
            val todayPill = "${snap.todayFocusMinutes}m"
            chipPaint.textSize = 8.4f * dp
            val todayW = chipPaint.measureText(todayPill) + 12f * dp
            val todayRect = RectF(r - 10f * dp - todayW, t + 10f * dp, r - 10f * dp, t + 26f * dp)
            fillPaint.color = if (snap.todayFocusMinutes > 0) BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.20f) else 0x18FFFFFF
            canvas.drawRoundRect(todayRect, todayRect.height() * 0.5f, todayRect.height() * 0.5f, fillPaint)
            chipPaint.color = if (snap.todayFocusMinutes > 0) BloopColors.FOCUS_MINT_BRIGHT else BloopColors.ISLAND_TEXT_MUTED
            canvas.drawText(todayPill, todayRect.centerX(), todayRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)

            drawHeading(canvas, "Focus Session", rx + 12f * dp, t + 23f * dp, (todayRect.left - rx - 18f * dp).coerceAtLeast(40f * dp), 13.2f * dp, 0xFFFFFFFF.toInt())

            val pw = (rw - 30f * dp) / 3f
            listOf(15, 25, 45).forEachIndexed { idx, min ->
                val bx = rx + 9f * dp + idx * (pw + 6f * dp)
                drawPillButton(
                    canvas, RectF(bx, t + 36f * dp, bx + pw, t + 66f * dp), "${min}m",
                    if (min == 25) BloopColors.FOCUS_MINT_BRIGHT else 0x22FFFFFF,
                    if (min == 25) BloopColors.ISLAND_CORE else 0xFFFFFFFF.toInt(),
                    dp
                ) { hub.timerEngine.start(min, "Focus") }
            }

            val halfW = (rw - 24f * dp) * 0.5f
            val swRect = RectF(rx + 9f * dp, t + 73f * dp, rx + 9f * dp + halfW, t + 99f * dp)
            drawPillButton(canvas, swRect, "Stopwatch ↑", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.20f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
                hub.timerEngine.startStopwatch("Stopwatch")
            }
            strokePaint.color = BloopColors.withAlpha(BloopColors.FOCUS_MINT_BRIGHT, 0.30f)
            strokePaint.strokeWidth = 1f * dp
            canvas.drawRoundRect(swRect, swRect.height() * 0.5f, swRect.height() * 0.5f, strokePaint)

            drawPillButton(canvas, RectF(rx + 15f * dp + halfW, t + 73f * dp, r - 9f * dp, t + 99f * dp), "Pomodoro", BloopColors.withAlpha(BloopColors.NIGHT_ACCENT_VIOLET, 0.26f), 0xFFFFFFFF.toInt(), dp) {
                hub.timerEngine.startPomodoro()
            }
        }

        // Bottom 2-Tile Row: Hydration (62%) | Breathe 1m (38%)
        val wy = t + timerH + 8f * dp
        val rowGap = 6f * dp
        val waterW = (rw - rowGap) * 0.62f
        val waterRight = rx + waterW
        val waterGoal = settings.water.dailyGoalGlasses.coerceAtLeast(1)
        val waterFrac = (snap.todayWaterGlasses.toFloat() / waterGoal).coerceIn(0f, 1f)
        val waterBg = if (state.waterDue) BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.24f) else 0x16FFFFFF
        drawCardSurface(canvas, rx, wy, waterRight, b, 16f * dp, waterBg, dp)
        if (state.waterDue) {
            strokePaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.55f)
            strokePaint.strokeWidth = 1.1f * dp
            tmpRect.set(rx, wy, waterRight, b)
            canvas.drawRoundRect(tmpRect, 16f * dp, 16f * dp, strokePaint)
        }

        drawDropletIcon(canvas, rx + 13f * dp, wy + 13f * dp, 4.2f * dp, BloopColors.HYDRATE_SKY_NIGHT)
        val wCount = "${snap.todayWaterGlasses}/$waterGoal"
        chipPaint.textSize = 8.8f * dp
        val wCountW = chipPaint.measureText(wCount)
        drawText(canvas, if (state.waterDue) "Sip?" else "Water", rx + 21f * dp, wy + 16f * dp, (waterW - wCountW - 32f * dp).coerceAtLeast(24f), 10f * dp, if (state.waterDue) BloopColors.HYDRATE_SKY_NIGHT else 0xFFFFFFFF.toInt(), true)
        drawText(canvas, wCount, waterRight - 9f * dp - wCountW, wy + 16f * dp, wCountW + 4f * dp, 8.8f * dp, if (state.waterDue) BloopColors.HYDRATE_SKY_NIGHT else BloopColors.ISLAND_TEXT_MUTED, true)

        val wBarL = rx + 9f * dp
        val wBarR = waterRight - 9f * dp
        val wBarY = wy + 21.5f * dp
        fillPaint.color = 0x20FFFFFF
        canvas.drawRoundRect(wBarL, wBarY, wBarR, wBarY + 3.5f * dp, 2f * dp, 2f * dp, fillPaint)
        val wFill = ((wBarR - wBarL) * waterFrac).coerceAtLeast(if (snap.todayWaterGlasses > 0) 4f * dp else 0f)
        if (wFill > 0f) {
            fillPaint.color = BloopColors.HYDRATE_SKY_NIGHT
            canvas.drawRoundRect(wBarL, wBarY, wBarL + wFill, wBarY + 3.5f * dp, 2f * dp, 2f * dp, fillPaint)
        }

        val wBtnTop = wy + 29f * dp
        val wBtnBot = b - 6f * dp
        if (state.waterDue) {
            val innerW = wBarR - wBarL
            val drankW = (innerW - 4f * dp) * 0.56f
            drawPillButton(canvas, RectF(wBarL, wBtnTop, wBarL + drankW, wBtnBot), "Drank", BloopColors.HYDRATE_SKY, BloopColors.ISLAND_CORE, dp) {
                hub.timerEngine.confirmWater()
            }
            drawPillButton(canvas, RectF(wBarL + drankW + 4f * dp, wBtnTop, wBarR, wBtnBot), "15m", 0x22FFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp) {
                hub.timerEngine.snoozeWater(15)
            }
        } else {
            drawPillButton(canvas, RectF(wBarL, wBtnTop, wBarR, wBtnBot), "Drank +1", BloopColors.HYDRATE_SKY, BloopColors.ISLAND_CORE, dp) {
                hub.timerEngine.confirmWater()
            }
        }

        val breatheL = waterRight + rowGap
        val breatheRect = RectF(breatheL, wy, r, b)
        val bIdx = hitTargets.size
        val bScale = if (pressedIndex == bIdx) 0.93f else 1f
        val bSave = canvas.save()
        canvas.scale(bScale, bScale, breatheRect.centerX(), breatheRect.centerY())
        drawCardSurface(canvas, breatheRect.left, breatheRect.top, breatheRect.right, breatheRect.bottom, 16f * dp, BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.14f), dp)
        strokePaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.30f)
        strokePaint.strokeWidth = 1f * dp
        canvas.drawRoundRect(breatheRect, 16f * dp, 16f * dp, strokePaint)

        val bcx = breatheRect.centerX()
        val bcy = wy + 18f * dp
        fillPaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.22f)
        canvas.drawCircle(bcx, bcy, 9.5f * dp, fillPaint)
        fillPaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.42f)
        canvas.drawCircle(bcx, bcy, 5.8f * dp, fillPaint)
        fillPaint.color = BloopColors.HYDRATE_SKY_NIGHT
        canvas.drawCircle(bcx, bcy, 2.5f * dp, fillPaint)

        chipPaint.color = 0xFFFFFFFF.toInt()
        chipPaint.textSize = 9.5f * dp
        canvas.drawText("Breathe", bcx, wy + 39f * dp, chipPaint)
        chipPaint.color = BloopColors.HYDRATE_SKY_NIGHT
        chipPaint.textSize = 8.2f * dp
        canvas.drawText("1 min", bcx, wy + 50f * dp, chipPaint)
        canvas.restoreToCount(bSave)
        addHit(breatheRect) { hub.timerEngine.startBreathing() }
    }

    // =========================================================================
    // 4. TOOLS — Toggles, Sliders, Ambient Soundscapes & Pinned Apps Shelf
    // =========================================================================
    private fun drawToolsPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, dp: Float, isSummoned: Boolean
    ) {
        val dev = state.device
        val totalW = r - l
        val gap = 7f * dp
        val tileW = (totalW - gap * 3f) / 4f
        val tileH = 48f * dp

        drawToolTile(canvas, RectF(l, t, l + tileW, t + tileH), "torch", "Torch", if (dev.torchOn) "On" else "Off", dev.torchOn, BloopColors.GLOW_AMBER, dp) {
            hub.deviceMonitor.toggleTorch()
        }
        val ringerLabel = when (dev.ringerMode) { 0 -> "Silent"; 1 -> "Vibrate"; else -> "Ring" }
        drawToolTile(canvas, RectF(l + (tileW + gap), t, l + tileW * 2 + gap, t + tileH), "bell", "Sound", ringerLabel, dev.ringerMode != 2, if (dev.ringerMode == 0) BloopColors.ALERT_CORAL else BloopColors.NIGHT_ACCENT_VIOLET, dp) {
            hub.deviceMonitor.cycleRingerMode()
        }
        drawToolTile(canvas, RectF(l + (tileW + gap) * 2, t, l + tileW * 3 + gap * 2, t + tileH), "rotate", "Rotate", if (dev.rotationLocked) "Locked" else "Auto", dev.rotationLocked, BloopColors.NIGHT_ACCENT_VIOLET, dp) {
            hub.deviceMonitor.toggleRotationLock()
        }
        drawToolTile(canvas, RectF(l + (tileW + gap) * 3, t, r, t + tileH), "wifi", "Network", "Wi-Fi", false, BloopColors.HYDRATE_SKY_NIGHT, dp) {
            hub.deviceMonitor.openSystemPanel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            onRequestCollapse()
        }

        // Row 2: Glossy Volume & Brightness Sliders
        val sY = t + tileH + 8f * dp
        val halfW = (totalW - 10f * dp) * 0.5f
        val volRect = RectF(l, sY, l + halfW, sY + 29f * dp)
        volumeBarRect = volRect
        drawGlossSlider(canvas, volRect, dev.volumePercent, "Vol  ${dev.volumePercent}%", BloopColors.NIGHT_ACCENT_VIOLET, dp)

        val briRect = RectF(l + halfW + 10f * dp, sY, r, sY + 29f * dp)
        brightnessBarRect = briRect
        drawGlossSlider(canvas, briRect, dev.brightnessPercent, "Light  ${dev.brightnessPercent}%", BloopColors.GLOW_AMBER, dp)

        // Row 3: Cozy On-Device Ambient Soundscapes
        val aY = sY + 37f * dp
        val aH = 26f * dp
        val modes = listOf(AmbientSoundMode.RAIN, AmbientSoundMode.BROWN_NOISE, AmbientSoundMode.CAMPFIRE, AmbientSoundMode.WIND)
        val mw = (totalW - gap * 3f) / 4f
        modes.forEachIndexed { i, mode ->
            val mx = l + i * (mw + gap)
            val active = state.ambientSound == mode
            val rect = RectF(mx, aY, mx + mw, aY + aH)
            drawPillButton(
                canvas, rect, mode.label,
                if (active) BloopColors.FOCUS_MINT_BRIGHT else 0x1DFFFFFF,
                if (active) BloopColors.ISLAND_CORE else 0xFFFFFFFF.toInt(),
                dp
            ) { hub.ambientEngine.toggle(mode) }
        }

        // Row 4: Utility + Pinned Apps Shelf
        val shelfTop = aY + aH + 8f * dp
        val shelfH = (b - shelfTop - 13f * dp).coerceIn(36f * dp, 44f * dp)
        drawCardSurface(canvas, l, shelfTop, r, shelfTop + shelfH, 15f * dp, 0x15FFFFFF, dp)
        val midY = shelfTop + shelfH * 0.5f
        val btnH = 24f * dp
        val by = midY - btnH * 0.5f

        var px = l + 8f * dp
        drawPillButton(canvas, RectF(px, by, px + 58f * dp, by + btnH), "+ Note", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
            InlineReplyActivity.launchNote(context)
            onRequestCollapse()
        }
        px += 64f * dp
        drawPillButton(canvas, RectF(px, by, px + 36f * dp, by + btnH), "BT", BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.24f), BloopColors.HYDRATE_SKY_NIGHT, dp) {
            hub.deviceMonitor.openSystemPanel(Settings.ACTION_BLUETOOTH_SETTINGS)
            onRequestCollapse()
        }
        px += 42f * dp

        val pinned = hub.repository.store.current.pinnedAppPackages.take(5)
        if (pinned.isEmpty()) {
            drawText(canvas, "Pin apps in Island → Apps", px + 4f * dp, midY + 3.5f * dp, (r - px - 12f * dp).coerceAtLeast(10f), 9.2f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
        } else {
            val iconSz = 22f * dp
            val wellSz = 28f * dp
            val wellGap = 5f * dp
            var wx = r - 8f * dp - (pinned.size * wellSz + (pinned.size - 1) * wellGap)
            if (wx < px + 4f * dp) wx = px + 4f * dp
            for (pkg in pinned) {
                if (wx + wellSz > r - 6f * dp) break
                val well = RectF(wx, midY - wellSz * 0.5f, wx + wellSz, midY + wellSz * 0.5f)
                fillPaint.color = 0x1AFFFFFF
                canvas.drawCircle(well.centerX(), well.centerY(), wellSz * 0.5f, fillPaint)
                loadIcon(pkg)?.let { d ->
                    val inset = (wellSz - iconSz) * 0.5f
                    d.setBounds((well.left + inset).toInt(), (well.top + inset).toInt(), (well.right - inset).toInt(), (well.bottom - inset).toInt())
                    d.draw(canvas)
                }
                addHit(well) {
                    hub.deviceMonitor.launchPackage(pkg)
                    onRequestCollapse()
                }
                wx += wellSz + wellGap
            }
        }

        val battLabel = if (dev.isCharging) "${dev.batteryPercent}%⚡" else "${dev.batteryPercent}%"
        val ambLabel = if (state.ambientSound != AmbientSoundMode.OFF) " · ${state.ambientSound.label}" else ""
        chipPaint.color = BloopColors.ISLAND_TEXT_MUTED
        chipPaint.textSize = 8.6f * dp
        canvas.drawText("$battLabel · ${if (isSummoned) "Pet out" else "Docked"}$ambLabel", (l + r) * 0.5f, b - 1f * dp, chipPaint)
    }

    private fun drawMiniStatTile(canvas: Canvas, rect: RectF, value: String, label: String, accent: Int, dp: Float, onClick: () -> Unit) {
        val idx = hitTargets.size
        val scale = if (pressedIndex == idx) 0.93f else 1f
        val save = canvas.save()
        canvas.scale(scale, scale, rect.centerX(), rect.centerY())
        drawCardSurface(canvas, rect.left, rect.top, rect.right, rect.bottom, 14f * dp, 0x18FFFFFF, dp)
        chipPaint.color = accent
        chipPaint.textSize = 13f * dp
        canvas.drawText(value, rect.centerX(), rect.top + 20f * dp, chipPaint)
        chipPaint.color = BloopColors.ISLAND_TEXT_MUTED
        chipPaint.textSize = 8.5f * dp
        canvas.drawText(label, rect.centerX(), rect.top + 34f * dp, chipPaint)
        canvas.restoreToCount(save)
        addHit(rect, onClick)
    }

    private fun drawToolTile(
        canvas: Canvas, rect: RectF, icon: String, title: String, sub: String,
        active: Boolean, accent: Int, dp: Float, onClick: () -> Unit
    ) {
        val idx = hitTargets.size
        val scale = if (pressedIndex == idx) 0.92f else 1f
        val save = canvas.save()
        canvas.scale(scale, scale, rect.centerX(), rect.centerY())

        val bg = if (active) BloopColors.withAlpha(accent, 0.28f) else 0x17FFFFFF
        drawCardSurface(canvas, rect.left, rect.top, rect.right, rect.bottom, 15f * dp, bg, dp)
        if (active) {
            strokePaint.color = BloopColors.withAlpha(accent, 0.65f)
            strokePaint.strokeWidth = 1.2f * dp
            canvas.drawRoundRect(rect, 15f * dp, 15f * dp, strokePaint)
        }

        val icx = rect.centerX()
        val icy = rect.top + 15f * dp
        val iconColor = if (active) accent else 0xFFFFFFFF.toInt()
        strokePaint.color = iconColor
        strokePaint.strokeWidth = 1.7f * dp
        fillPaint.color = iconColor
        when (icon) {
            "torch" -> {
                canvas.drawCircle(icx, icy, 4f * dp, strokePaint)
                for (a in 0 until 6) {
                    val ang = a * Math.PI / 3.0
                    canvas.drawLine(
                        icx + cos(ang).toFloat() * 6.5f * dp, icy + sin(ang).toFloat() * 6.5f * dp,
                        icx + cos(ang).toFloat() * 8.8f * dp, icy + sin(ang).toFloat() * 8.8f * dp,
                        strokePaint
                    )
                }
            }
            "bell" -> {
                tmpRect2.set(icx - 5f * dp, icy - 5.5f * dp, icx + 5f * dp, icy + 3.5f * dp)
                canvas.drawArc(tmpRect2, 180f, 180f, false, strokePaint)
                canvas.drawLine(icx - 5.5f * dp, icy + 2.8f * dp, icx + 5.5f * dp, icy + 2.8f * dp, strokePaint)
                canvas.drawCircle(icx, icy + 5.5f * dp, 1.4f * dp, fillPaint)
            }
            "rotate" -> {
                tmpRect2.set(icx - 5.5f * dp, icy - 5.5f * dp, icx + 5.5f * dp, icy + 5.5f * dp)
                canvas.drawArc(tmpRect2, -60f, 260f, false, strokePaint)
                canvas.drawCircle(icx + 4.5f * dp, icy - 3f * dp, 1.6f * dp, fillPaint)
            }
            "wifi" -> {
                tmpRect2.set(icx - 7.5f * dp, icy - 3f * dp, icx + 7.5f * dp, icy + 12f * dp)
                canvas.drawArc(tmpRect2, 225f, 90f, false, strokePaint)
                tmpRect2.set(icx - 4f * dp, icy + 0.5f * dp, icx + 4f * dp, icy + 8.5f * dp)
                canvas.drawArc(tmpRect2, 225f, 90f, false, strokePaint)
                canvas.drawCircle(icx, icy + 6f * dp, 1.6f * dp, fillPaint)
            }
        }

        chipPaint.color = 0xFFFFFFFF.toInt()
        chipPaint.textSize = 9.2f * dp
        canvas.drawText(title, icx, rect.top + 32f * dp, chipPaint)
        chipPaint.color = if (active) accent else BloopColors.ISLAND_TEXT_MUTED
        chipPaint.textSize = 8f * dp
        canvas.drawText(sub, icx, rect.top + 42f * dp, chipPaint)

        canvas.restoreToCount(save)
        addHit(rect, onClick)
    }

    private fun drawDropletIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        tmpPath.reset()
        tmpPath.moveTo(cx, cy - r * 1.25f)
        tmpPath.cubicTo(cx + r * 0.9f, cy - r * 0.1f, cx + r * 1.15f, cy + r * 0.85f, cx, cy + r * 1.05f)
        tmpPath.cubicTo(cx - r * 1.15f, cy + r * 0.85f, cx - r * 0.9f, cy - r * 0.1f, cx, cy - r * 1.25f)
        tmpPath.close()
        fillPaint.color = color
        canvas.drawPath(tmpPath, fillPaint)
    }

    private fun drawCardSurface(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int, dp: Float) {
        tmpRect.set(l, t, r, b)
        fillPaint.color = color
        canvas.drawRoundRect(tmpRect, rad, rad, fillPaint)
        strokePaint.color = 0x14FFFFFF
        strokePaint.strokeWidth = 1f * dp
        canvas.drawRoundRect(tmpRect, rad, rad, strokePaint)
    }

    private fun drawPillButton(canvas: Canvas, rect: RectF, label: String, bg: Int, fg: Int, dp: Float, onClick: () -> Unit) {
        val idx = hitTargets.size
        val scale = if (pressedIndex == idx) 0.93f else 1f
        val save = canvas.save()
        canvas.scale(scale, scale, rect.centerX(), rect.centerY())
        fillPaint.color = bg
        canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        chipPaint.color = fg
        chipPaint.textSize = 9.8f * dp
        canvas.drawText(label, rect.centerX(), rect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
        canvas.restoreToCount(save)
        addHit(rect, onClick)
    }

    private fun drawVectorCircleBtn(canvas: Canvas, cx: Float, cy: Float, r: Float, bg: Int, dp: Float, icon: String, onClick: () -> Unit) {
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        val idx = hitTargets.size
        val scale = if (pressedIndex == idx) 0.89f else 1f
        val save = canvas.save()
        canvas.scale(scale, scale, cx, cy)
        fillPaint.color = bg
        canvas.drawCircle(cx, cy, r, fillPaint)
        val fg = if (bg == 0xFFFFFFFF.toInt()) BloopColors.ISLAND_CORE else 0xFFFFFFFF.toInt()
        fillPaint.color = fg
        strokePaint.color = fg
        strokePaint.strokeWidth = 2.1f * dp
        when (icon) {
            "play" -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - r * 0.22f, cy - r * 0.34f)
                tmpPath.lineTo(cx + r * 0.36f, cy)
                tmpPath.lineTo(cx - r * 0.22f, cy + r * 0.34f)
                tmpPath.close()
                canvas.drawPath(tmpPath, fillPaint)
            }
            "pause" -> {
                val bw = r * 0.16f
                val bh = r * 0.38f
                canvas.drawRoundRect(cx - r * 0.28f, cy - bh, cx - r * 0.28f + bw, cy + bh, bw * 0.4f, bw * 0.4f, fillPaint)
                canvas.drawRoundRect(cx + r * 0.12f, cy - bh, cx + r * 0.12f + bw, cy + bh, bw * 0.4f, bw * 0.4f, fillPaint)
            }
            "next" -> {
                tmpPath.reset()
                tmpPath.moveTo(cx - r * 0.28f, cy - r * 0.28f)
                tmpPath.lineTo(cx + r * 0.14f, cy)
                tmpPath.lineTo(cx - r * 0.28f, cy + r * 0.28f)
                tmpPath.close()
                canvas.drawPath(tmpPath, fillPaint)
                canvas.drawLine(cx + r * 0.24f, cy - r * 0.28f, cx + r * 0.24f, cy + r * 0.28f, strokePaint)
            }
            "prev" -> {
                tmpPath.reset()
                tmpPath.moveTo(cx + r * 0.28f, cy - r * 0.28f)
                tmpPath.lineTo(cx - r * 0.14f, cy)
                tmpPath.lineTo(cx + r * 0.28f, cy + r * 0.28f)
                tmpPath.close()
                canvas.drawPath(tmpPath, fillPaint)
                canvas.drawLine(cx - r * 0.24f, cy - r * 0.28f, cx - r * 0.24f, cy + r * 0.28f, strokePaint)
            }
        }
        canvas.restoreToCount(save)
        addHit(rect, onClick)
    }

    private fun drawGlossSlider(canvas: Canvas, rect: RectF, percent: Int, label: String, color: Int, dp: Float) {
        fillPaint.color = 0x1AFFFFFF
        canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        val fw = (rect.width() * (percent.coerceIn(0, 100) / 100f)).coerceAtLeast(rect.height())
        fillPaint.color = BloopColors.withAlpha(color, 0.78f)
        canvas.drawRoundRect(rect.left, rect.top, rect.left + fw, rect.bottom, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        chipPaint.color = 0xFFFFFFFF.toInt()
        chipPaint.textSize = 9.8f * dp
        canvas.drawText(label, rect.centerX(), rect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
    }

    private fun drawHeading(canvas: Canvas, raw: String, x: Float, baselineY: Float, maxW: Float, sizePx: Float, color: Int) {
        headingPaint.textSize = sizePx
        headingPaint.color = color
        canvas.drawText(TextUtils.ellipsize(raw, headingPaint, maxW.coerceAtLeast(10f), TextUtils.TruncateAt.END).toString(), x, baselineY, headingPaint)
    }

    private fun drawText(canvas: Canvas, raw: String, x: Float, baselineY: Float, maxW: Float, sizePx: Float, color: Int, bold: Boolean) {
        val p = if (bold) textPaint else mutedPaint
        p.textSize = sizePx
        p.color = color
        canvas.drawText(TextUtils.ellipsize(raw, p, maxW.coerceAtLeast(10f), TextUtils.TruncateAt.END).toString(), x, baselineY, p)
    }

    private fun formatMmSs(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(sec / 60, sec % 60)
    }

    private fun loadIcon(pkg: String): Drawable? {
        if (iconCache.containsKey(pkg)) return iconCache[pkg]
        val d = runCatching {
            context.packageManager.getApplicationIcon(
                context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            )
        }.getOrElse {
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationIcon(pkg)
            }.getOrNull()
        }
        iconCache[pkg] = d
        return d
    }

    private fun addHit(rect: RectF, action: () -> Unit) {
        hitTargets.add(HitTarget(RectF(rect), action))
    }
}
