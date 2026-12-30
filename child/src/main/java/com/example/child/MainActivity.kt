package com.example.child

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.child.receiver.NirapodDeviceAdminReceiver
import com.example.child.ui.ChildStartupSplashScreen
import com.example.child.ui.ChildStartupState
import com.example.child.ui.ChildViewModel
import com.example.child.ui.DeviceOwnerGuideScreen
import com.example.child.ui.DiscreetSetupWizardScreen
import com.example.child.ui.LockScreenActivity
import com.example.child.ui.MinimalHomeScreen
import com.example.child.ui.PairingScreen
import com.example.child.ui.PermissionChecklistState
import com.example.child.ui.PinGateScreen
import com.example.child.ui.ProtectedSettingsScreen
import com.example.child.ui.QrScannerScreen
import com.example.child.ui.theme.NirapodChildTheme
import com.example.child.util.DeviceOwnerManager

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NirapodChildTheme {
                NirapodChildRoot()
            }
        }
    }
}

@Composable
private fun NirapodChildRoot(viewModel: ChildViewModel = viewModel()) {
    val context = LocalContext.current
    val app = context.applicationContext as ChildApplication
    val lifecycleOwner = LocalLifecycleOwner.current

    val startupState by viewModel.startupState.collectAsStateWithLifecycle()
    val ownerCheckMessage by viewModel.ownerCheckMessage.collectAsStateWithLifecycle()
    val deviceOwnerActive by viewModel.deviceOwnerActive.collectAsStateWithLifecycle()
    val appIconHidden by viewModel.appIconHidden.collectAsStateWithLifecycle()
    val pairing by viewModel.pairingState.collectAsStateWithLifecycle()
    val isConnected by viewModel.isWsConnected.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val unlocked by viewModel.settingsUnlocked.collectAsStateWithLifecycle()

    var perms by remember { mutableStateOf(checkPermissions(context, app)) }
    var askedBgLocationOnce by remember { mutableStateOf(false) }
    var pendingDeviceName by remember { mutableStateOf(Build.MODEL ?: "Child Phone") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                perms = checkPermissions(context, app)
                viewModel.refreshDeviceOwnerStatus(showErrorIfMissing = false)
                viewModel.refreshAppIconStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(pairing.isPaired, pairing.isLocked) {
        if (pairing.isPaired) {
            viewModel.startProtectionService()
            if (pairing.isLocked) {
                val lockIntent = Intent(context, LockScreenActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { context.startActivity(lockIntent) }
            }
        }
    }

    val camPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { perms = checkPermissions(context, app) }

    val qrCamLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.navigate("qr_scan")
        } else {
            viewModel.reportError("Camera permission is needed to scan QR codes. You can still enter the 6-digit code manually.")
        }
    }

    val bgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { perms = checkPermissions(context, app) }

    val screenCapLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            app.mediaProjectionData = result.data
        }
        perms = checkPermissions(context, app)
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { perms = checkPermissions(context, app) }

    if (screen == "qr_scan" && startupState == ChildStartupState.Unpaired) {
        QrScannerScreen(
            onQrDecoded = { payload -> viewModel.parseQrAndClaim(payload, pendingDeviceName) },
            onBack = { viewModel.navigate("home") },
        )
        return
    }

    if (screen == "owner_guide") {
        DeviceOwnerGuideScreen(
            isDeviceOwnerActive = deviceOwnerActive,
            statusMessage = ownerCheckMessage,
            onRecheck = { viewModel.refreshDeviceOwnerStatus(showErrorIfMissing = true) },
            onBack = {
                viewModel.navigate(if (startupState == ChildStartupState.Paired && unlocked) "settings" else "home")
            },
        )
        return
    }

    if (screen == "discreet_setup" && startupState == ChildStartupState.Paired) {
        DiscreetSetupWizardScreen(
            quietNotifications = pairing.quietNotifications,
            hideAppIcon = appIconHidden,
            customDialCode = pairing.customDialCode,
            adminGuardServiceActive = perms.adminGuardAccessibilityEnabled,
            onToggleQuietNotifications = viewModel::setQuietNotifications,
            onSaveCustomDialCode = viewModel::setCustomDialCode,
            onOpenAdminGuardAccessibility = { com.example.child.util.DiscreetModeHelper.openAccessibilitySettings(context) },
            onFinish = viewModel::completeDiscreetSetup,
            onBack = {
                viewModel.navigate(if (unlocked) "settings" else "home")
            },
        )
        return
    }

    AnimatedContent(
        targetState = startupState,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
        label = "child_startup_gate",
    ) { state ->
        when (state) {
            ChildStartupState.Loading -> ChildStartupSplashScreen()
            ChildStartupState.Unpaired -> PairingScreen(
                feedback = feedback,
                isDeviceOwnerActive = deviceOwnerActive,
                onSubmitCode = viewModel::claimPairing,
                onOpenQrScanner = { label ->
                    pendingDeviceName = label.trim().ifBlank { Build.MODEL ?: "Child Phone" }
                    val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (hasCam) viewModel.navigate("qr_scan")
                    else qrCamLauncher.launch(Manifest.permission.CAMERA)
                },
                onOpenOwnerGuide = { viewModel.navigate("owner_guide") },
            )
            ChildStartupState.Paired -> when {
        screen == "pin_gate" -> PinGateScreen(
            feedback = feedback,
            onVerifyPin = viewModel::verifyPin,
            onVerifyUnlock = viewModel::verifyEmergencyUnlock,
            onBack = viewModel::lockAndGoHome,
        )
        screen == "settings" && unlocked -> ProtectedSettingsScreen(
            pairing = pairing,
            perms = perms,
            feedback = feedback,
            updateState = updateState,
            onRequestLocation = {
                when {
                    !perms.locationGranted -> {
                        camPermLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !perms.backgroundLocationGranted -> {
                        if (!askedBgLocationOnce) {
                            askedBgLocationOnce = true
                            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            openAppDetailsSettings(context)
                        }
                    }
                    !perms.locationEnabled -> {
                        runCatching { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                            .onFailure { openAppDetailsSettings(context) }
                    }
                }
            },
            onRequestCameraMic = {
                camPermLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            },
            onOpenNotificationAccess = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            onRequestDeviceAdmin = {
                val comp = ComponentName(context, NirapodDeviceAdminReceiver::class.java)
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        context.getString(R.string.device_admin_desc),
                    )
                }
                deviceAdminLauncher.launch(intent)
            },
            onRequestBatteryOpt = {
                @SuppressLint("BatteryLife")
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                runCatching { context.startActivity(intent) }
            },
            onOpenAutoRevokeSettings = {
                val unusedIntent = runCatching {
                    IntentCompat.createManageUnusedAppRestrictionsIntent(context, context.packageName)
                }.getOrNull()
                if (unusedIntent != null) {
                    runCatching { context.startActivity(unusedIntent) }
                        .onFailure { openAppDetailsSettings(context) }
                } else {
                    openAppDetailsSettings(context)
                }
            },
            onRequestScreenCapture = {
                val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCapLauncher.launch(mpm.createScreenCaptureIntent())
            },
            onTestHealth = viewModel::testVpsHealth,
            onCheckForUpdates = viewModel::checkForUpdates,
            onDismissUpdateDialog = viewModel::dismissUpdateDialog,
            onOpenOwnerGuide = { viewModel.navigate("owner_guide") },
            appIconHidden = appIconHidden,
            onToggleQuietNotifications = viewModel::setQuietNotifications,
            onToggleHideAppIcon = viewModel::setHideAppIcon,
            onSaveCustomDialCode = viewModel::setCustomDialCode,
            onToggleAdminLock = viewModel::setAdminLockEnabled,
            onOpenAdminGuardAccessibility = { com.example.child.util.DiscreetModeHelper.openAccessibilitySettings(context) },
            onOpenDiscreetWizard = { viewModel.navigate("discreet_setup") },
            onUnpair = viewModel::unpairLocally,
            onLockBack = viewModel::lockAndGoHome,
        )
        else -> MinimalHomeScreen(
            pairing = pairing,
            isConnected = isConnected,
            perms = perms,
            onOpenProtectedSettings = { viewModel.navigate("pin_gate") },
        )
            }
        }
    }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    runCatching { context.startActivity(intent) }
}

