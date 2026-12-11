package com.openpke.key.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import com.openpke.key.data.KeyRepository
import com.openpke.key.permissions.PermissionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.resume

enum class GattConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED_SYNCING,
    READY
}

data class VehicleTelemetry(
    val connectionState: GattConnectionState = GattConnectionState.DISCONNECTED,
    val isLocked: Boolean? = null,
    val isKeyPaused: Boolean? = null,
    val currentRssi: Int? = null,
    val unlockThreshold: Int = -70,
    val lockThreshold: Int = -85,
    val rePairRequired: Boolean = false
) {
    val isReady: Boolean get() = connectionState == GattConnectionState.READY
}

@SuppressLint("MissingPermission")
object OpenPkeGattClient {
    private const val TAG = "OpenPKE-GATT"

    val SERVICE_UUID: UUID = UUID.fromString("4f504b45-0001-4000-8000-00805f9b34fb")
    val CONTROL_CHAR_UUID: UUID = UUID.fromString("4f504b45-0002-4000-8000-00805f9b34fb")
    val TELEMETRY_CHAR_UUID: UUID = UUID.fromString("4f504b45-0003-4000-8000-00805f9b34fb")
    val CONFIG_CHAR_UUID: UUID = UUID.fromString("4f504b45-0004-4000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_UNLOCK: Byte = 0x01
    const val CMD_LOCK: Byte = 0x02
    const val CMD_TRUNK: Byte = 0x03
    const val CMD_PAUSE_KEY: Byte = 0x10
    const val CMD_RESUME_KEY: Byte = 0x11

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writeMutex = Mutex()

    private val _telemetry = MutableStateFlow(VehicleTelemetry())
    val telemetry: StateFlow<VehicleTelemetry> = _telemetry.asStateFlow()

    private var foregroundDesired = false
    private var pairingActive = false
    private var sessionJob: Job? = null
    private var activeGatt: BluetoothGatt? = null
    private var controlChar: BluetoothGattCharacteristic? = null
    private var telemetryChar: BluetoothGattCharacteristic? = null
    private var configChar: BluetoothGattCharacteristic? = null

    private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null
    private var handshakeCompleted = false
    private var unencryptedFailures = 0

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
    }

    fun setPairingActive(active: Boolean) {
        pairingActive = active
        if (active) {
            closeGattInternal()
        } else if (foregroundDesired) {
            ensureSessionLoop()
        }
    }

    fun clearRePairFlag() {
        unencryptedFailures = 0
        _telemetry.update { it.copy(rePairRequired = false) }
    }

    fun startForegroundSession() {
        if (!::appContext.isInitialized) return
        foregroundDesired = true
        ensureSessionLoop()
    }

    fun stopForegroundSession() {
        foregroundDesired = false
        sessionJob?.cancel()
        sessionJob = null
        closeGattInternal()
    }

    private fun ensureSessionLoop() {
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch {
            while (isActive && foregroundDesired) {
                val ui = KeyRepository.uiState.value
                val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter

                if (!ui.isPaired || pairingActive || adapter == null || !adapter.isEnabled ||
                    !PermissionHelper.hasCoreBlePermissions(appContext)
                ) {
                    if (activeGatt != null) closeGattInternal()
                    delay(1200)
                    continue
                }

                if (activeGatt == null) {
                    connectOnce(adapter)
                }

                delay(1500)
            }
        }
    }

