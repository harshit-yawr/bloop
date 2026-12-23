package com.bloop.overlay

import com.bloop.core.system.freshPreview
import com.bloop.core.system.canPreviewNotifications
import com.bloop.core.system.IslandHeadline
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.system.BloopSystemHub
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Single owner of the Dynamic Island window, Summoned Bloop window, and mini pet menu popover.
 * Cleanly attaches to TYPE_ACCESSIBILITY_OVERLAY when granted (true cutout placement),
 * or falls back gracefully to TYPE_APPLICATION_OVERLAY without crashing.
 */
class OverlayController(
    private val context: Context,
    private val hub: BloopSystemHub,
    private val windowType: Int
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var islandView: IslandCapsuleView? = null
    private var islandParams: WindowManager.LayoutParams? = null
    private var mascotView: FloatingMascotView? = null
    private var mascotParams: WindowManager.LayoutParams? = null
    private var notifBubbleView: MascotNotifBubbleView? = null
    private var notifBubbleParams: WindowManager.LayoutParams? = null
    private var statusCardView: MascotStatusCardView? = null
    private var statusCardParams: WindowManager.LayoutParams? = null
    private val dismissedBubbleTimestamps = HashMap<String, Long>()
    private var lastShownBubbleKey: String? = null
    private var lastShownBubbleTs: Long = 0L
    private val bubbleHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val autoHideBubbleRunnable = Runnable {
        val b = notifBubbleView ?: return@Runnable
        if (b.isExpanded()) return@Runnable
        val key = b.currentKey()
        if (key != null) dismissedBubbleTimestamps[key] = System.currentTimeMillis()
        b.animate().alpha(0f).scaleX(0.75f).scaleY(0.75f).setDuration(180L).withEndAction {
            detachNotifBubble()
        }.start()
    }
    private var miniMenuView: LinearLayout? = null
    private var observeJob: Job? = null
    private var isSummoned = false

    private val canDisplayNotifications = {
        islandView?.let { it.isAttachedToWindow && it.isShown } == true
    }

    fun start() {
        if (!canAttach()) return
        if (islandView == null) attachIsland()
        hub.canDisplayNotifications = canDisplayNotifications
        hub.onScreenStateChanged = { screenOn ->
            if (screenOn) {
                islandView?.applyState(hub.eventBus.state.value)
                mascotView?.applyState(hub.eventBus.state.value)
            } else {
                islandView?.pauseForScreenOff()
                dismissMiniMenu()
                detachNotifBubble()
                detachStatusCard()
            }
        }
        hub.onSummonToggleRequested = {
            if (isSummoned) dockBloop() else summonBloop()
        }
        hub.onOverlayRefreshRequested = { updateIslandLayoutFromSettings() }
        hub.onPreviewExpandRequested = { islandView?.expand() }
        hub.onExpandToPageRequested = { page -> islandView?.expand(page) }
        hub.onMascotResizeRequested = { updateMascotSizeFromSettings() }

        observeJob?.cancel()
        observeJob = hub.scope.launch {
            combine(hub.eventBus.state, hub.repository.settings) { ev, st -> ev to st }.collect { (ev, st) ->
                val iv = islandView ?: return@collect
                val shouldHide = !st.islandEnabled ||
                    (st.hideOnLockScreen && ev.device.isLocked) ||
                    (ev.device.foregroundPackage in st.privacyBlocklistPackages)
                iv.visibility = if (shouldHide) android.view.View.GONE else android.view.View.VISIBLE
                iv.applyState(ev)
                mascotView?.visibility = if (shouldHide) android.view.View.GONE else android.view.View.VISIBLE
                mascotView?.applyState(ev)
                if (shouldHide || !isSummoned || !ev.device.canPreviewNotifications) {
                    detachNotifBubble()
                    detachStatusCard()
                } else {
                    syncMascotNotifBubble(ev, st.redactSensitiveOnLockScreen)
                    syncMascotStatusCard(ev, st.petViewMode)
                }
            }
        }
    }

    fun stop() {
        if (hub.canDisplayNotifications === canDisplayNotifications) hub.canDisplayNotifications = null
        observeJob?.cancel()
        observeJob = null
        dismissMiniMenu()
        detachNotifBubble()
        detachStatusCard()
        detachMascot()
        detachIsland()
    }

    fun onConfigurationChanged() {
        val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val hide = landscape && hub.repository.store.current.autoHideInFullscreen
        islandView?.collapse()
        islandView?.visibility = if (hide) android.view.View.GONE else android.view.View.VISIBLE
        mascotView?.visibility = if (hide) android.view.View.GONE else android.view.View.VISIBLE
        if (!hide) updateIslandLayoutFromSettings()
    }

    fun updateIslandLayoutFromSettings() {
        val iv = islandView ?: return
        val lp = islandParams ?: return
        val cut = hub.repository.store.current.cutout
        lp.x = (cut.offsetXdp * density).toInt()
        lp.y = (cut.offsetYdp * density).toInt()
        lp.width = (cut.collapsedWidthDp * density).toInt()
        lp.height = (cut.collapsedHeightDp * density).toInt()
        runCatching { wm.updateViewLayout(iv, lp) }
        iv.invalidate()
    }

    fun updateMascotSizeFromSettings() {
        val mv = mascotView ?: return
        val mp = mascotParams ?: return
        val sz = (hub.repository.store.current.summonedScaleDp * density).toInt()
        val dm = context.resources.displayMetrics
        mp.width = sz
        mp.height = sz
        mp.x = mp.x.coerceIn(0, (dm.widthPixels - sz).coerceAtLeast(0))
        mp.y = mp.y.coerceIn((44 * density).toInt(), (dm.heightPixels - sz).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(mv, mp) }
        mv.invalidate()
    }

    fun summonBloop() {
        if (mascotView != null || !canAttach()) return
        val sizePx = (hub.repository.store.current.summonedScaleDp * density).toInt()
        val dm = context.resources.displayMetrics
        val view = FloatingMascotView(
            context = context,
            hub = hub,
            onMoveWindowBy = { dx, dy ->
                val mp = mascotParams ?: return@FloatingMascotView
                mp.x = (mp.x + dx).coerceIn(0, dm.widthPixels - sizePx)
                mp.y = (mp.y + dy).coerceIn(0, dm.heightPixels - sizePx)
                mascotView?.let { v -> runCatching { wm.updateViewLayout(v, mp) } }
                repositionNotifBubble()
                repositionStatusCard()
                dismissMiniMenu()
            },
            onGetWindowCenter = {
                val mp = mascotParams
                if (mp == null) 0f to 0f else (mp.x + sizePx * 0.5f) to (mp.y + sizePx * 0.5f)
            },
            onSnapDropToFloor = {
                // Keep Bloop right where the user dragged & dropped it (only clamp safely inside screen)!
                val mp = mascotParams ?: return@FloatingMascotView
                mp.x = mp.x.coerceIn(0, dm.widthPixels - sizePx)
                mp.y = mp.y.coerceIn((44 * density).toInt(), (dm.heightPixels - sizePx - (24 * density).toInt()).coerceAtLeast(0))
                mascotView?.let { v -> runCatching { wm.updateViewLayout(v, mp) } }
                repositionNotifBubble()
                repositionStatusCard()
            },
            onDockIntoIsland = { dockBloop() },
            onOpenMiniMenu = { showMiniMenu() }
        )
        val lp = WindowManager.LayoutParams(
            sizePx, sizePx, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (dm.widthPixels - sizePx) / 2
            y = (dm.heightPixels - sizePx - (72 * density).toInt()).coerceAtLeast(0)
        }
        runCatching {
            wm.addView(view, lp)
            mascotView = view
            mascotParams = lp
            isSummoned = true
            hub.setSummonedState(true)
            view.playLandingSquash()
            hub.soundAndHaptics.playBloop()
            syncMascotNotifBubble(hub.eventBus.state.value, hub.repository.store.current.redactSensitiveOnLockScreen)
            syncMascotStatusCard(hub.eventBus.state.value, hub.repository.store.current.petViewMode)
        }
    }

    fun dockBloop() {
        dismissMiniMenu()
        detachNotifBubble()
        detachStatusCard()
        detachMascot()
        isSummoned = false
        hub.setSummonedState(false)
    }

    private fun syncMascotStatusCard(ev: com.bloop.core.system.IslandState, mode: com.bloop.core.data.PetViewMode) {
        val hasLiveStatus = ev.timer.isRunning || ev.media?.isPlaying == true || ev.waterDue
        // Hide status card temporarily when a fresh notification bubble is popping so nothing overlaps!
        if (!hasLiveStatus || notifBubbleView != null) {
            detachStatusCard()
            return
        }
        val existing = statusCardView
        if (existing == null) {
            val card = MascotStatusCardView(
                context = context,
                hub = hub,
                onToggleViewMode = { next ->
                    hub.repository.store.update { it.copy(petViewMode = next) }
                },
                onSizeChanged = { repositionStatusCard() }
            )
            card.bind(ev, mode)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            runCatching {
                wm.addView(card, lp)
                statusCardView = card
                statusCardParams = lp
                mascotView?.hasExternalNotifBubble = true
                repositionStatusCard()
            }
        } else {
            existing.bind(ev, mode)
            mascotView?.hasExternalNotifBubble = true
            repositionStatusCard()
        }
    }

    private fun repositionStatusCard() {
        val card = statusCardView ?: return
        val cp = statusCardParams ?: return
        val mp = mascotParams ?: return
        val dm = context.resources.displayMetrics
        val mascotSz = mp.width.coerceAtLeast((48 * density).toInt())
        val marginH = (12 * density).toInt()
        val gap = (6 * density).toInt()
        val isNormal = hub.repository.store.current.petViewMode == com.bloop.core.data.PetViewMode.NORMAL
        val maxW = (if (isNormal) (238 * density).toInt() else (176 * density).toInt())
            .coerceAtMost(dm.widthPixels - marginH * 2)
        val widthMode = if (isNormal) android.view.View.MeasureSpec.EXACTLY else android.view.View.MeasureSpec.AT_MOST
        card.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(maxW, widthMode),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
        )
        val targetW = if (isNormal) maxW else card.measuredWidth.coerceIn((58 * density).toInt(), maxW)
        cp.width = targetW
        val ch = card.measuredHeight.coerceAtLeast((24 * density).toInt())
        val desiredX = mp.x + mascotSz / 2 - targetW / 2
        val maxX = (dm.widthPixels - targetW - marginH).coerceAtLeast(marginH)
        cp.x = desiredX.coerceIn(marginH, maxX)

        val aboveY = mp.y - ch - gap
        val topSafe = (54 * density).toInt()
        cp.y = if (aboveY >= topSafe) aboveY else (mp.y + mascotSz + gap).coerceAtMost(dm.heightPixels - ch - (24 * density).toInt())
        runCatching { wm.updateViewLayout(card, cp) }
    }

    private fun detachStatusCard() {
        statusCardView?.let { runCatching { wm.removeView(it) } }
        statusCardView = null
        statusCardParams = null
        if (notifBubbleView == null) mascotView?.hasExternalNotifBubble = false
    }

    private fun isDismissed(key: String, tsMs: Long): Boolean {
        val dismissedAt = dismissedBubbleTimestamps[key] ?: return false
        return tsMs <= dismissedAt
    }

    private fun pickTopBubbleItem(ev: com.bloop.core.system.IslandState): MascotNotifItem? {
        val now = System.currentTimeMillis()
        ev.activeCall?.takeIf { !isDismissed(it.key, it.startedAtMs) }?.let { return MascotNotifItem.Call(it) }
        ev.activeOtp?.takeIf { !isDismissed(it.key, it.detectedAtMs) }?.let { return MascotNotifItem.Otp(it) }
        // Only pop FRESH arrivals above Bloop so old notifications (e.g. Hotspot) never linger permanently!
        return when (val preview = ev.freshPreview(now, dismissedBubbleTimestamps)) {
            is IslandHeadline.Chat -> MascotNotifItem.Chat(preview.event)
            is IslandHeadline.Email -> MascotNotifItem.Email(preview.event)
            is IslandHeadline.General -> MascotNotifItem.Alert(preview.event)
            else -> null
        }
    }

    private fun scheduleBubbleAutoHide(item: MascotNotifItem) {
        bubbleHandler.removeCallbacks(autoHideBubbleRunnable)
        // Active calls stay visible; everything else auto-hides softly after 6 seconds unless expanded!
        if (item !is MascotNotifItem.Call && notifBubbleView?.isExpanded() != true) {
            bubbleHandler.postDelayed(autoHideBubbleRunnable, 6_000L)
        }
    }

    private fun syncMascotNotifBubble(ev: com.bloop.core.system.IslandState, redactLocked: Boolean) {
        val item = pickTopBubbleItem(ev)
        if (item == null) {
            if (notifBubbleView?.isExpanded() != true) detachNotifBubble()
            return
        }
        val locked = ev.device.isLocked && redactLocked
        val isNew = item.key != lastShownBubbleKey || item.timestampMs > lastShownBubbleTs
        lastShownBubbleKey = item.key
        lastShownBubbleTs = item.timestampMs

        val existing = notifBubbleView
        if (existing == null) {
            val bubble = MascotNotifBubbleView(
                context = context,
                hub = hub,
                onSizeChanged = { repositionNotifBubble() },
                onExpandStateChanged = { isExp ->
                    if (isExp) bubbleHandler.removeCallbacks(autoHideBubbleRunnable)
                    else scheduleBubbleAutoHide(item)
                },
                onCloseBubbleOnly = { key ->
                    closeBubbleImmediately(key)
                },
                onDismissBubble = { key ->
                    closeBubbleImmediately(key)
                }
            )
            bubble.bind(item, locked, animatePop = true)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            runCatching {
                wm.addView(bubble, lp)
                notifBubbleView = bubble
                notifBubbleParams = lp
                mascotView?.hasExternalNotifBubble = true
                repositionNotifBubble()
                scheduleBubbleAutoHide(item)
            }
        } else {
            existing.bind(item, locked, animatePop = isNew)
            mascotView?.hasExternalNotifBubble = true
            repositionNotifBubble()
            if (isNew) scheduleBubbleAutoHide(item)
        }
    }

    private fun repositionNotifBubble() {
        val bubble = notifBubbleView ?: return
        val bp = notifBubbleParams ?: return
        val mp = mascotParams ?: return
        val dm = context.resources.displayMetrics
        val mascotSz = mp.width.coerceAtLeast((48 * density).toInt())
        val marginH = (12 * density).toInt()
        val gap = (6 * density).toInt()

        val maxW = (if (bubble.isExpanded()) (304 * density).toInt() else (218 * density).toInt())
            .coerceAtMost(dm.widthPixels - marginH * 2)
        val widthMode = if (bubble.isExpanded()) android.view.View.MeasureSpec.EXACTLY else android.view.View.MeasureSpec.AT_MOST
        bubble.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(maxW, widthMode),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
        )
        val targetW = if (bubble.isExpanded()) maxW else bubble.measuredWidth.coerceIn((88 * density).toInt(), maxW)
        bp.width = targetW
        val bh = bubble.measuredHeight.coerceAtLeast((28 * density).toInt())
        val desiredX = mp.x + mascotSz / 2 - targetW / 2
        val maxX = (dm.widthPixels - targetW - marginH).coerceAtLeast(marginH)
        bp.x = desiredX.coerceIn(marginH, maxX)

        val aboveY = mp.y - bh - gap
        val topSafe = (54 * density).toInt()
        bp.y = if (aboveY >= topSafe) aboveY else (mp.y + mascotSz + gap).coerceAtMost(dm.heightPixels - bh - (24 * density).toInt())
        runCatching { wm.updateViewLayout(bubble, bp) }
    }

    private fun closeBubbleImmediately(key: String) {
        bubbleHandler.removeCallbacks(autoHideBubbleRunnable)
        dismissedBubbleTimestamps[key] = System.currentTimeMillis()
        if (lastShownBubbleKey == key) {
            lastShownBubbleKey = null
            lastShownBubbleTs = 0L
        }
        detachNotifBubble()
        // Only show next item if there's another fresh undismissed notification waiting
        val next = pickTopBubbleItem(hub.eventBus.state.value)
        if (next != null) {
            syncMascotNotifBubble(hub.eventBus.state.value, hub.repository.store.current.redactSensitiveOnLockScreen)
        }
    }

    private fun detachNotifBubble() {
        bubbleHandler.removeCallbacks(autoHideBubbleRunnable)
        notifBubbleView?.let { runCatching { wm.removeView(it) } }
        notifBubbleView = null
        notifBubbleParams = null
        mascotView?.hasExternalNotifBubble = false
    }

    private fun attachIsland() {
        val cut = hub.repository.store.current.cutout
        val view = IslandCapsuleView(
            context = context,
            hub = hub,
            onRequestWindowResize = { expanded, w, h ->
                val lp = islandParams ?: return@IslandCapsuleView
                val cut = hub.repository.store.current.cutout
                val colY = (cut.offsetYdp * density).toInt()
                val colX = (cut.offsetXdp * density).toInt()
                // CRITICAL ZERO-JITTER FIX:
                // Never jump lp.y between collapsed & expanded! Keep top anchored at colY permanently,
                // keep expanded window full-screen-width centered (lp.x = 0) so spring overshoot never clips.
                // IslandCapsuleView smoothly animates pillTop & pillCenterX inside the window with zero SurfaceFlinger jump!
                lp.width = w
                lp.height = h
                lp.x = if (expanded) 0 else colX
                lp.y = colY
                lp.flags = if (expanded) {
                    lp.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                } else {
                    lp.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
                }
                islandView?.let { v -> runCatching { wm.updateViewLayout(v, lp) } }
            },
            onRequestSummonBloop = { if (isSummoned) dockBloop() else summonBloop() }
        )
        val lp = WindowManager.LayoutParams(
            (cut.collapsedWidthDp * density).toInt(),
            (cut.collapsedHeightDp * density).toInt(),
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = (cut.offsetXdp * density).toInt()
            y = (cut.offsetYdp * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        runCatching {
            wm.addView(view, lp)
            islandView = view
            islandParams = lp
        }
    }

    private fun showMiniMenu() {
        if (miniMenuView != null) { dismissMiniMenu(); return }
        val mp = mascotParams ?: return
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                setColor(BloopColors.ISLAND_SURFACE)
                cornerRadius = 18 * density
                setStroke((1 * density).toInt().coerceAtLeast(1), BloopColors.ISLAND_BORDER_STRONG)
            }
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }
        val isNormal = hub.repository.store.current.petViewMode == com.bloop.core.data.PetViewMode.NORMAL
        val items = listOf(
            "25m" to { hub.timerEngine.start(25, "Focus"); dismissMiniMenu() },
            "SW" to { hub.timerEngine.startStopwatch("Stopwatch"); dismissMiniMenu() },
            (if (isNormal) "Compact" else "Normal") to {
                val next = if (isNormal) com.bloop.core.data.PetViewMode.COMPACT else com.bloop.core.data.PetViewMode.NORMAL
                hub.repository.store.update { it.copy(petViewMode = next) }
                dismissMiniMenu()
            },
            "Nap" to { mascotView?.toggleNap(); dismissMiniMenu() },
            "Dock" to { dockBloop() }
        )
        for ((lbl, fn) in items) {
            val tv = TextView(context).apply {
                text = lbl
                setTextColor(BloopColors.ISLAND_TEXT)
                textSize = 11f
                typeface = BloopTypefaces.montserratBold(context)
                setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
                setOnClickListener { fn() }
            }
            row.addView(tv)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (mp.x - (40 * density).toInt()).coerceAtLeast((12 * density).toInt())
            y = (mp.y - (46 * density).toInt()).coerceAtLeast((24 * density).toInt())
        }
        runCatching {
            wm.addView(row, lp)
            miniMenuView = row
        }
    }

    private fun dismissMiniMenu() {
        miniMenuView?.let { runCatching { wm.removeView(it) } }
        miniMenuView = null
    }

    private fun detachIsland() {
        islandView?.let { runCatching { wm.removeView(it) } }
        islandView = null
        islandParams = null
    }

    private fun detachMascot() {
        mascotView?.let { runCatching { wm.removeView(it) } }
        mascotView = null
        mascotParams = null
    }

    private fun canAttach(): Boolean =
        if (windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) true
        else Settings.canDrawOverlays(context)
}
