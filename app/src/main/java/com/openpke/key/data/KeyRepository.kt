package com.openpke.key.data

import android.content.Context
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
    val beaconStatus: String = "Idle"
)

object KeyRepository {
    private lateinit var prefs: SharedPreferences
    private val _uiState = MutableStateFlow(KeyUiState())
    val uiState: StateFlow<KeyUiState> = _uiState.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("openpke_prefs", Context.MODE_PRIVATE)
        _uiState.value = KeyUiState(
            isPaired = prefs.getBoolean("is_paired", false),
            pairedAddress = prefs.getString("paired_address", null),
            keyEnabled = prefs.getBoolean("key_enabled", true),
            fastModeEnabled = prefs.getBoolean("fast_mode", false)
        )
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
}
