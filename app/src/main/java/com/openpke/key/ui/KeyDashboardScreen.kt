package com.openpke.key.ui

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.openpke.key.R
import com.openpke.key.ble.BleKeyService
import com.openpke.key.ble.OpenPkeGattClient
import com.openpke.key.ble.OpenPkePairer
import com.openpke.key.ble.PairingState
import com.openpke.key.data.KeyRepository
import com.openpke.key.permissions.PermissionHelper
import kotlinx.coroutines.delay

private val ObsidianBg = Color(0xFF0B0E14)
private val CockpitSurface = Color(0xFF141923)
private val CockpitBorder = Color(0xFF1E293B)
private val SheetSurface = Color(0xFF121722)
private val SlateCard = Color(0xFF0F141D)
private val EcoEmerald = Color(0xFF10B981)
private val FastSky = Color(0xFF38BDF8)
private val PausedAmber = Color(0xFFF59E0B)
private val FaultRed = Color(0xFFEF4444)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)

private enum class HeroVisualState {
    SAVER,
    INSTANT,
    PAUSED,
    BT_OFF,
    UNPAIRED
}

@Composable
fun OpenPkeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = ObsidianBg,
            surface = CockpitSurface,
            primary = EcoEmerald,
            onPrimary = ObsidianBg,
            onBackground = TextPrimary,
            onSurface = TextPrimary
        ),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyDashboardScreen() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by KeyRepository.uiState.collectAsState()

    var hasPermissions by remember {
        mutableStateOf(PermissionHelper.hasCoreBlePermissions(context))
    }
    var batteryExempt by remember {
        mutableStateOf(PermissionHelper.isBatteryOptimizationIgnored(context))
    }
    var bluetoothOn by remember {
        mutableStateOf(isBluetoothEnabled(context))
    }
    var showPairSheet by remember { mutableStateOf(false) }
    var showRangeSheet by remember { mutableStateOf(false) }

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

    // Re-check permissions & battery exemption on resume (no active GATT on dashboard)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermissions = PermissionHelper.hasCoreBlePermissions(context)
                batteryExempt = PermissionHelper.isBatteryOptimizationIgnored(context)
                bluetoothOn = isBluetoothEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Live Bluetooth adapter state listener
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    bluetoothOn = (state == BluetoothAdapter.STATE_ON)
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    LaunchedEffect(hasPermissions, uiState.isPaired, uiState.keyEnabled) {
        if (hasPermissions && !uiState.isPaired) {
            KeyRepository.syncFromSystemBonds(context)
        }
        if (hasPermissions && uiState.isPaired && uiState.keyEnabled) {
            BleKeyService.start(context)
        }
    }

    // Auto-close sheet shortly after pairing completes
    LaunchedEffect(pairingState) {
        if (pairingState is PairingState.Success) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(850)
            showPairSheet = false
            Toast.makeText(context, context.getString(R.string.toast_key_paired), Toast.LENGTH_SHORT).show()
        }
    }

    val needsAttention = !hasPermissions || !batteryExempt
    val effectiveState = when {
        !bluetoothOn -> HeroVisualState.BT_OFF
        !uiState.isPaired -> HeroVisualState.UNPAIRED
        !uiState.keyEnabled -> HeroVisualState.PAUSED
        uiState.fastModeEnabled -> HeroVisualState.INSTANT
        else -> HeroVisualState.SAVER
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Top Header ("OpenPKE Key" + EN/ID Toggle + Status Pill)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.app_name),
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
                color = TextPrimary
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LanguagePillToggle(
                    selectedLang = uiState.appLanguage,
                    onSelectLang = { lang ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        KeyRepository.setAppLanguage(context, lang)
                    }
                )

                HeaderStatusPill(
                    state = effectiveState,
                    needsAttention = needsAttention
                )
            }
        }

        // 2. Hero Key Card — purely passive key status and kill-switch
        HeroKeyStage(
            state = effectiveState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            onMasterTap = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                when (effectiveState) {
                    HeroVisualState.BT_OFF -> {
                        context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    }
                    HeroVisualState.UNPAIRED -> {
                        showPairSheet = true
                    }
                    HeroVisualState.PAUSED -> {
                        KeyRepository.setKeyEnabled(true)
                        BleKeyService.start(context)
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_key_active),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    HeroVisualState.SAVER, HeroVisualState.INSTANT -> {
                        KeyRepository.setKeyEnabled(false)
                        BleKeyService.stop(context)
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_key_paused),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onTurnOnBluetooth = {
                context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
        )

        // 3. Cadence Selector ("Battery Saver" / "Instant Unlock")
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CockpitSurface,
            border = BorderStroke(1.dp, CockpitBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ResponseModeCard(
                    title = stringResource(R.string.mode_saver_title),
                    subtitle = stringResource(R.string.mode_saver_sub),
                    selected = !uiState.fastModeEnabled,
                    accentColor = EcoEmerald,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        KeyRepository.setFastMode(false)
                        if (uiState.isPaired && !uiState.keyEnabled) {
                            KeyRepository.setKeyEnabled(true)
                            BleKeyService.start(context)
                        }
                    }
                )
                ResponseModeCard(
                    title = stringResource(R.string.mode_instant_title),
                    subtitle = stringResource(R.string.mode_instant_sub),
                    selected = uiState.fastModeEnabled,
                    accentColor = FastSky,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        KeyRepository.setFastMode(true)
                        if (uiState.isPaired && !uiState.keyEnabled) {
                            KeyRepository.setKeyEnabled(true)
                            BleKeyService.start(context)
                        }
                    }
                )
            }
        }

        // 4. Pre-Flight Permission Banner
        PreflightHealthBanner(
            hasPermissions = hasPermissions,
            batteryExempt = batteryExempt,
            onFixPermissions = {
                permissionLauncher.launch(PermissionHelper.allRequestedPermissions())
            },
            onFixBattery = {
                batteryLauncher.launch(PermissionHelper.createBatteryExemptionIntent(context))
            }
        )

        // 5. Bottom Action Row — Range, Pair Key, Wi-Fi
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DockActionButton(
                label = stringResource(R.string.dock_range),
                icon = Icons.Rounded.Tune,
                iconTint = EcoEmerald,
                modifier = Modifier.weight(1f),
                onClick = { showRangeSheet = true }
            )

            DockActionButton(
                label = stringResource(R.string.dock_pair),
                icon = Icons.Rounded.Key,
                iconTint = EcoEmerald,
                modifier = Modifier.weight(1f),
                onClick = { showPairSheet = true }
            )

            DockActionButton(
                label = stringResource(R.string.dock_wifi),
                icon = Icons.Rounded.Wifi,
                iconTint = FastSky,
                modifier = Modifier.weight(1f),
                onClick = { openVehicleWifiOrSettings(context) }
            )
        }
    }

    // MODAL BOTTOM SHEET: PAIR VEHICLE KEY
    if (showPairSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                pairer.cancel()
                showPairSheet = false
            },
            sheetState = sheetState,
            containerColor = SheetSurface,
            contentColor = TextPrimary,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 8.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF334155))
                )
            }
        ) {
            PairVehicleSheetContent(
                pairingState = pairingState,
                hasPermissions = hasPermissions,
                bluetoothOn = bluetoothOn,
                onStartPairing = {
                    if (!hasPermissions) {
                        permissionLauncher.launch(PermissionHelper.allRequestedPermissions())
                    } else {
                        BleKeyService.stop(context)
                        pairer.startPairing()
                    }
                },
                onOpenBluetoothSettings = {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                },
                onClose = {
                    pairer.cancel()
                    showPairSheet = false
                }
            )
        }
    }

    // MODAL BOTTOM SHEET: PROXIMITY SENSITIVITY (GATT connects only while this sheet is open)
    if (showRangeSheet) {
        val telemetry by OpenPkeGattClient.telemetry.collectAsState()
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showRangeSheet = false },
            sheetState = sheetState,
            containerColor = SheetSurface,
            contentColor = TextPrimary,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 8.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF334155))
                )
            }
        ) {
            ProximitySensitivitySheetContent(
                telemetry = telemetry,
                onClose = { showRangeSheet = false }
            )
        }
    }
}

