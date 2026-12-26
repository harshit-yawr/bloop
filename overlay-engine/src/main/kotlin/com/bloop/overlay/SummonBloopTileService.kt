package com.bloop.overlay

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.bloop.core.system.BloopSystemRegistry
import com.bloop.core.system.PermissionHelper

/**
 * Android Quick Settings tile letting the user summon or dock Bloop from anywhere in one tap.
 */
class SummonBloopTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val callback = hub.onSummonToggleRequested
        if (callback != null) {
            callback.invoke()
            syncTile()
        } else if (!PermissionHelper.isAccessibilityEnabled(applicationContext)) {
            hub.repository.store.update { it.copy(islandEnabled = true) }
            OverlayForegroundService.start(applicationContext)
        } else {
            PermissionHelper.openAccessibilitySettings(applicationContext)
        }
    }

    private fun syncTile() {
        val summoned = BloopSystemRegistry.current?.isBloopSummoned?.value == true
        qsTile?.apply {
            state = if (summoned) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "Bloop"
            subtitle = if (summoned) "On screen · Tap to dock" else "Tap to summon"
            updateTile()
        }
    }
}
