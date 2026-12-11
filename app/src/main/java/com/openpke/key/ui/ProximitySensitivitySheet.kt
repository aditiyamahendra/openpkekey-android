package com.openpke.key.ui

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openpke.key.R
import com.openpke.key.ble.OpenPkeGattClient
import com.openpke.key.ble.VehicleTelemetry
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SheetBg = Color(0xFF121722)
private val CardBg = Color(0xFF0F141D)
private val CardBorder = Color(0xFF1E293B)
private val EmeraldAccent = Color(0xFF10B981)
private val SkyAccent = Color(0xFF38BDF8)
private val DarkInk = Color(0xFF0B0E14)
private val PrimaryText = Color(0xFFF8FAFC)
private val MutedText = Color(0xFF94A3B8)

internal fun rssiToMeterFraction(rssi: Int): Float =
    ((rssi + 100f) / 60f).coerceIn(0f, 1f)

internal fun syncHysteresisThresholds(
    activeThumb: String,
    rawUnlock: Int,
    rawLock: Int
): Triple<Int, Int, Boolean> {
    val minGap = 15
    var unlockVal = rawUnlock.coerceIn(-85, -40)
    var lockVal = rawLock.coerceIn(-100, -55)
    var clamped = false

    if (activeThumb == "lock" && lockVal > unlockVal - minGap) {
        unlockVal = (lockVal + minGap).coerceAtMost(-40)
        lockVal = unlockVal - minGap
        clamped = true
    } else if (activeThumb == "unlock" && unlockVal < lockVal + minGap) {
        lockVal = (unlockVal - minGap).coerceAtLeast(-100)
        unlockVal = lockVal + minGap
        clamped = true
    }
    return Triple(unlockVal, lockVal, clamped)
}

