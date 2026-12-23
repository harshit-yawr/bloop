package com.bloop.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.CutoutConfig
import com.bloop.core.data.DeckPage
import com.bloop.core.data.IslandPlacementMode
import com.bloop.core.data.TapGestureAction
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopSprings
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.design.PixelDigitFont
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
 * Pure, distraction-free 120Hz liquid-glass Dynamic Island:
 * - Camera-safe WRAP_CUTOUT left/right wing rendering (center punch-hole stays pure black!)
 * - Plush spring morph + jelly overshoot + continuous horizontal sliding page spring
 * - Smart deck routing (Day for focus/breathing/water/events, Media for music/sleep timer, Pulse otherwise)
 * - Zero notification interception, zero Compose dependencies, screen-off pause.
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

    private val pagePosHolder = FloatValueHolder(0f)
    private val pageSpring = SpringAnimation(pagePosHolder).apply {
        spring = BloopSprings.makeSpring(BloopSprings.PAGER_STIFFNESS, BloopSprings.PAGER_DAMPING)
        minimumVisibleChange = 0.004f
        addUpdateListener { _, _, _ -> invalidate() }
    }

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
    private val artClipPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT
        typeface = BloopTypefaces.montserratBold(context)
    }

    private val frameTickRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || !state.device.isScreenOn || visibility != VISIBLE) {
                isAnimatingFrame = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val settings = hub.repository.store.current
            val mascotState = currentMascotState()
            val stepMs = when {
                state.device.powerSaveMode -> 600L
                settings.reducedMotion -> 480L
                !isExpanded && state.media?.isPlaying != true && state.ambientSound == AmbientSoundMode.OFF &&
                    (mascotState == MascotState.IDLE_BREATHE || mascotState == MascotState.SLEEP_BUBBLE ||
                        mascotState == MascotState.BATTERY_LOW || mascotState == MascotState.SHY_PEEK ||
                        mascotState == MascotState.READ_BOOK || mascotState == MascotState.TEA_SIP) -> 380L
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
            waveformTick = (now % 20_000L) * (kotlin.math.PI.toFloat() * 2f * 10f / 20_000f)
            invalidate()
            if (isExpanded && !state.device.powerSaveMode && !settings.reducedMotion) {
                postOnAnimation(this)
                return
            }
            val nextDelay = when {
                isExpanded -> 100L
                settings.liquidFlowEnabled && !settings.reducedMotion && !state.device.powerSaveMode ->
                    if (state.media?.isPlaying == true) 24L else 33L
                state.media?.isPlaying == true || state.ambientSound != AmbientSoundMode.OFF -> 90L
                state.device.powerSaveMode -> 600L
                else -> stepMs.coerceIn(180L, 420L)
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
        if (newState.device.isScreenOn) {
            ensureTickerRunning()
        } else {
            stopTicker()
        }
        invalidate()
    }

    private fun SpringAnimation.retarget(target: Float, stiffness: Float, damping: Float) {
        val reduced = hub.repository.store.current.reducedMotion
        spring.stiffness = if (reduced) 1000f else stiffness
        spring.dampingRatio = if (reduced) 1f else damping
        animateToFinalPosition(target)
    }

    fun expand(preferredPage: DeckPage? = null) {
        pendingSingleTap?.let(mainHandler::removeCallbacks)
        pendingLongPress?.let(mainHandler::removeCallbacks)
        val pages = hub.repository.store.current.enabledPages.sortedBy { it.ordinal }
        val targetPage = preferredPage ?: pickSmartPage(state)
        activePageIndex = pages.indexOf(targetPage)
            .takeIf { it >= 0 }
            ?: pages.indexOf(DeckPage.PULSE).coerceAtLeast(0)
        pageSpring.cancel()
        pagePosHolder.value = activePageIndex.toFloat()
        isExpanded = true

        val screenW = resources.displayMetrics.widthPixels
        val cut = hub.repository.store.current.cutout
        val dropBelowPx = computeDeckTopOffsetPx(cut)
        val deckH = (244 * density).toInt()
        val expH = dropBelowPx + deckH + (18 * density).toInt()
        onRequestWindowResize(true, screenW, expH)
        morphSpring.retarget(1f, 340f, 0.78f)
        pressSpring.animateToFinalPosition(1f)
        ensureTickerRunning()
    }

    private fun computeDeckTopOffsetPx(cut: CutoutConfig): Int {
        val cutBottom = (cut.offsetYdp + cut.collapsedHeightDp + 6f) * density
        val targetY = maxOf(cut.offsetYdp * density, cutBottom.coerceAtLeast(44f * density))
        return (targetY - cut.offsetYdp * density).toInt().coerceAtLeast(0)
    }

    fun collapse() {
        pendingSingleTap?.let(mainHandler::removeCallbacks)
        pendingLongPress?.let(mainHandler::removeCallbacks)
        deckRenderer.clearPress()
        if (!isExpanded && morphHolder.value <= 0.01f) return
        isExpanded = false
        morphSpring.retarget(0f, 380f, 0.90f)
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

    fun pauseForScreenOff() {
        if (isExpanded) collapse()
        stopTicker()
    }

    private fun shrinkWindowToCollapsed() {
        val c = hub.repository.store.current.cutout
        onRequestWindowResize(false, (c.collapsedWidthDp * density).toInt(), (c.collapsedHeightDp * density).toInt())
    }

    private fun ensureTickerRunning() {
        if (isAnimatingFrame || !isAttachedToWindow) return
        val prefs = hub.repository.store.current
        val needsLoop = (prefs.liquidFlowEnabled && !prefs.reducedMotion && !state.device.powerSaveMode) ||
            isExpanded ||
            state.media?.isPlaying == true ||
            state.ambientSound != AmbientSoundMode.OFF ||
            state.timer.isRunning ||
            state.sleepTimer.isRunning ||
            state.breathing.active ||
            prefs.cutout.alwaysShowEyesWhenIdle
        if (!needsLoop) return
        isAnimatingFrame = true
        mainHandler.post(frameTickRunnable)
    }

    private fun stopTicker() {
        isAnimatingFrame = false
        mainHandler.removeCallbacks(frameTickRunnable)
        removeCallbacks(frameTickRunnable)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { if (isAttachedToWindow) applyState(hub.eventBus.state.value) }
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

        val colCenterX = if (width > colW + 40f * density) {
            width * 0.5f + cut.offsetXdp * density
        } else {
            width * 0.5f
        }
        val cx = colCenterX + (width * 0.5f - colCenterX) * clampedT
        val top = dropBelow * clampedT
        val curW = (colW + (deckW - colW) * t) * pressS
        val curH = (colH + (deckH - colH) * t) * (1f + (1f - pressS) * 0.35f)
        pillBounds.set(cx - curW * 0.5f, top, cx + curW * 0.5f, top + curH)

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
        pillRenderer.drawPill(canvas, pillBounds, cornerR, clampedT, density, settings, state, state.device.powerSaveMode)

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

    private fun drawCollapsedContent(canvas: Canvas, bounds: RectF, alpha: Int) {
        val settings = hub.repository.store.current
        val cut = settings.cutout
        val save = if (alpha < 255) canvas.saveLayerAlpha(bounds, alpha) else -1
        val coat = CoatPalette.byId(settings.coatId)
        val hat = HatAccessory.byId(settings.hatId)
        val mState = currentMascotState()
        val pad = 8f * density
        val cy = bounds.centerY()
        val spriteSz = (bounds.height() - 6f * density).coerceAtLeast(18f * density)

        val gapHalf = if (cut.placementMode == IslandPlacementMode.WRAP_CUTOUT) {
            (cut.cameraGapDp * 0.5f * density).coerceAtMost(bounds.width() * 0.24f)
        } else 0f
        val leftSlotX = bounds.left + pad
        val rightWingLeft = bounds.centerX() + gapHalf + 4f * density
        val rightWingMaxW = (bounds.right - pad - rightWingLeft).coerceAtLeast(24f * density)

        when (val h = state.headline) {
            is IslandHeadline.Breathing -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.BREATHE_GUIDE, coat, hat)
                drawProgressRing(canvas, bounds.right - pad - 10f * density, cy, 8f * density, h.snapshot.phaseProgress01, BloopColors.HYDRATE_SKY_NIGHT)
            }
            is IslandHeadline.Focus -> {
                val color = if (h.timer.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, if (h.timer.isBreak) MascotState.TEA_SIP else MascotState.WORK_LAPTOP, coat, hat)
                paint.color = color
                val label = h.timer.compactFormatted()
                if (cut.placementMode == IslandPlacementMode.WRAP_CUTOUT && rightWingMaxW < 42f * density) {
                    drawCompactText(canvas, label, rightWingLeft, cy, rightWingMaxW, color)
                } else {
                    PixelDigitFont.drawCentered(canvas, label, (rightWingLeft + bounds.right - pad) * 0.5f, cy - 5f * density, 1.8f * density, paint)
                }
            }
            is IslandHeadline.Media -> {
                if (h.snapshot.albumArt != null && !h.snapshot.albumArt!!.isRecycled) {
                    val bmp = h.snapshot.albumArt!!
                    val artSz = (spriteSz * 0.86f).coerceAtLeast(16f * density)
                    spriteRect.set(leftSlotX, cy - artSz * 0.5f, leftSlotX + artSz, cy + artSz * 0.5f)
                    val saveArt = canvas.save()
                    artClipPath.reset()
                    artClipPath.addRoundRect(spriteRect, artSz * 0.30f, artSz * 0.30f, Path.Direction.CW)
                    canvas.clipPath(artClipPath)
                    val bw = bmp.width.toFloat().coerceAtLeast(1f)
                    val bh = bmp.height.toFloat().coerceAtLeast(1f)
                    val scale = maxOf(spriteRect.width() / bw, spriteRect.height() / bh)
                    val dw = bw * scale
                    val dh = bh * scale
                    arcRect.set(spriteRect.centerX() - dw * 0.5f, spriteRect.centerY() - dh * 0.5f, spriteRect.centerX() + dw * 0.5f, spriteRect.centerY() + dh * 0.5f)
                    canvas.drawBitmap(bmp, null, arcRect, null)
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
            is IslandHeadline.Ambient -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                drawMiniWave(canvas, bounds.right - pad - 18f * density, cy, BloopColors.FOCUS_MINT_BRIGHT)
            }
            is IslandHeadline.SleepTimer -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, MascotState.SLEEP_BUBBLE, coat, hat)
                drawCompactText(canvas, h.snapshot.compactFormatted(), rightWingLeft, cy, rightWingMaxW, BloopColors.NIGHT_ACCENT_VIOLET)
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
            is IslandHeadline.UpcomingEvent -> {
                drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
                drawCompactText(canvas, "${h.minutesUntil}m", rightWingLeft, cy, rightWingMaxW, BloopColors.GLOW_AMBER)
            }
            IslandHeadline.Idle -> {
                if (settings.cutout.alwaysShowEyesWhenIdle) {
                    drawTinyMascot(canvas, leftSlotX, cy - spriteSz * 0.5f, spriteSz, mState, coat, hat)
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
        if (hub.repository.store.current.liquidFlowEnabled) {
            textPaint.setShadowLayer(1.6f * density, 0f, 0.5f * density, 0xEE05091C.toInt())
        }
        canvas.drawText(ell, x, baseline, textPaint)
        textPaint.clearShadowLayer()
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
        when (action) {
            TapGestureAction.EXPAND_DECK -> expand()
            TapGestureAction.OPEN_SOURCE_APP -> if (!hub.mediaBridge.openSourceApp()) expand()
            TapGestureAction.PLAY_PAUSE_MEDIA -> hub.mediaBridge.togglePlayPause()
            TapGestureAction.SUMMON_BLOOP -> onRequestSummonBloop()
            TapGestureAction.NONE -> Unit
        }
    }

    companion object {
        /** Pure routing helper so unit tests verify exact deck-page selection rules. */
        fun pickSmartPage(st: IslandState): DeckPage = when {
            st.breathing.active || st.timer.isRunning -> DeckPage.DAY
            st.media?.isPlaying == true || st.sleepTimer.isRunning -> DeckPage.MEDIA
            st.waterDue || st.upcomingBlock != null -> DeckPage.DAY
            st.ambientSound != AmbientSoundMode.OFF -> DeckPage.TOOLS
            else -> DeckPage.PULSE
        }
    }
}
