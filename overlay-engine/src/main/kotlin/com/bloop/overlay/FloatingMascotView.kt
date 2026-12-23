package com.bloop.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopSprings
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.CompanionBrain
import com.bloop.core.system.IslandState
import com.bloop.sprites.BloopFxParticle
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.PixelSpritePainter
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Summonable floating Bloop overlay companion.
 * Supports: drag dangle, gravity drop, squash-stretch landing, autonomous edge roam,
 * tap pat reaction, magnetic snap back into the Dynamic Island cutout, and screen-off pause.
 */
class FloatingMascotView(
    context: Context,
    private val hub: BloopSystemHub,
    private val onMoveWindowBy: (dx: Int, dy: Int) -> Unit,
    private val onGetWindowCenter: () -> Pair<Float, Float>,
    private val onSnapDropToFloor: () -> Unit,
    private val onDockIntoIsland: () -> Unit,
    private val onOpenMiniMenu: () -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val spritePainter = PixelSpritePainter()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val spriteRect = RectF()
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BloopColors.ISLAND_TEXT
        textAlign = Paint.Align.CENTER
        typeface = com.bloop.core.design.BloopTypefaces.montserratBold(context)
    }
    private data class BurstFx(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val kind: BloopFxParticle)
    private val fxParticles = ArrayList<BurstFx>(16)
    private var tiltDeg = 0f

    private var state: IslandState = hub.eventBus.state.value
    private var isDragging = false
    private var isFalling = false
    private var isWalkingRight: Boolean? = null
    private var spriteFrame = 0
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastTapMs = 0L
    private var moved = false
    private var forcedNap = false
    private var nearCutout = false
    private var running = false
    var hasExternalNotifBubble: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private var nextRoamAtMs = 0L
    private var roamUntilMs = 0L
    private var roamDir = 1

    // Squash-and-stretch spring
    private val scaleXHolder = FloatValueHolder(1f)
    private val squashSpring = SpringAnimation(scaleXHolder).apply {
        spring = BloopSprings.makeSpring(BloopSprings.SQUASH_STIFFNESS, BloopSprings.SQUASH_DAMPING)
        minimumVisibleChange = 0.004f
        addUpdateListener { _, _, _ -> invalidate() }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || !state.device.isScreenOn) {
                running = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val settings = hub.repository.store.current
            spriteFrame++

            // Only auto-roam when parked near the bottom floor so custom drag perches stay put!
            val (_, curCenterY) = onGetWindowCenter()
            val nearBottomFloor = curCenterY > resources.displayMetrics.heightPixels - 140f * density
            if (nearBottomFloor && settings.petAutoRoam && !settings.reducedMotion && !isDragging && !isFalling && !forcedNap &&
                !state.timer.isRunning && state.media?.isPlaying != true && !state.waterDue
            ) {
                if (now >= roamUntilMs && isWalkingRight != null) {
                    isWalkingRight = null
                    nextRoamAtMs = now + (Random.nextLong(5500, 12000) * settings.personality.idlePauseScale).toLong()
                } else if (now >= nextRoamAtMs && isWalkingRight == null) {
                    roamDir = if (Random.nextBoolean()) 1 else -1
                    isWalkingRight = roamDir > 0
                    roamUntilMs = now + Random.nextLong(2200, 4400)
                }
                if (isWalkingRight != null) {
                    val step = (2.1f * density * settings.personality.walkSpeedScale).toInt() * roamDir
                    onMoveWindowBy(step, 0)
                    val (cx, _) = onGetWindowCenter()
                    val screenW = resources.displayMetrics.widthPixels.toFloat()
                    if (cx < 44f * density) { roamDir = 1; isWalkingRight = true }
                    if (cx > screenW - 44f * density) { roamDir = -1; isWalkingRight = false }
                }
            } else {
                isWalkingRight = null
            }

            invalidate()
            val delay = currentMascotState().frameDurationMs.coerceIn(55L, 220L)
            mainHandler.postDelayed(this, delay)
        }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        contentDescription = "Summoned Bloop Companion"
    }

    fun applyState(newState: IslandState) {
        state = newState
        if (newState.device.isScreenOn) startTicker() else stopTicker()
        invalidate()
    }

    fun playLandingSquash() {
        isFalling = true
        scaleXHolder.value = 1.28f
        squashSpring.animateToFinalPosition(1f)
        mainHandler.postDelayed({ isFalling = false; invalidate() }, 360L)
    }

    fun toggleNap() {
        forcedNap = !forcedNap
        hub.soundAndHaptics.playBloop()
        invalidate()
    }

    private fun startTicker() {
        if (running || !isAttachedToWindow) return
        running = true
        nextRoamAtMs = SystemClock.uptimeMillis() + 3500L
        mainHandler.post(ticker)
    }

    private fun stopTicker() {
        running = false
        mainHandler.removeCallbacks(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTicker()
    }

    override fun onDetachedFromWindow() {
        stopTicker()
        squashSpring.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val settings = hub.repository.store.current
        val coat = CoatPalette.byId(settings.coatId)
        val hat = HatAccessory.byId(settings.hatId)
        val mState = currentMascotState()

        if (nearCutout) {
            bubblePaint.color = BloopColors.withAlpha(BloopColors.FOCUS_MINT_BRIGHT, 0.35f)
            canvas.drawCircle(width * 0.5f, height * 0.5f, width * 0.46f, bubblePaint)
        }

        // Velocity-reactive tilt when dragging + bouncy squash-stretch
        val sx = scaleXHolder.value.coerceIn(0.75f, 1.35f)
        val sy = (2f - sx).coerceIn(0.72f, 1.25f)
        val save = canvas.save()
        canvas.rotate(tiltDeg, width * 0.5f, height * 0.25f)
        tiltDeg *= 0.80f
        canvas.scale(sx, sy, width * 0.5f, height * 0.85f)
        spriteRect.set(0f, 0f, width.toFloat(), height.toFloat())
        spritePainter.drawMascotFrame(canvas, hub.spriteCache, mState, spriteFrame, coat, hat, spriteRect)
        canvas.restoreToCount(save)

        // Draw tiny floating live status pill above Bloop (timer / music / water!)
        val statusText = when {
            state.timer.isRunning -> state.timer.formatted()
            state.media?.isPlaying == true -> "♪"
            state.waterDue -> "Sip?"
            else -> null
        }
        if (statusText != null && !isDragging && !nearCutout && !hasExternalNotifBubble) {
            bubblePaint.color = 0xE60B0C10.toInt()
            val pw = if (statusText.length > 2) 38f * density else 24f * density
            val ph = 15f * density
            val px = width * 0.5f - pw * 0.5f
            val py = 1f * density
            canvas.drawRoundRect(px, py, px + pw, py + ph, ph * 0.5f, ph * 0.5f, bubblePaint)
            labelPaint.textSize = 8.5f * density
            labelPaint.color = when {
                state.timer.isRunning -> BloopColors.FOCUS_MINT_BRIGHT
                state.media?.isPlaying == true -> BloopColors.NIGHT_ACCENT_VIOLET
                else -> BloopColors.HYDRATE_SKY_NIGHT
            }
            val bl = py + ph * 0.5f - (labelPaint.ascent() + labelPaint.descent()) * 0.5f
            canvas.drawText(statusText, width * 0.5f, bl, labelPaint)
        }

        // Draw floating pixel heart/sparkle particles
        if (fxParticles.isNotEmpty()) {
            val iter = fxParticles.iterator()
            while (iter.hasNext()) {
                val p = iter.next()
                p.x += p.vx
                p.y += p.vy
                p.vy += 0.25f
                p.life -= 0.08f
                if (p.life <= 0f) {
                    iter.remove()
                } else {
                    val bmp = hub.spriteCache.getStatic(p.kind.drawableRes)
                    val sz = 14f * density * (0.6f + p.life * 0.5f)
                    spriteRect.set(p.x - sz * 0.5f, p.y - sz * 0.5f, p.x + sz * 0.5f, p.y + sz * 0.5f)
                    spritePainter.drawStatic(canvas, bmp, spriteRect, (p.life * 255).toInt().coerceIn(0, 255))
                }
            }
            if (fxParticles.isNotEmpty()) postInvalidateDelayed(32L)
        }
    }

    private fun currentMascotState(): MascotState =
        CompanionBrain.resolveMascotState(
            state = state,
            settings = hub.repository.store.current,
            isDragging = isDragging,
            isFalling = isFalling,
            isWalkingRight = isWalkingRight,
            forcedNap = forcedNap
        )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val totalDist = hypot(event.rawX - downRawX, event.rawY - downRawY)
                if (!moved && totalDist > touchSlop) {
                    moved = true
                    isDragging = true
                    isWalkingRight = null
                    hub.soundAndHaptics.playTick()
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    tiltDeg = (dx * 0.9f).coerceIn(-18f, 18f)
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    onMoveWindowBy(dx, dy)
                    val (cx, cy) = onGetWindowCenter()
                    val cutoutCx = resources.displayMetrics.widthPixels * 0.5f +
                        hub.repository.store.current.cutout.offsetXdp * density
                    val distToCutout = hypot(cx - cutoutCx, cy - 30f * density)
                    val nowNear = distToCutout < 88f * density
                    if (nowNear && !nearCutout) hub.soundAndHaptics.playTick()
                    nearCutout = nowNear
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    if (nearCutout) {
                        nearCutout = false
                        hub.soundAndHaptics.playSnap()
                        onDockIntoIsland()
                    } else {
                        onSnapDropToFloor()
                        playLandingSquash()
                    }
                    return true
                }
                if (!moved) {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapMs < 280L) {
                        lastTapMs = 0L
                        hub.soundAndHaptics.playSnap()
                        onOpenMiniMenu()
                    } else {
                        lastTapMs = now
                        // Cute pat reaction + pixel heart burst!
                        forcedNap = false
                        hub.eventBus.triggerCelebration(1100L)
                        scaleXHolder.value = 1.26f
                        squashSpring.animateToFinalPosition(1f)
                        repeat(4) { i ->
                            fxParticles.add(
                                BurstFx(
                                    x = width * 0.5f + (i - 1.5f) * 8f * density,
                                    y = height * 0.35f,
                                    vx = (i - 1.5f) * 1.4f,
                                    vy = -3.8f - (i % 2) * 1.1f,
                                    life = 1.0f,
                                    kind = if (i % 2 == 0) BloopFxParticle.HEART else BloopFxParticle.SPARKLE
                                )
                            )
                        }
                        invalidate()
                        hub.soundAndHaptics.playBloop()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
