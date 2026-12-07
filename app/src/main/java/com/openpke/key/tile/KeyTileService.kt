package com.openpke.key.tile

import android.bluetooth.BluetoothManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.openpke.key.ble.BleKeyService
import com.openpke.key.data.KeyRepository

class KeyTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        KeyRepository.init(this)
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        KeyRepository.init(this)
        val state = KeyRepository.uiState.value
        val btOn = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        if (!btOn || !state.isPaired) {
            syncTileState()
            return
        }

        val nextEnabled = !state.keyEnabled
        KeyRepository.setKeyEnabled(nextEnabled)
        if (nextEnabled) {
            BleKeyService.start(this)
        } else {
            BleKeyService.stop(this)
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val state = KeyRepository.uiState.value
        val btOn = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

        tile.label = "OpenPKE Key"
        when {
            !btOn -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Bluetooth Off"
            }
            !state.isPaired -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Not Paired"
            }
            !state.keyEnabled -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Paused"
            }
            state.fastModeEnabled -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "Instant Unlock"
            }
            else -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "Battery Saver"
            }
        }
        tile.updateTile()
    }
}