package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.ChildDevice
import com.example.notifications.AlertNotifier
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.screens.AccountLicenseScreen
import com.example.ui.screens.AuthOnboardingScreen
import com.example.ui.screens.GuardScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.LiveMapScreen
import com.example.ui.screens.LiveSessionScreen
import com.example.ui.screens.LockDeviceSheet
import com.example.ui.screens.NewUserOnboardingScreen
import com.example.ui.screens.PairingSheet
import com.example.ui.screens.SafetyAlertsSheet
import com.example.ui.screens.StartupSplashScreen
import com.example.ui.screens.VerifyEmailScreen
import com.example.ui.theme.NirapodTheme
import com.example.ui.viewmodel.AppStartupState
import com.example.ui.viewmodel.MainViewModel

const val ROUTE_HOME = "home"
const val ROUTE_MAP = "map"
const val ROUTE_GUARD = "guard"
const val ROUTE_ACCOUNT = "account"

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TopDestinations = listOf(
    NavDestination(ROUTE_HOME, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    NavDestination(ROUTE_MAP, R.string.nav_map, Icons.Filled.LocationOn, Icons.Outlined.LocationOn),
    NavDestination(ROUTE_GUARD, R.string.nav_guard, Icons.Filled.Shield, Icons.Outlined.Shield),
    NavDestination(ROUTE_ACCOUNT, R.string.nav_account, Icons.Filled.Person, Icons.Outlined.Person),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NirapodTheme {
                NirapodParentApp()
            }
        }
    }
}