@Composable
private fun LanguagePillToggle(
    selectedLang: String,
    onSelectLang: (String) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = CockpitSurface,
        border = BorderStroke(1.dp, CockpitBorder)
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("en" to "EN", "in" to "ID").forEach { (code, label) ->
                val active = selectedLang == code
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) EcoEmerald.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { if (!active) onSelectLang(code) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) EcoEmerald else TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderStatusPill(
    state: HeroVisualState,
    needsAttention: Boolean
) {
    val (bg, border, text, label) = when {
        state == HeroVisualState.BT_OFF -> Quadruple(
            FaultRed.copy(alpha = 0.14f),
            FaultRed.copy(alpha = 0.38f),
            FaultRed,
            stringResource(R.string.status_bt_off)
        )
        state == HeroVisualState.PAUSED -> Quadruple(
            PausedAmber.copy(alpha = 0.14f),
            PausedAmber.copy(alpha = 0.35f),
            PausedAmber,
            stringResource(R.string.status_paused)
        )
        state == HeroVisualState.UNPAIRED -> Quadruple(
            PausedAmber.copy(alpha = 0.14f),
            PausedAmber.copy(alpha = 0.35f),
            PausedAmber,
            stringResource(R.string.status_setup_needed)
        )
        needsAttention -> Quadruple(
            PausedAmber.copy(alpha = 0.14f),
            PausedAmber.copy(alpha = 0.35f),
            PausedAmber,
            stringResource(R.string.status_attention)
        )
        state == HeroVisualState.INSTANT -> Quadruple(
            FastSky.copy(alpha = 0.14f),
            FastSky.copy(alpha = 0.35f),
            FastSky,
            stringResource(R.string.status_paired_ready)
        )
        else -> Quadruple(
            EcoEmerald.copy(alpha = 0.14f),
            EcoEmerald.copy(alpha = 0.35f),
            EcoEmerald,
            stringResource(R.string.status_paired_ready)
        )
    }

    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.dp, border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(text)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = text
            )
        }
    }
}