    private suspend fun connectOnce(adapter: BluetoothAdapter) {
        _telemetry.update { it.copy(connectionState = GattConnectionState.SCANNING) }
        val device = withTimeoutOrNull(8_000L) {
            scanForController(adapter)
        } ?: run {
            _telemetry.update { it.copy(connectionState = GattConnectionState.DISCONNECTED) }
            return
        }

        if (!foregroundDesired || pairingActive) {
            _telemetry.update { it.copy(connectionState = GattConnectionState.DISCONNECTED) }
            return
        }

        _telemetry.update { it.copy(connectionState = GattConnectionState.CONNECTING) }
        handshakeCompleted = false

        val gattCallback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    Log.i(TAG, "Connected to ${gatt.device.address}, discovering GATT services")
                    _telemetry.update { it.copy(connectionState = GattConnectionState.CONNECTED_SYNCING) }
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Log.i(TAG, "Disconnected from vehicle (status=$status, handshake=$handshakeCompleted)")
                    pendingWriteDeferred?.complete(false)
                    pendingWriteDeferred = null

                    if (!handshakeCompleted && gatt.device.bondState == BluetoothDevice.BOND_BONDED) {
                        unencryptedFailures++
                        if (unencryptedFailures >= 2) {
                            _telemetry.update { it.copy(rePairRequired = true) }
                        }
                    }

                    if (activeGatt === gatt) {
                        runCatching { gatt.close() }
                        activeGatt = null
                        controlChar = null
                        telemetryChar = null
                        configChar = null
                    }
                    _telemetry.update {
                        it.copy(
                            connectionState = GattConnectionState.DISCONNECTED,
                            isLocked = null,
                            isKeyPaused = null,
                            currentRssi = null
                        )
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    gatt.disconnect()
                    return
                }
                val service = gatt.getService(SERVICE_UUID)
                if (service == null) {
                    Log.w(TAG, "OpenPKE GATT service 0001 not found")
                    gatt.disconnect()
                    return
                }

                controlChar = service.getCharacteristic(CONTROL_CHAR_UUID)
                telemetryChar = service.getCharacteristic(TELEMETRY_CHAR_UUID)
                configChar = service.getCharacteristic(CONFIG_CHAR_UUID)

                val tele = telemetryChar
                val cccd = tele?.getDescriptor(CCCD_UUID)
                if (tele != null && cccd != null) {
                    gatt.setCharacteristicNotification(tele, true)
                    writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    gatt.disconnect()
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (descriptor.uuid != CCCD_UUID) return
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    Log.i(TAG, "Encrypted CCCD telemetry subscription active")
                    handshakeCompleted = true
                    unencryptedFailures = 0
                    _telemetry.update {
                        it.copy(
                            connectionState = GattConnectionState.READY,
                            rePairRequired = false
                        )
                    }
                    telemetryChar?.let { gatt.readCharacteristic(it) }
                } else {
                    Log.w(TAG, "CCCD descriptor write failed with status=$status")
                    if (status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION ||
                        status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION
                    ) {
                        unencryptedFailures++
                        if (unencryptedFailures >= 2) {
                            _telemetry.update { it.copy(rePairRequired = true) }
                        }
                    }
                    gatt.disconnect()
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == TELEMETRY_CHAR_UUID) {
                    @Suppress("DEPRECATION")
                    handleTelemetryPacket(characteristic.value ?: return)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == TELEMETRY_CHAR_UUID) {
                    handleTelemetryPacket(value)
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == TELEMETRY_CHAR_UUID) {
                    @Suppress("DEPRECATION")
                    handleTelemetryPacket(characteristic.value ?: return)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (characteristic.uuid == TELEMETRY_CHAR_UUID) {
                    handleTelemetryPacket(value)
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                pendingWriteDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
                pendingWriteDeferred = null
            }
        }

        activeGatt = device.connectGatt(
            appContext,
            false,
            gattCallback,
            BluetoothDevice.TRANSPORT_LE
        )
    }

    internal data class DecodedTelemetry(
        val locked: Boolean,
        val paused: Boolean,
        val currentRssi: Int?,
        val unlockThreshold: Int,
        val lockThreshold: Int
    )

    internal fun decodeTelemetryBytes(value: ByteArray): DecodedTelemetry? {
        if (value.size < 5) return null
        val locked = (value[0].toInt() and 0xFF) == 1
        val paused = (value[1].toInt() and 0xFF) == 1
        val rawRssi = value[2].toInt()
        return DecodedTelemetry(
            locked = locked,
            paused = paused,
            currentRssi = if (rawRssi == -127) null else rawRssi,
            unlockThreshold = value[3].toInt(),
            lockThreshold = value[4].toInt()
        )
    }

    internal fun clampThresholdPair(unlockRssi: Int, lockRssi: Int): Pair<Int, Int> {
        val clampedUnlock = unlockRssi.coerceIn(-85, -40)
        val clampedLock = lockRssi.coerceIn(-100, (clampedUnlock - 15).coerceAtMost(-55))
        return clampedUnlock to clampedLock
    }

