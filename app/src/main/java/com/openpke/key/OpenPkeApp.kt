package com.openpke.key

import android.app.Application
import com.openpke.key.ble.OpenPkeGattClient
import com.openpke.key.data.KeyRepository
import com.openpke.key.util.LocaleHelper

class OpenPkeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        KeyRepository.init(this)
        LocaleHelper.applySavedLocale(this)
        OpenPkeGattClient.init(this)
    }
}
