package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ScreenShare
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.util.Formatters
import com.example.data.model.ActivityEvent
import com.example.data.model.AuthSession
import com.example.data.model.ChildDevice
import com.example.data.model.ConnectionState
import com.example.data.model.LicenseInfo
import com.example.data.model.StreamMode
import com.example.ui.components.BatteryArcGauge
import com.example.ui.components.ChildAvatarBadge
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.DeviceQuickPickerSheet
import com.example.ui.components.DeviceSwitcherPill
import com.example.ui.components.HomeLoadingSkeleton
import com.example.ui.components.QuickActionTile
import com.example.ui.components.SignalArcGauge
import com.example.ui.components.SoftSurfaceCard
import com.example.ui.components.TrialBadgePill
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.theme.ambientSageBackdrop

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeDashboardScreen(
    authSession: AuthSession,
    connectionState: ConnectionState,
    licenseInfo: LicenseInfo,
    devices: List<ChildDevice>,
    selectedDeviceId: String?,
    recentEvents: List<ActivityEvent>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenPairing: () -> Unit,
    onOpenAccount: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onStartStream: (ChildDevice, StreamMode) -> Unit,
    onOpenMap: (ChildDevice) -> Unit,
    onUnpairDevice: (String) -> Unit,
    unreadAlertCount: Int = 0,
    lockUiBusy: Boolean = false,
    onOpenAlerts: () -> Unit = {},
    onRequestLockDevice: (ChildDevice) -> Unit = {},
    onUnlockDevice: (String) -> Unit = {},
) {
    val haptics = rememberNirapodHaptics()
    var pendingUnpair by remember { mutableStateOf<ChildDevice?>(null) }
    var showDevicePicker by remember { mutableStateOf(false) }
    val selectedDevice = devices.firstOrNull { it.id == selectedDeviceId } ?: devices.firstOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientSageBackdrop(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
        ) {
            if (isRefreshing && devices.isNotEmpty()) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (authSession.parentName.isNotBlank()) {
                                        "Hello, ${authSession.parentName.substringBefore(" ")}"
                                    } else {
                                        stringResource(R.string.app_name)
                                    },
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (authSession.lastSyncAtMs > 0L) {
                                        "Last synced ${Formatters.formatRelativeTime(authSession.lastSyncAtMs)}"
                                    } else {
                                        "Ready to pair child device"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.tap()
                                    onOpenAlerts()
                                },
                                modifier = Modifier.testTag("open_alerts_button"),
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (unreadAlertCount > 0) {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.error,
                                                contentColor = MaterialTheme.colorScheme.onError,
                                            ) {
                                                Text(
                                                    text = if (unreadAlertCount > 9) "9+" else unreadAlertCount.toString(),
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Notifications,
                                        contentDescription = "Safety alerts",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    haptics.tap()
                                    onRefresh()
                                },
                                modifier = Modifier.testTag("refresh_devices_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ConnectionStatusPill(state = connectionState)
                            TrialBadgePill(license = licenseInfo, onClick = onOpenAccount)
                        }

                        if (selectedDevice != null && devices.size > 1) {
                            DeviceSwitcherPill(
                                device = selectedDevice,
                                totalCount = devices.size,
                                onClick = { showDevicePicker = true },
                            )
                        }
                    }
                }

                // Shimmer skeleton while first sync is in progress
                if (isRefreshing && devices.isEmpty()) {
                    item {
                        HomeLoadingSkeleton()
                    }
                } else if (devices.isEmpty()) {
                    item {
                        SoftSurfaceCard(shadowElevation = 3.dp) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shadowElevation = 3.dp,
                                    modifier = Modifier.size(104.dp),
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.astha_parent_mark),
                                        contentDescription = stringResource(R.string.cd_empty_devices),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.empty_devices_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = stringResource(R.string.empty_devices_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = {
                                        haptics.confirm()
                                        onOpenPairing()
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("empty_pair_button"),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.action_pair_device))
                                }
                            }
                        }
                    }

                    // Feature overview chips for first-run clarity
                    item {
                        SoftSurfaceCard(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            shadowElevation = 0.dp,
                        ) {
                            Text(
                                text = "Available After Pairing",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                QuickActionTile(
                                    icon = Icons.AutoMirrored.Outlined.ScreenShare,
                                    label = "Screen",
                                    onClick = onOpenPairing,
                                    modifier = Modifier.weight(1f),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                )
                                QuickActionTile(
                                    icon = Icons.Outlined.Videocam,
                                    label = "Camera",
                                    onClick = onOpenPairing,
                                    modifier = Modifier.weight(1f),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                )
                                QuickActionTile(
                                    icon = Icons.Outlined.Mic,
                                    label = "Audio",
                                    onClick = onOpenPairing,
                                    modifier = Modifier.weight(1f),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                )
                                QuickActionTile(
                                    icon = Icons.Outlined.LocationOn,
                                    label = "Location",
                                    onClick = onOpenPairing,
                                    modifier = Modifier.weight(1f),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                )
                            }
                        }
                    }
                } else {
                    items(devices, key = { it.id }) { device ->
                        AnimatedContent(
                            targetState = device.id == selectedDeviceId,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                            label = "card_selection_anim",
                        ) { selected ->
                            ChildDeviceCard(
                                device = device,
                                isSelected = selected,
                                onSelect = {
                                    haptics.tick()
                                    onSelectDevice(device.id)
                                },
                                onStartStream = { mode -> onStartStream(device, mode) },
                                onOpenMap = { onOpenMap(device) },
                                lockUiBusy = lockUiBusy,
                                onToggleLock = {
                                    haptics.tap()
                                    if (device.isLocked) {
                                        onUnlockDevice(device.id)
                                    } else {
                                        onRequestLockDevice(device)
                                    }
                                },
                                onRequestUnpair = {
                                    haptics.tap()
                                    pendingUnpair = device
                                },
                            )
                        }
                    }
                }

                // Recent activity log
                if (recentEvents.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Recent Activity",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(recentEvents.take(8), key = { it.id }) { event ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.9f),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = event.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = event.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = Formatters.formatRelativeTime(event.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    DeviceQuickPickerSheet(
        isOpen = showDevicePicker,
        devices = devices,
        selectedDeviceId = selectedDeviceId,
        onSelectDevice = onSelectDevice,
        onAddDevice = onOpenPairing,
        onDismiss = { showDevicePicker = false },
    )

    pendingUnpair?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingUnpair = null },
            title = { Text("Unpair ${target.name}?") },
            text = {
                Text("This removes the child device from your dashboard. You can re-pair it anytime with a new 6-digit code.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.reject()
                        onUnpairDevice(target.id)
                        pendingUnpair = null
                    },
                ) {
                    Text("Unpair", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnpair = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChildDeviceCard(
    device: ChildDevice,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onStartStream: (StreamMode) -> Unit,
    onOpenMap: () -> Unit,
    lockUiBusy: Boolean,
    onToggleLock: () -> Unit,
    onRequestUnpair: () -> Unit,
) {
    val elevation by animateDpAsState(
        targetValue = if (isSelected) 4.dp else 1.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "device_card_elevation",
    )
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    SoftSurfaceCard(
        containerColor = if (isSelected) {
            MaterialTheme.colorScheme.surfaceContainerLowest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shadowElevation = elevation,
        borderColor = borderColor,
        modifier = Modifier
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onSelect)
            .testTag("device_card_${device.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChildAvatarBadge(name = device.name, isOnline = device.isOnline)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${if (device.isOnline) "Online" else "Offline"} • ${device.model} • Android ${device.androidVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (device.isOwner) {
                IconButton(
                    onClick = onRequestUnpair,
                    modifier = Modifier.testTag("unpair_${device.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Unpair ${device.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Smooth animated Battery & Signal arc gauges
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BatteryArcGauge(
                percent = device.batteryPercent,
                isCharging = device.isCharging,
                modifier = Modifier.weight(1f),
            )
            SignalArcGauge(
                signalQuality = device.signalQuality,
                isOnline = device.isOnline,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(12.dp))

        // Guard badge, Lock status & last seen row (wraps cleanly on narrow phones)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (device.antiUninstallEnabled) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = if (device.antiUninstallEnabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (device.antiUninstallEnabled) "PIN Locked" else "Guard Off",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        color = if (device.antiUninstallEnabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                    )
                }
            }
            if (!device.isOwner) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "Shared",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = !lockUiBusy, onClick = onToggleLock)
                    .testTag("home_lock_toggle_${device.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (device.isLocked) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (device.isLocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (device.isLocked) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (device.isLocked) "Locked" else "Lock",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            color = if (device.isLocked) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            Text(
                text = "Seen ${Formatters.formatRelativeTime(device.lastSeenAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Quick 1-tap launchers for live monitoring & location
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickActionTile(
                icon = Icons.AutoMirrored.Outlined.ScreenShare,
                label = stringResource(R.string.action_screen),
                onClick = { onStartStream(StreamMode.SCREEN) },
                modifier = Modifier.weight(1f),
                testTag = "quick_screen_${device.id}",
            )
            QuickActionTile(
                icon = Icons.Outlined.Videocam,
                label = stringResource(R.string.action_camera),
                onClick = { onStartStream(StreamMode.CAMERA_BACK) },
                modifier = Modifier.weight(1f),
                testTag = "quick_camera_${device.id}",
            )
            QuickActionTile(
                icon = Icons.Outlined.Mic,
                label = stringResource(R.string.action_audio),
                onClick = { onStartStream(StreamMode.AUDIO) },
                modifier = Modifier.weight(1f),
                testTag = "quick_audio_${device.id}",
            )
            QuickActionTile(
                icon = Icons.Outlined.LocationOn,
                label = stringResource(R.string.action_locate),
                onClick = onOpenMap,
                modifier = Modifier.weight(1f),
                testTag = "quick_locate_${device.id}",
            )
        }
    }
}
