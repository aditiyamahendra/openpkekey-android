package com.openpke.key

import android.app.Application
import com.openpke.key.data.KeyRepository

class OpenPkeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        KeyRepository.init(this)
    }
}
