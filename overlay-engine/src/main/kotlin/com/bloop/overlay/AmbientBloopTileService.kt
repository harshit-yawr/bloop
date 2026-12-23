package com.bloop.overlay

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.system.BloopSystemRegistry

/**
 * Quick Settings tile cycling on-device ambient soundscapes: Off → Rain → Brown → Fire → Wind.
 */
class AmbientBloopTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val modes = AmbientSoundMode.entries
        val cur = hub.ambientEngine.currentMode
        val next = modes[(modes.indexOf(cur) + 1) % modes.size]
        hub.ambientEngine.setMode(next)
        syncTile()
    }

    private fun syncTile() {
        val mode = BloopSystemRegistry.current?.ambientEngine?.currentMode ?: AmbientSoundMode.OFF
        qsTile?.apply {
            state = if (mode != AmbientSoundMode.OFF) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (mode == AmbientSoundMode.OFF) "Ambient" else mode.label
            subtitle = if (mode == AmbientSoundMode.OFF) "Tap for Rain" else "Tap for next"
            updateTile()
        }
    }
}
