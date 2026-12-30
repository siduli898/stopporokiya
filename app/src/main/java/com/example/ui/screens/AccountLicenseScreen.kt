package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.core.util.Formatters
import com.example.data.model.AppSettings
import com.example.data.model.AuthSession
import com.example.data.model.ConnectionState
import com.example.data.model.LicenseInfo
import com.example.data.model.LicenseStatus
import com.example.data.model.PushDeliveryStatus
import com.example.data.model.VideoQualityPreset
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.SoftSurfaceCard
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.theme.TabularNumericStyle
import com.example.ui.theme.ambientSageBackdrop
import com.example.ui.viewmodel.AccountSecurityUiState
import com.example.ui.viewmodel.CoParentUiState
import com.example.ui.viewmodel.LicenseUiState
import com.example.ui.viewmodel.UpdateUiState

@Composable
fun AccountLicenseScreen(
    authSession: AuthSession,
    connectionState: ConnectionState,
    licenseInfo: LicenseInfo,
    licenseUiState: LicenseUiState,
    updateState: UpdateUiState,
    securityState: AccountSecurityUiState,
    settings: AppSettings,
    onRefreshLicense: () -> Unit,
    onActivateLicense: (String) -> Unit,
    onCheckForUpdates: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onLoadSessions: () -> Unit,
    onRevokeSession: (String) -> Unit,
    onLogoutOtherSessions: () -> Unit,
    onUpdateProfileName: (String, () -> Unit) -> Unit,
    onChangePassword: (String, String, () -> Unit) -> Unit,
    onDeleteAccount: (String, () -> Unit) -> Unit,
    onUpdateQuality: (VideoQualityPreset) -> Unit,
    onUpdateAutoStop: (Int) -> Unit,
    onToggleNotifyBattery: (Boolean) -> Unit,
    onToggleNotifyGuard: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onSignOut: () -> Unit,
    pushStatus: PushDeliveryStatus = PushDeliveryStatus(),
    onSyncPushToken: () -> Unit = {},
    coParentState: CoParentUiState = CoParentUiState(),
    onAcceptCoParentInvite: (String, () -> Unit) -> Unit = { _, _ -> },
    onClearCoParentFeedback: () -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = rememberNirapodHaptics()
    var keyInput by remember { mutableStateOf("") }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var showJoinCoParentDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onLoadSessions()
    }

    LaunchedEffect(licenseUiState.feedbackMessage, licenseUiState.isError, licenseUiState.isActivating) {
        if (!licenseUiState.isActivating &&
            !licenseUiState.isError &&
            licenseUiState.feedbackMessage?.startsWith("License activated") == true
        ) {
            keyInput = ""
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.nav_account),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )

            // Parent profile summary
            SoftSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = authSession.parentName.ifBlank { "Parent Account" },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = authSession.parentEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ConnectionStatusPill(state = connectionState)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = buildString {
                            append(if (authSession.emailVerified) "Email verified" else "Email unverified")
                            append(" • ")
                            append(
                                if (connectionState == ConnectionState.CONNECTED) {
                                    "Encrypted sync active"
                                } else {
                                    "Private, encrypted sync"
                                },
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            showEditNameDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("edit_profile_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit Name", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            showChangePasswordDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("change_password_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(Icons.Outlined.LockReset, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Password", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Join Shared Child (Co-Parent Access)
            SoftSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GroupAdd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Join Shared Child",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Monitor a child device shared by another parent using a 6-character code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onClearCoParentFeedback()
                            showJoinCoParentDialog = true
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("open_join_coparent_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text("Enter Code", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Active Sessions & Logout Other Devices
            SoftSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Active Sessions",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (securityState.sessionsUnavailable) {
                                "Update server to view all signed-in devices."
                            } else {
                                "${securityState.sessions.size.coerceAtLeast(1)} signed-in device(s)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.tap()
                            onLoadSessions()
                        },
                        enabled = !securityState.isLoadingSessions,
                        modifier = Modifier.testTag("refresh_sessions_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh active sessions",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (securityState.sessions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        securityState.sessions.forEach { session ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (session.isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (session.isCurrent) "${session.deviceLabel} (This phone)" else session.deviceLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "Active ${Formatters.formatRelativeTime(session.lastUsedAtMs)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!session.isCurrent) {
                                        IconButton(
                                            onClick = {
                                                haptics.reject()
                                                onRevokeSession(session.sessionId)
                                            },
                                            enabled = !securityState.isBusy,
                                            modifier = Modifier.testTag("revoke_session_${session.sessionId}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                                contentDescription = "Sign out device",
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!securityState.sessionsUnavailable) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            haptics.reject()
                            onLogoutOtherSessions()
                        },
                        enabled = !securityState.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("logout_other_sessions_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (securityState.isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Log Out Other Sessions")
                    }
                }

                if (!securityState.feedbackMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = securityState.feedbackMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (securityState.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // 3-Day Trial & License Card
            SoftSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (licenseInfo.isEntitled) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = when (licenseInfo.status) {
                            LicenseStatus.LICENSE_ACTIVE -> MaterialTheme.colorScheme.primary
                            LicenseStatus.TRIAL_ACTIVE -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.license_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = licenseInfo.status.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.tap()
                            onRefreshLicense()
                        },
                        enabled = !licenseUiState.isRefreshing,
                        modifier = Modifier.testTag("refresh_license_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh license",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = when (licenseInfo.status) {
                        LicenseStatus.LICENSE_ACTIVE -> MaterialTheme.colorScheme.primaryContainer
                        LicenseStatus.TRIAL_ACTIVE -> MaterialTheme.colorScheme.tertiaryContainer
                        LicenseStatus.EXPIRED -> MaterialTheme.colorScheme.errorContainer
                        LicenseStatus.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = licenseInfo.planName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (licenseInfo.expiresAtMs > 0L) {
                            Text(
                                text = "${Formatters.formatCountdownDaysHours(licenseInfo.expiresAtMs)} • Ends ${Formatters.formatShortDate(licenseInfo.expiresAtMs)}",
                                style = MaterialTheme.typography.bodySmall.merge(TabularNumericStyle),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (licenseInfo.maskedKey != null) {
                            Text(
                                text = "Key: ${licenseInfo.maskedKey} • Up to ${licenseInfo.maxDevices} devices",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it.uppercase() },
                    label = { Text(stringResource(R.string.label_license_key)) },
                    placeholder = { Text(stringResource(R.string.hint_license_key)) },
                    leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("license_key_input"),
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        haptics.confirm()
                        onActivateLicense(keyInput)
                    },
                    enabled = !licenseUiState.isActivating && keyInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("activate_license_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    if (licenseUiState.isActivating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.action_activate_license))
                }
                if (licenseUiState.feedbackMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = licenseUiState.feedbackMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (licenseUiState.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Battery & Data Saver Card
            SoftSurfaceCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BatterySaver,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Battery & Data Saver",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Default Live Video Quality",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    VideoQualityPreset.entries.forEachIndexed { idx, preset ->
                        SegmentedButton(
                            selected = settings.preferredQuality == preset,
                            onClick = {
                                haptics.tick()
                                onUpdateQuality(preset)
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, VideoQualityPreset.entries.size),
                        ) {
                            Text(
                                text = "${preset.detail.substringBefore(" •")} ${preset.label}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Auto-Stop Live Session Timer",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                val timers = listOf(2, 5, 10)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    timers.forEachIndexed { idx, min ->
                        SegmentedButton(
                            selected = settings.autoStopMinutes == min,
                            onClick = {
                                haptics.tick()
                                onUpdateAutoStop(min)
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, timers.size),
                        ) {
                            Text("$min min", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Low battery alert (<20%)",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.notifyBatteryLow,
                        onCheckedChange = {
                            haptics.tick()
                            onToggleNotifyBattery(it)
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Anti-uninstall status alerts",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.notifyGuardChange,
                        onCheckedChange = {
                            haptics.tick()
                            onToggleNotifyGuard(it)
                        },
                    )
                }
            }

            // Alert Delivery Status Card
            SoftSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        tint = if (pushStatus.deliveryMode == "FCM_PRIMARY") {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Alert Delivery",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = when {
                                pushStatus.unavailable -> "Live Connection Fallback (update server for FCM)"
                                pushStatus.deliveryMode == "FCM_PRIMARY" -> "Instant Push (FCM) active"
                                pushStatus.fcmServerConfigured -> "Live Connection Fallback (awaiting device token)"
                                else -> "Live Connection Fallback (FCM not configured)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            haptics.tap()
                            onSyncPushToken()
                        },
                        modifier = Modifier.testTag("sync_push_status_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh alert delivery status",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Self-Hosted App Updates Card
            SoftSurfaceCard {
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
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Astha Nest v${BuildConfig.VERSION_NAME}",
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
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("check_updates_button"),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        if (updateState.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.action_check_updates),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (updateState.feedbackMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = updateState.feedbackMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (updateState.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        onClearCache()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("clear_cache_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Cache", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = {
                        haptics.reject()
                        onSignOut()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sign_out_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_sign_out),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = {
                    haptics.reject()
                    showDeleteAccountDialog = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("delete_account_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Delete Account", color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(64.dp))
        }
    }

    val info = updateState.updateInfo
    if (updateState.showDialog && info != null && info.apkUrl != null) {
        AlertDialog(
            onDismissRequest = onDismissUpdateDialog,
            title = { Text("Astha Nest ${info.latestVersionName} available") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = info.releaseNotes.ifBlank { "A newer version of Astha Nest is ready to download." },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!info.sha256.isNullOrBlank()) {
                        Text(
                            text = "SHA-256: ${info.sha256.take(16)}…",
                            style = MaterialTheme.typography.labelSmall.merge(TabularNumericStyle),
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

    if (showEditNameDialog) {
        EditProfileNameDialog(
            initialName = authSession.parentName,
            isBusy = securityState.isBusy,
            onDismiss = { showEditNameDialog = false },
            onSave = { newName ->
                onUpdateProfileName(newName) { showEditNameDialog = false }
            },
        )
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            isBusy = securityState.isBusy,
            onDismiss = { showChangePasswordDialog = false },
            onChange = { current, next ->
                onChangePassword(current, next) { showChangePasswordDialog = false }
            },
        )
    }

    if (showDeleteAccountDialog) {
        DeleteAccountDialog(
            isBusy = securityState.isBusy,
            onDismiss = { showDeleteAccountDialog = false },
            onConfirmDelete = { pwd ->
                onDeleteAccount(pwd) { showDeleteAccountDialog = false }
            },
        )
    }

    if (showJoinCoParentDialog) {
        JoinSharedChildDialog(
            state = coParentState,
            onDismiss = {
                showJoinCoParentDialog = false
                onClearCoParentFeedback()
            },
            onAcceptCode = { code ->
                onAcceptCoParentInvite(code) { showJoinCoParentDialog = false }
            },
        )
    }
}
