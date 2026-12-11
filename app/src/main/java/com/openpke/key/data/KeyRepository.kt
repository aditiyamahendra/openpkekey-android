package com.openpke.key.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import com.openpke.key.ble.BleKeyService
import com.openpke.key.ble.OpenPkeGattClient
import com.openpke.key.ble.OpenPkePairer
import com.openpke.key.permissions.PermissionHelper
import com.openpke.key.util.LocaleHelper
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class KeyUiState(
    val isPaired: Boolean = false,
    val pairedAddress: String? = null,
    val keyEnabled: Boolean = true,
    val fastModeEnabled: Boolean = false,
    val isBeaconActive: Boolean = false,
    val beaconStatus: String = "Idle",
    val appLanguage: String = "en"
)

object KeyRepository {
    private lateinit var prefs: SharedPreferences
    private val _uiState = MutableStateFlow(KeyUiState())
    val uiState: StateFlow<KeyUiState> = _uiState.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val appContext = context.applicationContext
        prefs = appContext.getSharedPreferences("openpke_prefs", Context.MODE_PRIVATE)
        _uiState.value = KeyUiState(
            isPaired = prefs.getBoolean("is_paired", false),
            pairedAddress = prefs.getString("paired_address", null),
            keyEnabled = prefs.getBoolean("key_enabled", true),
            fastModeEnabled = prefs.getBoolean("fast_mode", false),
            appLanguage = prefs.getString("app_lang", "en") ?: "en"
        )
        syncFromSystemBonds(appContext)
    }

    @SuppressLint("MissingPermission")
    fun syncFromSystemBonds(context: Context) {
        if (!::prefs.isInitialized || _uiState.value.isPaired) return
        if (!PermissionHelper.hasCoreBlePermissions(context)) return

        val existingBond = runCatching {
            context.getSystemService(BluetoothManager::class.java)
                ?.adapter
                ?.bondedDevices
                ?.firstOrNull {
                    it.name == OpenPkePairer.TARGET_DEVICE_NAME ||
                        it.name == OpenPkePairer.OPERATIONAL_DEVICE_NAME
                }
        }.getOrNull() ?: return

        markPaired(existingBond.address)
    }

    fun markPaired(address: String) {
        prefs.edit()
            .putBoolean("is_paired", true)
            .putString("paired_address", address)
            .putBoolean("key_enabled", true)
            .apply()
        _uiState.update {
            it.copy(isPaired = true, pairedAddress = address, keyEnabled = true)
        }
    }

    fun setKeyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("key_enabled", enabled).apply()
        _uiState.update { it.copy(keyEnabled = enabled) }
    }

    fun setFastMode(enabled: Boolean) {
        prefs.edit().putBoolean("fast_mode", enabled).apply()
        _uiState.update { it.copy(fastModeEnabled = enabled) }
    }

    fun updateBeaconStatus(isActive: Boolean, statusMessage: String) {
        _uiState.update { it.copy(isBeaconActive = isActive, beaconStatus = statusMessage) }
    }

    fun setAppLanguage(context: Context, lang: String) {
        val normalized = if (lang == "in") "in" else "en"
        _uiState.update { it.copy(appLanguage = normalized) }
        LocaleHelper.setLocale(context, normalized)
    }

    fun unpair(context: Context) {
        BleKeyService.stop(context)
        OpenPkeGattClient.stopForegroundSession()
        OpenPkeGattClient.clearRePairFlag()
        prefs.edit()
            .putBoolean("is_paired", false)
            .remove("paired_address")
            .apply()
        _uiState.update {
            it.copy(isPaired = false, pairedAddress = null, isBeaconActive = false, beaconStatus = "Idle")
        }
    }
}
