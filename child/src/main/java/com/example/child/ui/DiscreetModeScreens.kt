package com.example.child.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.child.service.ChildProtectionService
import com.example.child.ui.theme.ambientChildBackdrop
import com.example.child.util.DiscreetModeHelper

@Composable
fun DiscreetSetupWizardScreen(
    quietNotifications: Boolean,
    hideAppIcon: Boolean,
    customDialCode: String,
    adminGuardServiceActive: Boolean,
    onToggleQuietNotifications: (Boolean) -> Unit,
    onSaveCustomDialCode: (String) -> Unit,
    onOpenAdminGuardAccessibility: () -> Unit,
    onFinish: (hideIcon: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val haptics = rememberChildHaptics()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var step by remember { mutableIntStateOf(0) } // 0 = Quiet Notifications, 1 = Hide App Icon
    var channelMuted by remember {
        mutableStateOf(
            !DiscreetModeHelper.areStatusNotificationsEnabled(
                context,
                ChildProtectionService.STATUS_CHANNEL_ID,
            ),
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                channelMuted = !DiscreetModeHelper.areStatusNotificationsEnabled(
                    context,
                    ChildProtectionService.STATUS_CHANNEL_ID,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler {
        if (step == 1) step = 0 else onBack()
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
                .widthIn(max = 500.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        haptics.tick()
                        if (step == 1) step = 0 else onBack()
                    },
                    modifier = Modifier.testTag("discreet_wizard_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                    )
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "Step ${step + 1} of 2",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(2) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (idx <= step) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                    )
                }
            }

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState > initialState
                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { if (forward) it / 4 else -it / 4 }) togetherWith
                        (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { if (forward) -it / 4 else it / 4 })
                },
                label = "discreet_wizard_step",
                modifier = Modifier.weight(1f),
            ) { currentStep ->
                if (currentStep == 0) {
                    QuietNotificationsStep(
                        quietNotifications = quietNotifications,
                        channelMuted = channelMuted,
                        onToggleQuiet = { enabled ->
                            haptics.tick()
                            onToggleQuietNotifications(enabled)
                        },
                        onOpenChannelSettings = {
                            haptics.tap()
                            DiscreetModeHelper.openNotificationChannelSettings(
                                context,
                                ChildProtectionService.STATUS_CHANNEL_ID,
                            )
                        },
                        onContinue = {
                            haptics.confirm()
                            step = 1
                        },
                        onSkip = {
                            haptics.tick()
                            step = 1
                        },
                    )
                } else {
                    HideAppIconStep(
                        currentlyHidden = hideAppIcon,
                        customDialCode = customDialCode,
                        adminGuardServiceActive = adminGuardServiceActive,
                        onSaveDialCode = onSaveCustomDialCode,
                        onOpenAdminGuard = onOpenAdminGuardAccessibility,
                        onCopyCode = { formatted ->
                            haptics.tap()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Astha Dialer Code", formatted))
                            Toast.makeText(context, "Dialer code copied", Toast.LENGTH_SHORT).show()
                        },
                        onHideAndFinish = { dialCodeToSave ->
                            haptics.confirm()
                            if (DiscreetModeHelper.isValidDialCode(dialCodeToSave)) {
                                onSaveCustomDialCode(dialCodeToSave)
                            }
                            onFinish(true)
                        },
                        onKeepVisible = { dialCodeToSave ->
                            haptics.tick()
                            if (DiscreetModeHelper.isValidDialCode(dialCodeToSave)) {
                                onSaveCustomDialCode(dialCodeToSave)
                            }
                            onFinish(false)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuietNotificationsStep(
    quietNotifications: Boolean,
    channelMuted: Boolean,
    onToggleQuiet: (Boolean) -> Unit,
    onOpenChannelSettings: () -> Unit,
    onContinue: () -> Unit,
    onSkip: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        QuietNotificationMotif()

        Text(
            text = "Quiet Notifications",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Silence ongoing status notifications and use a minimal label so Astha Bird stays calm and out of the way.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsPaused,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Quiet Status Mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Shows silent \"Device Sync\" label and hides lock-screen previews.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = quietNotifications,
                    onCheckedChange = onToggleQuiet,
                    modifier = Modifier.testTag("discreet_quiet_notif_switch"),
                )
            }
        }

        Surface(
            onClick = onOpenChannelSettings,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("discreet_open_channel_settings_card"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (channelMuted) Icons.Rounded.CheckCircle else Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (channelMuted) "System Channel Muted" else "Mute System Channel",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (channelMuted) {
                            "Status notification channel is turned off in Android Settings."
                        } else {
                            "Open Android Settings to turn off the Family Status channel."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (channelMuted) "View" else "Open",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }

        Text(
            text = "Note: On Android 14+, the system privacy dot always appears during active camera or microphone check-ins.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        Spacer(Modifier.weight(1f))
        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("discreet_step1_continue_button"),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text("Continue", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(
            onClick = onSkip,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("discreet_step1_skip_button"),
        ) {
            Text("Skip for now", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun HideAppIconStep(
    currentlyHidden: Boolean,
    customDialCode: String,
    adminGuardServiceActive: Boolean,
    onSaveDialCode: (String) -> Unit,
    onOpenAdminGuard: () -> Unit,
    onCopyCode: (String) -> Unit,
    onHideAndFinish: (String) -> Unit,
    onKeepVisible: (String) -> Unit,
) {
    var draftDigits by remember(customDialCode) { mutableStateOf(customDialCode) }
    val valid = DiscreetModeHelper.isValidDialCode(draftDigits)
    val preview = DiscreetModeHelper.formatDialCode(draftDigits)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(6.dp))
        HideIconMotif()

        Text(
            text = "Hide App Icon?",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Choose your secret dial code to reopen Astha Bird anytime after hiding the home-screen icon.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Dialpad,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = "Custom Secret Dial Code",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedTextField(
                    value = draftDigits,
                    onValueChange = { draftDigits = DiscreetModeHelper.sanitizeDialCode(it) },
                    label = { Text("4–8 digits") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = {
                        Text(
                            if (valid) "Dial $preview (or #${draftDigits}#) in Phone app"
                            else "Enter 4 to 8 numbers",
                        )
                    },
                    isError = !valid,
                    trailingIcon = {
                        IconButton(
                            onClick = { onCopyCode(preview) },
                            modifier = Modifier.testTag("discreet_copy_dialer_code_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy dialer code",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("discreet_custom_dial_code_input"),
                    shape = MaterialTheme.shapes.medium,
                )

                if (!adminGuardServiceActive && draftDigits != DiscreetModeHelper.DEFAULT_DIAL_CODE_DIGITS) {
                    Surface(
                        onClick = onOpenAdminGuard,
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Enable Admin PIN Lock (Accessibility) so your custom code works in all Phone apps. Default *#*#27842#*#* always works.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                } else {
                    Text(
                        text = "Backup way: Settings → Apps → Astha Bird → Open.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (currentlyHidden) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = "App icon is currently hidden",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = { onHideAndFinish(draftDigits) },
            enabled = valid,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("discreet_hide_and_finish_button"),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = Icons.Outlined.VisibilityOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("Hide Icon & Finish", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(
            onClick = { onKeepVisible(draftDigits) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("discreet_keep_visible_button"),
        ) {
            Text("Keep Icon Visible", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun QuietNotificationMotif() {
    Box(
        modifier = Modifier.size(132.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.0f),
                        ),
                    ),
                ),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 4.dp,
            modifier = Modifier.size(width = 82.dp, height = 104.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .width(26.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                Spacer(Modifier.height(4.dp))
                repeat(3) { idx ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (idx == 2) 0.72f else 1f)
                            .height(9.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow),
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 6.dp,
            modifier = Modifier
                .offset(x = 32.dp, y = 24.dp)
                .size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsOff,
                    contentDescription = "Quiet notifications",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun HideIconMotif() {
    Box(
        modifier = Modifier.size(132.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.0f),
                        ),
                    ),
                ),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 4.dp,
            modifier = Modifier.size(width = 82.dp, height = 104.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(11.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                repeat(3) { rowIdx ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        repeat(3) { colIdx ->
                            val isTarget = rowIdx == 1 && colIdx == 1
                            Box(
                                modifier = Modifier
                                    .size(15.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        if (isTarget) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ),
                            )
                        }
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 6.dp,
            modifier = Modifier
                .offset(x = 32.dp, y = 24.dp)
                .size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.VisibilityOff,
                    contentDescription = "Hidden app icon",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
fun DiscreetModeSettingsCard(
    quietNotifications: Boolean,
    appIconHidden: Boolean,
    customDialCode: String,
    adminLockEnabled: Boolean,
    adminGuardServiceActive: Boolean,
    onToggleQuietNotifications: (Boolean) -> Unit,
    onToggleHideAppIcon: (Boolean) -> Unit,
    onSaveCustomDialCode: (String) -> Unit,
    onToggleAdminLock: (Boolean) -> Unit,
    onOpenAdminGuardAccessibility: () -> Unit,
    onOpenWizard: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberChildHaptics()
    var dialDraft by remember(customDialCode) { mutableStateOf(customDialCode) }
    val dialValid = DiscreetModeHelper.isValidDialCode(dialDraft)
    val dialChanged = dialDraft != customDialCode
    val formattedDial = DiscreetModeHelper.formatDialCode(dialDraft)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (appIconHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Discreet Mode & Dial Code",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Quiet notifications, hidden icon & Admin PIN Lock",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Quiet Notifications",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Minimal silent label, hidden on lock screen",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = quietNotifications,
                    onCheckedChange = { enabled ->
                        haptics.tick()
                        onToggleQuietNotifications(enabled)
                    },
                    modifier = Modifier.testTag("settings_quiet_notif_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hide App Icon",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Reopen with ${DiscreetModeHelper.formatDialCode(customDialCode)} or Settings → Apps",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = appIconHidden,
                    onCheckedChange = { hidden ->
                        haptics.tick()
                        onToggleHideAppIcon(hidden)
                    },
                    modifier = Modifier.testTag("settings_hide_icon_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Admin PIN Lock in Settings",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (adminGuardServiceActive) {
                            "Blocks uninstall, disable & clear data without Parent PIN"
                        } else {
                            "Enable Admin PIN Lock row above to enforce inside Settings"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = adminLockEnabled,
                    onCheckedChange = { enabled ->
                        haptics.tick()
                        onToggleAdminLock(enabled)
                    },
                    modifier = Modifier.testTag("settings_admin_lock_switch"),
                )
            }

            // Custom secret dial code editor
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = dialDraft,
                    onValueChange = { dialDraft = DiscreetModeHelper.sanitizeDialCode(it) },
                    label = { Text("Secret Dial Code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    supportingText = {
                        Text(
                            if (dialValid) "Dial $formattedDial" else "4–8 digits",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    isError = !dialValid,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_dial_code_input"),
                    shape = MaterialTheme.shapes.medium,
                )
                Button(
                    onClick = {
                        haptics.confirm()
                        onSaveCustomDialCode(dialDraft)
                    },
                    enabled = dialValid && dialChanged,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .heightIn(min = 48.dp)
                        .testTag("settings_save_dial_code_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text("Save", maxLines = 1)
                }
            }

            if (!adminGuardServiceActive && customDialCode != DiscreetModeHelper.DEFAULT_DIAL_CODE_DIGITS) {
                Surface(
                    onClick = onOpenAdminGuardAccessibility,
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Turn on Admin PIN Lock (Accessibility) to activate your custom dial code in the Phone app.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        DiscreetModeHelper.openNotificationChannelSettings(
                            context,
                            ChildProtectionService.STATUS_CHANNEL_ID,
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_channel_notif_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text("Channel Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        onOpenWizard()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("settings_open_discreet_wizard_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text("Guided Setup", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