@Composable
private fun HeroKeyStage(
    state: HeroVisualState,
    modifier: Modifier = Modifier,
    onMasterTap: () -> Unit,
    onTurnOnBluetooth: () -> Unit
) {
    val isPulsing = state == HeroVisualState.SAVER || state == HeroVisualState.INSTANT
    val pulseDuration = if (state == HeroVisualState.INSTANT) 1150 else 2600

    val infiniteTransition = rememberInfiniteTransition(label = "radar")
    val ring1Progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = pulseDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1"
    )
    val ring2Progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = pulseDuration,
                delayMillis = pulseDuration / 2,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2"
    )

    val (accent, buttonTop, buttonBottom, title, subtitle) = when (state) {
        HeroVisualState.SAVER -> Quintuple(
            EcoEmerald,
            Color(0xFF1B2332),
            Color(0xFF10151F),
            stringResource(R.string.hero_saver_title),
            stringResource(R.string.hero_saver_sub)
        )
        HeroVisualState.INSTANT -> Quintuple(
            FastSky,
            Color(0xFF1B2332),
            Color(0xFF10151F),
            stringResource(R.string.hero_instant_title),
            stringResource(R.string.hero_instant_sub)
        )
        HeroVisualState.PAUSED -> Quintuple(
            PausedAmber,
            Color(0xFF231E15),
            Color(0xFF14110C),
            stringResource(R.string.hero_paused_title),
            stringResource(R.string.hero_paused_sub)
        )
        HeroVisualState.UNPAIRED -> Quintuple(
            PausedAmber,
            Color(0xFF231E15),
            Color(0xFF14110C),
            stringResource(R.string.hero_unpaired_title),
            stringResource(R.string.hero_unpaired_sub)
        )
        HeroVisualState.BT_OFF -> Quintuple(
            FaultRed,
            Color(0xFF261418),
            Color(0xFF150B0D),
            stringResource(R.string.hero_bt_off_title),
            stringResource(R.string.hero_bt_off_sub)
        )
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val buttonScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = tween(140),
        label = "btnScale"
    )

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = CockpitSurface,
        border = BorderStroke(1.dp, CockpitBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(164.dp),
                contentAlignment = Alignment.Center
            ) {
                // Static outer guide ring
                Box(
                    modifier = Modifier
                        .size(158.dp)
                        .clip(CircleShape)
                        .border(1.dp, accent.copy(alpha = 0.28f), CircleShape)
                )

                // Animated radar pulse rings when active
                if (isPulsing) {
                    RadarWaveRing(progress = ring1Progress, color = accent, fillAlpha = 0.12f)
                    RadarWaveRing(progress = ring2Progress, color = accent, fillAlpha = 0.04f)
                }

                // Master Key Kill-Switch Button
                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .scale(buttonScale)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.verticalGradient(listOf(buttonTop, buttonBottom))
                        )
                        .border(2.dp, accent.copy(alpha = 0.85f), CircleShape)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onMasterTap
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val iconVector = when (state) {
                        HeroVisualState.BT_OFF -> Icons.Rounded.BluetoothDisabled
                        HeroVisualState.PAUSED, HeroVisualState.UNPAIRED -> Icons.Rounded.KeyOff
                        HeroVisualState.SAVER, HeroVisualState.INSTANT -> Icons.Rounded.Key
                    }
                    Icon(
                        imageVector = iconVector,
                        contentDescription = title,
                        tint = accent,
                        modifier = Modifier.size(42.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextMuted,
                textAlign = TextAlign.Center
            )

            AnimatedVisibility(visible = state == HeroVisualState.BT_OFF) {
                Button(
                    onClick = onTurnOnBluetooth,
                    colors = ButtonDefaults.buttonColors(containerColor = FaultRed),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.btn_turn_on_bt),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun RadarWaveRing(
    progress: Float,
    color: Color,
    fillAlpha: Float
) {
    val scale = 0.78f + (1.02f * progress)
    val alpha = (1f - progress) * 0.75f
    Box(
        modifier = Modifier
            .size(112.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .clip(CircleShape)
            .background(color.copy(alpha = fillAlpha))
            .border(1.5.dp, color.copy(alpha = 0.7f), CircleShape)
    )
}

@Composable
private fun ResponseModeCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bgColor = if (selected) accentColor.copy(alpha = 0.13f) else SlateCard
    val borderColor = if (selected) accentColor.copy(alpha = 0.65f) else CockpitBorder

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) TextPrimary else Color(0xFFCBD5E1)
                )
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(if (selected) ObsidianBg else Color.Transparent)
                        .border(
                            width = if (selected) 4.dp else 1.5.dp,
                            color = if (selected) accentColor else Color(0xFF475569),
                            shape = CircleShape
                        )
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun PreflightHealthBanner(
    hasPermissions: Boolean,
    batteryExempt: Boolean,
    onFixPermissions: () -> Unit,
    onFixBattery: () -> Unit
) {
    val healthy = hasPermissions && batteryExempt

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (healthy) EcoEmerald.copy(alpha = 0.09f) else PausedAmber.copy(alpha = 0.13f),
        border = BorderStroke(
            1.dp,
            if (healthy) EcoEmerald.copy(alpha = 0.28f) else PausedAmber.copy(alpha = 0.38f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (healthy) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(EcoEmerald.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = EcoEmerald,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.preflight_healthy),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF6EE7B7)
                )
            }
        } else {
            val alertMessage = stringResource(
                if (!hasPermissions) R.string.preflight_perm_needed
                else R.string.preflight_battery_needed
            )

            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PausedAmber.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = PausedAmber,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = alertMessage,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFFDE68A),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = if (!hasPermissions) onFixPermissions else onFixBattery,
                    colors = ButtonDefaults.buttonColors(containerColor = PausedAmber),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.btn_fix_now),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = ObsidianBg
                    )
                }
            }
        }
    }
}

