package com.example.child

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.child.receiver.NirapodDeviceAdminReceiver
import com.example.child.ui.ChildViewModel
import com.example.child.ui.MinimalHomeScreen
import com.example.child.ui.PairingScreen
import com.example.child.ui.PermissionChecklistState
import com.example.child.ui.PinGateScreen
import com.example.child.ui.ProtectedSettingsScreen
import com.example.child.ui.QrScannerScreen
import com.example.child.ui.theme.NirapodChildTheme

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

    val pairing by viewModel.pairingState.collectAsStateWithLifecycle()
    val isConnected by viewModel.isWsConnected.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val unlocked by viewModel.settingsUnlocked.collectAsStateWithLifecycle()

    var perms by remember { mutableStateOf(checkPermissions(context, app)) }
    var pendingDeviceName by remember { mutableStateOf(Build.MODEL ?: "Child Phone") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                perms = checkPermissions(context, app)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(pairing.isPaired) {
        if (pairing.isPaired) viewModel.startProtectionService()
    }

    val camPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { perms = checkPermissions(context, app) }

    val qrCamLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.navigate("qr_scan")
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

    if (screen == "qr_scan") {
        QrScannerScreen(
            onQrDecoded = { payload -> viewModel.parseQrAndClaim(payload, pendingDeviceName) },
            onBack = { viewModel.navigate("home") },
        )
        return
    }

    if (!pairing.isPaired) {
        PairingScreen(
            defaultVpsUrl = pairing.vpsUrl,
            feedback = feedback,
            onSubmitCode = viewModel::claimPairing,
            onOpenQrScanner = { label ->
                pendingDeviceName = label.trim().ifBlank { Build.MODEL ?: "Child Phone" }
                val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (hasCam) viewModel.navigate("qr_scan")
                else qrCamLauncher.launch(Manifest.permission.CAMERA)
            },
        )
        return
    }

    when {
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
                if (!perms.locationGranted) {
                    camPermLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ),
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !perms.backgroundLocationGranted) {
                    bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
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
            onRequestScreenCapture = {
                val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCapLauncher.launch(mpm.createScreenCaptureIntent())
            },
            onTestHealth = viewModel::testVpsHealth,
            onCheckForUpdates = viewModel::checkForUpdates,
            onDismissUpdateDialog = viewModel::dismissUpdateDialog,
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

private fun checkPermissions(context: Context, app: ChildApplication): PermissionChecklistState {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val bgLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    } else {
        fine || coarse
    }
    val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val notifEnabled = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val adminActive = dpm.isAdminActive(ComponentName(context, NirapodDeviceAdminReceiver::class.java))
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryExempt = pm.isIgnoringBatteryOptimizations(context.packageName)
    return PermissionChecklistState(
        locationGranted = fine || coarse,
        backgroundLocationGranted = bgLocation,
        cameraGranted = cam,
        micGranted = mic,
        notificationListenerEnabled = notifEnabled,
        deviceAdminActive = adminActive,
        batteryExempt = batteryExempt,
        screenShareAuthorized = app.mediaProjectionData != null,
    )
}
