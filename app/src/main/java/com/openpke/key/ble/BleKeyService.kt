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
import com.openpke.key.R
import com.openpke.key.data.KeyRepository
import com.openpke.key.permissions.PermissionHelper
import com.openpke.key.util.LocaleHelper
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
        const val ACTION_TOGGLE_PAUSE = "com.openpke.key.action.TOGGLE_PAUSE"
        const val ACTION_TOGGLE_MODE = "com.openpke.key.action.TOGGLE_MODE"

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
            val isInstant = settingsInEffect.mode == AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
            val modeText = if (isInstant) "Instant Unlock" else "Battery Saver"
            Log.i(TAG, "RPA Beacon started: $modeText")
            KeyRepository.updateBeaconStatus(isActive = true, statusMessage = modeText)
            val lCtx = LocaleHelper.localizedContext(this@BleKeyService)
            updateNotification(
                title = lCtx.getString(R.string.notif_title_active),
                subtext = lCtx.getString(
                    if (isInstant) R.string.notif_sub_instant else R.string.notif_sub_saver
                )
            )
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
            updateNotification(title = "Digital Key Paused", subtext = reason)
        }
    }

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> {
                    if (KeyRepository.uiState.value.keyEnabled) restartAdvertising()
                }
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    isAdvertising = false
                    KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Bluetooth Off")
                    updateNotification(
                        title = "Digital Key Waiting",
                        subtext = "Turn on Bluetooth to enable hands-free unlock"
                    )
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
                    if (isAdvertising && KeyRepository.uiState.value.keyEnabled) {
                        restartAdvertising()
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAdvertising()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                val nextEnabled = !KeyRepository.uiState.value.keyEnabled
                KeyRepository.setKeyEnabled(nextEnabled)
                OpenPkeGattClient.syncKeyPaused(!nextEnabled)
                val lCtx = LocaleHelper.localizedContext(this)
                if (nextEnabled) {
                    restartAdvertising()
                } else {
                    stopAdvertising()
                    updateNotification(
                        title = lCtx.getString(R.string.notif_title_paused),
                        subtext = lCtx.getString(R.string.notif_sub_paused)
                    )
                }
                return START_STICKY
            }
            ACTION_TOGGLE_MODE -> {
                val nextFast = !KeyRepository.uiState.value.fastModeEnabled
                KeyRepository.setFastMode(nextFast)
                if (!KeyRepository.uiState.value.keyEnabled) {
                    KeyRepository.setKeyEnabled(true)
                    OpenPkeGattClient.syncKeyPaused(false)
                }
                restartAdvertising()
                return START_STICKY
            }
        }

        if (!PermissionHelper.hasCoreBlePermissions(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val lCtx = LocaleHelper.localizedContext(this)
        val notification = buildNotification(
            title = lCtx.getString(R.string.notif_title_active),
            subtext = lCtx.getString(R.string.notif_sub_saver)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (KeyRepository.uiState.value.keyEnabled) {
            restartAdvertising()
        } else {
            stopAdvertising()
            updateNotification(
                title = "Digital Key Paused",
                subtext = "Vehicle will stay locked until resumed"
            )
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun restartAdvertising() {
        stopAdvertising()

        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            KeyRepository.updateBeaconStatus(isActive = false, statusMessage = "Bluetooth Off")
            updateNotification(
                title = "Digital Key Waiting",
                subtext = "Turn on Bluetooth to enable hands-free unlock"
            )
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

    private fun buildNotification(title: String, subtext: String): Notification {
        val state = KeyRepository.uiState.value
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val pauseResumeIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BleKeyService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleModeIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BleKeyService::class.java).apply { action = ACTION_TOGGLE_MODE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val lCtx = LocaleHelper.localizedContext(this)
        val pauseLabel = lCtx.getString(
            if (state.keyEnabled) R.string.notif_action_pause else R.string.notif_action_resume
        )
        val modeLabel = lCtx.getString(
            if (state.fastModeEnabled) R.string.mode_saver_title else R.string.mode_instant_title
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(subtext)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseLabel, pauseResumeIntent)
            .addAction(0, modeLabel, toggleModeIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification(title: String, subtext: String) {
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID,
            buildNotification(title, subtext)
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