package com.openpke.key.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openpke.key.ble.BleKeyService
import com.openpke.key.ble.OpenPkePairer
import com.openpke.key.ble.PairingState
import com.openpke.key.data.KeyRepository
import com.openpke.key.permissions.PermissionHelper

private val BgBlack = Color(0xFF000000)
private val CardSurface = Color(0xFF161618)
private val CardBorder = Color(0xFF2C2C2E)
private val AccentBlue = Color(0xFF0A84FF)
private val ActiveGreen = Color(0xFF30D158)
private val WarnAmber = Color(0xFFFF9F0A)
private val AlertRed = Color(0xFFFF453A)
private val TextSecondary = Color(0xFF8E8E93)

@Composable
fun OpenPkeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = BgBlack,
            surface = CardSurface,
            primary = AccentBlue,
            onPrimary = Color.White,
            onBackground = Color.White,
            onSurface = Color.White
        ),
        content = content
    )
}

@Composable
fun KeyDashboardScreen() {
    val context = LocalContext.current
    val uiState by KeyRepository.uiState.collectAsState()

    var hasPermissions by remember {
        mutableStateOf(PermissionHelper.hasCoreBlePermissions(context))
    }
    var batteryExempt by remember {
        mutableStateOf(PermissionHelper.isBatteryOptimizationIgnored(context))
    }

    val pairer = remember {
        OpenPkePairer(context) { pairedAddress ->
            KeyRepository.markPaired(pairedAddress)
            BleKeyService.start(context)
        }
    }
    val pairingState by pairer.state.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermissions = PermissionHelper.hasCoreBlePermissions(context)
        if (hasPermissions && uiState.isPaired && uiState.keyEnabled) {
            BleKeyService.start(context)
        }
    }

    val batteryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        batteryExempt = PermissionHelper.isBatteryOptimizationIgnored(context)
    }

    LaunchedEffect(hasPermissions, uiState.isPaired, uiState.keyEnabled) {
        if (hasPermissions && uiState.isPaired && uiState.keyEnabled) {
            BleKeyService.start(context)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgBlack)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "OpenPKE Key",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Passive BLE RPA Transmitter",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }
            StatusPill(isActive = uiState.isBeaconActive)
        }

        if (!hasPermissions) {
            GlassCard(borderColor = AlertRed.copy(alpha = 0.6f)) {
                Text(
                    "Bluetooth Permissions Required",
                    fontWeight = FontWeight.SemiBold,
                    color = AlertRed
                )
                Text(
                    "Allow Nearby Devices so OpenPKE can pair and broadcast in the background.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Button(
                    onClick = { permissionLauncher.launch(PermissionHelper.allRequestedPermissions()) },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRed),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Grant Bluetooth Access", color = Color.White)
                }
            }
        }

        if (!batteryExempt) {
            GlassCard(borderColor = WarnAmber.copy(alpha = 0.5f)) {
                Text(
                    "Prevent Doze Suspension",
                    fontWeight = FontWeight.SemiBold,
                    color = WarnAmber
                )
                Text(
                    "Set battery usage to Unrestricted so screen-off Doze never pauses your key.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                OutlinedButton(
                    onClick = { batteryLauncher.launch(PermissionHelper.createBatteryExemptionIntent(context)) },
                    border = BorderStroke(1.dp, WarnAmber),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Allow Unrestricted Battery", color = WarnAmber)
                }
            }
        }

        // Digital Key Master Control Card
        GlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (uiState.isPaired) "Digital Key" else "No Vehicle Paired",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = uiState.beaconStatus,
                        fontSize = 13.sp,
                        color = if (uiState.isBeaconActive) ActiveGreen else TextSecondary
                    )
                }
                Switch(
                    checked = uiState.keyEnabled,
                    enabled = uiState.isPaired && hasPermissions,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ActiveGreen
                    ),
                    onCheckedChange = { enabled ->
                        KeyRepository.setKeyEnabled(enabled)
                        if (enabled) BleKeyService.start(context) else BleKeyService.stop(context)
                    }
                )
            }

            HorizontalDivider(color = CardBorder)

            Text(
                text = "BEACON CADENCE (HIGH TX POWER)",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CadenceOption(
                    title = "Eco (~250 ms)",
                    subtitle = "Matches 120 ms scan",
                    selected = !uiState.fastModeEnabled,
                    modifier = Modifier.weight(1f),
                    onClick = { KeyRepository.setFastMode(false) }
                )
                CadenceOption(
                    title = "Fast (~100 ms)",
                    subtitle = "Instant walk-up",
                    selected = uiState.fastModeEnabled,
                    modifier = Modifier.weight(1f),
                    onClick = { KeyRepository.setFastMode(true) }
                )
            }
        }

        // One-Tap IRK Pairing Card
        GlassCard {
            Text(
                text = "One-Tap IRK Pairing",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )

            val pairingText = when (val s = pairingState) {
                PairingState.Idle -> if (uiState.isPaired) {
                    "IRK stored. Re-pair only if you wiped keys on the ESP32-C3."
                } else {
                    "Put OpenPKE into pairing mode, then tap Pair Vehicle below."
                }
                PairingState.ClearingStaleBond -> "Clearing cached Android bond..."
                PairingState.Scanning -> "Scanning for OpenPKE Tracker (30s)..."
                is PairingState.Connecting -> "Connecting to ${s.address}..."
                is PairingState.Bonding -> "Exchanging 16-byte IRK via SMP..."
                is PairingState.Success -> "IRK exchanged and saved (${s.address})"
                is PairingState.ManualUnpairRequired ->
                    "Forget '${s.deviceName}' in Android Bluetooth Settings, then retry."
                is PairingState.Error -> s.reason
            }

            Text(
                text = pairingText,
                fontSize = 13.sp,
                color = when (pairingState) {
                    is PairingState.Success -> ActiveGreen
                    is PairingState.Error, is PairingState.ManualUnpairRequired -> AlertRed
                    else -> TextSecondary
                }
            )

            val busy = pairingState is PairingState.Scanning ||
                pairingState is PairingState.Connecting ||
                pairingState is PairingState.Bonding

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    enabled = hasPermissions && !busy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    onClick = {
                        BleKeyService.stop(context)
                        pairer.startPairing()
                    }
                ) {
                    Text(
                        text = if (uiState.isPaired) "Re-Pair Vehicle" else "Pair Vehicle",
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                if (busy) {
                    OutlinedButton(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CardBorder),
                        onClick = { pairer.cancel() }
                    ) {
                        Text("Cancel", color = Color.White)
                    }
                }

                if (pairingState is PairingState.ManualUnpairRequired) {
                    OutlinedButton(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarnAmber),
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                        }
                    ) {
                        Text("Bluetooth Settings", color = WarnAmber)
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassCard(
    borderColor: Color = CardBorder,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun StatusPill(isActive: Boolean) {
    val dotColor = if (isActive) ActiveGreen else TextSecondary
    Surface(
        shape = CircleShape,
        color = dotColor.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = if (isActive) "ACTIVE" else "STANDBY",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = dotColor
            )
        }
    }
}

@Composable
private fun CadenceOption(
    title: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) AccentBlue.copy(alpha = 0.18f) else BgBlack.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, if (selected) AccentBlue else CardBorder),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else TextSecondary
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
    }
}