private fun checkPermissions(context: Context, app: ChildApplication): PermissionChecklistState {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val bgLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    } else {
        fine || coarse
    }
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val gpsEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        lm.isLocationEnabled
    } else {
        runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }
    val autoRevokeDisabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching { context.packageManager.isAutoRevokeWhitelisted }.getOrDefault(true)
    } else {
        true
    }
    val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val notifEnabled = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val adminActive = dpm.isAdminActive(ComponentName(context, NirapodDeviceAdminReceiver::class.java))
    val ownerActive = DeviceOwnerManager.isDeviceOwner(context)
    val adminGuardA11y = com.example.child.util.DiscreetModeHelper.isAdminGuardAccessibilityEnabled(context)
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryExempt = pm.isIgnoringBatteryOptimizations(context.packageName)
    return PermissionChecklistState(
        locationGranted = fine || coarse,
        backgroundLocationGranted = bgLocation,
        locationEnabled = gpsEnabled,
        cameraGranted = cam,
        micGranted = mic,
        notificationListenerEnabled = notifEnabled,
        deviceAdminActive = adminActive,
        deviceOwnerActive = ownerActive,
        adminGuardAccessibilityEnabled = adminGuardA11y,
        batteryExempt = batteryExempt,
        autoRevokeDisabled = autoRevokeDisabled,
        screenShareAuthorized = app.mediaProjectionData != null,
    )
}
