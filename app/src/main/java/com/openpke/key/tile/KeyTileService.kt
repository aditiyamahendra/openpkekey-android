package com.openpke.key.tile

import android.bluetooth.BluetoothManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.openpke.key.R
import com.openpke.key.ble.BleKeyService
import com.openpke.key.ble.OpenPkeGattClient
import com.openpke.key.data.KeyRepository
import com.openpke.key.util.LocaleHelper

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
        OpenPkeGattClient.syncKeyPaused(!nextEnabled)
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

        val lCtx = LocaleHelper.localizedContext(this)
        tile.label = lCtx.getString(R.string.app_name)
        when {
            !btOn -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = lCtx.getString(R.string.status_bt_off)
            }
            !state.isPaired -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = lCtx.getString(R.string.tile_not_paired)
            }
            !state.keyEnabled -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = lCtx.getString(R.string.tile_paused)
            }
            state.fastModeEnabled -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = lCtx.getString(R.string.mode_instant_title)
            }
            else -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = lCtx.getString(R.string.mode_saver_title)
            }
        }
        tile.updateTile()
    }
}