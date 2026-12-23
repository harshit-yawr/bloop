package com.bloop.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Toast
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import com.bloop.core.data.DeckPage
import com.bloop.core.data.IslandPlacementMode
import com.bloop.core.data.TapGestureAction
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopSprings
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.design.PixelDigitFont
import com.bloop.core.system.BloopNotificationListener
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.CompanionBrain
import com.bloop.core.system.IslandHeadline
import com.bloop.core.system.IslandState
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.PixelSpritePainter
import kotlin.math.abs
import kotlin.math.sin

/**
 * Liquid 120Hz Dynamic Island View with:
 * - Camera-safe WRAP_CUTOUT left/right wing rendering (center punch-hole stays pure empty black!)
 *   and BELOW_CUTOUT mode so Bloop is NEVER occluded by your camera lens.
 * - Plush spring morph + jelly overshoot + continuous horizontal sliding page spring.
 * - Zero Compose dependencies, screen-off pause, ACTION_OUTSIDE collapse, drag-down to summon.
 */
class IslandCapsuleView(
    context: Context,
    private val hub: BloopSystemHub,
    private val onRequestWindowResize: (expanded: Boolean, widthPx: Int, heightPx: Int) -> Unit,
    private val onRequestSummonBloop: () -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val pillRenderer = LiquidPillRenderer()
    private val spritePainter = PixelSpritePainter()
    private val deckRenderer = SuperDeckRenderer(
        context = context,
        hub = hub,
        onRequestCollapse = { collapse() },
        onRequestSummonToggle = { onRequestSummonBloop() }
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var state: IslandState = hub.eventBus.state.value
    private var isExpanded = false
    private var isAnimatingFrame = false
    private var activePageIndex = 0
    private var spriteFrame = 0
    private var lastSpriteStepMs = 0L
    private var lastBlinkMs = 0L
    private var blinkActiveUntilMs = 0L
    private var waveformTick = 0f

    // Smooth non-jittering liquid morph [0 = collapsed at camera, 1 = expanded below camera]
    private val morphHolder = FloatValueHolder(0f)
    private val morphSpring = SpringAnimation(morphHolder).apply {
        spring = BloopSprings.makeSpring(BloopSprings.EXPAND_STIFFNESS, BloopSprings.EXPAND_DAMPING)
        minimumVisibleChange = 0.002f
        addUpdateListener { _, _, _ -> invalidate() }
        addEndListener { _, canceled, value, _ ->
            if (!canceled && !isExpanded && value <= 0.008f) {
                morphHolder.value = 0f
                shrinkWindowToCollapsed()
            }
        }
    }

    // Continuous sliding page spring inside Super-Deck
    private val pagePosHolder = FloatValueHolder(0f)
    private val pageSpring = SpringAnimation(pagePosHolder).apply {
        spring = BloopSprings.makeSpring(BloopSprings.PAGER_STIFFNESS, BloopSprings.PAGER_DAMPING)
        minimumVisibleChange = 0.004f
        addUpdateListener { _, _, _ -> invalidate() }
    }

    // Subtle press squish on collapsed pill
    private val pressHolder = FloatValueHolder(1f)
    private val pressSpring = SpringAnimation(pressHolder).apply {
        spring = BloopSprings.makeSpring(BloopSprings.PRESS_STIFFNESS, BloopSprings.PRESS_DAMPING)
        minimumVisibleChange = 0.002f
        addUpdateListener { _, _, _ -> invalidate() }
    }

    private var downX = 0f
    private var downY = 0f
    private var lastTapUpMs = 0L
    private var pendingSingleTap: Runnable? = null
    private var pendingLongPress: Runnable? = null
    private var dragged = false
    private var draggingSlider = false

    private val pillBounds = RectF()
    private val spriteRect = RectF()
    private val arcRect = RectF()
    private val artClipPath = android.graphics.Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT
        typeface = BloopTypefaces.montserratBold(context)
    }

    private val frameTickRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || !state.device.isScreenOn) {
                isAnimatingFrame = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val settings = hub.repository.store.current
            val mascotState = currentMascotState()
            val stepMs = when {
                settings.reducedMotion -> 450L
                state.device.powerSaveMode -> 360L
                else -> mascotState.frameDurationMs
            }
            if (now - lastSpriteStepMs >= stepMs) {
                spriteFrame++
                lastSpriteStepMs = now
                if (mascotState == MascotState.IDLE_BREATHE && now - lastBlinkMs > 4200L) {
                    lastBlinkMs = now
                    blinkActiveUntilMs = now + 360L
                }
            }
            waveformTick += 0.28f
            invalidate()
            val nextDelay = when {
                isExpanded -> 33L // silky shader/wave motion when deck is open
                state.media?.isPlaying == true || state.activeCall != null -> 70L
                else -> stepMs.coerceIn(110L, 280L)
            }
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Bloop Dynamic Island"
    }

    fun applyState(newState: IslandState) {
        state = newState
        if (newState.device.isScreenOn) ensureTickerRunning() else stopTicker()
        invalidate()
    }

    fun expand(preferredPage: DeckPage? = null) {
        pendingSingleTap?.let(mainHandler::removeCallbacks)
        pendingLongPress?.let(mainHandler::removeCallbacks)
        val pages = hub.repository.store.current.enabledPages.sortedBy { it.ordinal }
        if (preferredPage != null) {
            pages.indexOf(preferredPage).takeIf { it >= 0 }?.let { activePageIndex = it }
        } else if (!isExpanded) {
            activePageIndex = pickSmartPage(pages)
        }
        pageSpring.cancel()
        pagePosHolder.value = activePageIndex.toFloat()
        isExpanded = true

        val screenW = resources.displayMetrics.widthPixels
        val cut = hub.repository.store.current.cutout
        val dropBelowPx = computeDeckTopOffsetPx(cut)
        val deckH = (244 * density).toInt()
        val expH = dropBelowPx + deckH + (18 * density).toInt() // bottom breathing space for shadow + bounce overshoot!
        // Use full screen width so spring overshoot never clips or shakes against the window edge!
        onRequestWindowResize(true, screenW, expH)
        morphSpring.spring = if (hub.repository.store.current.reducedMotion) {
            BloopSprings.makeSpring(1000f, 1.0f)
        } else {
            BloopSprings.makeSpring(340f, 0.78f) // Silky liquid settle — zero harsh wall shake!
        }
        morphSpring.animateToFinalPosition(1f)
        pressSpring.animateToFinalPosition(1f)
        ensureTickerRunning()
    }

    private fun computeDeckTopOffsetPx(cut: com.bloop.core.data.CutoutConfig): Int {
        val cutBottom = (cut.offsetYdp + cut.collapsedHeightDp + 6f) * density
        val targetY = maxOf((cut.offsetYdp * density), cutBottom.coerceAtLeast(44f * density))
        return (targetY - cut.offsetYdp * density).toInt().coerceAtLeast(0)
    }

    fun collapse() {
        pendingSingleTap?.let(mainHandler::removeCallbacks)
        pendingLongPress?.let(mainHandler::removeCallbacks)
        deckRenderer.clearPress()
        if (!isExpanded && morphHolder.value <= 0.01f) return
        isExpanded = false
        morphSpring.spring = if (hub.repository.store.current.reducedMotion) {
            BloopSprings.makeSpring(1000f, 1.0f)
        } else {
            BloopSprings.makeSpring(380f, 0.90f) // Critically damped clean tuck-back into cutout!
        }
        morphSpring.animateToFinalPosition(0f)
    }

    private fun selectPage(idx: Int) {
        val pages = hub.repository.store.current.enabledPages.sortedBy { it.ordinal }
        activePageIndex = idx.coerceIn(0, pages.lastIndex)
        if (hub.repository.store.current.reducedMotion) {
            pagePosHolder.value = activePageIndex.toFloat()
            invalidate()
        } else {
            pageSpring.animateToFinalPosition(activePageIndex.toFloat())
        }
    }

    fun pauseForScreenOff() = stopTicker()

    private fun shrinkWindowToCollapsed() {
        val c = hub.repository.store.current.cutout
        onRequestWindowResize(false, (c.collapsedWidthDp * density).toInt(), (c.collapsedHeightDp * density).toInt())
    }

    private fun ensureTickerRunning() {
        if (isAnimatingFrame || !isAttachedToWindow) return
        val needsLoop = isExpanded ||
            state.media?.isPlaying == true ||
            state.timer.isRunning ||
            state.activeCall != null ||
            state.activeOtp != null ||
            state.breathing.active ||
            hub.repository.store.current.cutout.alwaysShowEyesWhenIdle
        if (!needsLoop) return
        isAnimatingFrame = true
        mainHandler.post(frameTickRunnable)
    }

    private fun stopTicker() {
        isAnimatingFrame = false
        mainHandler.removeCallbacks(frameTickRunnable)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensureTickerRunning()
    }

    override fun onDetachedFromWindow() {
        stopTicker()
        pendingSingleTap?.let(mainHandler::removeCallbacks)
        pendingLongPress?.let(mainHandler::removeCallbacks)
        morphSpring.cancel()
        pageSpring.cancel()
        pressSpring.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val settings = hub.repository.store.current
        val cut = settings.cutout
        val rawT = morphHolder.value
        val t = rawT.coerceIn(0f, 1.06f)
        val clampedT = rawT.coerceIn(0f, 1f)
        val pressS = pressHolder.value.coerceIn(0.92f, 1.05f)

        val colW = cut.collapsedWidthDp * density
        val colH = cut.collapsedHeightDp * density
        val deckW = (width.toFloat() - 24f * density).coerceAtLeast(colW)
        val deckH = 244f * density
        val dropBelow = if (width > colW + 40f * density) computeDeckTopOffsetPx(cut).toFloat() else 0f

        // Smoothly morph CENTER X from collapsed cutout offset -> screen center (zero Left/Right jump!)
        val colCenterX = if (width > colW + 40f * density) {
            width * 0.5f + cut.offsetXdp * density
        } else {
            width * 0.5f
        }
        val cx = colCenterX + (width * 0.5f - colCenterX) * clampedT

        // Smoothly morph TOP Y from 0 (hugging camera!) -> dropBelow (strictly clear of lens!)
        val top = dropBelow * clampedT
        val curW = (colW + (deckW - colW) * t) * pressS
        val curH = (colH + (deckH - colH) * t) * (1f + (1f - pressS) * 0.35f)
        pillBounds.set(cx - curW * 0.5f, top, cx + curW * 0.5f, top + curH)

        // Subtle soft ambient drop shadow when expanding over bright/dark apps
        if (clampedT > 0.05f) {
            paint.color = BloopColors.withAlpha(0xFF000000.toInt(), 0.34f * clampedT)
            val cornerR = (cut.cornerRadiusDp + (30f - cut.cornerRadiusDp) * clampedT) * density
            canvas.drawRoundRect(
                pillBounds.left, pillBounds.top + 6f * density,
                pillBounds.right, pillBounds.bottom + 8f * density,
                cornerR, cornerR, paint
            )
        }

        val cornerR = (cut.cornerRadiusDp + (30f - cut.cornerRadiusDp) * clampedT) * density
        val accent = state.media?.accentColor ?: BloopColors.NIGHT_ACCENT_VIOLET
        pillRenderer.drawPill(canvas, pillBounds, cornerR, clampedT, accent, SystemClock.uptimeMillis() / 1000f, density)

        if (clampedT < 0.42f) {
            val colAlpha = ((1f - clampedT / 0.42f) * 255).toInt().coerceIn(0, 255)
            drawCollapsedContent(canvas, pillBounds, colAlpha)
            if (hub.calibrationGuide.value) {
                strokePaint.color = BloopColors.FOCUS_MINT_BRIGHT
                strokePaint.strokeWidth = 2f * density
                canvas.drawRoundRect(pillBounds, cornerR, cornerR, strokePaint)
                if (cut.placementMode == IslandPlacementMode.WRAP_CUTOUT) {
                    val gapHalf = (cut.cameraGapDp * 0.5f * density).coerceAtMost(pillBounds.width() * 0.28f)
                    strokePaint.color = BloopColors.GLOW_AMBER
                    strokePaint.strokeWidth = 1.6f * density
                    canvas.drawLine(cx - gapHalf, pillBounds.top + 3f * density, cx - gapHalf, pillBounds.bottom - 3f * density, strokePaint)
                    canvas.drawLine(cx + gapHalf, pillBounds.top + 3f * density, cx + gapHalf, pillBounds.bottom - 3f * density, strokePaint)
                }
            }
        }
        if (clampedT > 0.24f) {
            val expAlpha = ((clampedT - 0.24f) / 0.76f).coerceIn(0f, 1f)
            deckRenderer.draw(
                canvas = canvas,
                bounds = pillBounds,
                pages = settings.enabledPages.sortedBy { it.ordinal },
                animatedPagePos = pagePosHolder.value,
                activePageIndex = activePageIndex,
                state = state,
                mascotState = currentMascotState(),
                spriteFrame = spriteFrame,
                alpha01 = expAlpha,
                density = density,
                isSummoned = hub.isBloopSummoned.value,
                onSelectPage = { idx -> selectPage(idx) }
            )
        }
    }

    /**
     * Draws strictly inside the LEFT wing and RIGHT wing around the physical camera hole
     * when WRAP_CUTOUT is active — guaranteeing Bloop and text are never hidden behind the lens!
     */
    private fun drawCollapsedContent(canvas: Canvas, bounds: RectF, alpha: Int) {
        val settings = hub.repository.store.current
        val cut = settings.cutout
        val locked = state.device.isLocked && settings.redactSensitiveOnLockScreen
        val save = if (alpha < 255) canvas.saveLayerAlpha(bounds, alpha) else -1
        val coat = CoatPalette.byId(settings.coatId)
        val hat = HatAccessory.byId(settings.hatId)
        val mState = currentMascotState()
        val pad = 8f * density
        val cy = bounds.centerY()
        val spriteSz = (bounds.height() - 6f * density).coerceAtLeast(18f * density)

        // Safe horizontal bounds for left & right wings
        val gapHalf = if (cut.placementMode == IslandPlacementMode.WRAP_CUTOUT) {
            (cut.cameraGapDp * 0.5f * density).coerceAtMost(bounds.width() * 0.24f)
        } else 0f
        val leftSlotX = bounds.left + pad
        val rightWingLeft = bounds.centerX() + gapHalf + 4f * density
        val rightWingMaxW = (bounds.right - pad - rightWingLeft).coerceAtLeast(24f * density)

        when (val h = state.headline) {
            is IslandHeadline.Call -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.CALL_RING, coat, hat)
                drawMiniWave(canvas, bounds.right - pad - 18f * density, cy, BloopColors.FOCUS_MINT)
            }
            is IslandHeadline.Alarm -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.CALL_RING, coat, hat)
                drawCompactText(canvas, "Alarm", rightWingLeft, cy, rightWingMaxW, BloopColors.ALERT_CORAL)
            }
            is IslandHeadline.Otp -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.OTP_SPARKLE, coat, hat)
                drawCompactText(canvas, if (locked) "OTP" else h.event.code, rightWingLeft, cy, rightWingMaxW, BloopColors.GLOW_AMBER)
            }
            is IslandHeadline.Focus -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.WORK_LAPTOP, coat, hat)
                paint.color = BloopColors.FOCUS_MINT_BRIGHT
                PixelDigitFont.drawCentered(canvas, h.timer.formatted(), (rightWingLeft + bounds.right - pad) * 0.5f, cy - 5f * density, 1.8f * density, paint)
            }
            is IslandHeadline.Progress -> {
                val frac = (h.event.progress.toFloat() / h.event.max.coerceAtLeast(1)).coerceIn(0f, 1f)
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                drawProgressRing(canvas, bounds.right - pad - 10f * density, cy, 8f * density, frac, BloopColors.FOCUS_MINT_BRIGHT)
            }
            is IslandHeadline.Nav -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                drawCompactText(canvas, h.event.distanceText, rightWingLeft, cy, rightWingMaxW, BloopColors.HYDRATE_SKY_NIGHT)
            }
            is IslandHeadline.Charging -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.CHARGE_ZAP, coat, hat)
                drawCompactText(canvas, "${h.percent}%", rightWingLeft, cy, rightWingMaxW, BloopColors.FOCUS_MINT_BRIGHT)
            }
            is IslandHeadline.Bluetooth -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                paint.color = BloopColors.HYDRATE_SKY_NIGHT
                canvas.drawCircle(bounds.right - pad - 7f * density, cy, 4.5f * density, paint)
            }
            is IslandHeadline.WaterDue -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.WATER_NUDGE, coat, hat)
                drawCompactText(canvas, "Sip?", rightWingLeft, cy, rightWingMaxW, BloopColors.HYDRATE_SKY_NIGHT)
            }
            is IslandHeadline.Chat -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.MSG_WAVE, coat, hat)
                paint.color = BloopColors.NIGHT_ACCENT_VIOLET
                canvas.drawCircle(bounds.right - pad - 7f * density, cy, 4.5f * density, paint)
            }
            is IslandHeadline.Email -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.MAIL_PEEK, coat, hat)
                paint.color = if (h.event.isVip) BloopColors.GLOW_AMBER else BloopColors.ALERT_CORAL
                canvas.drawCircle(bounds.right - pad - 7f * density, cy, 4.5f * density, paint)
            }
            is IslandHeadline.UpcomingEvent -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                drawCompactText(canvas, "${h.minutesUntil}m", rightWingLeft, cy, rightWingMaxW, BloopColors.GLOW_AMBER)
            }
            is IslandHeadline.Media -> {
                if (h.snapshot.albumArt != null && !h.snapshot.albumArt!!.isRecycled) {
                    val artSz = (spriteSz * 0.86f).coerceAtLeast(16f * density)
                    spriteRect.set(leftSlotX, cy - artSz * 0.5f, leftSlotX + artSz, cy + artSz * 0.5f)
                    val saveArt = canvas.save()
                    artClipPath.reset()
                    artClipPath.addRoundRect(spriteRect, artSz * 0.30f, artSz * 0.30f, android.graphics.Path.Direction.CW)
                    canvas.clipPath(artClipPath)
                    canvas.drawBitmap(h.snapshot.albumArt!!, null, spriteRect, null)
                    canvas.restoreToCount(saveArt)
                } else {
                    drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.MUSIC_BOP, coat, hat)
                }
                if (h.snapshot.isPlaying) {
                    drawMiniWave(canvas, bounds.right - pad - 18f * density, cy, h.snapshot.accentColor)
                } else {
                    paint.color = BloopColors.ISLAND_TEXT_MUTED
                    canvas.drawCircle(bounds.right - pad - 8f * density, cy, 3.5f * density, paint)
                }
            }
            is IslandHeadline.General -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                paint.color = BloopColors.FOCUS_MINT_BRIGHT
                canvas.drawCircle(bounds.right - pad - 7f * density, cy, 4f * density, paint)
            }
            IslandHeadline.Idle -> {
                if (settings.cutout.alwaysShowEyesWhenIdle) {
                    drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                    // Subtle alive breathing mint dot on right wing
                    val dotPulse = 0.5f + 0.5f * sin(waveformTick * 0.6f)
                    paint.color = BloopColors.withAlpha(BloopColors.FOCUS_MINT_BRIGHT, 0.45f + 0.4f * dotPulse)
                    canvas.drawCircle(bounds.right - pad - 7f * density, cy, (2.6f + 0.7f * dotPulse) * density, paint)
                }
            }
        }
        if (save >= 0) canvas.restoreToCount(save)
    }

    private fun drawTinyMascot(
        canvas: Canvas, x: Float, y: Float, size: Float,
        st: MascotState, coat: CoatPalette, hat: HatAccessory
    ) {
        spriteRect.set(x, y, x + size, y + size)
        val actual = if (st == MascotState.IDLE_BREATHE && SystemClock.uptimeMillis() < blinkActiveUntilMs) {
            MascotState.BLINK
        } else st
        spritePainter.drawMascotFrame(canvas, hub.spriteCache, actual, spriteFrame, coat, hat, spriteRect)
    }

    private fun drawCompactText(canvas: Canvas, raw: String, x: Float, cy: Float, maxW: Float, color: Int) {
        textPaint.textSize = 10.5f * density
        textPaint.color = color
        val ell = TextUtils.ellipsize(raw, textPaint, maxW.coerceAtLeast(10f), TextUtils.TruncateAt.END).toString()
        val baseline = cy - (textPaint.ascent() + textPaint.descent()) * 0.5f
        canvas.drawText(ell, x, baseline, textPaint)
    }

    private fun drawMiniWave(canvas: Canvas, x: Float, cy: Float, color: Int) {
        paint.color = color
        val bw = 2.6f * density
        for (i in 0 until 4) {
            val h = (4f + abs(sin(waveformTick + i * 1.1f)) * 9f) * density
            val bx = x + i * (bw + 1.8f * density)
            canvas.drawRoundRect(bx, cy - h * 0.5f, bx + bw, cy + h * 0.5f, bw * 0.5f, bw * 0.5f, paint)
        }
    }

    private fun drawProgressRing(canvas: Canvas, cx: Float, cy: Float, r: Float, progress01: Float, color: Int) {
        strokePaint.strokeWidth = 2.2f * density
        strokePaint.color = 0x30FFFFFF
        canvas.drawCircle(cx, cy, r, strokePaint)
        strokePaint.color = color
        arcRect.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arcRect, -90f, progress01.coerceIn(0f, 1f) * 360f, false, strokePaint)
    }

    private fun currentMascotState(): MascotState =
        CompanionBrain.resolveMascotState(state, hub.repository.store.current)

    private fun pickSmartPage(pages: List<DeckPage>): Int {
        val want = when (state.headline) {
            is IslandHeadline.Media -> DeckPage.MEDIA
            is IslandHeadline.Chat, is IslandHeadline.Email -> DeckPage.COMMS
            is IslandHeadline.Focus, is IslandHeadline.WaterDue, is IslandHeadline.UpcomingEvent -> DeckPage.DAY
            else -> DeckPage.NOW
        }
        return pages.indexOf(want).coerceAtLeast(0)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && isExpanded) {
            collapse()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragged = false
                draggingSlider = isExpanded && deckRenderer.isPointOnSlider(event.x, event.y)
                if (isExpanded) {
                    deckRenderer.onPressDown(event.x, event.y)
                    invalidate()
                } else {
                    pressSpring.animateToFinalPosition(0.93f)
                    pendingLongPress = Runnable {
                        if (!dragged) expand()
                    }.also { mainHandler.postDelayed(it, 340L) }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    dragged = true
                    pendingLongPress?.let(mainHandler::removeCallbacks)
                    deckRenderer.clearPress()
                }
                if (draggingSlider && isExpanded) {
                    deckRenderer.handleHorizontalDrag(event.x, event.y, state)
                    return true
                }
                if (isExpanded && dragged && abs(dx) > abs(dy)) {
                    // Live finger-following page rubber-band!
                    val pages = hub.repository.store.current.enabledPages.sortedBy { it.ordinal }
                    val dragFraction = (-dx / (width * 0.55f)).coerceIn(-0.45f, 0.45f)
                    pageSpring.cancel()
                    pagePosHolder.value = (activePageIndex + dragFraction).coerceIn(-0.18f, (pages.size - 1) + 0.18f)
                    invalidate()
                }
                if (!isExpanded && dy > 52f * density && abs(dy) > abs(dx)) {
                    onRequestSummonBloop()
                    pressSpring.animateToFinalPosition(1f)
                    dragged = true
                    downY = event.y + 9999f
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                pendingLongPress?.let(mainHandler::removeCallbacks)
                pressSpring.animateToFinalPosition(1f)
                val wasSlider = draggingSlider
                draggingSlider = false
                if (wasSlider) return true

                val dx = event.x - downX
                val dy = event.y - downY
                if (isExpanded) {
                    if (dragged) {
                        val pages = hub.repository.store.current.enabledPages.sortedBy { it.ordinal }
                        when {
                            dy < -42f * density && abs(dy) > abs(dx) -> collapse()
                            dx < -40f * density -> selectPage((activePageIndex + 1).coerceAtMost(pages.lastIndex))
                            dx > 40f * density -> selectPage((activePageIndex - 1).coerceAtLeast(0))
                            else -> selectPage(activePageIndex)
                        }
                    } else if (!deckRenderer.handleTap(event.x, event.y)) {
                        if (event.y > pillBounds.bottom) collapse()
                    }
                    invalidate()
                    return true
                }

                if (!dragged) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapUpMs < 260L) {
                        pendingSingleTap?.let(mainHandler::removeCallbacks)
                        lastTapUpMs = 0L
                        runGesture(hub.repository.store.current.doubleTapAction)
                    } else {
                        lastTapUpMs = now
                        pendingSingleTap = Runnable {
                            runGesture(hub.repository.store.current.singleTapAction)
                        }.also { mainHandler.postDelayed(it, 220L) }
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pendingLongPress?.let(mainHandler::removeCallbacks)
                deckRenderer.clearPress()
                pressSpring.animateToFinalPosition(1f)
                if (isExpanded) selectPage(activePageIndex)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun runGesture(action: TapGestureAction) {
        val otp = state.activeOtp
        val locked = state.device.isLocked && hub.repository.store.current.redactSensitiveOnLockScreen
        if (otp != null && !locked && action == TapGestureAction.EXPAND_DECK) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("OTP", otp.code))
            hub.eventBus.clearOtp()
            Toast.makeText(context, "Copied ${otp.code}", Toast.LENGTH_SHORT).show()
            return
        }
        when (action) {
            TapGestureAction.EXPAND_DECK -> expand()
            TapGestureAction.OPEN_SOURCE_APP -> openActiveSourceApp()
            TapGestureAction.PLAY_PAUSE_MEDIA -> hub.mediaBridge.togglePlayPause()
            TapGestureAction.SUMMON_BLOOP -> onRequestSummonBloop()
            TapGestureAction.NONE -> Unit
        }
    }

    private fun openActiveSourceApp() {
        when (val h = state.headline) {
            is IslandHeadline.Call -> BloopNotificationListener.sendPendingIntent(context, h.event.contentIntent)
            is IslandHeadline.Chat -> BloopNotificationListener.sendPendingIntent(context, h.event.contentIntent)
            is IslandHeadline.Email -> BloopNotificationListener.sendPendingIntent(context, h.event.contentIntent)
            is IslandHeadline.Nav -> BloopNotificationListener.sendPendingIntent(context, h.event.contentIntent)
            is IslandHeadline.Progress -> BloopNotificationListener.sendPendingIntent(context, h.event.contentIntent)
            is IslandHeadline.Media -> hub.mediaBridge.openSourceApp()
            else -> expand()
        }
    }
}
