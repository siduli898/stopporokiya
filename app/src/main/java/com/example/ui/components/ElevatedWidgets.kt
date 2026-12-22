package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.util.Formatters
import com.example.data.model.ChildDevice
import com.example.ui.theme.LowBatteryAmber
import com.example.ui.theme.OnlineDotGreen
import com.example.ui.theme.TabularNumericStyle
import kotlin.math.roundToInt

/**
 * Smooth spring-animated radial arc gauge for Battery %.
 */
@Composable
fun BatteryArcGauge(
    percent: Int,
    isCharging: Boolean,
    modifier: Modifier = Modifier,
) {
    val safePct = percent.coerceIn(0, 100)
    val animatedSweep by animateFloatAsState(
        targetValue = (safePct / 100f) * 220f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "battery_sweep",
    )
    val targetColor = when {
        isCharging -> OnlineDotGreen
        safePct < 20 -> MaterialTheme.colorScheme.error
        safePct < 40 -> LowBatteryAmber
        else -> MaterialTheme.colorScheme.primary
    }
    val arcColor by animateColorAsState(targetColor, animationSpec = tween(420), label = "battery_color")
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val pulse = if (isCharging) {
        val transition = rememberInfiniteTransition(label = "charge_pulse")
        val p by transition.animateFloat(
            initialValue = 0.65f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "charge_alpha",
        )
        p
    } else 1f

    val semanticLabel = if (isCharging) "Battery $safePct percent, charging" else "Battery $safePct percent"

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = semanticLabel },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(58.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(58.dp)) {
                    val strokeWidth = 6.dp.toPx()
                    val inset = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    drawArc(
                        color = trackColor,
                        startAngle = 160f,
                        sweepAngle = 220f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    if (animatedSweep > 0.5f) {
                        drawArc(
                            color = arcColor.copy(alpha = pulse),
                            startAngle = 160f,
                            sweepAngle = animatedSweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                }
                if (isCharging) {
                    Icon(
                        imageVector = Icons.Outlined.BatteryChargingFull,
                        contentDescription = null,
                        tint = arcColor.copy(alpha = pulse),
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text(
                        text = "$safePct",
                        style = MaterialTheme.typography.titleSmall.merge(TabularNumericStyle),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Battery",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "$safePct%",
                    style = MaterialTheme.typography.titleMedium.merge(TabularNumericStyle),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = when {
                        isCharging -> "Charging"
                        safePct < 20 -> "Low"
                        else -> "Healthy"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = arcColor,
                )
            }
        }
    }
}

/**
 * Smooth spring-animated radial arc gauge for network Signal Quality.
 */
@Composable
fun SignalArcGauge(
    signalQuality: String,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val (fraction, displayLabel) = remember(signalQuality, isOnline) {
        if (!isOnline) {
            0.08f to "Offline"
        } else {
            when (signalQuality.trim().lowercase()) {
                "excellent", "strong", "high" -> 0.96f to "Strong"
                "good", "normal" -> 0.78f to "Good"
                "fair", "moderate", "medium" -> 0.52f to "Fair"
                "weak", "poor", "low" -> 0.28f to "Weak"
                else -> 0.74f to signalQuality.ifBlank { "Good" }.replaceFirstChar { it.uppercase() }
            }
        }
    }
    val animatedSweep by animateFloatAsState(
        targetValue = fraction * 220f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "signal_sweep",
    )
    val targetColor = when {
        !isOnline -> MaterialTheme.colorScheme.outline
        fraction >= 0.7f -> MaterialTheme.colorScheme.primary
        fraction >= 0.45f -> LowBatteryAmber
        else -> MaterialTheme.colorScheme.error
    }
    val arcColor by animateColorAsState(targetColor, animationSpec = tween(420), label = "signal_color")
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Signal quality $displayLabel"
        },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(58.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(58.dp)) {
                    val strokeWidth = 6.dp.toPx()
                    val inset = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    drawArc(
                        color = trackColor,
                        startAngle = 160f,
                        sweepAngle = 220f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    if (animatedSweep > 0.5f) {
                        drawArc(
                            color = arcColor,
                            startAngle = 160f,
                            sweepAngle = animatedSweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.SignalCellularAlt,
                    contentDescription = null,
                    tint = arcColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Signal",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = displayLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isOnline) "Live link" else "Waiting",
                    style = MaterialTheme.typography.labelSmall,
                    color = arcColor,
                )
            }
        }
    }
}

/**
 * Bottom sheet quick-picker for switching between multiple paired child devices.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceQuickPickerSheet(
    isOpen: Boolean,
    devices: List<ChildDevice>,
    selectedDeviceId: String?,
    onSelectDevice: (String) -> Unit,
    onAddDevice: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    if (!isOpen) return
    val haptics = rememberNirapodHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Choose Child Device",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Switch instantly across Home, Live Map, and Guard.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(devices, key = { it.id }) { dev ->
                    val isSelected = dev.id == selectedDeviceId
                    Surface(
                        onClick = {
                            haptics.tick()
                            onSelectDevice(dev.id)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("picker_device_${dev.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ChildAvatarBadge(name = dev.name, isOnline = dev.isOnline)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dev.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${if (dev.isOnline) "Online" else "Offline"} • ${dev.batteryPercent}% • ${Formatters.formatRelativeTime(dev.lastSeenAt)}",
                                    style = MaterialTheme.typography.bodySmall.merge(TabularNumericStyle),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (onAddDevice != null) {
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        onDismiss()
                        onAddDevice()
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("picker_add_device_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pair Another Device")
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}

/**
 * Custom animated 3x4 PIN keypad modal sheet for Parent Guard PIN setup/change.
 * Guides step 1 (Enter 4-6 digits) -> step 2 (Confirm PIN) with shake + haptic error feedback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuardPinKeypadSheet(
    isOpen: Boolean,
    isUpdating: Boolean,
    onDismiss: () -> Unit,
    onSavePin: (String) -> Unit,
) {
    if (!isOpen) return
    val haptics = rememberNirapodHaptics()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var step by remember { mutableIntStateOf(1) } // 1 = enter, 2 = confirm
    var firstPin by remember { mutableStateOf("") }
    var currentInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    val shakeOffset = remember { Animatable(0f) }
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            listOf(-18f, 18f, -12f, 12f, -6f, 6f, 0f).forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(42))
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedContent(targetState = step, label = "pin_step_title") { s ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (s == 1) "Set Protection PIN" else "Confirm Protection PIN",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (s == 1) "Choose 4 to 6 digits to lock Child settings." else "Re-enter the same PIN to confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            PinDotRow(
                filledCount = currentInput.length,
                maxCount = 6,
                isError = errorText != null,
                modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
            )

            Box(modifier = Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            AnimatedPinKeypad(
                onDigit = { digit ->
                    if (currentInput.length < 6) {
                        haptics.tap()
                        errorText = null
                        currentInput += digit
                    }
                },
                onBackspace = {
                    if (currentInput.isNotEmpty()) {
                        haptics.tick()
                        errorText = null
                        currentInput = currentInput.dropLast(1)
                    }
                },
                onConfirm = {
                    if (step == 1) {
                        if (currentInput.length in 4..6) {
                            haptics.tick()
                            firstPin = currentInput
                            currentInput = ""
                            step = 2
                        } else {
                            haptics.reject()
                            errorText = "Enter 4 to 6 digits"
                            shakeTrigger++
                        }
                    } else {
                        if (currentInput == firstPin) {
                            haptics.confirm()
                            onSavePin(firstPin)
                            onDismiss()
                        } else {
                            haptics.reject()
                            errorText = "PINs do not match — try again"
                            currentInput = ""
                            firstPin = ""
                            step = 1
                            shakeTrigger++
                        }
                    }
                },
                canConfirm = currentInput.length in 4..6 && !isUpdating,
            )

            Button(
                onClick = {
                    if (step == 1) {
                        if (currentInput.length in 4..6) {
                            haptics.tick()
                            firstPin = currentInput
                            currentInput = ""
                            step = 2
                        } else {
                            haptics.reject()
                            errorText = "Enter 4 to 6 digits"
                            shakeTrigger++
                        }
                    } else {
                        if (currentInput == firstPin) {
                            haptics.confirm()
                            onSavePin(firstPin)
                            onDismiss()
                        } else {
                            haptics.reject()
                            errorText = "PINs do not match — try again"
                            currentInput = ""
                            firstPin = ""
                            step = 1
                            shakeTrigger++
                        }
                    }
                },
                enabled = currentInput.length in 4..6 && !isUpdating,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("guard_pin_sheet_submit"),
            ) {
                Text(if (step == 1) "Continue" else "Save PIN")
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun PinDotRow(
    filledCount: Int,
    maxCount: Int,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(maxCount) { index ->
            val filled = index < filledCount
            val dotSize by animateDpAsState(
                targetValue = if (filled) 16.dp else 12.dp,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                label = "pin_dot_size",
            )
            val color by animateColorAsState(
                targetValue = when {
                    isError -> MaterialTheme.colorScheme.error
                    filled -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                },
                animationSpec = tween(160),
                label = "pin_dot_color",
            )
            Box(
                modifier = Modifier
                    .size(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
    }
}

@Composable
fun AnimatedPinKeypad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onConfirm: () -> Unit,
    canConfirm: Boolean,
    modifier: Modifier = Modifier,
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("BACK", "0", "OK"),
    )
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        rows.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEach { key ->
                    when (key) {
                        "BACK" -> KeypadActionKey(
                            onClick = onBackspace,
                            contentDescription = "Backspace",
                            containerColor = Color.Transparent,
                            testTag = "keypad_backspace",
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        "OK" -> KeypadActionKey(
                            onClick = onConfirm,
                            enabled = canConfirm,
                            contentDescription = "Confirm PIN",
                            containerColor = if (canConfirm) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            testTag = "keypad_confirm",
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = if (canConfirm) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        else -> KeypadDigitKey(
                            digit = key,
                            onClick = { onDigit(key) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitKey(
    digit: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "digit_scale",
    )
    Surface(
        modifier = Modifier
            .size(68.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
            )
            .testTag("keypad_digit_$digit"),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit,
                style = MaterialTheme.typography.headlineMedium.merge(TabularNumericStyle).copy(fontSize = 24.sp),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun KeypadActionKey(
    onClick: () -> Unit,
    contentDescription: String,
    containerColor: Color,
    testTag: String,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.9f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "action_key_scale",
    )
    Surface(
        modifier = Modifier
            .size(68.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
            )
            .testTag(testTag),
        shape = CircleShape,
        color = containerColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