@Composable
fun ProximitySensitivitySheetContent(
    telemetry: VehicleTelemetry,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Connect BLE GATT only while the Range & Sensitivity sheet is open
    DisposableEffect(Unit) {
        OpenPkeGattClient.startForegroundSession()
        onDispose {
            OpenPkeGattClient.stopForegroundSession()
        }
    }

    var unlockRssi by remember {
        mutableIntStateOf(telemetry.unlockThreshold.coerceIn(-85, -40))
    }
    var lockRssi by remember {
        mutableIntStateOf(telemetry.lockThreshold.coerceIn(-100, (unlockRssi - 15).coerceAtMost(-55)))
    }
    var guardHighlighted by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    LaunchedEffect(telemetry.unlockThreshold, telemetry.lockThreshold) {
        val syncedUnlock = telemetry.unlockThreshold.coerceIn(-85, -40)
        val syncedLock = telemetry.lockThreshold.coerceIn(-100, (syncedUnlock - 15).coerceAtMost(-55))
        unlockRssi = syncedUnlock
        lockRssi = syncedLock
        guardHighlighted = false
    }

    fun applyThresholdChange(activeThumb: String, nextUnlock: Int, nextLock: Int) {
        val (u, l, clamped) = syncHysteresisThresholds(activeThumb, nextUnlock, nextLock)
        unlockRssi = u
        lockRssi = l
        guardHighlighted = clamped
    }

    val liveRssi = telemetry.currentRssi
    val targetLiveFraction = liveRssi?.let { rssiToMeterFraction(it) } ?: 0f
    val animatedLiveFraction by animateFloatAsState(
        targetValue = targetLiveFraction,
        animationSpec = tween(durationMillis = 180),
        label = "liveRssiBar"
    )
    val unlockFraction = rssiToMeterFraction(unlockRssi)
    val lockFraction = rssiToMeterFraction(lockRssi)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SheetBg)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Native Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.range_sheet_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = PrimaryText
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.range_sheet_sub),
                    fontSize = 12.sp,
                    color = MutedText
                )
            }
            Spacer(Modifier.width(12.dp))
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(CardBorder)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = MutedText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Live Signal Card (Canvas-drawn meter prevents subcomposition glitches during sheet slide)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CardBg,
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sensors,
                            contentDescription = null,
                            tint = if (liveRssi != null) EmeraldAccent else MutedText,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.range_live_signal),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PrimaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (liveRssi != null) "$liveRssi dBm"
                        else stringResource(R.string.range_signal_unavailable),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = if (liveRssi != null) EmeraldAccent else MutedText
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                ) {
                    val trackHeight = 8.dp.toPx()
                    val trackTop = (size.height - trackHeight) / 2f
                    val trackCorner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

                    drawRoundRect(
                        color = CardBorder,
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width, trackHeight),
                        cornerRadius = trackCorner
                    )

                    if (animatedLiveFraction > 0f) {
                        drawRoundRect(
                            color = EmeraldAccent,
                            topLeft = Offset(0f, trackTop),
                            size = Size(size.width * animatedLiveFraction, trackHeight),
                            cornerRadius = trackCorner
                        )
                    }

                    val tickWidth = 3.dp.toPx()
                    val tickCorner = CornerRadius(tickWidth / 2f, tickWidth / 2f)

                    // Lock threshold tick (Sky)
                    val lockX = (size.width * lockFraction - tickWidth / 2f)
                        .coerceIn(0f, (size.width - tickWidth).coerceAtLeast(0f))
                    drawRoundRect(
                        color = SkyAccent,
                        topLeft = Offset(lockX, 0f),
                        size = Size(tickWidth, size.height),
                        cornerRadius = tickCorner
                    )

                    // Unlock threshold tick (Emerald)
                    val unlockX = (size.width * unlockFraction - tickWidth / 2f)
                        .coerceIn(0f, (size.width - tickWidth).coerceAtLeast(0f))
                    drawRoundRect(
                        color = EmeraldAccent,
                        topLeft = Offset(unlockX, 0f),
                        size = Size(tickWidth, size.height),
                        cornerRadius = tickCorner
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.range_scale_weak),
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = MutedText
                    )
                    Text(
                        text = stringResource(R.string.range_scale_gap, unlockRssi - lockRssi),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = PrimaryText
                    )
                    Text(
                        text = stringResource(R.string.range_scale_strong),
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = MutedText
                    )
                }

                Text(
                    text = stringResource(R.string.range_guard_note),
                    fontSize = 11.sp,
                    color = if (guardHighlighted) SkyAccent else MutedText
                )
            }
        }

        // Unlock Range Card (-85 .. -40 dBm) with dedicated Set Here button
        ThresholdSliderCard(
            title = stringResource(R.string.range_unlock_label),
            hint = stringResource(R.string.range_unlock_hint),
            value = unlockRssi,
            valueRange = -85f..-40f,
            accent = EmeraldAccent,
            decreaseDesc = stringResource(R.string.cd_decrease_unlock),
            increaseDesc = stringResource(R.string.cd_increase_unlock),
            setHereEnabled = telemetry.isReady && liveRssi != null && !isSaving,
            onDecrement = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                applyThresholdChange("unlock", (unlockRssi - 1).coerceIn(-85, -40), lockRssi)
            },
            onIncrement = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                applyThresholdChange("unlock", (unlockRssi + 1).coerceIn(-85, -40), lockRssi)
            },
            onValueChange = {
                applyThresholdChange("unlock", it.roundToInt(), lockRssi)
            },
            onSetHere = {
                val measured = liveRssi ?: return@ThresholdSliderCard
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                applyThresholdChange("unlock", measured.coerceIn(-85, -40), lockRssi)
            }
        )

        // Lock Range Card (-100 .. -55 dBm) with dedicated Set Here button
        ThresholdSliderCard(
            title = stringResource(R.string.range_lock_label),
            hint = stringResource(R.string.range_lock_hint),
            value = lockRssi,
            valueRange = -100f..-55f,
            accent = SkyAccent,
            decreaseDesc = stringResource(R.string.cd_decrease_lock),
            increaseDesc = stringResource(R.string.cd_increase_lock),
            setHereEnabled = telemetry.isReady && liveRssi != null && !isSaving,
            onDecrement = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                applyThresholdChange("lock", unlockRssi, (lockRssi - 1).coerceIn(-100, -55))
            },
            onIncrement = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                applyThresholdChange("lock", unlockRssi, (lockRssi + 1).coerceIn(-100, -55))
            },
            onValueChange = {
                applyThresholdChange("lock", unlockRssi, it.roundToInt())
            },
            onSetHere = {
                val measured = liveRssi ?: return@ThresholdSliderCard
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                applyThresholdChange("lock", unlockRssi, measured.coerceIn(-100, -55))
            }
        )

        // Native Apply Button
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    isSaving = true
                    val ok = OpenPkeGattClient.writeThresholds(unlockRssi, lockRssi)
                    isSaving = false
                    if (ok) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_range_saved),
                            Toast.LENGTH_SHORT
                        ).show()
                        onClose()
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_cmd_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            enabled = telemetry.isReady && !isSaving,
            colors = ButtonDefaults.buttonColors(
                containerColor = EmeraldAccent,
                disabledContainerColor = EmeraldAccent.copy(alpha = 0.35f)
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(
                text = stringResource(R.string.btn_apply_range),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = DarkInk
            )
        }
    }
}

@Composable
private fun ThresholdSliderCard(
    title: String,
    hint: String,
    value: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    decreaseDesc: String,
    increaseDesc: String,
    setHereEnabled: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onValueChange: (Float) -> Unit,
    onSetHere: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CardBg,
        border = BorderStroke(1.dp, CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = PrimaryText
                    )
                    Text(
                        text = hint,
                        fontSize = 11.sp,
                        color = MutedText
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = "$value dBm",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onDecrement,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(CardBorder)
                        .semantics { contentDescription = decreaseDesc }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = null,
                        tint = PrimaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Slider(
                    value = value.toFloat(),
                    onValueChange = onValueChange,
                    valueRange = valueRange,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = CardBorder
                    ),
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onIncrement,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(CardBorder)
                        .semantics { contentDescription = increaseDesc }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = PrimaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = onSetHere,
                enabled = setHereEnabled,
                border = BorderStroke(
                    1.dp,
                    if (setHereEnabled) accent.copy(alpha = 0.6f) else CardBorder
                ),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    tint = if (setHereEnabled) accent else MutedText,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.range_set_here),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (setHereEnabled) accent else MutedText
                )
            }
        }
    }
}
