package com.bloop.overlay

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.bloop.core.system.BloopSystemRegistry

/**
 * Quick Settings tile for 1-tap Focus Timer control (start 25m / pause / resume) from anywhere.
 */
class FocusBloopTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val timer = hub.eventBus.state.value.timer
        if (timer.isRunning) {
            hub.timerEngine.pauseOrResume()
        } else {
            hub.timerEngine.start(hub.repository.store.current.focus.defaultMinutes.coerceIn(5, 120), "Focus")
        }
        syncTile()
    }

    private fun syncTile() {
        val timer = BloopSystemRegistry.current?.eventBus?.state?.value?.timer
        qsTile?.apply {
            if (timer != null && timer.isRunning) {
                state = if (timer.isPaused) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                label = timer.compactFormatted()
                subtitle = if (timer.isPaused) "Paused · Tap to resume" else "Focusing · Tap to pause"
            } else {
                state = Tile.STATE_INACTIVE
                label = "Focus 25m"
                subtitle = "Start Bloop timer"
            }
            updateTile()
        }
    }
}