    private fun handleTelemetryPacket(value: ByteArray) {
        val parsed = decodeTelemetryBytes(value) ?: return
        val locked = parsed.locked
        val paused = parsed.paused
        val rawRssi = parsed.currentRssi ?: -127
        val unlockThresh = parsed.unlockThreshold
        val lockThresh = parsed.lockThreshold

        _telemetry.update {
            it.copy(
                connectionState = GattConnectionState.READY,
                isLocked = locked,
                isKeyPaused = paused,
                currentRssi = if (rawRssi == -127) null else rawRssi,
                unlockThreshold = unlockThresh,
                lockThreshold = lockThresh,
                rePairRequired = false
            )
        }

        val shouldEnableLocalKey = !paused
        if (KeyRepository.uiState.value.keyEnabled != shouldEnableLocalKey) {
            KeyRepository.setKeyEnabled(shouldEnableLocalKey)
            if (shouldEnableLocalKey) {
                BleKeyService.start(appContext)
            } else {
                BleKeyService.stop(appContext)
            }
        }
    }

    private suspend fun scanForController(adapter: BluetoothAdapter): BluetoothDevice =
        suspendCancellableCoroutine { cont ->
            val scanner = adapter.bluetoothLeScanner
                ?: throw IllegalStateException("BLE Scanner unavailable")

            val filters = listOf(
                ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE_UUID)).build()
            )
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
                .build()

            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == SERVICE_UUID } == true
                    val name = result.device.name ?: result.scanRecord?.deviceName
                    if (hasService || name == OpenPkePairer.OPERATIONAL_DEVICE_NAME) {
                        runCatching { scanner.stopScan(this) }
                        if (cont.isActive) cont.resume(result.device)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    if (cont.isActive) {
                        cont.cancel(CancellationException("GATT scan failed ($errorCode)"))
                    }
                }
            }

            scanner.startScan(filters, settings, callback)
            cont.invokeOnCancellation { runCatching { scanner.stopScan(callback) } }
        }

    suspend fun sendUnlock(wifiFallbackAvailable: Boolean): Boolean =
        sendControlOrWifiFallback(CMD_UNLOCK, "/api/unlock", wifiFallbackAvailable)

    suspend fun sendLock(wifiFallbackAvailable: Boolean): Boolean =
        sendControlOrWifiFallback(CMD_LOCK, "/api/lock", wifiFallbackAvailable)

    fun syncKeyPaused(paused: Boolean) {
        if (!::appContext.isInitialized || !_telemetry.value.isReady) return
        val cmd = if (paused) CMD_PAUSE_KEY else CMD_RESUME_KEY
        scope.launch {
            writeCharacteristicBytes(controlChar, byteArrayOf(cmd))
        }
    }

    suspend fun writeThresholds(unlockRssi: Int, lockRssi: Int): Boolean {
        val (clampedUnlock, clampedLock) = clampThresholdPair(unlockRssi, lockRssi)
        val payload = byteArrayOf(clampedUnlock.toByte(), clampedLock.toByte())
        val ok = writeCharacteristicBytes(configChar, payload)
        if (ok) {
            _telemetry.update {
                it.copy(unlockThreshold = clampedUnlock, lockThreshold = clampedLock)
            }
        }
        return ok
    }

    private suspend fun sendControlOrWifiFallback(
        cmd: Byte,
        wifiPath: String,
        wifiFallbackAvailable: Boolean
    ): Boolean {
        if (_telemetry.value.isReady) {
            return writeCharacteristicBytes(controlChar, byteArrayOf(cmd))
        }
        if (wifiFallbackAvailable) {
            return kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL("http://192.168.4.1$wifiPath").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 2000
                        readTimeout = 2000
                    }
                    val code = conn.responseCode
                    conn.disconnect()
                    code in 200..299
                }.getOrDefault(false)
            }
        }
        return false
    }

    private suspend fun writeCharacteristicBytes(
        characteristic: BluetoothGattCharacteristic?,
        bytes: ByteArray
    ): Boolean = writeMutex.withLock {
        val gatt = activeGatt ?: return false
        val target = characteristic ?: return false
        val deferred = CompletableDeferred<Boolean>()
        pendingWriteDeferred = deferred

        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                target,
                bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            target.value = bytes
            @Suppress("DEPRECATION")
            target.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(target)
        }

        if (!started) {
            pendingWriteDeferred = null
            return false
        }

        val result = withTimeoutOrNull(3_000L) { deferred.await() } ?: false
        pendingWriteDeferred = null
        return result
    }

    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        bytes: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, bytes)
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = bytes
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun closeGattInternal() {
        pendingWriteDeferred?.complete(false)
        pendingWriteDeferred = null
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null
        controlChar = null
        telemetryChar = null
        configChar = null
        _telemetry.update {
            it.copy(
                connectionState = GattConnectionState.DISCONNECTED,
                isLocked = null,
                isKeyPaused = null,
                currentRssi = null
            )
        }
    }
}
