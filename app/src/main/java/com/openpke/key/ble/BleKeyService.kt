package com.openpke.key.ble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.openpke.key.MainActivity
import com.openpke.key.data.KeyRepository
import com.openpke.key.permissions.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class BleKeyService : Service() {

    companion object {
        private const val TAG = "OpenPKE"
        const val CHANNEL_ID = "openpke_beacon_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.openpke.key.action.START"
        const val ACTION_STOP = "com.openpke.key.action.STOP"

        fun start(context: Context) {
            if (!PermissionHelper.hasCoreBlePermissions(context)) return
            val intent = Intent(context, BleKeyService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BleKeyService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var isAdvertising = false

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            isAdvertising = true
            val modeText = if (settingsInEffect.mode == AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY) {
                "Fast (~100 ms)"
            } else {
                "Eco (~250 ms)"
            }
            Log.i(TAG, "RPA Beacon started: $modeText")
            KeyRepository.updateBeaconStatus(isActive = true, statusMessage = "Broadcasting • $modeText")
            updateNotification("Digital Key Active • $modeText")
        }

        override fun onStartFailure(errorCode: Int) {
            isAdvertising = false
            val reason = when (errorCode) {
                ADVERTISE_FAILED_ALREADY_STARTED -> "Already started"
                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "No hardware slots"
                ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "BLE advertising unsupported"
                else -> "Error $errorCode"
            }
            Log.e(TAG, "RPA Beacon failed: $reason")
            KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Error: $reason")
            updateNotification("Key Paused • $reason")
        }
    }

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> restartAdvertising()
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    isAdvertising = false
                    KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Bluetooth Off")
                    updateNotification("Key Paused • Turn on Bluetooth")
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        ContextCompat.registerReceiver(
            this,
            btStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )

        serviceScope.launch {
            KeyRepository.uiState
                .map { it.fastModeEnabled }
                .distinctUntilChanged()
                .collect {
                    if (isAdvertising) restartAdvertising()
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopAdvertising()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!PermissionHelper.hasCoreBlePermissions(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Starting OpenPKE Digital Key...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        restartAdvertising()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun restartAdvertising() {
        stopAdvertising()

        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Bluetooth Off")
            updateNotification("Key Paused • Bluetooth is off")
            return
        }

        advertiser = adapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Advertiser Unavailable")
            return
        }

        val fastMode = KeyRepository.uiState.value.fastModeEnabled

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(
                if (fastMode) AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
                else AdvertiseSettings.ADVERTISE_MODE_BALANCED
            )
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()

        val advertiseData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(OpenPkePairer.HEART_RATE_UUID)
            .build()

        advertiser?.startAdvertising(settings, advertiseData, advertiseCallback)
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertising() {
        if (isAdvertising) {
            runCatching { advertiser?.stopAdvertising(advertiseCallback) }
            isAdvertising = false
        }
        KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Paused")
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "OpenPKE Digital Key",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps passive BLE digital key active in the background"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("OpenPKE Key")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification(contentText: String) {
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID,
            buildNotification(contentText)
        )
    }

    override fun onDestroy() {
        stopAdvertising()
        runCatching { unregisterReceiver(btStateReceiver) }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