@Composable
private fun DockActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CockpitSurface,
        border = BorderStroke(1.dp, CockpitBorder),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun PairVehicleSheetContent(
    pairingState: PairingState,
    hasPermissions: Boolean,
    bluetoothOn: Boolean,
    onStartPairing: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onClose: () -> Unit
) {
    var secondsLeft by remember { mutableIntStateOf(30) }
    val isScanning = pairingState is PairingState.Scanning
    val isBusy = pairingState is PairingState.ClearingStaleBond ||
        pairingState is PairingState.Scanning ||
        pairingState is PairingState.Connecting ||
        pairingState is PairingState.Bonding

    LaunchedEffect(isScanning) {
        if (isScanning) {
            secondsLeft = 30
            while (secondsLeft > 0) {
                delay(1000)
                secondsLeft--
            }
        } else if (pairingState is PairingState.Idle) {
            secondsLeft = 30
        }
    }

    val (progress, statusLabel, activeStepIndex) = when (pairingState) {
        PairingState.Idle -> Triple(0f, stringResource(R.string.pair_ready), 0)
        PairingState.ClearingStaleBond -> Triple(0.28f, stringResource(R.string.pair_clearing), 1)
        PairingState.Scanning -> Triple(0.52f, stringResource(R.string.pair_scanning), 2)
        is PairingState.Connecting, is PairingState.Bonding ->
            Triple(0.82f, stringResource(R.string.pair_securing), 3)
        is PairingState.Success -> Triple(1.0f, stringResource(R.string.pair_complete), 4)
        is PairingState.ManualUnpairRequired ->
            Triple(0.25f, stringResource(R.string.pair_manual_unpair), 1)
        is PairingState.Error -> Triple(0f, pairingState.reason, 0)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.pair_sheet_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.pair_sheet_sub),
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E293B))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Progress Bar & Countdown Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = SlateCard,
            border = BorderStroke(1.dp, CockpitBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = statusLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (pairingState is PairingState.Error) FaultRed else Color(0xFFCBD5E1)
                    )
                    Text(
                        text = if (pairingState is PairingState.Success) {
                            stringResource(R.string.pair_paired_badge)
                        } else {
                            stringResource(R.string.pair_seconds_left, secondsLeft)
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EcoEmerald
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    color = EcoEmerald,
                    trackColor = CockpitBorder,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape)
                )
            }
        }

        // 4-Step Automated Pipeline
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PairStepRow(
                stepNumber = 1,
                label = stringResource(R.string.pair_step_1),
                isActive = activeStepIndex == 1,
                isDone = activeStepIndex > 1
            )
            PairStepRow(
                stepNumber = 2,
                label = stringResource(R.string.pair_step_2),
                isActive = activeStepIndex == 2,
                isDone = activeStepIndex > 2
            )
            PairStepRow(
                stepNumber = 3,
                label = stringResource(R.string.pair_step_3),
                isActive = activeStepIndex == 3,
                isDone = activeStepIndex > 3
            )
            PairStepRow(
                stepNumber = 4,
                label = stringResource(R.string.pair_step_4),
                isActive = false,
                isDone = activeStepIndex == 4
            )
        }

        if (pairingState is PairingState.ManualUnpairRequired) {
            OutlinedButton(
                onClick = onOpenBluetoothSettings,
                border = BorderStroke(1.dp, PausedAmber),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.pair_forget_btn, pairingState.deviceName),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PausedAmber
                )
            }
        }

        Button(
            onClick = onStartPairing,
            enabled = bluetoothOn && !isBusy,
            colors = ButtonDefaults.buttonColors(
                containerColor = EcoEmerald,
                disabledContainerColor = EcoEmerald.copy(alpha = 0.35f)
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(
                text = stringResource(
                    when {
                        !bluetoothOn -> R.string.btn_bt_first
                        !hasPermissions -> R.string.btn_grant_bt
                        isBusy -> R.string.btn_pairing_busy
                        else -> R.string.btn_start_pairing
                    }
                ),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = ObsidianBg
            )
        }
    }
}

