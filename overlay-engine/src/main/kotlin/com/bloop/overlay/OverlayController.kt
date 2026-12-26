package com.bloop.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.PetViewMode
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.IslandState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Single owner of the Dynamic Island window, Summoned Bloop mascot, status card, and mini menu.
 * Attaches cleanly to TYPE_ACCESSIBILITY_OVERLAY when granted (true cutout placement)
 * or falls back gracefully to TYPE_APPLICATION_OVERLAY.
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
    private var statusCardView: MascotStatusCardView? = null
    private var statusCardParams: WindowManager.LayoutParams? = null
    private var miniMenuView: LinearLayout? = null
    private var observeJob: Job? = null
    private var isSummoned = false

    fun start() {
        if (!canAttach()) return
        if (islandView == null) attachIsland()
        hub.onScreenStateChanged = { screenOn ->
            if (screenOn) {
                islandView?.applyState(hub.eventBus.state.value)
                mascotView?.applyState(hub.eventBus.state.value)
            } else {
                islandView?.pauseForScreenOff()
                dismissMiniMenu()
                detachStatusCard()
            }
        }
        hub.onSummonToggleRequested = {
            if (!hub.repository.store.current.islandEnabled) {
                hub.repository.store.update { it.copy(islandEnabled = true) }
            }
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
                if (shouldHide) {
                    iv.collapse()
                    dismissMiniMenu()
                }
                iv.visibility = if (shouldHide) android.view.View.GONE else android.view.View.VISIBLE
                iv.applyState(ev)
                if (!st.islandEnabled && isSummoned) {
                    dockBloop()
                }
                mascotView?.visibility = if (shouldHide) android.view.View.GONE else android.view.View.VISIBLE
                mascotView?.applyState(ev)
                if (shouldHide || !isSummoned || !ev.device.isScreenOn) {
                    detachStatusCard()
                } else {
                    syncMascotStatusCard(ev, st.petViewMode)
                }
            }
        }
    }

    fun stop() {
        observeJob?.cancel()
        observeJob = null
        dismissMiniMenu()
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
                repositionStatusCard()
                dismissMiniMenu()
            },
            onGetWindowCenter = {
                val mp = mascotParams
                if (mp == null) 0f to 0f else (mp.x + sizePx * 0.5f) to (mp.y + sizePx * 0.5f)
            },
            onSnapDropToFloor = {
                val mp = mascotParams ?: return@FloatingMascotView
                mp.x = mp.x.coerceIn(0, dm.widthPixels - sizePx)
                mp.y = mp.y.coerceIn((44 * density).toInt(), (dm.heightPixels - sizePx - (24 * density).toInt()).coerceAtLeast(0))
                mascotView?.let { v -> runCatching { wm.updateViewLayout(v, mp) } }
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
            syncMascotStatusCard(hub.eventBus.state.value, hub.repository.store.current.petViewMode)
        }
    }

    fun dockBloop() {
        dismissMiniMenu()
        detachStatusCard()
        detachMascot()
        isSummoned = false
        hub.setSummonedState(false)
    }

    private fun syncMascotStatusCard(ev: IslandState, mode: PetViewMode) {
        val hasLiveStatus = ev.breathing.active || ev.timer.isRunning ||
            ev.media?.isPlaying == true || ev.ambientSound != AmbientSoundMode.OFF ||
            ev.sleepTimer.isRunning || ev.waterDue
        if (!hasLiveStatus) {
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
        val isNormal = hub.repository.store.current.petViewMode == PetViewMode.NORMAL
        val maxW = (if (isNormal) (242 * density).toInt() else (180 * density).toInt())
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
        mascotView?.hasExternalNotifBubble = false
    }

    private fun attachIsland() {
        val cut = hub.repository.store.current.cutout
        val view = IslandCapsuleView(
            context = context,
            hub = hub,
            onRequestWindowResize = { expanded, w, h ->
                val lp = islandParams ?: return@IslandCapsuleView
                val c = hub.repository.store.current.cutout
                val colY = (c.offsetYdp * density).toInt()
                val colX = (c.offsetXdp * density).toInt()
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
            setPadding((6 * density).toInt(), (5 * density).toInt(), (6 * density).toInt(), (5 * density).toInt())
        }
        val isNormal = hub.repository.store.current.petViewMode == PetViewMode.NORMAL
        val rainOn = hub.ambientEngine.currentMode == AmbientSoundMode.RAIN
        val items = listOf(
            "25m" to { hub.timerEngine.start(25, "Focus"); dismissMiniMenu() },
            "SW" to { hub.timerEngine.startStopwatch("Stopwatch"); dismissMiniMenu() },
            (if (rainOn) "Mute" else "Rain") to { hub.ambientEngine.toggle(AmbientSoundMode.RAIN); dismissMiniMenu() },
            (if (isNormal) "Mini" else "Card") to {
                val next = if (isNormal) PetViewMode.COMPACT else PetViewMode.NORMAL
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
                textSize = 10.5f
                typeface = BloopTypefaces.montserratBold(context)
                setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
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
            x = (mp.x - (56 * density).toInt()).coerceAtLeast((10 * density).toInt())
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
