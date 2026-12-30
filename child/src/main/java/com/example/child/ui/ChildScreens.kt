package com.example.child.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.child.BuildConfig
import com.example.child.R
import com.example.child.data.ChildPairingState
import com.example.child.ui.theme.OnlineGreen
import com.example.child.ui.theme.TabularStyle
import com.example.child.ui.theme.ambientChildBackdrop
import kotlin.math.roundToInt

data class PermissionChecklistState(
    val locationGranted: Boolean = false,
    val backgroundLocationGranted: Boolean = false,
    val locationEnabled: Boolean = true,
    val cameraGranted: Boolean = false,
    val micGranted: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val deviceAdminActive: Boolean = false,
    val deviceOwnerActive: Boolean = false,
    val adminGuardAccessibilityEnabled: Boolean = false,
    val batteryExempt: Boolean = false,
    val autoRevokeDisabled: Boolean = true,
    val screenShareAuthorized: Boolean = false,
)

@Composable
private fun ChildCard(
    content: @Composable () -> Unit,
) {
    val rimBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.85f),
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        ),
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, rimBrush),
        shadowElevation = 3.dp,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            content()
        }
    }
}

@Composable
fun PairingScreen(
    feedback: ChildUiFeedback,
    isDeviceOwnerActive: Boolean = false,
    onSubmitCode: (code: String, deviceName: String) -> Unit,
    onOpenQrScanner: (deviceName: String) -> Unit,
    onOpenOwnerGuide: () -> Unit = {},
) {
    val haptics = rememberChildHaptics()
    var code by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf(Build.MODEL ?: "Child Phone") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientChildBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 4.dp,
                modifier = Modifier.size(76.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.astha_child_mark),
                    contentDescription = "Astha Bird logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                )
            }
            Text(
                text = "Astha Bird",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Pair this phone with your parent's Astha Nest app using a 6-digit code or QR scan.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            ChildCard {
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("Device Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("child_name_input"),
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) code = it },
                    label = { Text("6-Digit Pairing Code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.titleLarge.merge(TabularStyle).copy(letterSpacing = 4.sp),
                    modifier = Modifier.fillMaxWidth().testTag("child_code_input"),
                    shape = MaterialTheme.shapes.medium,
                )

                if (feedback.message != null) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (feedback.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = feedback.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedback.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        haptics.confirm()
                        onSubmitCode(code, deviceName)
                    },
                    enabled = !feedback.isBusy && code.length == 6,
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("child_pair_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    if (feedback.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Pair This Device")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        onOpenQrScanner(deviceName)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("child_scan_qr_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan QR from Parent App", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Surface(
                onClick = {
                    haptics.tap()
                    onOpenOwnerGuide()
                },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("child_open_owner_guide_card"),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isDeviceOwnerActive) Icons.Outlined.VerifiedUser else Icons.Outlined.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isDeviceOwnerActive) "Device Owner Active" else "Optional: Device Owner Mode",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (isDeviceOwnerActive) {
                                "Maximum tamper protection enabled on this phone."
                            } else {
                                "Standard Device Admin works right away. Tap for strict upgrade steps."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (isDeviceOwnerActive) "View" else "Guide",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun MinimalHomeScreen(
    pairing: ChildPairingState,
    isConnected: Boolean,
    perms: PermissionChecklistState,
    onOpenProtectedSettings: () -> Unit,
) {
    val haptics = rememberChildHaptics()
    val readyCount = listOf(
        perms.locationGranted && perms.backgroundLocationGranted && perms.locationEnabled,
        perms.cameraGranted && perms.micGranted,
        perms.notificationListenerEnabled,
        perms.deviceAdminActive && perms.autoRevokeDisabled,
    ).count { it }

    val pulseTransition = rememberInfiniteTransition(label = "shield_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_scale",
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_alpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientChildBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.size(138.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isConnected) {
                    Box(
                        modifier = Modifier
                            .size(106.dp)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                                alpha = pulseAlpha
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    shadowElevation = 4.dp,
                    modifier = Modifier.size(108.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(id = R.drawable.astha_child_mark),
                            contentDescription = "Astha Bird active",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Family Protection Active",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = pairing.deviceName.ifBlank { "Astha Bird" },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isConnected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isConnected) OnlineGreen else MaterialTheme.colorScheme.tertiary),
                    )
                    Text(
                        text = if (isConnected) "Connected to Parent" else "Reconnecting…",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isConnected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
            ChildCard {
                Text(
                    text = "Protection Summary",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(10.dp))
                SummaryLine("Core Setup", "$readyCount / 4 enabled")
                SummaryLine(
                    "24/7 GPS",
                    when {
                        !perms.locationGranted -> "Needs permission"
                        !perms.backgroundLocationGranted -> "Set All the time"
                        !perms.locationEnabled -> "GPS turned off"
                        else -> "Always on"
                    },
                )
                SummaryLine("Anti-Uninstall Guard", if (perms.deviceAdminActive) "Active" else "Needs setup")
                SummaryLine("Permissions Locked On", if (perms.autoRevokeDisabled) "Active" else "Turn off auto-reset")
                SummaryLine("App Icon", if (pairing.hideAppIcon) "Hidden" else "Visible")
                SummaryLine("GPS Interval", formatIntervalLabel(pairing.locationIntervalSec))
            }

            Spacer(Modifier.height(20.dp))
            OutlinedButton(
                onClick = {
                    haptics.tap()
                    onOpenProtectedSettings()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("child_open_settings_button"),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Parent Settings (PIN Locked)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun formatIntervalLabel(seconds: Int): String {
    val safe = seconds.coerceAtLeast(15)
    return if (safe < 60) {
        "Every $safe sec"
    } else if (safe % 60 == 0) {
        "Every ${safe / 60} min"
    } else {
        "Every ${safe / 60}m ${safe % 60}s"
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PinGateScreen(
    feedback: ChildUiFeedback,
    onVerifyPin: (String) -> Unit,
    onVerifyUnlock: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val haptics = rememberChildHaptics()
    var useUnlockCode by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var unlockInput by remember { mutableStateOf("") }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    val shakeOffset = remember { Animatable(0f) }
    LaunchedEffect(feedback.message, feedback.isError, feedback.isBusy) {
        if (!feedback.isBusy && feedback.isError && feedback.message != null) {
            haptics.reject()
            shakeTrigger++
            if (!useUnlockCode) pinInput = ""
        }
    }
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            listOf(-18f, 18f, -12f, 12f, -6f, 6f, 0f).forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(42))
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientChildBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        haptics.tick()
                        onBack()
                    },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Parent Verification",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            Text(
                text = "Enter your parent PIN or a one-time emergency unlock code to open protected settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !useUnlockCode,
                    onClick = {
                        haptics.tick()
                        useUnlockCode = false
                    },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Parent PIN", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                SegmentedButton(
                    selected = useUnlockCode,
                    onClick = {
                        haptics.tick()
                        useUnlockCode = true
                    },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("Unlock Code", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }

            AnimatedContent(
                targetState = useUnlockCode,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "pin_gate_mode",
            ) { isUnlockMode ->
                if (!isUnlockMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ChildPinDots(
                            filledCount = pinInput.length,
                            maxCount = 6,
                            isError = feedback.isError && feedback.message != null,
                            modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
                        )

                        Box(
                            modifier = Modifier.height(22.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (feedback.isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else if (feedback.message != null) {
                                Text(
                                    text = feedback.message,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (feedback.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        ChildAnimatedPinKeypad(
                            onDigit = { digit ->
                                if (pinInput.length < 6 && !feedback.isBusy) {
                                    haptics.tap()
                                    pinInput += digit
                                }
                            },
                            onBackspace = {
                                if (pinInput.isNotEmpty() && !feedback.isBusy) {
                                    haptics.tick()
                                    pinInput = pinInput.dropLast(1)
                                }
                            },
                            onConfirm = {
                                if (pinInput.length in 4..6 && !feedback.isBusy) {
                                    haptics.confirm()
                                    onVerifyPin(pinInput)
                                }
                            },
                            canConfirm = pinInput.length in 4..6 && !feedback.isBusy,
                        )

                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = {
                                haptics.confirm()
                                onVerifyPin(pinInput)
                            },
                            enabled = !feedback.isBusy && pinInput.length in 4..6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("child_verify_pin_button"),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text("Unlock Settings")
                        }
                    }
                } else {
                    ChildCard {
                        OutlinedTextField(
                            value = unlockInput,
                            onValueChange = { unlockInput = it.uppercase().take(10) },
                            label = { Text("Emergency Unlock Code") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleLarge.merge(TabularStyle).copy(letterSpacing = 3.sp),
                            modifier = Modifier.fillMaxWidth().testTag("child_unlock_input"),
                            shape = MaterialTheme.shapes.medium,
                        )

                        if (feedback.message != null) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = feedback.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (feedback.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = {
                                haptics.confirm()
                                onVerifyUnlock(unlockInput)
                            },
                            enabled = !feedback.isBusy && unlockInput.length >= 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("child_verify_unlock_button"),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            if (feedback.isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Unlock Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun ProtectedSettingsScreen(
    pairing: ChildPairingState,
    perms: PermissionChecklistState,
    feedback: ChildUiFeedback,
    updateState: ChildUpdateState,
    onRequestLocation: () -> Unit,
    onRequestCameraMic: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onRequestBatteryOpt: () -> Unit,
    onOpenAutoRevokeSettings: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onTestHealth: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onOpenOwnerGuide: () -> Unit = {},
    appIconHidden: Boolean = false,
    onToggleQuietNotifications: (Boolean) -> Unit = {},
    onToggleHideAppIcon: (Boolean) -> Unit = {},
    onSaveCustomDialCode: (String) -> Unit = {},
    onToggleAdminLock: (Boolean) -> Unit = {},
    onOpenAdminGuardAccessibility: () -> Unit = {},
    onOpenDiscreetWizard: () -> Unit = {},
    onUnpair: () -> Unit,
    onLockBack: () -> Unit,
) {
    BackHandler { onLockBack() }
    val context = LocalContext.current
    val haptics = rememberChildHaptics()
    var showUnpairDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientChildBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        haptics.tick()
                        onLockBack()
                    },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Lock and go back")
                }
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Outlined.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Protected Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            ChecklistRow(
                icon = if (perms.deviceOwnerActive) Icons.Outlined.VerifiedUser else Icons.Outlined.AdminPanelSettings,
                title = if (perms.deviceOwnerActive) "Protection Mode: Device Owner" else "Protection Mode: Standard",
                subtitle = if (perms.deviceOwnerActive) {
                    "Maximum tamper protection active on this child phone."
                } else {
                    "Device Admin default active. Tap to view optional Device Owner upgrade."
                },
                granted = perms.deviceOwnerActive,
                actionLabel = "Upgrade",
                testTag = "child_protection_mode_row",
                onClick = {
                    haptics.tap()
                    onOpenOwnerGuide()
                },
            )

            ChecklistRow(
                icon = Icons.Rounded.LocationOn,
                title = "Location Access (24/7)",
                subtitle = when {
                    !perms.locationGranted -> "Step 1: Grant foreground location first for adaptive GPS."
                    !perms.backgroundLocationGranted -> "Step 2: Select \"Allow all the time\" so location stays on forever."
                    !perms.locationEnabled -> "Device GPS is off — turn on Location to resume live tracking."
                    else -> "Always-on foreground & background GPS enabled."
                },
                granted = perms.locationGranted && perms.backgroundLocationGranted && perms.locationEnabled,
                actionLabel = when {
                    perms.locationGranted && !perms.backgroundLocationGranted -> "Allow All"
                    perms.locationGranted && perms.backgroundLocationGranted && !perms.locationEnabled -> "Turn On"
                    else -> "Enable"
                },
                testTag = "child_perm_location_row",
                onClick = {
                    haptics.tap()
                    onRequestLocation()
                },
            )
            ChecklistRow(
                icon = Icons.Rounded.Videocam,
                title = "Camera & Microphone",
                subtitle = if (perms.cameraGranted && perms.micGranted) {
                    "Granted once — kept permanently unless removed in Settings."
                } else {
                    "One-time grant for on-demand live camera and audio check-ins."
                },
                granted = perms.cameraGranted && perms.micGranted,
                testTag = "child_perm_cam_mic_row",
                onClick = {
                    haptics.tap()
                    onRequestCameraMic()
                },
            )
            ChecklistRow(
                icon = Icons.Outlined.NotificationsActive,
                title = "Live Notification Tracking",
                subtitle = "Forwards non-sensitive notification summaries to parent.",
                granted = perms.notificationListenerEnabled,
                testTag = "child_perm_notif_row",
                onClick = {
                    haptics.tap()
                    onOpenNotificationAccess()
                },
            )
            ChecklistRow(
                icon = Icons.Outlined.AdminPanelSettings,
                title = "Anti-Uninstall Device Admin",
                subtitle = "Helps guard Astha Bird from unauthorized removal.",
                granted = perms.deviceAdminActive,
                testTag = "child_perm_admin_row",
                onClick = {
                    haptics.tap()
                    onRequestDeviceAdmin()
                },
            )
            ChecklistRow(
                icon = Icons.Outlined.Lock,
                title = "Admin PIN Lock (Settings Guard)",
                subtitle = if (perms.adminGuardAccessibilityEnabled) {
                    "Active — requires Parent PIN to uninstall, disable, or clear data in Settings, and enables custom dial code."
                } else {
                    "Turn on in Accessibility to PIN-lock Uninstall / Clear Data / Disable in Settings and unlock custom secret dial code."
                },
                granted = perms.adminGuardAccessibilityEnabled,
                actionLabel = "Setup",
                testTag = "child_perm_admin_guard_row",
                onClick = {
                    haptics.tap()
                    onOpenAdminGuardAccessibility()
                },
            )
            ChecklistRow(
                icon = Icons.Outlined.BatterySaver,
                title = "Battery Optimization Exemption",
                subtitle = "Keeps protection active reliably in the background.",
                granted = perms.batteryExempt,
                testTag = "child_perm_battery_row",
                onClick = {
                    haptics.tap()
                    onRequestBatteryOpt()
                },
            )
            ChecklistRow(
                icon = Icons.Outlined.VerifiedUser,
                title = "Keep Permissions Active",
                subtitle = if (perms.autoRevokeDisabled) {
                    "Auto-reset is off — Android won't silently remove permissions."
                } else {
                    "Turn off \"Pause app activity if unused\" so permissions never expire."
                },
                granted = perms.autoRevokeDisabled,
                actionLabel = "Fix",
                testTag = "child_perm_autorevoke_row",
                onClick = {
                    haptics.tap()
                    onOpenAutoRevokeSettings()
                },
            )
            ChecklistRow(
                icon = Icons.AutoMirrored.Outlined.ScreenShare,
                title = "Authorize Live Screen Share",
                subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    "Android 14+ OS requires fresh approval for each screen-share session."
                } else if (perms.screenShareAuthorized) {
                    "Authorized — reusable across sessions while Astha Bird stays running."
                } else {
                    "One-time approval stays reusable while Astha Bird runs in the background."
                },
                granted = perms.screenShareAuthorized,
                testTag = "child_perm_screen_row",
                onClick = {
                    haptics.tap()
                    onRequestScreenCapture()
                },
            )

            DiscreetModeSettingsCard(
                quietNotifications = pairing.quietNotifications,
                appIconHidden = appIconHidden,
                customDialCode = pairing.customDialCode,
                adminLockEnabled = pairing.adminLockEnabled,
                adminGuardServiceActive = perms.adminGuardAccessibilityEnabled,
                onToggleQuietNotifications = onToggleQuietNotifications,
                onToggleHideAppIcon = onToggleHideAppIcon,
                onSaveCustomDialCode = onSaveCustomDialCode,
                onToggleAdminLock = onToggleAdminLock,
                onOpenAdminGuardAccessibility = onOpenAdminGuardAccessibility,
                onOpenWizard = onOpenDiscreetWizard,
            )

            ChildCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Connection Status",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = feedback.message ?: "Private, encrypted connection",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedback.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onTestHealth()
                        },
                        enabled = !feedback.isBusy,
                        modifier = Modifier.testTag("child_test_connection_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (feedback.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Test")
                        }
                    }
                }
            }

            ChildCard {
                Text(
                    text = "About Always-On Access",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Permissions (24/7 Location, Camera/Mic, Notifications, Anti-Uninstall) stay saved across reboots and closing from Recent Apps when Auto-Reset is off. Astha Bird also auto-restarts itself after a reboot, update, or swipe-close using a background watchdog.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "On Android 14+, screen sharing requires fresh approval after a session/reboot and silent background camera/mic starts may be paused — 24/7 GPS still reconnects automatically. On Xiaomi, Oppo, Vivo, Realme, or Samsung phones, enable Autostart and Unrestricted battery so the phone never blocks auto-restart (note: manual Force Stop in Android Settings pauses any app until opened once).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ChildCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "App Updates",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Astha Bird v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onCheckForUpdates()
                        },
                        enabled = !updateState.isChecking,
                        modifier = Modifier.testTag("child_check_updates_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Check")
                        }
                    }
                }
                if (updateState.message != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (updateState.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = {
                        haptics.tick()
                        onLockBack()
                    },
                ) {
                    Text("Lock & Exit", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = {
                        haptics.tap()
                        showUnpairDialog = true
                    },
                ) {
                    Text("Unpair Device", color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = { Text("Unpair this device?") },
            text = {
                Text("This stops background protection and disconnects this phone from your parent's account until you re-pair it.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.reject()
                        showUnpairDialog = false
                        onUnpair()
                    },
                ) {
                    Text("Unpair", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    val info = updateState.info
    if (updateState.showDialog && info != null && info.apkUrl != null) {
        AlertDialog(
            onDismissRequest = onDismissUpdateDialog,
            title = { Text("Astha Bird ${info.latestVersionName} available") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = info.releaseNotes.ifBlank { "A newer version of Astha Bird is ready to download." },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!info.sha256.isNullOrBlank()) {
                        Text(
                            text = "SHA-256: ${info.sha256.take(16)}…",
                            style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.confirm()
                        onDismissUpdateDialog()
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)))
                        }
                    },
                ) {
                    Text("Download Update")
                }
            },
            dismissButton = {
                if (!info.mandatory) {
                    TextButton(onClick = onDismissUpdateDialog) {
                        Text("Later")
                    }
                }
            },
        )
    }
}

@Composable
private fun ChecklistRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String = "Enable",
    testTag: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = 1.dp,
            color = if (granted) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
        ),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (granted) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (granted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (granted) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Enabled",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