@Composable
private fun PairStepRow(
    stepNumber: Int,
    label: String,
    isActive: Boolean,
    isDone: Boolean
) {
    val bg = when {
        isDone -> EcoEmerald.copy(alpha = 0.11f)
        isActive -> FastSky.copy(alpha = 0.12f)
        else -> SlateCard
    }
    val border = when {
        isDone -> EcoEmerald.copy(alpha = 0.35f)
        isActive -> FastSky.copy(alpha = 0.45f)
        else -> CockpitBorder
    }
    val badgeBg = when {
        isDone -> EcoEmerald
        isActive -> FastSky
        else -> CockpitBorder
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                if (isDone) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = ObsidianBg,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Text(
                        text = stepNumber.toString(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isActive) ObsidianBg else TextMuted
                    )
                }
            }
            Text(
                text = label,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }
    }
}

private fun isBluetoothEnabled(context: Context): Boolean {
    return context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
}

private fun isOnVehicleWifiSubnet(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val activeNetwork = cm?.activeNetwork
    val caps = cm?.getNetworkCapabilities(activeNetwork)
    val isOnWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    val linkProps = cm?.getLinkProperties(activeNetwork)
    isOnWifi && linkProps?.linkAddresses?.any {
        it.address.hostAddress?.startsWith("192.168.4.") == true
    } == true
}.getOrDefault(false)

private fun openVehicleWifiOrSettings(context: Context) {
    val isVehicleSubnet = isOnVehicleWifiSubnet(context)

    val intents = if (isVehicleSubnet) {
        listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("http://192.168.4.1")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } else {
        listOf(
            Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    for (intent in intents) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
    Toast.makeText(context, context.getString(R.string.toast_wifi_error), Toast.LENGTH_SHORT).show()
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
private data class Quintuple<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)
