package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.util.Formatters
import com.example.data.model.ChildDevice
import com.example.data.model.ChildNotification
import com.example.data.model.DailyUsageReport
import com.example.ui.components.DeviceQuickPickerSheet
import com.example.ui.components.DeviceSwitcherPill
import com.example.ui.components.GuardPinKeypadSheet
import com.example.ui.components.SoftSurfaceCard
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.theme.TabularNumericStyle
import com.example.ui.theme.ambientSageBackdrop
import com.example.ui.viewmodel.CoParentUiState
import com.example.ui.viewmodel.GuardUiState

@Composable
fun GuardScreen(
    device: ChildDevice?,
    devices: List<ChildDevice>,
    onSelectDevice: (String) -> Unit,
    guardState: GuardUiState,
    notifications: List<ChildNotification>,
    onToggleAntiUninstall: (String, Boolean) -> Unit,
    onUpdatePin: (String, String) -> Unit,
    onGenerateUnlock: (String) -> Unit,
    onRefreshNotifications: (String) -> Unit,
    onClearNotifications: (String) -> Unit,
    onOpenPairing: () -> Unit,
    onShowMessage: (String) -> Unit,
    usageReport: DailyUsageReport? = null,
    isLoadingUsage: Boolean = false,
    usageUnavailable: Boolean = false,
    lockUiBusy: Boolean = false,
    onRefreshUsage: (String) -> Unit = {},
    onRequestLockDevice: (ChildDevice) -> Unit = {},
    onUnlockDevice: (String) -> Unit = {},
    coParentState: CoParentUiState = CoParentUiState(),
    onCreateCoParentInvite: (String) -> Unit = {},
    onRevokeCoParent: (String, String) -> Unit = { _, _ -> },
    onLeaveSharedDevice: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = rememberNirapodHaptics()
    var showPinSheet by remember { mutableStateOf(false) }
    var showDevicePicker by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedAppFilter by remember { mutableStateOf<String?>(null) }

    val availableApps by remember(notifications) {
        derivedStateOf {
            notifications.map { it.appLabel.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
        }
    }

    val filteredNotifications by remember(notifications, searchQuery, selectedAppFilter) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            notifications.filter { n ->
                val matchesApp = selectedAppFilter == null || n.appLabel.equals(selectedAppFilter, ignoreCase = true)
                val matchesQuery = q.isEmpty() ||
                    n.appLabel.lowercase().contains(q) ||
                    n.title.lowercase().contains(q) ||
                    n.textPreview.lowercase().contains(q)
                matchesApp && matchesQuery
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientSageBackdrop(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.guard_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (device != null && devices.size > 1) {
                    DeviceSwitcherPill(
                        device = device,
                        totalCount = devices.size,
                        onClick = { showDevicePicker = true },
                    )
                }
            }

            if (device == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = 3.dp,
                        modifier = Modifier.size(104.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.astha_parent_mark),
                            contentDescription = stringResource(R.string.cd_guard_shield),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                        )
                    }
                }
                SoftSurfaceCard(shadowElevation = 3.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "No child device paired",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Pair a child phone to lock uninstallation behind your parent PIN and manage Device Admin status remotely.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = {
                                haptics.confirm()
                                onOpenPairing()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(stringResource(R.string.action_pair_device))
                        }
                    }
                }
            } else {
                // Status Card
                SoftSurfaceCard(shadowElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (device.deviceAdminActive) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (device.deviceAdminActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${device.name} • Device Admin",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (device.deviceAdminActive) {
                                    "Active — uninstall attempts trigger the PIN lock."
                                } else {
                                    "Waiting for child device to grant Device Admin permission."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (device.deviceOwnerActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = if (device.deviceOwnerActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (device.deviceOwnerActive) {
                                    "Device Owner Active"
                                } else {
                                    "Standard Mode (Device Admin)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (device.deviceOwnerActive) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.guard_lock_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.guard_lock_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = device.antiUninstallEnabled,
                            onCheckedChange = { enabled ->
                                haptics.confirm()
                                onToggleAntiUninstall(device.id, enabled)
                            },
                            enabled = device.isOwner && !guardState.isUpdating,
                            modifier = Modifier.testTag("anti_uninstall_switch"),
                        )
                    }
                    if (!device.isOwner) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Anti-uninstall lock, PIN, and emergency unlock are managed by the primary parent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Remote Phone Lock Card
                SoftSurfaceCard(
                    containerColor = if (device.isLocked) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    borderColor = if (device.isLocked) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (device.isLocked) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (device.isLocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = if (device.isLocked) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (device.isLocked) "Phone Is Locked" else "Remote Phone Lock",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (device.isLocked) {
                                    device.lockMessage ?: "Pinned lock screen is active."
                                } else {
                                    "Lock immediately and display a custom message with a Call Parent button."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (device.isLocked) {
                        Button(
                            onClick = {
                                haptics.confirm()
                                onUnlockDevice(device.id)
                            },
                            enabled = !lockUiBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("guard_unlock_phone_button"),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Unlock Phone")
                        }
                    } else {
                        Button(
                            onClick = {
                                haptics.reject()
                                onRequestLockDevice(device)
                            },
                            enabled = !lockUiBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("guard_lock_phone_button"),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Lock Phone")
                        }
                    }
                }

                // Daily App Usage Report Card
                DailyAppUsageCard(
                    report = usageReport,
                    isLoading = isLoadingUsage,
                    usageUnavailable = usageUnavailable,
                    usageAccessGranted = device.usageAccessGranted || (usageReport?.usageAccessGranted == true),
                    onRefresh = { onRefreshUsage(device.id) },
                )

                // Co-Parent Monitoring Card
                CoParentSharingCard(
                    device = device,
                    state = coParentState,
                    onCreateInvite = onCreateCoParentInvite,
                    onRevokeCoParent = onRevokeCoParent,
                    onLeaveSharedDevice = onLeaveSharedDevice,
                    onShowMessage = onShowMessage,
                )

                // Child Protection PIN Card (owner only)
                if (device.isOwner) {
                SoftSurfaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Child Protection PIN",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (device.pinConfigured) {
                                    "Configured • Updated ${Formatters.formatRelativeTime(device.pinUpdatedAt)}"
                                } else {
                                    "Set a 4–6 digit PIN required inside Astha Bird."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            haptics.tap()
                            showPinSheet = true
                        },
                        enabled = !guardState.isUpdating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("update_pin_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (guardState.isUpdating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Dialpad,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            if (device.pinConfigured) "Change PIN" else stringResource(R.string.action_update_pin),
                        )
                    }
                }

                // Emergency Unlock Token Card
                SoftSurfaceCard(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "One-Time Emergency Unlock",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Generate a temporary unlock code if you need to safely uninstall or upgrade the Child app without revealing your permanent PIN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (guardState.unlockCode != null) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = guardState.unlockCode.code,
                                        style = MaterialTheme.typography.headlineMedium.merge(TabularNumericStyle).copy(
                                            letterSpacing = 3.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Valid ${Formatters.formatDurationMmSs(guardState.unlockRemainingSec)}",
                                        style = MaterialTheme.typography.labelSmall.merge(TabularNumericStyle),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                        maxLines = 1,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        haptics.confirm()
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Emergency Unlock Code", guardState.unlockCode.code))
                                        onShowMessage("Unlock code copied.")
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy unlock code",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onGenerateUnlock(device.id)
                        },
                        enabled = !guardState.isUpdating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("generate_unlock_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(stringResource(R.string.action_emergency_unlock))
                    }
                }
                }

                // Live Child Notifications Card with Search & App Filter Chips
                SoftSurfaceCard(
                    modifier = Modifier.animateContentSize(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Live Child Notifications",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                haptics.tap()
                                onRefreshNotifications(device.id)
                            },
                            modifier = Modifier.testTag("refresh_notifications_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh notifications",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (device.isOwner && notifications.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    haptics.reject()
                                    onClearNotifications(device.id)
                                },
                            ) {
                                Text("Clear", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    if (notifications.isEmpty()) {
                        Text(
                            text = "No notifications tracked yet. Enable Live Notification Tracking inside the Astha Bird app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))

                        // Inline Search Field
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search messages or apps") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            haptics.tick()
                                            searchQuery = ""
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Clear,
                                            contentDescription = "Clear search",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("guard_notification_search"),
                        )

                        // App Filter Chips
                        if (availableApps.size > 1) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = selectedAppFilter == null,
                                    onClick = {
                                        haptics.tick()
                                        selectedAppFilter = null
                                    },
                                    label = { Text("All (${notifications.size})") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                    modifier = Modifier.testTag("guard_filter_all"),
                                )
                                availableApps.forEach { app ->
                                    val isSelected = selectedAppFilter.equals(app, ignoreCase = true)
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            haptics.tick()
                                            selectedAppFilter = if (isSelected) null else app
                                        },
                                        label = { Text(app, maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                        modifier = Modifier.testTag("guard_filter_${app.lowercase().replace(" ", "_")}"),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (filteredNotifications.isEmpty()) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "No matching notifications",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    TextButton(
                                        onClick = {
                                            haptics.tick()
                                            searchQuery = ""
                                            selectedAppFilter = null
                                        },
                                    ) {
                                        Text("Clear filters")
                                    }
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                filteredNotifications.take(20).forEach { notif ->
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                                ) {
                                                    Text(
                                                        text = notif.appLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                    )
                                                }
                                                Text(
                                                    text = Formatters.formatRelativeTime(notif.postedAtMs),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (notif.title.isNotBlank()) {
                                                Text(
                                                    text = notif.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                            if (notif.textPreview.isNotBlank()) {
                                                Text(
                                                    text = notif.textPreview,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (guardState.feedbackMessage != null) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (guardState.isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = guardState.feedbackMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (guardState.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(72.dp))
        }
    }

    if (device != null) {
        GuardPinKeypadSheet(
            isOpen = showPinSheet,
            isUpdating = guardState.isUpdating,
            onDismiss = { showPinSheet = false },
            onSavePin = { pin -> onUpdatePin(device.id, pin) },
        )
    }

    DeviceQuickPickerSheet(
        isOpen = showDevicePicker,
        devices = devices,
        selectedDeviceId = device?.id,
        onSelectDevice = onSelectDevice,
        onAddDevice = onOpenPairing,
        onDismiss = { showDevicePicker = false },
    )
}
