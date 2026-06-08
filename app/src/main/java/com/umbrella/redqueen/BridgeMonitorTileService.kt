package com.umbrella.redqueen

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log

/**
 * BridgeMonitorTileService — Quick Settings tile for toggling the Hermes
 * bridge monitor foreground service directly from the notification shade.
 *
 * The tile is added manually by the user (drag from tile picker).
 * State: ACTIVE when the monitor is running, INACTIVE when stopped.
 */
class BridgeMonitorTileService : TileService() {

    companion object {
        private const val TAG = "RQ-Tile"
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
        Log.d(TAG, "Tile listening — synced state")
    }

    override fun onStopListening() {
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return

        if (BridgeMonitorService.isRunning) {
            // Stop the monitor
            BridgeMonitorService.stop(applicationContext)
            tile.state = Tile.STATE_INACTIVE
            tile.label = "Bridge Off"
            Log.d(TAG, "Tile: stopped monitor")
        } else {
            // Start the monitor
            BridgeMonitorService.start(applicationContext)
            tile.state = Tile.STATE_ACTIVE
            tile.label = "Bridge On"
            Log.d(TAG, "Tile: started monitor")
        }
        tile.updateTile()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        if (BridgeMonitorService.isRunning) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "Bridge On"
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "Bridge Off"
        }
        tile.updateTile()
    }
}
