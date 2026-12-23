package com.bloop.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import com.bloop.core.data.DeckPage
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.design.PixelDigitFont
import com.bloop.core.system.BloopNotificationListener
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.IslandState
import com.bloop.core.system.NowItem
import com.bloop.core.system.nowItems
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
 * Refined, spacious, liquid-glass Super-Deck renderer with:
 * - Sliding spring-animated tab indicator + persistent mint Summon button + clean chevron collapse
 * - Real vector icons (Play/Pause/Prev/Next/Torch/Bell/Rotate/Droplet/Speaker/Sun/Close)
 * - Sorted Comms sub-tabs (Chats | Mail) so nothing ever cramps or overlaps
 * - Press-bounce button feedback (tracks pressedHitIndex on ACTION_DOWN)
 * - Zero Jetpack Compose imports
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
    private var nowPage = 0
    fun resetInboxPage() { nowPage = 0 }
    private var nowFeed = emptyList<NowItem>()
    private var feedSource: IslandState? = null
    private var commsSubTab: Int = 0 // 0 = Chats, 1 = Mail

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

        // === TOP HEADER: Sliding segmented tab pill + Summon chip + circular collapse chevron ===
        val topY = bounds.top + 12f * density
        val barH = 32f * density

        // Right controls: Collapse circle + Summon pill
        val closeSz = barH
        val closeRect = RectF(bounds.right - pad - closeSz, topY, bounds.right - pad, topY + barH)
        val summonW = 68f * density
        val summonRect = RectF(closeRect.left - 6f * density - summonW, topY, closeRect.left - 6f * density, topY + barH)

        // Sliding Segmented Tab Container
        val tabsLeft = bounds.left + pad
        val tabsRight = summonRect.left - 8f * density
        val segRect = RectF(tabsLeft, topY, tabsRight, topY + barH)
        fillPaint.color = 0x1AFFFFFF
        canvas.drawRoundRect(segRect, barH * 0.5f, barH * 0.5f, fillPaint)

        val segInnerW = (segRect.width() - 6f * density).coerceAtLeast(10f)
        val tabW = segInnerW / pages.size
        val clampedPos = animatedPagePos.coerceIn(-0.18f, (pages.size - 1) + 0.18f)

        // Liquid sliding active indicator pill!
        val pillL = segRect.left + 3f * density + clampedPos * tabW
        val stretch = (abs(clampedPos - activePageIndex) * 8f * density).coerceAtMost(10f * density)
        fillPaint.color = BloopColors.NIGHT_ACCENT_VIOLET
        canvas.drawRoundRect(
            pillL - stretch * 0.4f,
            segRect.top + 3f * density,
            pillL + tabW + stretch * 0.4f,
            segRect.bottom - 3f * density,
            (barH - 6f * density) * 0.5f,
            (barH - 6f * density) * 0.5f,
            fillPaint
        )

        chipPaint.textSize = 9.1f * density
        pages.forEachIndexed { idx, p ->
            val rLeft = segRect.left + 3f * density + idx * tabW
            val tRect = RectF(rLeft, segRect.top, rLeft + tabW, segRect.bottom)
            val closeness = (1f - abs(clampedPos - idx)).coerceIn(0f, 1f)
            chipPaint.color = BloopColors.blend(BloopColors.ISLAND_TEXT_MUTED, 0xFFFFFFFF.toInt(), closeness)
            val baseline = tRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f
            canvas.drawText(p.label, tRect.centerX(), baseline, chipPaint)
            addHit(tRect) { onSelectPage(idx) }
        }

        // Summon / Dock mint hero pill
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

        // === BODY AREA (smoothly clips and slides horizontally with animatedPagePos!) ===
        val contentTop = topY + barH + 12f * density
        val contentBottom = bounds.bottom - 14f * density
        val contentLeft = bounds.left + pad
        val contentRight = bounds.right - pad
        val contentW = (contentRight - contentLeft).coerceAtLeast(100f)

        val clipSave = canvas.save()
        canvas.clipRect(contentLeft - 2f * density, contentTop - 2f * density, contentRight + 2f * density, contentBottom + 2f * density)

        val safeIdx = activePageIndex.coerceIn(0, pages.lastIndex)
        val slideOffset = (safeIdx - animatedPagePos) * (contentW * 0.35f)
        canvas.translate(slideOffset, 0f)

        when (pages[safeIdx]) {
            DeckPage.NOW -> drawNowPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, mascotState, spriteFrame, density)
            DeckPage.MEDIA -> drawMediaPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, mascotState, spriteFrame, density)
            DeckPage.COMMS -> drawCommsPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, density)
            DeckPage.DAY -> drawDayPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, mascotState, spriteFrame, density)
            DeckPage.TOOLS -> drawToolsPage(canvas, contentLeft, contentTop, contentRight, contentBottom, state, density, isSummoned)
        }
        canvas.restoreToCount(clipSave)

        canvas.restoreToCount(save)
    }

    private fun drawNowPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, mascotState: MascotState, frame: Int, dp: Float
    ) {
        val settings = hub.repository.store.current
        val locked = state.device.isLocked && settings.redactSensitiveOnLockScreen
        val coat = CoatPalette.byId(settings.coatId)
        val hat = HatAccessory.byId(settings.hatId)

        var y = t
        val heroH = 78f * dp
        drawCardSurface(canvas, l, y, r, y + heroH, 20f * dp, 0x17FFFFFF, dp)

        // Bloop pixel avatar framed softly
        val avSz = 56f * dp
        tmpRect2.set(l + 12f * dp, y + (heroH - avSz) * 0.5f, l + 12f * dp + avSz, y + (heroH + avSz) * 0.5f)
        fillPaint.color = 0x12FFFFFF
        canvas.drawRoundRect(tmpRect2, 16f * dp, 16f * dp, fillPaint)
        spritePainter.drawMascotFrame(canvas, hub.spriteCache, mascotState, frame, coat, hat, tmpRect2)

        val tx = tmpRect2.right + 12f * dp
        val tw = r - tx - 14f * dp

        when {
            state.activeCall != null -> {
                val c = state.activeCall!!
                drawHeading(canvas, c.caller, tx, y + 29f * dp, tw, 15.5f * dp, BloopColors.FOCUS_MINT_BRIGHT)
                drawText(canvas, c.subtitle, tx, y + 46f * dp, tw * 0.5f, 11f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                var bx = r - 12f * dp
                c.declineAction?.let { d ->
                    bx -= 68f * dp
                    drawPillButton(canvas, RectF(bx, y + 40f * dp, bx + 68f * dp, y + 68f * dp), "End", BloopColors.ALERT_CORAL, 0xFFFFFFFF.toInt(), dp) {
                        BloopNotificationListener.sendAction(context, d)
                    }
                    bx -= 8f * dp
                }
                c.answerAction?.let { a ->
                    bx -= 74f * dp
                    drawPillButton(canvas, RectF(bx, y + 40f * dp, bx + 74f * dp, y + 68f * dp), "Answer", BloopColors.FOCUS_MINT_BRIGHT, BloopColors.ISLAND_CORE, dp) {
                        BloopNotificationListener.sendAction(context, a)
                    }
                }
            }
            state.activeOtp != null -> {
                val otp = state.activeOtp!!
                drawHeading(canvas, if (locked) "Code hidden" else otp.code, tx, y + 34f * dp, tw - 78f * dp, 20f * dp, BloopColors.GLOW_AMBER)
                drawText(canvas, "Verification · ${otp.sourceApp}", tx, y + 54f * dp, tw - 78f * dp, 11f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                if (!locked) {
                    drawPillButton(canvas, RectF(r - 84f * dp, y + 22f * dp, r - 12f * dp, y + 56f * dp), "Copy", BloopColors.FOCUS_MINT_BRIGHT, BloopColors.ISLAND_CORE, dp) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("OTP", otp.code))
                        hub.eventBus.clearOtp()
                        Toast.makeText(context, "Copied ${otp.code}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            state.activeAlarm != null -> {
                val al = state.activeAlarm!!
                drawHeading(canvas, al.title, tx, y + 28f * dp, tw, 15.5f * dp, BloopColors.ALERT_CORAL)
                al.snoozeAction?.let { s ->
                    drawPillButton(canvas, RectF(tx, y + 40f * dp, tx + 76f * dp, y + 66f * dp), "Snooze", 0x26FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                        BloopNotificationListener.sendAction(context, s)
                    }
                }
                al.dismissAction?.let { d ->
                    drawPillButton(canvas, RectF(tx + 84f * dp, y + 40f * dp, tx + 162f * dp, y + 66f * dp), "Stop", BloopColors.ALERT_CORAL, 0xFFFFFFFF.toInt(), dp) {
                        BloopNotificationListener.sendAction(context, d)
                    }
                }
            }
            state.activeNav != null -> {
                val nav = state.activeNav!!
                drawHeading(canvas, nav.distanceText, tx, y + 32f * dp, tw, 16f * dp, BloopColors.HYDRATE_SKY_NIGHT)
                drawText(canvas, nav.instruction, tx, y + 52f * dp, tw, 11.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                addHit(RectF(l, y, r, y + heroH)) {
                    BloopNotificationListener.sendPendingIntent(context, nav.contentIntent)
                    onRequestCollapse()
                }
            }
            state.timer.isRunning -> {
                val ft = state.timer
                val tag = if (ft.isStopwatch) "Stopwatch · ${ft.label}" else "Focus · ${ft.label}"
                val pauseTxt = if (ft.isPaused) " · Paused" else ""
                drawHeading(canvas, "${ft.formatted()}", tx, y + 28f * dp, tw - 122f * dp, 18f * dp, BloopColors.FOCUS_MINT_BRIGHT)
                drawText(canvas, "$tag$pauseTxt", tx, y + 46f * dp, tw - 122f * dp, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                val barY = y + 58f * dp
                fillPaint.color = 0x22FFFFFF
                canvas.drawRoundRect(tx, barY, r - 14f * dp, barY + 5f * dp, 3f * dp, 3f * dp, fillPaint)
                fillPaint.color = BloopColors.FOCUS_MINT_BRIGHT
                canvas.drawRoundRect(tx, barY, tx + (r - 14f * dp - tx) * ft.progress01.coerceIn(0.03f, 1f), barY + 5f * dp, 3f * dp, 3f * dp, fillPaint)

                drawPillButton(canvas, RectF(r - 126f * dp, y + 18f * dp, r - 70f * dp, y + 44f * dp), if (ft.isPaused) "Play" else "Pause", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
                    hub.timerEngine.pauseOrResume()
                }
                drawPillButton(canvas, RectF(r - 64f * dp, y + 18f * dp, r - 12f * dp, y + 44f * dp), "Done", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.30f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
                    hub.timerEngine.completeNow()
                }
            }
            state.activeProgress != null -> {
                val pr = state.activeProgress!!
                val pct = (pr.progress * 100 / pr.max.coerceAtLeast(1)).coerceIn(0, 100)
                drawHeading(canvas, pr.title, tx, y + 27f * dp, tw - 48f * dp, 14f * dp, BloopColors.ISLAND_TEXT)
                drawHeading(canvas, "$pct%", r - 54f * dp, y + 27f * dp, 42f * dp, 14f * dp, BloopColors.FOCUS_MINT_BRIGHT)
                val barY = y + 38f * dp
                fillPaint.color = 0x22FFFFFF
                canvas.drawRoundRect(tx, barY, r - 14f * dp, barY + 7f * dp, 4f * dp, 4f * dp, fillPaint)
                fillPaint.color = BloopColors.FOCUS_MINT_BRIGHT
                canvas.drawRoundRect(tx, barY, tx + (r - 14f * dp - tx) * (pct / 100f), barY + 7f * dp, 4f * dp, 4f * dp, fillPaint)
                drawText(canvas, pr.subtitle.ifEmpty { pr.etaText }, tx, y + 60f * dp, tw, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
            }
            else -> {
                val blk = state.currentBlock
                val title = when {
                    blk != null -> blk.title
                    state.device.isCharging -> "Charging · ${state.device.batteryPercent}%" +
                        if (state.device.temperatureC > 1f) " (${state.device.temperatureC.toInt()}°C)" else ""
                    state.device.batteryPercent <= 15 -> "Low battery · ${state.device.batteryPercent}%"
                    state.sky.isLiveWeather && state.sky.temperatureC != null ->
                        "${state.sky.phase.label} · ${state.sky.temperatureC}°C ${state.sky.weather.label}"
                    else -> "All calm around Bloop"
                }
                val titleColor = if (!state.device.isCharging && state.device.batteryPercent <= 15 && blk == null) {
                    BloopColors.ALERT_CORAL
                } else BloopColors.ISLAND_TEXT
                drawHeading(canvas, title, tx, y + 31f * dp, tw, 15.5f * dp, titleColor)
                val sub = if (state.waterDue) "Water check waiting on Day tab"
                else "${state.chats.size} chats  ·  ${state.emails.size} mail  ·  ${state.device.batteryPercent}% batt" +
                    if (state.device.powerSaveMode) " · Saver" else ""
                drawText(canvas, sub, tx, y + 51f * dp, tw, 11f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
            }
        }

        // Cache the projection across sprite frames and timer ticks.
        y += heroH + 8f * dp
        val previous = feedSource
        if (previous == null || previous.priority != state.priority || previous.chats != state.chats ||
            previous.emails != state.emails || previous.alerts != state.alerts) {
            val updated = state.nowItems()
            if (updated.firstOrNull()?.alert?.key != nowFeed.firstOrNull()?.alert?.key) nowPage = 0
            nowFeed = updated
            feedSource = IslandState(priority = state.priority, chats = state.chats, emails = state.emails, alerts = state.alerts)
        }
        if (nowFeed.isEmpty()) {
            drawCardSurface(canvas, l, y, r, min(b, y + 44f * dp), 16f * dp, 0x0EFFFFFF, dp)
            drawText(canvas, "No new chats, mail or alerts", l + 14f * dp, y + 26f * dp, r - l - 28f * dp, 10.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
        } else {
            val perPage = if (b - y >= 102f * dp) 2 else 1
            if (nowFeed.size > 1) {
                val pages = (nowFeed.size + perPage - 1) / perPage
                nowPage = nowPage.coerceIn(0, pages - 1)
                drawText(canvas, "Inbox (${nowFeed.size})", l + 4f * dp, y + 15f * dp, 86f * dp, 10f * dp, BloopColors.ISLAND_TEXT_MUTED, true)
                if (state.alerts.size > 1) {
                    drawPillButton(canvas, RectF(l + 88f * dp, y, l + 166f * dp, y + 21f * dp), "Clear alerts", 0x1EFFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp) {
                        state.alerts.forEach { BloopNotificationListener.dismissNotification(it.key) }
                    }
                }
                if (pages > 1) {
                    drawPillButton(canvas, RectF(r - 80f * dp, y, r, y + 21f * dp), "${nowPage + 1}/$pages  Next ›", 0x22FFFFFF, BloopColors.FOCUS_MINT_BRIGHT, dp) {
                        nowPage = (nowPage + 1) % pages
                    }
                }
                y += 24f * dp
            }
            val first = nowPage * perPage
            val count = min(perPage, nowFeed.size - first)
            val rowH = ((b - y - if (count > 1) 6f * dp else 0f) / count).coerceIn(36f * dp, 48f * dp)
            for (index in first until first + count) {
                val al = nowFeed[index].alert
                val kind = nowFeed[index].kind
                if (y + rowH > b + 4f * dp) break
                drawCardSurface(canvas, l, y, r, y + rowH, 16f * dp, 0x15FFFFFF, dp)
                // Real app icon + app name + ALERT kind badge!
                val iconSz = 20f * dp
                val ix = l + 10f * dp
                val iy = y + (rowH - iconSz) * 0.5f
                val appIcon = loadIcon(al.packageName)
                if (appIcon != null) {
                    appIcon.setBounds(ix.toInt(), iy.toInt(), (ix + iconSz).toInt(), (iy + iconSz).toInt())
                    appIcon.draw(canvas)
                } else {
                    fillPaint.color = BloopColors.NIGHT_ACCENT_VIOLET
                    canvas.drawCircle(ix + iconSz * 0.5f, iy + iconSz * 0.5f, 5f * dp, fillPaint)
                }
                val age = formatRelativeAge(al.timestampMs)
                val txRow = ix + iconSz + 8f * dp
                val hideAl = locked || al.isLockedContent
                drawText(canvas, if (hideAl) "${al.appLabel} · $age" else "${al.appLabel} · ${al.title}", txRow, y + rowH * 0.42f, r - txRow - 88f * dp, 11f * dp, BloopColors.ISLAND_TEXT, true)
                drawKindTag(canvas, r - 84f * dp, y + rowH * 0.42f - 10f * dp, if (hideAl) "LOCKED" else kind, if (hideAl) BloopColors.GLOW_AMBER else if (kind == "CHAT") BloopColors.FOCUS_MINT_BRIGHT else BloopColors.NIGHT_ACCENT_VIOLET, dp)
                drawText(canvas, if (hideAl) "New notification" else "${al.text} · $age", txRow, y + rowH * 0.78f, r - txRow - 44f * dp, 9.6f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                val xBtn = RectF(r - 34f * dp, y + (rowH - 22f * dp) * 0.5f, r - 12f * dp, y + (rowH + 22f * dp) * 0.5f)
                drawCloseIconButton(canvas, xBtn, dp) { BloopNotificationListener.dismissNotification(al.key) }
                addHit(RectF(l, y, r - 40f * dp, y + rowH)) {
                    if (BloopNotificationListener.sendPendingIntent(context, al.contentIntent)) {
                        BloopNotificationListener.clearAfterAction(al.key)
                        onRequestCollapse()
                    } else {
                        Toast.makeText(context, "Couldn’t open this notification", Toast.LENGTH_SHORT).show()
                    }
                }
                y += rowH + 6f * dp
            }
        }
    }

    private fun drawMediaPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, mascotState: MascotState, frame: Int, dp: Float
    ) {
        val m = state.media
        if (m == null) {
            drawCardSurface(canvas, l, t, r, b, 22f * dp, 0x14FFFFFF, dp)
            val cx = (l + r) * 0.5f
            val cy = (t + b) * 0.44f
            tmpRect2.set(cx - 34f * dp, cy - 34f * dp, cx + 34f * dp, cy + 34f * dp)
            spritePainter.drawMascotFrame(
                canvas, hub.spriteCache, mascotState, frame,
                CoatPalette.byId(hub.repository.store.current.coatId),
                HatAccessory.byId(hub.repository.store.current.hatId),
                tmpRect2
            )
            chipPaint.color = BloopColors.ISLAND_TEXT_MUTED
            chipPaint.textSize = 12f * dp
            canvas.drawText("Play Spotify, YT Music or any audio to control it here", cx, cy + 52f * dp, chipPaint)
            return
        }

        val tintBg = BloopColors.blend(0xFF0A0C12.toInt(), m.accentColor, 0.30f)
        drawCardSurface(canvas, l, t, r, b, 22f * dp, tintBg, dp)

        // Album Art with crisp squircle clip
        val artSz = 64f * dp
        val artRect = RectF(l + 14f * dp, t + 14f * dp, l + 14f * dp + artSz, t + 14f * dp + artSz)
        if (m.albumArt != null && !m.albumArt!!.isRecycled) {
            val bmp = m.albumArt!!
            val save = canvas.save()
            tmpPath.reset()
            tmpPath.addRoundRect(artRect, 16f * dp, 16f * dp, Path.Direction.CW)
            canvas.clipPath(tmpPath)
            val bw = bmp.width.toFloat().coerceAtLeast(1f)
            val bh = bmp.height.toFloat().coerceAtLeast(1f)
            val scale = maxOf(artRect.width() / bw, artRect.height() / bh)
            val dw = bw * scale
            val dh = bh * scale
            val ox = artRect.centerX() - dw * 0.5f
            val oy = artRect.centerY() - dh * 0.5f
            tmpRect2.set(ox, oy, ox + dw, oy + dh)
            canvas.drawBitmap(bmp, null, tmpRect2, null)
            canvas.restoreToCount(save)
        } else {
            fillPaint.color = m.accentColor
            canvas.drawRoundRect(artRect, 16f * dp, 16f * dp, fillPaint)
            spritePainter.drawMascotFrame(
                canvas, hub.spriteCache, MascotState.MUSIC_BOP, frame,
                CoatPalette.byId(hub.repository.store.current.coatId), HatAccessory.NONE, artRect
            )
        }
        addHit(artRect) { hub.mediaBridge.openSourceApp(); onRequestCollapse() }

        val tx = artRect.right + 14f * dp
        val tw = r - tx - (if (m.isPlaying) 112f else 68f) * dp
        drawHeading(canvas, m.title, tx, t + 34f * dp, tw, 15.5f * dp, 0xFFFFFFFF.toInt())
        drawText(canvas, m.artist, tx, t + 53f * dp, tw, 11.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)

        // Animated mini EQ wave bars next to Audio button when playing!
        if (m.isPlaying) {
            fillPaint.color = m.accentColor
            val eqBaseX = r - 102f * dp
            val eqCy = t + 30f * dp
            val tSec = android.os.SystemClock.uptimeMillis() / 160.0
            for (i in 0 until 4) {
                val barH = (4f + abs(sin(tSec + i * 1.15)).toFloat() * 11f) * dp
                canvas.drawRoundRect(eqBaseX + i * 4.5f * dp, eqCy - barH * 0.5f, eqBaseX + i * 4.5f * dp + 2.6f * dp, eqCy + barH * 0.5f, 2f * dp, 2f * dp, fillPaint)
            }
        }

        // Output device switcher button
        val outRect = RectF(r - 60f * dp, t + 16f * dp, r - 14f * dp, t + 42f * dp)
        drawPillButton(canvas, outRect, "Audio", 0x26FFFFFF, 0xFFFFFFFF.toInt(), dp) {
            hub.mediaBridge.openOutputSwitcher()
        }
        if (state.mediaSessions.size > 1) {
            drawPillButton(canvas, RectF(r - 60f * dp, t + 48f * dp, r - 14f * dp, t + 72f * dp), "Next ${state.mediaSessions.size}", 0x1EFFFFFF, 0xFFFFFFFF.toInt(), dp) {
                hub.mediaBridge.cycleSession(1)
            }
        }

        // Scrub Seekbar with timestamps
        val pos = m.estimatedPositionMs()
        val seekY = t + 92f * dp
        val seekRect = RectF(l + 16f * dp, seekY - 12f * dp, r - 16f * dp, seekY + 14f * dp)
        seekBarRect = seekRect
        val frac = if (m.durationMs > 0) (pos.toFloat() / m.durationMs).coerceIn(0f, 1f) else 0f
        fillPaint.color = 0x2BFFFFFF
        canvas.drawRoundRect(seekRect.left, seekY, seekRect.right, seekY + 5.5f * dp, 3f * dp, 3f * dp, fillPaint)
        fillPaint.color = m.accentColor
        val fillX = seekRect.left + seekRect.width() * frac
        canvas.drawRoundRect(seekRect.left, seekY, fillX.coerceAtLeast(seekRect.left + 6f * dp), seekY + 5.5f * dp, 3f * dp, 3f * dp, fillPaint)
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(fillX, seekY + 2.8f * dp, 6f * dp, fillPaint)

        drawText(canvas, formatMmSs(pos), seekRect.left, seekY + 18f * dp, 50f * dp, 9.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
        drawText(canvas, formatMmSs(m.durationMs), seekRect.right - 34f * dp, seekY + 18f * dp, 44f * dp, 9.5f * dp, BloopColors.ISLAND_TEXT_MUTED, false)

        // Centered Vector Transport Controls + quick -15s / +15s seek buttons (clean bottom clearance!)
        val cy = b - 28f * dp
        val cx = (l + r) * 0.5f
        drawPillButton(canvas, RectF(cx - 134f * dp, cy - 14f * dp, cx - 94f * dp, cy + 14f * dp), "-15", 0x1AFFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp) {
            hub.mediaBridge.seekTo((pos - 15_000L).coerceAtLeast(0L))
        }
        drawVectorCircleBtn(canvas, cx - 64f * dp, cy, 18f * dp, 0x20FFFFFF, dp, "prev") { hub.mediaBridge.previous() }
        drawVectorCircleBtn(canvas, cx, cy, 22f * dp, 0xFFFFFFFF.toInt(), dp, if (m.isPlaying) "pause" else "play") { hub.mediaBridge.togglePlayPause() }
        drawVectorCircleBtn(canvas, cx + 64f * dp, cy, 18f * dp, 0x20FFFFFF, dp, "next") { hub.mediaBridge.next() }
        drawPillButton(canvas, RectF(cx + 94f * dp, cy - 14f * dp, cx + 134f * dp, cy + 14f * dp), "+15", 0x1AFFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp) {
            hub.mediaBridge.seekTo((pos + 15_000L).coerceAtMost(m.durationMs.coerceAtLeast(pos + 15_000L)))
        }
    }

    private fun drawCommsPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, dp: Float
    ) {
        val settings = hub.repository.store.current
        val locked = state.device.isLocked && settings.redactSensitiveOnLockScreen

        // Smart default: if active sub-tab is empty and the other has unread items, show it
        if (commsSubTab == 0 && state.chats.isEmpty() && state.emails.isNotEmpty()) commsSubTab = 1
        if (commsSubTab == 1 && state.emails.isEmpty() && state.chats.isNotEmpty()) commsSubTab = 0

        // Clean compact segmented sub-switcher + Clear button when >1 unread item
        val showClearBtn = (commsSubTab == 0 && state.chats.size > 1) || (commsSubTab == 1 && state.emails.size > 1)
        val clearW = if (showClearBtn) 52f * dp else 0f
        val tabsEnd = if (showClearBtn) r - clearW - 6f * dp else r
        val subH = 26f * dp

        fillPaint.color = 0x16FFFFFF
        canvas.drawRoundRect(l, t, tabsEnd, t + subH, subH * 0.5f, subH * 0.5f, fillPaint)
        val halfW = (tabsEnd - l - 4f * dp) * 0.5f
        val activeX = if (commsSubTab == 0) l + 2f * dp else l + 2f * dp + halfW
        fillPaint.color = if (commsSubTab == 0) BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.28f) else BloopColors.withAlpha(BloopColors.GLOW_AMBER, 0.28f)
        canvas.drawRoundRect(activeX, t + 2f * dp, activeX + halfW, t + subH - 2f * dp, (subH - 4f * dp) * 0.5f, (subH - 4f * dp) * 0.5f, fillPaint)

        drawPillButton(
            canvas, RectF(l + 2f * dp, t + 2f * dp, l + 2f * dp + halfW, t + subH - 2f * dp),
            "Chats (${state.chats.size})", 0x00000000,
            if (commsSubTab == 0) BloopColors.HYDRATE_SKY_NIGHT else BloopColors.ISLAND_TEXT_MUTED, dp
        ) { commsSubTab = 0 }
        drawPillButton(
            canvas, RectF(l + 2f * dp + halfW, t + 2f * dp, tabsEnd - 2f * dp, t + subH - 2f * dp),
            "Mail (${state.emails.size})", 0x00000000,
            if (commsSubTab == 1) BloopColors.GLOW_AMBER else BloopColors.ISLAND_TEXT_MUTED, dp
        ) { commsSubTab = 1 }

        if (showClearBtn) {
            drawPillButton(
                canvas, RectF(tabsEnd + 6f * dp, t, r, t + subH),
                "Clear", 0x1EFFFFFF, BloopColors.ISLAND_TEXT_MUTED, dp
            ) {
                if (commsSubTab == 0) state.chats.toList().forEach { BloopNotificationListener.clearAfterAction(it.key) }
                else state.emails.toList().forEach { BloopNotificationListener.clearAfterAction(it.key) }
            }
        }

        var y = t + subH + 8f * dp
        val availH = (b - y).coerceAtLeast(64f * dp)

        if (commsSubTab == 0) {
            val chats = state.chats.take(2)
            if (chats.isEmpty()) {
                drawCommsEmptyState(canvas, l, y, r, b, "All caught up!", "New WhatsApp, Telegram & DM threads appear here.", dp)
                return
            }
            val single = chats.size == 1
            val cardH = if (single) availH else ((availH - 8f * dp) * 0.5f)
            for (chat in chats) {
                val hideChat = locked || chat.isLockedContent
                val accent = when {
                    chat.isLockedContent -> BloopColors.GLOW_AMBER
                    chat.isGroup -> BloopColors.FOCUS_MINT_BRIGHT
                    else -> BloopColors.HYDRATE_SKY_NIGHT
                }
                val kindLbl = when {
                    chat.isLockedContent -> "LOCKED"
                    chat.isGroup -> "GROUP"
                    else -> "CHAT"
                }
                drawCardSurface(canvas, l, y, r, y + cardH, 18f * dp, 0x17FFFFFF, dp)
                // Soft vertical accent indicator bar
                fillPaint.color = BloopColors.withAlpha(accent, 0.85f)
                canvas.drawRoundRect(l + 4f * dp, y + 12f * dp, l + 7f * dp, y + cardH - 12f * dp, 2f * dp, 2f * dp, fillPaint)

                // Avatar + corner app badge
                val avR = (if (single) 18f else 15f) * dp
                val avCx = l + (if (single) 32f else 28f) * dp
                val avCy = y + (if (single) 28f else 24f) * dp
                if (!hideChat && chat.avatar != null && !chat.avatar!!.isRecycled) {
                    val saveAv = canvas.save()
                    tmpPath.reset()
                    tmpPath.addCircle(avCx, avCy, avR, Path.Direction.CW)
                    canvas.clipPath(tmpPath)
                    tmpRect2.set(avCx - avR, avCy - avR, avCx + avR, avCy + avR)
                    canvas.drawBitmap(chat.avatar!!, null, tmpRect2, null)
                    canvas.restoreToCount(saveAv)
                } else {
                    fillPaint.color = BloopColors.withAlpha(accent, 0.30f)
                    canvas.drawCircle(avCx, avCy, avR, fillPaint)
                    chipPaint.color = accent
                    chipPaint.textSize = (if (single) 13f else 11f) * dp
                    val initLbl = if (hideChat) chat.appLabel.take(1) else chat.title.take(1)
                    canvas.drawText(initLbl.uppercase(), avCx, avCy - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
                }
                loadIcon(chat.packageName)?.let { appD ->
                    val bSz = (if (single) 15f else 12f) * dp
                    appD.setBounds((avCx + avR - bSz + 3f * dp).toInt(), (avCy + avR - bSz + 2f * dp).toInt(), (avCx + avR + 3f * dp).toInt(), (avCy + avR + 2f * dp).toInt())
                    appD.draw(canvas)
                }

                // Header line: Sender + Kind pill + Close X (strictly non-overlapping!)
                val headX = avCx + avR + 10f * dp
                val closeSz = 22f * dp
                val closeRect = RectF(r - 10f * dp - closeSz, y + 8f * dp, r - 10f * dp, y + 8f * dp + closeSz)
                drawCloseIconButton(canvas, closeRect, dp) {
                    BloopNotificationListener.dismissNotification(chat.key)
                }
                chipPaint.textSize = 8f * dp
                val tagW = chipPaint.measureText(kindLbl) + 10f * dp
                val tagLeft = closeRect.left - 6f * dp - tagW
                drawKindTag(canvas, tagLeft, y + 11.5f * dp, kindLbl, accent, dp)

                val cAge = formatRelativeAge(chat.timestampMs)
                val titleMaxW = (tagLeft - headX - 6f * dp).coerceAtLeast(36f * dp)
                drawHeading(canvas, if (hideChat) chat.appLabel else chat.title, headX, y + (if (single) 23f else 20f) * dp, titleMaxW, (if (single) 13.5f else 11.8f) * dp, 0xFFFFFFFF.toInt())

                if (single) {
                    drawText(canvas, "${chat.appLabel} · $cAge", headX, y + 38f * dp, r - headX - 40f * dp, 9.8f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                    // Dedicated soft message bubble container
                    val bubTop = y + 52f * dp
                    val bubBot = y + cardH - 38f * dp
                    if (bubBot > bubTop + 20f * dp) {
                        fillPaint.color = 0x26000000
                        canvas.drawRoundRect(l + 14f * dp, bubTop, r - 12f * dp, bubBot, 12f * dp, 12f * dp, fillPaint)
                        val bodyText = if (hideChat) "New notification received" else if (chat.lines.size > 1) {
                            chat.lines.takeLast(3).joinToString("\n") {
                                if (chat.isGroup && it.sender.isNotBlank()) "${it.sender}: ${it.text}" else it.text
                            }
                        } else chat.latestText
                        drawWrappedText(canvas, bodyText, l + 22f * dp, bubTop + 7f * dp, r - l - 44f * dp, 11f * dp, 0xFFEAEFF8.toInt(), 3)
                    }
                } else {
                    // Compact 2-card mode: 1 crisp line strictly ABOVE the action row!
                    val preview = if (hideChat) "New notification · $cAge" else "${chat.latestText} · $cAge"
                    drawText(canvas, preview, headX, y + 34.5f * dp, r - headX - 14f * dp, 10f * dp, 0xFFD9DFEC.toInt(), false)
                }

                // Bottom action bar — ZERO overlap with text above!
                val btnH = (if (single) 24f else 20f) * dp
                val ay = y + cardH - btnH - (if (single) 8f else 6f) * dp
                var rxRight = r - 10f * dp

                if (!hideChat) {
                    chat.markReadAction?.let { mr ->
                        val rw = 46f * dp
                        drawPillButton(canvas, RectF(rxRight - rw, ay, rxRight, ay + btnH), "Read", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.28f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
                            if (!BloopNotificationListener.sendAction(context, mr)) {
                                Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                                return@drawPillButton
                            }
                            BloopNotificationListener.clearAfterAction(chat.key)
                        }
                        rxRight -= rw + 5f * dp
                    }
                }
                if (chat.replyAction != null && !hideChat) {
                    val repW = 50f * dp
                    drawPillButton(canvas, RectF(rxRight - repW, ay, rxRight, ay + btnH), "Reply", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
                        InlineReplyActivity.launchReply(context, chat.key, chat.title)
                        onRequestCollapse()
                    }
                    rxRight -= repW + 5f * dp
                }
                if (chat.contentIntent != null) {
                    val opW = 46f * dp
                    drawPillButton(canvas, RectF(rxRight - opW, ay, rxRight, ay + btnH), "Open", 0x24FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                        if (!BloopNotificationListener.sendPendingIntent(context, chat.contentIntent)) {
                            Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                            return@drawPillButton
                        }
                        BloopNotificationListener.clearAfterAction(chat.key)
                        onRequestCollapse()
                    }
                    rxRight -= opW + 6f * dp
                }
                // Quick-reply chips fill remaining left width cleanly
                if (!hideChat && chat.replyAction != null) {
                    var qx = l + 14f * dp
                    for (chip in settings.quickReplies.take(if (single) 3 else 2)) {
                        val cw = (chip.length * 5.8f + 16f).coerceIn(36f, 80f) * dp
                        if (qx + cw > rxRight - 2f * dp) break
                        drawPillButton(canvas, RectF(qx, ay, qx + cw, ay + btnH), chip, 0x1EFFFFFF, 0xFFFFFFFF.toInt(), dp) {
                            if (!BloopNotificationListener.sendInlineReply(context, chat.replyAction, chip)) {
                                Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                                return@drawPillButton
                            }
                            BloopNotificationListener.clearAfterAction(chat.key)
                            Toast.makeText(context, "Sent: $chip", Toast.LENGTH_SHORT).show()
                        }
                        qx += cw + 5f * dp
                    }
                }
                y += cardH + 8f * dp
            }
        } else {
            val mails = state.emails.take(2)
            if (mails.isEmpty()) {
                drawCommsEmptyState(canvas, l, y, r, b, "Inbox quiet", "Gmail Tier 1 triage cards appear here automatically.", dp)
                return
            }
            val single = mails.size == 1
            val cardH = if (single) availH else ((availH - 8f * dp) * 0.5f)
            for (mail in mails) {
                val hideMail = locked || mail.isLockedContent
                val accent = if (mail.isVip && !hideMail) BloopColors.GLOW_AMBER else BloopColors.NIGHT_ACCENT_VIOLET
                val kindLbl = when {
                    mail.isLockedContent -> "LOCKED"
                    mail.isVip -> "VIP"
                    else -> "MAIL"
                }
                drawCardSurface(canvas, l, y, r, y + cardH, 18f * dp, 0x17FFFFFF, dp)
                fillPaint.color = BloopColors.withAlpha(accent, 0.85f)
                canvas.drawRoundRect(l + 4f * dp, y + 12f * dp, l + 7f * dp, y + cardH - 12f * dp, 2f * dp, 2f * dp, fillPaint)

                val iconSz = (if (single) 28f else 22f) * dp
                val ix = l + 14f * dp
                val iy = y + (if (single) 13f else 11f) * dp
                loadIcon(mail.packageName)?.let { appD ->
                    appD.setBounds(ix.toInt(), iy.toInt(), (ix + iconSz).toInt(), (iy + iconSz).toInt())
                    appD.draw(canvas)
                }

                val closeSz = 22f * dp
                val closeRect = RectF(r - 10f * dp - closeSz, y + 8f * dp, r - 10f * dp, y + 8f * dp + closeSz)
                drawCloseIconButton(canvas, closeRect, dp) {
                    BloopNotificationListener.dismissNotification(mail.key)
                }
                chipPaint.textSize = 8f * dp
                val tagW = chipPaint.measureText(kindLbl) + 10f * dp
                val tagLeft = closeRect.left - 6f * dp - tagW
                drawKindTag(canvas, tagLeft, y + 11.5f * dp, kindLbl, BloopColors.GLOW_AMBER, dp)

                val sender = if (hideMail) "Gmail" else if (mail.isVip) "★ ${mail.sender}" else mail.sender
                val headX = ix + iconSz + 9f * dp
                val titleMaxW = (tagLeft - headX - 6f * dp).coerceAtLeast(36f * dp)
                drawHeading(canvas, sender, headX, y + (if (single) 23f else 20f) * dp, titleMaxW, (if (single) 13f else 11.8f) * dp, if (mail.isVip && !hideMail) BloopColors.GLOW_AMBER else 0xFFFFFFFF.toInt())

                val mAge = formatRelativeAge(mail.timestampMs)
                if (single) {
                    drawText(canvas, "Gmail · $mAge", headX, y + 37f * dp, r - headX - 40f * dp, 9.8f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
                    val bubTop = y + 50f * dp
                    val bubBot = y + cardH - 38f * dp
                    if (bubBot > bubTop + 20f * dp) {
                        fillPaint.color = 0x26000000
                        canvas.drawRoundRect(l + 14f * dp, bubTop, r - 12f * dp, bubBot, 12f * dp, 12f * dp, fillPaint)
                        val body = if (hideMail) "New notification received" else "${mail.subject}\n${mail.snippet}".trim()
                        drawWrappedText(canvas, body, l + 22f * dp, bubTop + 7f * dp, r - l - 44f * dp, 10.6f * dp, 0xFFEAEFF8.toInt(), 3)
                    }
                } else {
                    val preview = if (hideMail) "New notification · $mAge" else "${mail.subject} · $mAge"
                    drawText(canvas, preview, headX, y + 34.5f * dp, r - headX - 14f * dp, 10f * dp, 0xFFD9DFEC.toInt(), false)
                }

                val btnH = (if (single) 24f else 20f) * dp
                val ay = y + cardH - btnH - (if (single) 8f else 6f) * dp
                var ax = l + 14f * dp
                if (!hideMail) {
                    mail.archiveAction?.let { ar ->
                        drawPillButton(canvas, RectF(ax, ay, ax + 58f * dp, ay + btnH), "Archive", 0x22FFFFFF, 0xFFFFFFFF.toInt(), dp) {
                            if (!BloopNotificationListener.sendAction(context, ar)) {
                                Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                                return@drawPillButton
                            }
                            BloopNotificationListener.clearAfterAction(mail.key)
                        }
                        ax += 63f * dp
                    }
                    mail.markReadAction?.let { mr ->
                        drawPillButton(canvas, RectF(ax, ay, ax + 48f * dp, ay + btnH), "Read", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.25f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
                            if (!BloopNotificationListener.sendAction(context, mr)) {
                                Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                                return@drawPillButton
                            }
                            BloopNotificationListener.clearAfterAction(mail.key)
                        }
                        ax += 53f * dp
                    }
                    mail.deleteAction?.let { del ->
                        drawPillButton(canvas, RectF(ax, ay, ax + 52f * dp, ay + btnH), "Delete", BloopColors.withAlpha(BloopColors.ALERT_CORAL, 0.34f), 0xFFFFFFFF.toInt(), dp) {
                            if (!BloopNotificationListener.sendAction(context, del)) {
                                Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                                return@drawPillButton
                            }
                            BloopNotificationListener.clearAfterAction(mail.key)
                        }
                    }
                }
                drawPillButton(canvas, RectF(r - 58f * dp, ay, r - 10f * dp, ay + btnH), "Open", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
                    if (!BloopNotificationListener.sendPendingIntent(context, mail.contentIntent)) {
                        Toast.makeText(context, "Action unavailable. Notification kept.", Toast.LENGTH_SHORT).show()
                        return@drawPillButton
                    }
                    BloopNotificationListener.clearAfterAction(mail.key)
                    onRequestCollapse()
                }
                y += cardH + 8f * dp
            }
        }
    }

    private fun drawCommsEmptyState(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, title: String, subtitle: String, dp: Float) {
        drawCardSurface(canvas, l, t, r, b, 18f * dp, 0x12FFFFFF, dp)
        val cx = (l + r) * 0.5f
        val cy = (t + b) * 0.42f
        val sprSz = 42f * dp
        tmpRect2.set(cx - sprSz * 0.5f, cy - sprSz * 0.5f, cx + sprSz * 0.5f, cy + sprSz * 0.5f)
        spritePainter.drawMascotFrame(
            canvas, hub.spriteCache, MascotState.TEA_SIP, 0,
            CoatPalette.byId(hub.repository.store.current.coatId),
            HatAccessory.byId(hub.repository.store.current.hatId),
            tmpRect2
        )
        headingPaint.textSize = 13.5f * dp
        headingPaint.color = 0xFFFFFFFF.toInt()
        val prevAlign = headingPaint.textAlign
        headingPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(title, cx, cy + 36f * dp, headingPaint)
        headingPaint.textAlign = prevAlign

        chipPaint.color = BloopColors.ISLAND_TEXT_MUTED
        chipPaint.textSize = 10.2f * dp
        canvas.drawText(subtitle, cx, cy + 52f * dp, chipPaint)
    }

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

        // === LEFT COLUMN: Live Radial "Follow My Day" Dial + Status Pill + Streak ===
        val dialColW = min(116f * dp, totalW * 0.37f)
        val dialSize = min(dialColW - 4f * dp, h - 54f * dp).coerceAtLeast(82f * dp)
        val rad = dialSize * 0.5f
        val cx = l + dialColW * 0.5f
        val cy = t + rad + 4f * dp

        // Subtle recessed dial face
        val innerRad = rad - 6.5f * dp
        fillPaint.color = 0x13FFFFFF
        canvas.drawCircle(cx, cy, innerRad, fillPaint)

        // Calendar wedges inside inner ring with subtle separator outline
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

        // Crisp 12-hour tick marks (stronger at 12 / 3 / 6 / 9)
        for (i in 0 until 12) {
            val ang = Math.toRadians((-90.0 + i * 30.0))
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

        // Current-time glowing hand + tip dot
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

        // Outer live progress ring (Focus / Breathing / Subtle track)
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
                strokePaint.color = if (state.timer.isPaused) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
                canvas.drawArc(tmpRect, -90f, state.timer.progress01.coerceIn(0f, 1f) * 360f, false, strokePaint)
            }
        }

        // Center OLED hub framing animated Bloop sprite
        val hubR = 19.5f * dp
        fillPaint.color = BloopColors.ISLAND_CORE
        canvas.drawCircle(cx, cy, hubR, fillPaint)
        strokePaint.color = 0x2AFFFFFF
        strokePaint.strokeWidth = 1f * dp
        canvas.drawCircle(cx, cy, hubR, strokePaint)
        val sprHalf = 15.5f * dp
        tmpRect2.set(cx - sprHalf, cy - sprHalf, cx + sprHalf, cy + sprHalf)
        spritePainter.drawMascotFrame(canvas, hub.spriteCache, mascotState, frame, coat, hat, tmpRect2)

        // Under-dial status pill (next block / active session / calm day)
        val capTop = (cy + rad + 10f * dp).coerceAtMost(b - 42f * dp)
        val capH = 22f * dp
        val (capLabel, capBg, capFg) = when {
            state.breathing.active -> Triple(
                "Calm ${state.breathing.cycleIndex + 1}/${state.breathing.totalCycles}",
                BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.24f),
                BloopColors.HYDRATE_SKY_NIGHT
            )
            state.timer.isRunning -> Triple(
                if (state.timer.isStopwatch) "Stopwatch" else state.timer.label,
                BloopColors.withAlpha(if (state.timer.isPaused) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT, 0.20f),
                if (state.timer.isPaused) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
            )
            state.upcomingBlock != null -> Triple(
                "${state.upcomingBlock!!.first.title} · ${state.upcomingBlock!!.second}m",
                BloopColors.withAlpha(BloopColors.GLOW_AMBER, 0.18f),
                BloopColors.GLOW_AMBER
            )
            state.currentBlock != null -> Triple(
                state.currentBlock!!.title,
                BloopColors.withAlpha(BloopColors.NIGHT_ACCENT_VIOLET, 0.22f),
                0xFFFFFFFF.toInt()
            )
            else -> Triple("Open day", 0x52080A10, BloopColors.ISLAND_TEXT_MUTED)
        }
        tmpRect.set(l, capTop, l + dialColW, capTop + capH)
        fillPaint.color = capBg
        canvas.drawRoundRect(tmpRect, capH * 0.5f, capH * 0.5f, fillPaint)
        chipPaint.textSize = 9.2f * dp
        chipPaint.color = capFg
        val ellCap = TextUtils.ellipsize(capLabel, chipPaint, (dialColW - 12f * dp).coerceAtLeast(24f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(ellCap, cx, tmpRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)

        // Streak & Today's focus micro-summary
        val streakText = if (snap.focusStreakDays > 0) {
            "${snap.focusStreakDays}d streak · ${snap.todayFocusMinutes}m"
        } else {
            "${snap.todayFocusMinutes}m focused today"
        }
        chipPaint.textSize = 8.4f * dp
        chipPaint.color = if (snap.focusStreakDays > 0) BloopColors.GLOW_AMBER else BloopColors.ISLAND_TEXT_MUTED
        val ellStreak = TextUtils.ellipsize(streakText, chipPaint, dialColW, TextUtils.TruncateAt.END).toString()
        canvas.drawText(ellStreak, cx, capTop + capH + 13f * dp, chipPaint)

        // === RIGHT COLUMN: Breathing Hero OR Focus Card + 2-Tile Bottom Strip ===
        val rx = l + dialColW + 12f * dp
        val rw = r - rx

        if (state.breathing.active) {
            drawCardSurface(canvas, rx, t, r, b, 20f * dp, BloopColors.withAlpha(BloopColors.HYDRATE_SKY, 0.16f), dp)
            strokePaint.color = BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.34f)
            strokePaint.strokeWidth = 1f * dp
            tmpRect.set(rx, t, r, b)
            canvas.drawRoundRect(tmpRect, 20f * dp, 20f * dp, strokePaint)

            // Pulsing phase dot + label
            fillPaint.color = BloopColors.HYDRATE_SKY_NIGHT
            canvas.drawCircle(rx + 17f * dp, t + 18f * dp, 3f * dp, fillPaint)
            drawText(canvas, "BREATHING · 1 MIN", rx + 25f * dp, t + 21f * dp, rw - 92f * dp, 8.4f * dp, BloopColors.HYDRATE_SKY_NIGHT, true)

            val orbFrac = when (state.breathing.phase) {
                com.bloop.core.system.BreathingPhase.INHALE -> 0.42f + 0.58f * state.breathing.phaseProgress01
                com.bloop.core.system.BreathingPhase.HOLD -> 1.0f
                com.bloop.core.system.BreathingPhase.EXHALE -> 1.0f - 0.58f * state.breathing.phaseProgress01
            }
            val cueText = when (state.breathing.phase) {
                com.bloop.core.system.BreathingPhase.INHALE -> "Slow steady inhale"
                com.bloop.core.system.BreathingPhase.HOLD -> "Soften your shoulders"
                com.bloop.core.system.BreathingPhase.EXHALE -> "Long easy exhale"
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

        // Top Card: Reimagined Focus Hero (Active Countdown / Stopwatch OR Quick Start)
        val timerH = 108f * dp
        if (state.timer.isRunning) {
            val ft = state.timer
            val accent = if (ft.isPaused) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
            val cardBg = BloopColors.blend(0xFF141821.toInt(), if (ft.isPaused) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT, 0.14f)
            drawCardSurface(canvas, rx, t, r, t + timerH, 18f * dp, cardBg, dp)
            strokePaint.color = BloopColors.withAlpha(accent, 0.36f)
            strokePaint.strokeWidth = 1f * dp
            tmpRect.set(rx, t, r, t + timerH)
            canvas.drawRoundRect(tmpRect, 18f * dp, 18f * dp, strokePaint)

            // Status dot + mode badge + LIVE/PAUSED pill
            fillPaint.color = accent
            canvas.drawCircle(rx + 14f * dp, t + 15f * dp, 3f * dp, fillPaint)
            val modeLbl = if (ft.isStopwatch) "STOPWATCH ↑" else ft.label.uppercase()
            drawText(canvas, modeLbl, rx + 21f * dp, t + 18f * dp, rw - 78f * dp, 8.6f * dp, accent, true)

            val statusLbl = if (ft.isPaused) "PAUSED" else "LIVE"
            val stPillRect = RectF(r - 52f * dp, t + 7.5f * dp, r - 10f * dp, t + 22f * dp)
            fillPaint.color = BloopColors.withAlpha(accent, 0.22f)
            canvas.drawRoundRect(stPillRect, stPillRect.height() * 0.5f, stPillRect.height() * 0.5f, fillPaint)
            chipPaint.textSize = 7.6f * dp
            chipPaint.color = accent
            canvas.drawText(statusLbl, stPillRect.centerX(), stPillRect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)

            // Recessed OLED timer digit well
            tmpRect.set(rx + 12f * dp, t + 27f * dp, r - 12f * dp, t + 60f * dp)
            fillPaint.color = 0x38000000
            canvas.drawRoundRect(tmpRect, 11f * dp, 11f * dp, fillPaint)
            pixelPaint.color = accent
            PixelDigitFont.drawCentered(canvas, ft.compactFormatted(), tmpRect.centerX(), tmpRect.top + 7f * dp, 3.8f * dp, pixelPaint)

            // Smooth horizontal progress bar
            val barL = rx + 12f * dp
            val barR = r - 12f * dp
            val barY = t + 65.5f * dp
            val barH = 4f * dp
            fillPaint.color = 0x22FFFFFF
            canvas.drawRoundRect(barL, barY, barR, barY + barH, barH * 0.5f, barH * 0.5f, fillPaint)
            val fillW = ((barR - barL) * ft.progress01.coerceIn(0f, 1f)).coerceAtLeast(barH)
            fillPaint.color = accent
            canvas.drawRoundRect(barL, barY, barL + fillW, barY + barH, barH * 0.5f, barH * 0.5f, fillPaint)

            // Unified 3-button control row
            val bw = (rw - 28f * dp) / 3f
            val by = t + 75.5f * dp
            val btnH = 25.5f * dp
            drawPillButton(canvas, RectF(rx + 9f * dp, by, rx + 9f * dp + bw, by + btnH), if (ft.isPaused) "Resume" else "Pause", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
                hub.timerEngine.pauseOrResume()
            }
            if (ft.isStopwatch) {
                drawPillButton(canvas, RectF(rx + 14f * dp + bw, by, rx + 14f * dp + bw * 2, by + btnH), "Finish", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.28f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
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

            // Full-width tactile Stopwatch pill with subtle mint border
            val swRect = RectF(rx + 9f * dp, t + 73f * dp, r - 9f * dp, t + 99f * dp)
            drawPillButton(canvas, swRect, "Stopwatch  ↑", BloopColors.withAlpha(BloopColors.FOCUS_MINT, 0.20f), BloopColors.FOCUS_MINT_BRIGHT, dp) {
                hub.timerEngine.startStopwatch("Stopwatch")
            }
            strokePaint.color = BloopColors.withAlpha(BloopColors.FOCUS_MINT_BRIGHT, 0.32f)
            strokePaint.strokeWidth = 1f * dp
            canvas.drawRoundRect(swRect, swRect.height() * 0.5f, swRect.height() * 0.5f, strokePaint)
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

        // Droplet icon + Hydration title + glass count
        drawDropletIcon(canvas, rx + 13f * dp, wy + 13f * dp, 4.2f * dp, BloopColors.HYDRATE_SKY_NIGHT)
        val wCount = "${snap.todayWaterGlasses}/$waterGoal"
        chipPaint.textSize = 8.8f * dp
        val wCountW = chipPaint.measureText(wCount)
        drawText(canvas, if (state.waterDue) "Sip?" else "Water", rx + 21f * dp, wy + 16f * dp, (waterW - wCountW - 32f * dp).coerceAtLeast(24f), 10f * dp, if (state.waterDue) BloopColors.HYDRATE_SKY_NIGHT else 0xFFFFFFFF.toInt(), true)
        drawText(canvas, wCount, waterRight - 9f * dp - wCountW, wy + 16f * dp, wCountW + 4f * dp, 8.8f * dp, if (state.waterDue) BloopColors.HYDRATE_SKY_NIGHT else BloopColors.ISLAND_TEXT_MUTED, true)

        // Slim hydration progress bar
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

        // Action pills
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

        // Right mini tile: Breathe 1 min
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

    private fun drawDropletIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        tmpPath.reset()
        tmpPath.moveTo(cx, cy - r * 1.25f)
        tmpPath.cubicTo(cx + r * 0.9f, cy - r * 0.1f, cx + r * 1.15f, cy + r * 0.85f, cx, cy + r * 1.05f)
        tmpPath.cubicTo(cx - r * 1.15f, cy + r * 0.85f, cx - r * 0.9f, cy - r * 0.1f, cx, cy - r * 1.25f)
        tmpPath.close()
        fillPaint.color = color
        canvas.drawPath(tmpPath, fillPaint)
    }

    private fun drawToolsPage(
        canvas: Canvas, l: Float, t: Float, r: Float, b: Float,
        state: IslandState, dp: Float, isSummoned: Boolean
    ) {
        val dev = state.device
        val totalW = r - l
        val gap = 8f * dp
        val tileW = (totalW - gap * 3f) / 4f
        val tileH = 54f * dp

        // Row 1: 4 tactile squircle toggle tiles with crisp vector icons (zero duplicate Summon!)
        drawToolTile(
            canvas, RectF(l, t, l + tileW, t + tileH),
            icon = "torch",
            title = "Torch",
            sub = if (dev.torchOn) "On" else "Off",
            active = dev.torchOn,
            accent = BloopColors.GLOW_AMBER,
            dp = dp
        ) { hub.deviceMonitor.toggleTorch() }

        val ringerLabel = when (dev.ringerMode) { 0 -> "Silent"; 1 -> "Vibrate"; else -> "Ring" }
        val ringerActive = dev.ringerMode != 2
        drawToolTile(
            canvas, RectF(l + (tileW + gap), t, l + tileW * 2 + gap, t + tileH),
            icon = "bell",
            title = "Sound",
            sub = ringerLabel,
            active = ringerActive,
            accent = if (dev.ringerMode == 0) BloopColors.ALERT_CORAL else BloopColors.NIGHT_ACCENT_VIOLET,
            dp = dp
        ) { hub.deviceMonitor.cycleRingerMode() }

        drawToolTile(
            canvas, RectF(l + (tileW + gap) * 2, t, l + tileW * 3 + gap * 2, t + tileH),
            icon = "rotate",
            title = "Rotate",
            sub = if (dev.rotationLocked) "Locked" else "Auto",
            active = dev.rotationLocked,
            accent = BloopColors.NIGHT_ACCENT_VIOLET,
            dp = dp
        ) { hub.deviceMonitor.toggleRotationLock() }

        drawToolTile(
            canvas, RectF(l + (tileW + gap) * 3, t, r, t + tileH),
            icon = "wifi",
            title = "Network",
            sub = "Wi-Fi",
            active = false,
            accent = BloopColors.HYDRATE_SKY_NIGHT,
            dp = dp
        ) {
            hub.deviceMonitor.openSystemPanel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            onRequestCollapse()
        }

        // Row 2: Glossy Volume & Brightness Sliders
        val sY = t + tileH + 10f * dp
        val halfW = (totalW - 10f * dp) * 0.5f
        val volRect = RectF(l, sY, l + halfW, sY + 34f * dp)
        volumeBarRect = volRect
        drawGlossSlider(canvas, volRect, dev.volumePercent, "Volume  ${dev.volumePercent}%", BloopColors.NIGHT_ACCENT_VIOLET, dp)

        val briRect = RectF(l + halfW + 10f * dp, sY, r, sY + 34f * dp)
        brightnessBarRect = briRect
        drawGlossSlider(canvas, briRect, dev.brightnessPercent, "Light  ${dev.brightnessPercent}%", BloopColors.GLOW_AMBER, dp)

        // Row 3: Organized Utility & Pinned App Shelf Card
        val shelfTop = sY + 44f * dp
        val shelfH = (b - shelfTop - 16f * dp).coerceIn(42f * dp, 54f * dp)
        drawCardSurface(canvas, l, shelfTop, r, shelfTop + shelfH, 16f * dp, 0x15FFFFFF, dp)
        val midY = shelfTop + shelfH * 0.5f
        val btnH = 28f * dp
        val by = midY - btnH * 0.5f

        var px = l + 10f * dp
        drawPillButton(canvas, RectF(px, by, px + 62f * dp, by + btnH), "+ Note", BloopColors.DAY_ACCENT_VIOLET, 0xFFFFFFFF.toInt(), dp) {
            InlineReplyActivity.launchNote(context)
            onRequestCollapse()
        }
        px += 68f * dp
        drawPillButton(canvas, RectF(px, by, px + 40f * dp, by + btnH), "BT", BloopColors.withAlpha(BloopColors.HYDRATE_SKY_NIGHT, 0.24f), BloopColors.HYDRATE_SKY_NIGHT, dp) {
            hub.deviceMonitor.openSystemPanel(Settings.ACTION_BLUETOOTH_SETTINGS)
            onRequestCollapse()
        }
        px += 46f * dp
        val mimoPkg = listOf("com.mimo.app", "com.mimo.app.debug").firstOrNull {
            context.packageManager.getLaunchIntentForPackage(it) != null
        }
        if (mimoPkg != null) {
            drawPillButton(canvas, RectF(px, by, px + 50f * dp, by + btnH), "Mimo", 0x3D8F75FF, 0xFFFFFFFF.toInt(), dp) {
                hub.deviceMonitor.launchPackage(mimoPkg)
                onRequestCollapse()
            }
            px += 56f * dp
        }

        // Divider dot before pinned apps
        val pinned = hub.repository.store.current.pinnedAppPackages.take(4)
        if (pinned.isEmpty()) {
            drawText(canvas, "Pin apps in Deck → Apps", px + 4f * dp, midY + 4f * dp, (r - px - 14f * dp).coerceAtLeast(10f), 9.6f * dp, BloopColors.ISLAND_TEXT_MUTED, false)
        } else {
            val iconSz = 26f * dp
            val wellSz = 32f * dp
            val wellGap = 6f * dp
            var wx = r - 10f * dp - (pinned.size * wellSz + (pinned.size - 1) * wellGap)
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

        // Row 4: Calm Mini Stats Footer
        val snap = hub.repository.snapshot.value
        val goal = hub.repository.store.current.water.dailyGoalGlasses
        val battLabel = if (dev.isCharging) "${dev.batteryPercent}%⚡" else "${dev.batteryPercent}%"
        val stats = "Water ${snap.todayWaterGlasses}/$goal  ·  Focus ${snap.todayFocusMinutes}m  ·  $battLabel  ·  ${if (isSummoned) "Pet out" else "Docked"}"
        chipPaint.color = BloopColors.ISLAND_TEXT_MUTED
        chipPaint.textSize = 9.2f * dp
        canvas.drawText(stats, (l + r) * 0.5f, b - 2f * dp, chipPaint)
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
        drawCardSurface(canvas, rect.left, rect.top, rect.right, rect.bottom, 16f * dp, bg, dp)
        if (active) {
            strokePaint.color = BloopColors.withAlpha(accent, 0.65f)
            strokePaint.strokeWidth = 1.2f * dp
            canvas.drawRoundRect(rect, 16f * dp, 16f * dp, strokePaint)
        }

        val icx = rect.centerX()
        val icy = rect.top + 17f * dp
        val iconColor = if (active) accent else 0xFFFFFFFF.toInt()
        strokePaint.color = iconColor
        strokePaint.strokeWidth = 1.8f * dp
        fillPaint.color = iconColor
        when (icon) {
            "torch" -> {
                canvas.drawCircle(icx, icy, 4.5f * dp, strokePaint)
                for (a in 0 until 6) {
                    val ang = a * Math.PI / 3.0
                    canvas.drawLine(
                        icx + cos(ang).toFloat() * 7f * dp, icy + sin(ang).toFloat() * 7f * dp,
                        icx + cos(ang).toFloat() * 9.5f * dp, icy + sin(ang).toFloat() * 9.5f * dp,
                        strokePaint
                    )
                }
            }
            "bell" -> {
                tmpRect2.set(icx - 5.5f * dp, icy - 6f * dp, icx + 5.5f * dp, icy + 4f * dp)
                canvas.drawArc(tmpRect2, 180f, 180f, false, strokePaint)
                canvas.drawLine(icx - 6f * dp, icy + 3f * dp, icx + 6f * dp, icy + 3f * dp, strokePaint)
                canvas.drawCircle(icx, icy + 6f * dp, 1.5f * dp, fillPaint)
            }
            "rotate" -> {
                tmpRect2.set(icx - 6f * dp, icy - 6f * dp, icx + 6f * dp, icy + 6f * dp)
                canvas.drawArc(tmpRect2, -60f, 260f, false, strokePaint)
                canvas.drawCircle(icx + 5f * dp, icy - 3.5f * dp, 1.8f * dp, fillPaint)
            }
            "wifi" -> {
                tmpRect2.set(icx - 8f * dp, icy - 3f * dp, icx + 8f * dp, icy + 13f * dp)
                canvas.drawArc(tmpRect2, 225f, 90f, false, strokePaint)
                tmpRect2.set(icx - 4.5f * dp, icy + 0.5f * dp, icx + 4.5f * dp, icy + 9.5f * dp)
                canvas.drawArc(tmpRect2, 225f, 90f, false, strokePaint)
                canvas.drawCircle(icx, icy + 6.5f * dp, 1.7f * dp, fillPaint)
            }
        }

        chipPaint.color = 0xFFFFFFFF.toInt()
        chipPaint.textSize = 9.8f * dp
        canvas.drawText(title, icx, rect.top + 35f * dp, chipPaint)
        chipPaint.color = if (active) accent else BloopColors.ISLAND_TEXT_MUTED
        chipPaint.textSize = 8.4f * dp
        canvas.drawText(sub, icx, rect.top + 46f * dp, chipPaint)

        canvas.restoreToCount(save)
        addHit(rect, onClick)
    }

    private fun drawCardSurface(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int, dp: Float) {
        tmpRect.set(l, t, r, b)
        fillPaint.color = color
        canvas.drawRoundRect(tmpRect, rad, rad, fillPaint)
        strokePaint.color = 0x14FFFFFF
        strokePaint.strokeWidth = 1f * dp
        canvas.drawRoundRect(tmpRect, rad, rad, strokePaint)
    }

    private fun drawPillButton(
        canvas: Canvas, rect: RectF, label: String, bg: Int, fg: Int, dp: Float, onClick: () -> Unit
    ) {
        val idx = hitTargets.size
        val scale = if (pressedIndex == idx) 0.93f else 1f
        val save = canvas.save()
        canvas.scale(scale, scale, rect.centerX(), rect.centerY())
        fillPaint.color = bg
        canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        chipPaint.color = fg
        chipPaint.textSize = 10.5f * dp
        canvas.drawText(label, rect.centerX(), rect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
        canvas.restoreToCount(save)
        addHit(rect, onClick)
    }

    private fun drawVectorCircleBtn(
        canvas: Canvas, cx: Float, cy: Float, r: Float, bg: Int, dp: Float, icon: String, onClick: () -> Unit
    ) {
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
        strokePaint.strokeWidth = 2.2f * dp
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

    private fun drawCloseIconButton(canvas: Canvas, rect: RectF, dp: Float, onClick: () -> Unit) {
        fillPaint.color = 0x1EFFFFFF
        canvas.drawCircle(rect.centerX(), rect.centerY(), rect.height() * 0.5f, fillPaint)
        strokePaint.color = BloopColors.ISLAND_TEXT_MUTED
        strokePaint.strokeWidth = 1.8f * dp
        val d = 3.8f * dp
        canvas.drawLine(rect.centerX() - d, rect.centerY() - d, rect.centerX() + d, rect.centerY() + d, strokePaint)
        canvas.drawLine(rect.centerX() + d, rect.centerY() - d, rect.centerX() - d, rect.centerY() + d, strokePaint)
        addHit(rect, onClick)
    }

    private fun drawGlossSlider(canvas: Canvas, rect: RectF, percent: Int, label: String, color: Int, dp: Float) {
        fillPaint.color = 0x1AFFFFFF
        canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        val fw = (rect.width() * (percent.coerceIn(0, 100) / 100f)).coerceAtLeast(rect.height())
        fillPaint.color = BloopColors.withAlpha(color, 0.78f)
        canvas.drawRoundRect(rect.left, rect.top, rect.left + fw, rect.bottom, rect.height() * 0.5f, rect.height() * 0.5f, fillPaint)
        chipPaint.color = 0xFFFFFFFF.toInt()
        chipPaint.textSize = 10.5f * dp
        canvas.drawText(label, rect.centerX(), rect.centerY() - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
    }

    private fun drawHeading(canvas: Canvas, raw: String, x: Float, baselineY: Float, maxW: Float, sizePx: Float, color: Int) {
        headingPaint.textSize = sizePx
        headingPaint.color = color
        val ell = TextUtils.ellipsize(raw, headingPaint, maxW.coerceAtLeast(10f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(ell, x, baselineY, headingPaint)
    }

    private fun drawText(canvas: Canvas, raw: String, x: Float, baselineY: Float, maxW: Float, sizePx: Float, color: Int, bold: Boolean) {
        val p = if (bold) textPaint else mutedPaint
        p.textSize = sizePx
        p.color = color
        val ell = TextUtils.ellipsize(raw, p, maxW.coerceAtLeast(10f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(ell, x, baselineY, p)
    }

    private fun drawKindTag(canvas: Canvas, x: Float, topY: Float, label: String, color: Int, dp: Float) {
        chipPaint.textSize = 8.2f * dp
        val tw = chipPaint.measureText(label)
        val pw = tw + 10f * dp
        val ph = 15f * dp
        fillPaint.color = BloopColors.withAlpha(color, 0.22f)
        canvas.drawRoundRect(x, topY, x + pw, topY + ph, ph * 0.5f, ph * 0.5f, fillPaint)
        chipPaint.color = color
        canvas.drawText(label, x + pw * 0.5f, topY + ph * 0.5f - (chipPaint.ascent() + chipPaint.descent()) * 0.5f, chipPaint)
    }

    private fun drawWrappedText(
        canvas: Canvas, raw: String, x: Float, topY: Float, widthPx: Float, sizePx: Float, color: Int, maxLines: Int
    ) {
        if (raw.isEmpty() || widthPx <= 12f) return
        mutedPaint.textSize = sizePx
        mutedPaint.color = color
        val layout = StaticLayout.Builder.obtain(raw, 0, raw.length, mutedPaint, widthPx.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines.coerceAtLeast(1))
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(2f, 1.05f)
            .build()
        val save = canvas.save()
        canvas.translate(x, topY)
        layout.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun formatMmSs(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(sec / 60, sec % 60)
    }

    private fun formatRelativeAge(tsMs: Long): String {
        val diffSec = ((System.currentTimeMillis() - tsMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60L -> "now"
            diffSec < 3600L -> "${diffSec / 60}m"
            else -> "${diffSec / 3600}h"
        }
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