@Composable
private fun NirapodParentApp(
    viewModel: MainViewModel = viewModel(),
) {
    val startupState by viewModel.startupState.collectAsStateWithLifecycle()
    val preferRegisterOnAuth by viewModel.preferRegisterOnAuth.collectAsStateWithLifecycle()
    val authSession by viewModel.authSession.collectAsStateWithLifecycle()
    val authForm by viewModel.authForm.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val licenseInfo by viewModel.licenseInfo.collectAsStateWithLifecycle()
    val licenseUiState by viewModel.licenseUiState.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val selectedDeviceId by viewModel.selectedDeviceId.collectAsStateWithLifecycle()
    val locationHistory by viewModel.locationHistory.collectAsStateWithLifecycle()
    val historyRange by viewModel.historyRange.collectAsStateWithLifecycle()
    val recentEvents by viewModel.recentEvents.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshingDevices.collectAsStateWithLifecycle()
    val pairingState by viewModel.pairingState.collectAsStateWithLifecycle()
    val liveSession by viewModel.liveSession.collectAsStateWithLifecycle()
    val rtcPeerState by viewModel.rtcPeerState.collectAsStateWithLifecycle()
    val hasVideoFrame by viewModel.hasVideoFrame.collectAsStateWithLifecycle()
    val guardState by viewModel.guardState.collectAsStateWithLifecycle()
    val childNotifications by viewModel.childNotifications.collectAsStateWithLifecycle()
    val safeZones by viewModel.safeZones.collectAsStateWithLifecycle()
    val safeZonesUnavailable by viewModel.safeZonesUnavailable.collectAsStateWithLifecycle()
    val locationPingStatus by viewModel.locationPingStatus.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val accountSecurity by viewModel.accountSecurity.collectAsStateWithLifecycle()
    val resetPasswordState by viewModel.resetPasswordState.collectAsStateWithLifecycle()
    val verifyEmailState by viewModel.verifyEmailState.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val unreadAlertCount by viewModel.unreadAlertCount.collectAsStateWithLifecycle()
    val alertsUnavailable by viewModel.alertsUnavailable.collectAsStateWithLifecycle()
    val isLoadingAlerts by viewModel.isLoadingAlerts.collectAsStateWithLifecycle()
    val pushDeliveryStatus by viewModel.pushDeliveryStatus.collectAsStateWithLifecycle()
    val usageReport by viewModel.usageReport.collectAsStateWithLifecycle()
    val isLoadingUsage by viewModel.isLoadingUsage.collectAsStateWithLifecycle()
    val usageUnavailable by viewModel.usageUnavailable.collectAsStateWithLifecycle()
    val provisioningInfo by viewModel.provisioningInfo.collectAsStateWithLifecycle()
    val isLoadingProvisioning by viewModel.isLoadingProvisioning.collectAsStateWithLifecycle()
    val lockUiBusy by viewModel.lockUiBusy.collectAsStateWithLifecycle()
    val coParentState by viewModel.coParentState.collectAsStateWithLifecycle()

    var showAlertsSheet by remember { mutableStateOf(false) }
    var pendingLockDevice by remember { mutableStateOf<ChildDevice?>(null) }

    val haptics = rememberNirapodHaptics()
    val navContextForToast = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* Gracefully continue whether granted or denied */ }

    LaunchedEffect(Unit) {
        AlertNotifier.ensureChannels(navContextForToast)
        viewModel.snackbar.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(startupState) {
        if (startupState == AppStartupState.Ready &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !AlertNotifier.hasNotificationPermission(navContextForToast)
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    if (startupState != AppStartupState.Ready) {
        AnimatedContent(
            targetState = startupState,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
            label = "startup_gate_transition",
        ) { gate ->
            when (gate) {
                AppStartupState.Loading -> StartupSplashScreen()
                AppStartupState.Onboarding -> NewUserOnboardingScreen(
                    onGetStarted = { viewModel.completeOnboarding(openRegister = true) },
                    onSkipToSignIn = { viewModel.completeOnboarding(openRegister = false) },
                )
                AppStartupState.SignedOut -> AuthOnboardingScreen(
                    formState = authForm,
                    resetState = resetPasswordState,
                    initialRegisterMode = preferRegisterOnAuth,
                    onSignIn = viewModel::signIn,
                    onRegister = viewModel::register,
                    onOpenForgotPassword = viewModel::openForgotPassword,
                    onDismissForgotPassword = viewModel::dismissForgotPassword,
                    onRequestPasswordReset = viewModel::requestPasswordReset,
                    onConfirmPasswordReset = viewModel::confirmPasswordReset,
                )
                AppStartupState.VerifyEmail -> VerifyEmailScreen(
                    email = authSession.parentEmail,
                    state = verifyEmailState,
                    onVerify = viewModel::verifyEmailOtp,
                    onResend = viewModel::resendVerificationOtp,
                    onSignOut = viewModel::signOut,
                )
                AppStartupState.Ready -> Unit
            }
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_HOME
    val selectedDevice = devices.firstOrNull { it.id == selectedDeviceId } ?: devices.firstOrNull()

    val navigateTab: (String) -> Unit = { route ->
        if (currentRoute != route) {
            haptics.tick()
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            floatingActionButton = {
                if (currentRoute == ROUTE_HOME && devices.isNotEmpty()) {
                    FloatingActionButton(
                        onClick = {
                            haptics.tap()
                            viewModel.openPairingSheet()
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                        modifier = Modifier.testTag("fab_pair_device"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_pair_device),
                        )
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    androidx.compose.foundation.layout.Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            tonalElevation = 0.dp,
                        ) {
                            TopDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes),
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.route}"),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        TopDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_HOME,
                        enterTransition = {
                            fadeIn(animationSpec = tween(200)) +
                                slideInVertically(animationSpec = tween(220)) { it / 32 }
                        },
                        exitTransition = {
                            fadeOut(animationSpec = tween(140))
                        },
                        popEnterTransition = {
                            fadeIn(animationSpec = tween(200))
                        },
                        popExitTransition = {
                            fadeOut(animationSpec = tween(140))
                        },
                    ) {
                        composable(ROUTE_HOME) {
                            HomeDashboardScreen(
                                authSession = authSession,
                                connectionState = connectionState,
                                licenseInfo = licenseInfo,
                                devices = devices,
                                selectedDeviceId = selectedDevice?.id,
                                recentEvents = recentEvents,
                                isRefreshing = isRefreshing,
                                onRefresh = viewModel::refreshDevices,
                                onOpenPairing = viewModel::openPairingSheet,
                                onOpenAccount = { navigateTab(ROUTE_ACCOUNT) },
                                onSelectDevice = viewModel::selectDevice,
                                onStartStream = { device, mode -> viewModel.startLiveSession(device, mode) },
                                onOpenMap = { device ->
                                    viewModel.selectDevice(device.id)
                                    navigateTab(ROUTE_MAP)
                                },
                                onUnpairDevice = viewModel::unpairDevice,
                                unreadAlertCount = unreadAlertCount,
                                lockUiBusy = lockUiBusy,
                                onOpenAlerts = {
                                    showAlertsSheet = true
                                    viewModel.refreshAlerts()
                                },
                                onRequestLockDevice = { device -> pendingLockDevice = device },
                                onUnlockDevice = viewModel::unlockDevice,
                            )
                        }
                        composable(ROUTE_MAP) {
                            LiveMapScreen(
                                device = selectedDevice,
                                devices = devices,
                                onSelectDevice = viewModel::selectDevice,
                                locationHistory = locationHistory,
                                safeZones = safeZones,
                                safeZonesUnavailable = safeZonesUnavailable,
                                locationPingStatus = locationPingStatus,
                                historyRange = historyRange,
                                settings = settings,
                                onHistoryRangeChange = viewModel::setHistoryRange,
                                onPingNow = viewModel::pingLocation,
                                onSelectInterval = viewModel::setLocationInterval,
                                onCreateSafeZone = viewModel::createSafeZone,
                                onToggleSafeZone = viewModel::toggleSafeZone,
                                onDeleteSafeZone = viewModel::deleteSafeZone,
                                onOpenPairing = viewModel::openPairingSheet,
                                onShowMessage = { msg -> viewModel.emitMessage(msg) },
                            )
                        }
                        composable(ROUTE_GUARD) {
                            GuardScreen(
                                device = selectedDevice,
                                devices = devices,
                                onSelectDevice = viewModel::selectDevice,
                                guardState = guardState,
                                notifications = childNotifications,
                                onToggleAntiUninstall = viewModel::toggleAntiUninstall,
                                onUpdatePin = viewModel::updateGuardPin,
                                onGenerateUnlock = viewModel::generateEmergencyUnlock,
                                onRefreshNotifications = viewModel::refreshNotifications,
                                onClearNotifications = viewModel::clearNotifications,
                                onOpenPairing = viewModel::openPairingSheet,
                                onShowMessage = { msg -> viewModel.emitMessage(msg) },
                                usageReport = usageReport,
                                isLoadingUsage = isLoadingUsage,
                                usageUnavailable = usageUnavailable,
                                lockUiBusy = lockUiBusy,
                                onRefreshUsage = { id -> viewModel.loadUsageReport(id, requestLiveRefresh = true) },
                                onRequestLockDevice = { device -> pendingLockDevice = device },
                                onUnlockDevice = viewModel::unlockDevice,
                                coParentState = coParentState,
                                onCreateCoParentInvite = viewModel::createCoParentInvite,
                                onRevokeCoParent = viewModel::revokeCoParent,
                                onLeaveSharedDevice = viewModel::leaveSharedDevice,
                            )
                        }
                        composable(ROUTE_ACCOUNT) {
                            AccountLicenseScreen(
                                authSession = authSession,
                                connectionState = connectionState,
                                licenseInfo = licenseInfo,
                                licenseUiState = licenseUiState,
                                updateState = updateState,
                                securityState = accountSecurity,
                                settings = settings,
                                onRefreshLicense = viewModel::refreshLicense,
                                onActivateLicense = viewModel::activateLicense,
                                onCheckForUpdates = viewModel::checkForUpdates,
                                onDismissUpdateDialog = viewModel::dismissUpdateDialog,
                                onLoadSessions = viewModel::loadActiveSessions,
                                onRevokeSession = viewModel::revokeSession,
                                onLogoutOtherSessions = viewModel::logoutOtherSessions,
                                onUpdateProfileName = viewModel::updateProfileName,
                                onChangePassword = viewModel::changePassword,
                                onDeleteAccount = viewModel::deleteAccount,
                                onUpdateQuality = viewModel::updateQualityDefault,
                                onUpdateAutoStop = viewModel::updateAutoStopMinutes,
                                onToggleNotifyBattery = viewModel::toggleNotifyBatteryLow,
                                onToggleNotifyGuard = viewModel::toggleNotifyGuardChange,
                                onClearCache = viewModel::clearLocalCache,
                                onSignOut = viewModel::signOut,
                                pushStatus = pushDeliveryStatus,
                                onSyncPushToken = viewModel::syncFcmToken,
                                coParentState = coParentState,
                                onAcceptCoParentInvite = viewModel::acceptCoParentInvite,
                                onClearCoParentFeedback = viewModel::clearCoParentFeedback,
                            )
                        }
                    }
                }
            }
        }

        // Full-screen live session overlay keeps the navigation host mounted so exiting preserves tab & scroll state.
        if (liveSession.isActive) {
            LiveSessionScreen(
                state = liveSession,
                rtcPeerState = rtcPeerState,
                hasVideoFrame = hasVideoFrame,
                eglBase = viewModel.webRtc.eglBase,
                onAttachRenderer = viewModel::attachVideoRenderer,
                onDetachRenderer = viewModel::detachVideoRenderer,
                onToggleQuality = viewModel::toggleSessionQuality,
                onSwitchCamera = viewModel::switchCameraLens,
                onToggleMute = viewModel::toggleMute,
                onToggleSpeaker = viewModel::toggleSpeakerRoute,
                onSnapshotFeedback = { msg ->
                    android.widget.Toast.makeText(
                        navContextForToast,
                        msg,
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
                onEndSession = { viewModel.stopLiveSession(sendStopCommand = true) },
            )
        }
    }

    PairingSheet(
        state = pairingState,
        provisioningInfo = provisioningInfo,
        isLoadingProvisioning = isLoadingProvisioning,
        onRefreshProvisioning = viewModel::loadProvisioningInfo,
        onDismiss = viewModel::closePairingSheet,
        onRegenerate = viewModel::generatePairingCode,
        onCopied = { msg -> viewModel.emitMessage(msg) },
    )

    SafetyAlertsSheet(
        isOpen = showAlertsSheet,
        alerts = alerts,
        alertsUnavailable = alertsUnavailable,
        isLoading = isLoadingAlerts,
        onRefresh = viewModel::refreshAlerts,
        onMarkAllRead = viewModel::markAllAlertsRead,
        onAlertClicked = { alert ->
            viewModel.markAlertRead(alert.id)
            if (alert.type == "SAFE_ZONE_EXIT" || alert.type == "SAFE_ZONE_ENTER" || alert.type == "GPS_OFF") {
                showAlertsSheet = false
                if (alert.deviceId.isNotBlank()) {
                    viewModel.selectDevice(alert.deviceId)
                }
                navigateTab(ROUTE_MAP)
            }
        },
        onDismiss = { showAlertsSheet = false },
    )

    pendingLockDevice?.let { target ->
        LockDeviceSheet(
            isOpen = true,
            deviceName = target.name,
            initialMessage = target.lockMessage.orEmpty(),
            initialCallback = target.lockCallbackNumber.orEmpty(),
            isBusy = lockUiBusy,
            onDismiss = { pendingLockDevice = null },
            onConfirmLock = { message, callback ->
                viewModel.lockDevice(target.id, message, callback) {
                    pendingLockDevice = null
                }
            },
        )
    }
}
