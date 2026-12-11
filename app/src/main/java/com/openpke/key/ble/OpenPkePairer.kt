package com.openpke.key.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed interface PairingState {
    data object Idle : PairingState
    data object ClearingStaleBond : PairingState
    data object Scanning : PairingState
    data class Connecting(val address: String) : PairingState
    data class Bonding(val address: String) : PairingState
    data class Success(val address: String) : PairingState
    data class ManualUnpairRequired(val deviceName: String) : PairingState
    data class Error(val reason: String) : PairingState
}

@SuppressLint("MissingPermission")
class OpenPkePairer(
    private val context: Context,
    private val onPairedCallback: suspend (address: String) -> Unit
) {
    companion object {
        private const val TAG = "OpenPKE"
        const val TARGET_DEVICE_NAME = "OpenPKE Tracker"
        const val OPERATIONAL_DEVICE_NAME = "OpenPKE-Keyless"
        val HEART_RATE_UUID: ParcelUuid =
            ParcelUuid.fromString("0000180D-0000-1000-8000-00805F9B34FB")
        private const val SCAN_TIMEOUT_MS = 30_000L
        private const val BOND_TIMEOUT_MS = 14_000L
    }

    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _state = MutableStateFlow<PairingState>(PairingState.Idle)
    val state: StateFlow<PairingState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null
    private var activeGatt: BluetoothGatt? = null

    fun startPairing() {
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            _state.value = PairingState.Error("Bluetooth is turned off.")
            return
        }

        activeJob?.cancel()
        OpenPkeGattClient.setPairingActive(true)
        activeJob = scope.launch {
            try {
                val cachedBond = btAdapter.bondedDevices.firstOrNull {
                    it.name == TARGET_DEVICE_NAME || it.name == OPERATIONAL_DEVICE_NAME
                }
                if (cachedBond != null) {
                    Log.i(TAG, "Evicting stale Android bond for ${cachedBond.address}")
                    _state.value = PairingState.ClearingStaleBond
                    if (!clearStaleBond(cachedBond)) {
                        _state.value = PairingState.ManualUnpairRequired(TARGET_DEVICE_NAME)
                        return@launch
                    }
                }

                _state.value = PairingState.Scanning
                val targetDevice = withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                    scanForTracker(btAdapter)
                } ?: run {
                    _state.value = PairingState.Error("OpenPKE Tracker not found within 30s.")
                    return@launch
                }

                if (targetDevice.bondState == BluetoothDevice.BOND_BONDED) {
                    _state.value = PairingState.ClearingStaleBond
                    if (!clearStaleBond(targetDevice)) {
                        _state.value = PairingState.ManualUnpairRequired(TARGET_DEVICE_NAME)
                        return@launch
                    }
                }

                _state.value = PairingState.Connecting(targetDevice.address)
                val bonded = withTimeoutOrNull(BOND_TIMEOUT_MS) {
                    connectAndBond(targetDevice)
                } ?: false

                if (bonded) {
                    delay(400) // Allow ESP32-C3 NVS flash commit before closing ACL link
                    closeGatt()
                    OpenPkeGattClient.clearRePairFlag()
                    OpenPkeGattClient.setPairingActive(false)
                    onPairedCallback(targetDevice.address)
                    _state.value = PairingState.Success(targetDevice.address)
                    Log.i(TAG, "IRK pairing complete with ${targetDevice.address}")
                } else {
                    closeGatt()
                    _state.value = PairingState.Error("SMP bonding timed out or rejected.")
                }
            } catch (_: CancellationException) {
                closeGatt()
                OpenPkeGattClient.setPairingActive(false)
                _state.value = PairingState.Idle
            } catch (e: Exception) {
                closeGatt()
                OpenPkeGattClient.setPairingActive(false)
                Log.e(TAG, "Pairing error", e)
                _state.value = PairingState.Error(e.message ?: "Unexpected BLE error")
            }
        }
    }

    fun cancel() {
        activeJob?.cancel()
        closeGatt()
        OpenPkeGattClient.setPairingActive(false)
        _state.value = PairingState.Idle
    }

    private suspend fun clearStaleBond(device: BluetoothDevice): Boolean =
        withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { cont ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                        val changed = intent.getParcelableExtraCompat<BluetoothDevice>(
                            BluetoothDevice.EXTRA_DEVICE
                        )
                        if (changed?.address != device.address) return
                        val state = intent.getIntExtra(
                            BluetoothDevice.EXTRA_BOND_STATE,
                            BluetoothDevice.ERROR
                        )
                        if (state == BluetoothDevice.BOND_NONE) {
                            runCatching { context.unregisterReceiver(this) }
                            if (cont.isActive) cont.resume(true)
                        }
                    }
                }

                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                    ContextCompat.RECEIVER_EXPORTED
                )
                cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }

                val invoked = try {
                    device.javaClass.getMethod("removeBond").invoke(device) as? Boolean ?: false
                } catch (_: Exception) {
                    false
                }

                if (!invoked) {
                    runCatching { context.unregisterReceiver(receiver) }
                    if (cont.isActive) cont.resume(false)
                }
            }
        } ?: false

    private suspend fun scanForTracker(btAdapter: BluetoothAdapter): BluetoothDevice =
        suspendCancellableCoroutine { cont ->
            val scanner = btAdapter.bluetoothLeScanner
                ?: throw IllegalStateException("BLE Scanner unavailable")

            val filters = listOf(
                ScanFilter.Builder().setDeviceName(TARGET_DEVICE_NAME).build(),
                ScanFilter.Builder().setServiceUuid(HEART_RATE_UUID).build()
            )
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()

            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val name = result.device.name ?: result.scanRecord?.deviceName
                    val hasUuid = result.scanRecord?.serviceUuids?.contains(HEART_RATE_UUID) == true
                    if (name == TARGET_DEVICE_NAME || hasUuid) {
                        Log.i(TAG, "Found OpenPKE Tracker at ${result.device.address}")
                        scanner.stopScan(this)
                        if (cont.isActive) cont.resume(result.device)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    if (cont.isActive) {
                        cont.cancel(CancellationException("Scan failed ($errorCode)"))
                    }
                }
            }

            scanner.startScan(filters, settings, callback)
            cont.invokeOnCancellation { runCatching { scanner.stopScan(callback) } }
        }

    private suspend fun connectAndBond(device: BluetoothDevice): Boolean =
        suspendCancellableCoroutine { cont ->
            val bondReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                    val changed = intent.getParcelableExtraCompat<BluetoothDevice>(
                        BluetoothDevice.EXTRA_DEVICE
                    )
                    if (changed?.address != device.address) return

                    when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                        BluetoothDevice.BOND_BONDING -> {
                            _state.value = PairingState.Bonding(device.address)
                        }
                        BluetoothDevice.BOND_BONDED -> {
                            runCatching { context.unregisterReceiver(this) }
                            if (cont.isActive) cont.resume(true)
                        }
                        BluetoothDevice.BOND_NONE -> {
                            val prev = intent.getIntExtra(
                                BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
                                BluetoothDevice.ERROR
                            )
                            if (prev == BluetoothDevice.BOND_BONDING) {
                                runCatching { context.unregisterReceiver(this) }
                                if (cont.isActive) cont.resume(false)
                            }
                        }
                    }
                }
            }

            ContextCompat.registerReceiver(
                context,
                bondReceiver,
                IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(bondReceiver) } }

            val gattCallback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                        Log.i(TAG, "GATT connected; initiating SMP Just Works bond")
                        if (device.bondState == BluetoothDevice.BOND_NONE) {
                            device.createBond()
                        }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        if (device.bondState != BluetoothDevice.BOND_BONDED && cont.isActive) {
                            runCatching { context.unregisterReceiver(bondReceiver) }
                            cont.resume(false)
                        }
                    }
                }
            }

            activeGatt = device.connectGatt(
                context,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE
            )
        }

    private fun closeGatt() {
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null
    }
}

inline fun <reified T> Intent.getParcelableExtraCompat(key: String): T? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(key, T::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(key) as? T
    }
