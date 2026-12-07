package com.openpke.key.ble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.openpke.key.data.KeyRepository

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            KeyRepository.init(context)
            if (KeyRepository.uiState.value.isPaired && KeyRepository.uiState.value.keyEnabled) {
                BleKeyService.start(context)
            }
        }
    }
}
