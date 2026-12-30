package com.example.child.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.child.ChildApplication
import com.example.child.R
import com.example.child.data.AlertUploadRequest
import com.example.child.data.ChildSignalCommand
import com.example.child.data.HeartbeatRequest
import com.example.child.data.LocationUploadRequest
import com.example.child.receiver.BootReceiver
import com.example.child.receiver.NirapodDeviceAdminReceiver
import com.example.child.ui.LockScreenActivity
import com.example.child.util.AppUsageReporter
import com.example.child.util.DeviceOwnerManager
import com.example.child.util.TamperMonitor
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Calm, low-battery background service for Astha Child.
 *
 * Scoped STRICTLY to `dataSync|location` so Android never associates this
 * always-on service with camera, microphone, or screen capture — eliminating
 * false "recording/monitoring" notifications during normal calls or voice notes.
 *
 * Active live check-ins run inside [LiveSessionService] only while requested.
 */
class ChildProtectionService : Service() {
    companion object {
        private const val TAG = "AsthaChildService"
        private const val LEGACY_CHANNEL_ID = "nirapod_child_status"
        const val STATUS_CHANNEL_ID = "astha_child_status"
        private const val NOTIF_ID = 4201
        private const val RESTART_REQUEST_CODE = 4299
        const val EXTRA_FROM_BACKGROUND = "extra_from_background"
        const val ACTION_STOP_PROTECTION = "com.example.child.ACTION_STOP_PROTECTION"
        const val ACTION_REFRESH_NOTIFICATION = "com.example.child.ACTION_REFRESH_NOTIFICATION"

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var commandJob: Job? = null
    private var policySyncJob: Job? = null
    private var pendingMode: String = "screen"
    private var activeStreamMode: String? = null
    private var pendingQuality: String = "eco_480p_10"
    private var currentIntervalSec: Int = 120

    private var locationManager: LocationManager? = null
    private var fusedClient: FusedLocationProviderClient? = null
    private var connectivityManager: ConnectivityManager? = null
    private var activeCancellationToken: CancellationTokenSource? = null
    private var isForegroundStarted = false
    private var startedLocationOnlyFromBackground = false
    private var isNetworkCallbackRegistered = false
    private var isTamperReceiverRegistered = false
    private var isShuttingDownIntentionally = false
    private var lastReportedGpsOff = false
    private var lastReportedAirplaneOn = false
    private var lastReportedBatteryLow = false
    private var lastReportedSimHash: String? = null
    private var lastUsageUploadMs = 0L
    @Volatile
    private var quietNotificationsMode = false

    private val tamperReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_AIRPLANE_MODE_CHANGED ||
                action == LocationManager.PROVIDERS_CHANGED_ACTION ||
                action == LocationManager.MODE_CHANGED_ACTION
            ) {
                scope.launch { checkAndReportTamper() }
            }
        }
    }

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { uploadLocation(it) }
        }
    }

    private val legacyLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            uploadLocation(location)
        }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val app = application as ChildApplication
            scope.launch {
                val state = app.prefs.pairingState.first()
                val token = app.prefs.getDeviceToken()
                if (state.isPaired && token.isNotEmpty()) {
                    app.signaling.connect(state.vpsUrl, token)
                    app.signaling.reconnectNow()
                    sendHeartbeatAndSync()
                    requestFreshLocation(fromPing = false)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        fusedClient = runCatching { LocationServices.getFusedLocationProviderClient(this) }.getOrNull()
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        registerNetworkWatcher()
        registerTamperWatcher()
        DeviceOwnerManager.applyStrictPolicies(this)
        startLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_PROTECTION) {
            isShuttingDownIntentionally = true
            BootReceiver.cancelWatchdog(this)
            LiveSessionService.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_REFRESH_NOTIFICATION) {
            scope.launch {
                val app = application as ChildApplication
                quietNotificationsMode = app.prefs.pairingState.first().quietNotifications
                refreshNotificationNow()
            }
            return START_STICKY
        }

        val fromBackground = intent?.getBooleanExtra(EXTRA_FROM_BACKGROUND, false) == true
        if (fromBackground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            startedLocationOnlyFromBackground = true
        } else if (!fromBackground) {
            startedLocationOnlyFromBackground = false
        }

        if (!ensureForeground(locationOnlyFromBackground = startedLocationOnlyFromBackground)) {
            Log.w(TAG, "Unable to enter foreground safely; keeping watchdog scheduled")
            stopSelf()
            return START_NOT_STICKY
        }

        BootReceiver.scheduleWatchdog(this)
        scope.launch {
            val app = application as ChildApplication
            val state = app.prefs.pairingState.first()
            val token = app.prefs.getDeviceToken()
            if (!state.isPaired || token.isEmpty()) {
                isShuttingDownIntentionally = true
                BootReceiver.cancelWatchdog(this@ChildProtectionService)
                LiveSessionService.stop(this@ChildProtectionService)
                stopSelf()
                return@launch
            }
            currentIntervalSec = state.locationIntervalSec
            quietNotificationsMode = state.quietNotifications
            refreshNotificationNow()
            app.signaling.connect(state.vpsUrl, token)
            registerLocationUpdates(state.locationIntervalSec)
            if (state.isLocked) {
                launchLockScreen()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!isShuttingDownIntentionally) {
            scheduleRestartAlarm()
        }
    }

    private fun scheduleRestartAlarm() {
        runCatching {
            val restartIntent = Intent(applicationContext, BootReceiver::class.java).apply {
                action = BootReceiver.ACTION_RESTART_PROTECTION
            }
            val pendingIntent = PendingIntent.getBroadcast(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val triggerAt = SystemClock.elapsedRealtime() + 2_000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            }
        }.onFailure {
            Log.w(TAG, "Failed to schedule restart alarm", it)
        }
    }

    private fun ensureForeground(locationOnlyFromBackground: Boolean = startedLocationOnlyFromBackground): Boolean {
        val fgType = resolveCalmForegroundType(locationOnlyFromBackground)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && fgType == 0) {
            return isForegroundStarted
        }
        val ok = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                buildNotification(),
                fgType,
            )
            true
        }.onFailure { err ->
            Log.w(TAG, "startForeground failed for mask=$fgType (bg=$locationOnlyFromBackground)", err)
        }.getOrDefault(false)
        if (ok) {
            isForegroundStarted = true
            return true
        }
        if (isForegroundStarted) return true

        // Android 15+ blocks dataSync from BOOT_COMPLETED; fallback to location-only if permitted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasAnyLocationPermission()) {
            val locationOk = runCatching {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                )
                true
            }.getOrDefault(false)
            if (locationOk) {
                isForegroundStarted = true
                startedLocationOnlyFromBackground = true
                return true
            }
        }

        // Last-resort dataSync fallback on older Android versions or foreground starts
        if (!locationOnlyFromBackground) {
            val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            val dataOk = runCatching {
                ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), fallbackType)
                true
            }.onFailure {
                Log.e(TAG, "Unable to start foreground protection service", it)
            }.getOrDefault(false)
            if (dataOk) {
                isForegroundStarted = true
                return true
            }
        }
        return false
    }

    private fun resolveCalmForegroundType(locationOnlyFromBackground: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        if (locationOnlyFromBackground) {
            return if (hasAnyLocationPermission()) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        }
        var mask = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (hasAnyLocationPermission()) {
            mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        return mask
    }

    private fun hasAnyLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return hasAnyLocationPermission()
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun isAutoRevokeEnabled(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return runCatching { !packageManager.isAutoRevokeWhitelisted }.getOrDefault(false)
    }

    private fun resolveProtectionSignalStatus(): String {
        if (!hasAnyLocationPermission()) return "No Loc Perm"
        if (!hasBackgroundLocationPermission()) return "FG Loc Only"
        if (!isDeviceLocationEnabled()) return "GPS Off"
        if (isAutoRevokeEnabled()) return "Auto-Reset On"
        return "Good"
    }

    private fun isSingleUseProjectionOs(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    }

    private fun isDeviceLocationEnabled(): Boolean {
        val lm = locationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            runCatching {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
        }
    }

    private fun registerNetworkWatcher() {
        if (isNetworkCallbackRegistered) return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager?.registerNetworkCallback(request, networkCallback)
            isNetworkCallbackRegistered = true
        }.onFailure {
            Log.w(TAG, "Unable to register NetworkCallback", it)
        }
    }

    private fun registerTamperWatcher() {
        if (isTamperReceiverRegistered) return
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    addAction(LocationManager.MODE_CHANGED_ACTION)
                }
            }
            ContextCompat.registerReceiver(this, tamperReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            isTamperReceiverRegistered = true
        }.onFailure {
            Log.w(TAG, "Unable to register tamper receiver", it)
        }
    }

    private fun launchLockScreen() {
        runCatching {
            val intent = Intent(this, LockScreenActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(intent)
        }.onFailure {
            Log.w(TAG, "Unable to launch LockScreenActivity", it)
        }
    }

    private fun startLoops() {
        val app = application as ChildApplication

        commandJob = scope.launch {
            app.signaling.commands.collect { cmd ->
                when (cmd) {
                    is ChildSignalCommand.StreamRequest -> {
                        pendingMode = cmd.mode
                        pendingQuality = cmd.quality
                    }
                    is ChildSignalCommand.WebRtcOffer -> {
                        val modeSnapshot = pendingMode
                        val qualitySnapshot = pendingQuality
                        if (modeSnapshot == "screen" && app.mediaProjectionData == null) {
                            app.signaling.sendStreamEnded(
                                cmd.sessionId,
                                "Screen sharing needs one-time approval on the child device first.",
                            )
                            return@collect
                        }
                        val state = app.prefs.pairingState.first()
                        val iceResp = runCatching {
                            app.apiFactory.service(state.vpsUrl).getIceServers().body()?.iceServers.orEmpty()
                        }.getOrDefault(emptyList())

                        LiveSessionService.start(
                            context = this@ChildProtectionService,
                            mode = modeSnapshot,
                            hasProjection = app.mediaProjectionData != null,
                            onReady = { micIncluded ->
                                activeStreamMode = modeSnapshot
                                app.webRtcSender.startFromOffer(
                                    sessionId = cmd.sessionId,
                                    mode = modeSnapshot,
                                    quality = qualitySnapshot,
                                    offerSdp = cmd.sdp,
                                    iceServers = iceResp,
                                    mediaProjectionData = app.mediaProjectionData,
                                    includeAudio = micIncluded,
                                    onAnswerCreated = { sdp -> app.signaling.sendAnswer(cmd.sessionId, sdp) },
                                    onIceCandidate = { mid, idx, cand -> app.signaling.sendIce(cmd.sessionId, mid, idx, cand) },
                                    onEnded = { reason ->
                                        if (modeSnapshot == "screen" && isSingleUseProjectionOs()) {
                                            app.mediaProjectionData = null
                                        }
                                        if (activeStreamMode == modeSnapshot) {
                                            activeStreamMode = null
                                        }
                                        LiveSessionService.stop(this@ChildProtectionService)
                                        app.signaling.sendStreamEnded(cmd.sessionId, reason)
                                    },
                                    onProjectionRevoked = {
                                        app.mediaProjectionData = null
                                    },
                                )
                            },
                            onFailed = { reason ->
                                if (modeSnapshot == "screen" &&
                                    (isSingleUseProjectionOs() || reason.contains("approval", ignoreCase = true))
                                ) {
                                    app.mediaProjectionData = null
                                }
                                if (activeStreamMode == modeSnapshot) {
                                    activeStreamMode = null
                                }
                                app.signaling.sendStreamEnded(cmd.sessionId, reason)
                            },
                        )
                    }
                    is ChildSignalCommand.WebRtcIce -> {
                        app.webRtcSender.addRemoteIceCandidate(cmd.sdpMid, cmd.sdpMLineIndex, cmd.candidate)
                    }
                    is ChildSignalCommand.StreamCommand -> {
                        when (cmd.command) {
                            "stop" -> {
                                val stoppingMode = activeStreamMode ?: pendingMode
                                activeStreamMode = null
                                app.webRtcSender.stop()
                                if (stoppingMode == "screen" && isSingleUseProjectionOs()) {
                                    app.mediaProjectionData = null
                                }
                                LiveSessionService.stop(this@ChildProtectionService)
                            }
                            "switch_camera" -> app.webRtcSender.switchCamera()
                            "quality" -> cmd.value?.let {
                                pendingQuality = it
                                app.webRtcSender.updateQuality(it)
                            }
                        }
                    }
                    ChildSignalCommand.LocationPing -> {
                        ensureForeground()
                        registerLocationUpdates(currentIntervalSec)
                        requestFreshLocation(fromPing = true)
                    }
                    is ChildSignalCommand.LocationInterval -> {
                        currentIntervalSec = cmd.intervalSec
                        app.prefs.updatePolicy(intervalSec = cmd.intervalSec)
                        registerLocationUpdates(cmd.intervalSec)
                    }
                    is ChildSignalCommand.GuardPolicy -> {
                        app.prefs.updatePolicy(antiUninstall = cmd.antiUninstallEnabled)
                    }
                    ChildSignalCommand.PinUpdated -> Unit
                    is ChildSignalCommand.DeviceLock -> {
                        app.prefs.setLockState(
                            isLocked = true,
                            message = cmd.message,
                            callbackNumber = cmd.callbackNumber,
                            lockedAtMs = cmd.lockedAtMs,
                        )
                        DeviceOwnerManager.lockScreenNow(this@ChildProtectionService)
                        launchLockScreen()
                        app.signaling.sendLockState(true)
                    }
                    ChildSignalCommand.DeviceUnlock -> {
                        app.prefs.setLockState(isLocked = false, message = "", callbackNumber = "", lockedAtMs = 0L)
                        app.signaling.sendLockState(false)
                    }
                    ChildSignalCommand.UsageRequest -> {
                        uploadDailyUsage(force = true)
                    }
                }
            }
        }

        policySyncJob = scope.launch {
            var wasConnected = false
            app.signaling.isConnected.collect { connected ->
                if (connected && !wasConnected) {
                    syncPolicyFromVps()
                }
                wasConnected = connected
            }
        }

        heartbeatJob = scope.launch {
            while (true) {
                sendHeartbeatAndSync()
                delay(120_000L) // Every 2 minutes for low battery drain
            }
        }
    }

    private suspend fun syncPolicyFromVps() {
        val app = application as ChildApplication
        val state = app.prefs.pairingState.first()
        if (!state.isPaired) return
        runCatching {
            val resp = app.apiFactory.service(state.vpsUrl).getPolicy()
            val policy = resp.body() ?: return@runCatching
            if (resp.isSuccessful) {
                val intervalChanged = policy.locationIntervalSec != state.locationIntervalSec
                currentIntervalSec = policy.locationIntervalSec
                app.prefs.updatePolicy(
                    antiUninstall = policy.antiUninstallEnabled,
                    intervalSec = policy.locationIntervalSec,
                )
                if (intervalChanged) {
                    registerLocationUpdates(policy.locationIntervalSec)
                }
                if (policy.isLocked != state.isLocked) {
                    app.prefs.setLockState(
                        isLocked = policy.isLocked,
                        message = policy.lockMessage.orEmpty(),
                        callbackNumber = policy.lockCallbackNumber.orEmpty(),
                        lockedAtMs = policy.lockedAtMs,
                    )
                    if (policy.isLocked) {
                        DeviceOwnerManager.lockScreenNow(this@ChildProtectionService)
                        launchLockScreen()
                    }
                }
            }
        }
    }

    private suspend fun sendHeartbeatAndSync() {
        val app = application as ChildApplication
        val state = app.prefs.pairingState.first()
        if (!state.isPaired) return
        val battery = readBatteryStatus()
        val adminActive = DeviceOwnerManager.isAdminActive(this)
        val ownerActive = DeviceOwnerManager.isDeviceOwner(this)
        val usageAccess = AppUsageReporter.hasUsageAccess(this)
        runCatching {
            app.apiFactory.service(state.vpsUrl).sendHeartbeat(
                HeartbeatRequest(
                    batteryPercent = battery.first,
                    isCharging = battery.second,
                    signalQuality = resolveProtectionSignalStatus(),
                    deviceAdminActive = adminActive,
                    deviceOwnerActive = ownerActive,
                    usageAccessGranted = usageAccess,
                    isOnline = true,
                ),
            )
        }
        checkAndReportTamper(batteryPercent = battery.first, isCharging = battery.second)
        uploadDailyUsage(force = false)
    }

    private suspend fun checkAndReportTamper(batteryPercent: Int? = null, isCharging: Boolean = false) {
        val app = application as ChildApplication
        val state = app.prefs.pairingState.first()
        if (!state.isPaired) return
        val api = app.apiFactory.service(state.vpsUrl)
        val snap = TamperMonitor.captureSnapshot(this)

        if (!snap.gpsEnabled && !lastReportedGpsOff) {
            lastReportedGpsOff = true
            runCatching {
                api.postAlert(
                    AlertUploadRequest(
                        type = "GPS_OFF",
                        severity = "CRITICAL",
                        title = "Location (GPS) turned off",
                        message = "GPS was disabled on ${state.deviceName.ifBlank { "this phone" }}.",
                    ),
                )
            }
        } else if (snap.gpsEnabled) {
            lastReportedGpsOff = false
        }

        if (snap.airplaneModeOn && !lastReportedAirplaneOn) {
            lastReportedAirplaneOn = true
            runCatching {
                api.postAlert(
                    AlertUploadRequest(
                        type = "AIRPLANE_ON",
                        severity = "CRITICAL",
                        title = "Airplane mode enabled",
                        message = "Network radios were turned off via Airplane mode.",
                    ),
                )
            }
        } else if (!snap.airplaneModeOn) {
            lastReportedAirplaneOn = false
        }

        if (snap.simHash != null) {
            val baseline = app.prefs.getSimHashBaseline()
            if (baseline.isEmpty() && snap.simCount > 0) {
                app.prefs.setSimHashBaseline(snap.simHash)
                lastReportedSimHash = snap.simHash
            } else if (baseline.isNotEmpty() && snap.simHash != baseline && snap.simHash != lastReportedSimHash) {
                lastReportedSimHash = snap.simHash
                val removed = snap.simCount == 0 || snap.simHash == "NO_SIM"
                runCatching {
                    api.postAlert(
                        AlertUploadRequest(
                            type = if (removed) "SIM_REMOVED" else "SIM_CHANGED",
                            severity = "CRITICAL",
                            title = if (removed) "SIM card removed" else "SIM card changed",
                            message = if (removed) {
                                "No active SIM card detected in this phone."
                            } else {
                                "A different SIM card was detected in this phone."
                            },
                        ),
                    )
                }
            } else if (snap.simHash == baseline) {
                lastReportedSimHash = baseline
            }
        }

        if (batteryPercent != null) {
            if (batteryPercent in 1..14 && !isCharging && !lastReportedBatteryLow) {
                lastReportedBatteryLow = true
                runCatching {
                    api.postAlert(
                        AlertUploadRequest(
                            type = "BATTERY_LOW",
                            severity = "WARNING",
                            title = "Low battery ($batteryPercent%)",
                            message = "${state.deviceName.ifBlank { "Child phone" }} battery is below 15%.",
                        ),
                    )
                }
            } else if (batteryPercent >= 20 || isCharging) {
                lastReportedBatteryLow = false
            }
        }
    }

    private suspend fun uploadDailyUsage(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUsageUploadMs < 15L * 60L * 1000L) return
        val app = application as ChildApplication
        val state = app.prefs.pairingState.first()
        if (!state.isPaired) return
        val report = AppUsageReporter.collectTodayReport(this)
        val ok = runCatching {
            app.apiFactory.service(state.vpsUrl).uploadUsage(report).isSuccessful
        }.getOrDefault(false)
        if (ok) {
            lastUsageUploadMs = now
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationUpdates(intervalSec: Int) {
        if (!hasAnyLocationPermission()) {
            Log.w(TAG, "Skipping location registration: location permission missing")
            return
        }
        ensureForeground()
        val minTimeMs = (intervalSec.coerceAtLeast(15) * 1000L)
        val fused = fusedClient
        if (fused != null) {
            runCatching {
                fused.removeLocationUpdates(fusedCallback)
                val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, minTimeMs)
                    .setMinUpdateIntervalMillis((minTimeMs / 2).coerceAtLeast(10_000L))
                    .setMinUpdateDistanceMeters(0f)
                    .setWaitForAccurateLocation(false)
                    .build()
                fused.requestLocationUpdates(request, fusedCallback, mainLooper)
            }.onFailure {
                Log.w(TAG, "Fused location updates failed, falling back to LocationManager", it)
                registerLegacyLocationUpdates(minTimeMs)
            }
        } else {
            registerLegacyLocationUpdates(minTimeMs)
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLegacyLocationUpdates(minTimeMs: Long) {
        val lm = locationManager ?: return
        runCatching { lm.removeUpdates(legacyLocationListener) }
        runCatching {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, minTimeMs, 0f, legacyLocationListener, mainLooper)
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, minTimeMs, 0f, legacyLocationListener, mainLooper)
            }
        }.onFailure {
            Log.w(TAG, "Legacy location updates failed", it)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestFreshLocation(fromPing: Boolean) {
        val app = application as ChildApplication
        if (!hasAnyLocationPermission()) {
            if (fromPing) {
                app.signaling.sendLocationStatus(
                    status = "permission_denied",
                    message = "Location permission is not granted on the child device.",
                )
            }
            return
        }
        if (!isDeviceLocationEnabled()) {
            if (fromPing) {
                app.signaling.sendLocationStatus(
                    status = "gps_disabled",
                    message = "Device Location (GPS) is turned off on the child phone.",
                )
            }
            return
        }

        val fused = fusedClient
        if (fused != null) {
            activeCancellationToken?.cancel()
            val cts = CancellationTokenSource()
            activeCancellationToken = cts
            fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { fresh ->
                    if (fresh != null) {
                        uploadLocation(fresh, fromPing = fromPing, okMessage = "Location updated.")
                    } else {
                        fallbackLastKnownLocation(fromPing)
                    }
                }
                .addOnFailureListener {
                    fallbackLastKnownLocation(fromPing)
                }
        } else {
            fallbackLastKnownLocation(fromPing)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fallbackLastKnownLocation(fromPing: Boolean) {
        val app = application as ChildApplication
        val lm = locationManager
        val fused = fusedClient

        if (fused != null) {
            fused.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        uploadLocation(loc, fromPing = fromPing, okMessage = "Shared recent location.")
                    } else {
                        readLegacyLastKnown(lm, app, fromPing)
                    }
                }
                .addOnFailureListener {
                    readLegacyLastKnown(lm, app, fromPing)
                }
        } else {
            readLegacyLastKnown(lm, app, fromPing)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readLegacyLastKnown(lm: LocationManager?, app: ChildApplication, fromPing: Boolean) {
        val best = lm?.let { manager ->
            runCatching {
                listOfNotNull(
                    manager.getLastKnownLocation(LocationManager.GPS_PROVIDER),
                    manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
                    manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER),
                ).maxByOrNull { it.time }
            }.getOrNull()
        }
        if (best != null) {
            uploadLocation(best, fromPing = fromPing, okMessage = "Shared recent location.")
        } else if (fromPing) {
            app.signaling.sendLocationStatus(
                status = "unavailable",
                message = "No GPS fix yet. Ensure the device has sky view or Wi-Fi enabled.",
            )
        }
    }

    private fun uploadLocation(
        loc: Location,
        fromPing: Boolean = false,
        okMessage: String = "Location updated.",
    ) {
        val app = application as ChildApplication
        scope.launch {
            val state = app.prefs.pairingState.first()
            if (!state.isPaired) return@launch
            val result = runCatching {
                app.apiFactory.service(state.vpsUrl).uploadLocation(
                    LocationUploadRequest(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        accuracyMeters = loc.accuracy,
                        speedMps = loc.speed,
                        recordedAtMs = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    ),
                )
            }
            if (fromPing) {
                val resp = result.getOrNull()
                if (resp != null && resp.isSuccessful) {
                    app.signaling.sendLocationStatus("ok", okMessage)
                } else {
                    Log.w(TAG, "Location upload failed during ping", result.exceptionOrNull())
                    app.signaling.sendLocationStatus(
                        status = "upload_failed",
                        message = "Got GPS fix, but could not sync right now.",
                    )
                }
            }
        }
    }

    private fun readBatteryStatus(): Pair<Int, Boolean> {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    private fun isDeviceAdminActive(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val comp = ComponentName(this, NirapodDeviceAdminReceiver::class.java)
        return dpm.isAdminActive(comp)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
            val channel = NotificationChannel(
                STATUS_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun refreshNotificationNow() {
        if (!isForegroundStarted) return
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val quiet = quietNotificationsMode
        return NotificationCompat.Builder(this, STATUS_CHANNEL_ID)
            .setSmallIcon(
                if (quiet) android.R.drawable.stat_notify_sync_noanim
                else android.R.drawable.ic_lock_idle_lock,
            )
            .setContentTitle(
                getString(
                    if (quiet) R.string.notification_quiet_title
                    else R.string.notification_active_title,
                ),
            )
            .setContentText(
                getString(
                    if (quiet) R.string.notification_quiet_body
                    else R.string.notification_active_body,
                ),
            )
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(!quiet)
            .setVisibility(
                if (quiet) NotificationCompat.VISIBILITY_SECRET
                else NotificationCompat.VISIBILITY_PRIVATE,
            )
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        val app = application as ChildApplication
        activeCancellationToken?.cancel()
        if (isNetworkCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            isNetworkCallbackRegistered = false
        }
        if (isTamperReceiverRegistered) {
            runCatching { unregisterReceiver(tamperReceiver) }
            isTamperReceiverRegistered = false
        }
        runCatching { fusedClient?.removeLocationUpdates(fusedCallback) }
        runCatching { locationManager?.removeUpdates(legacyLocationListener) }
        app.webRtcSender.stop()
        LiveSessionService.stop(this)
        app.signaling.disconnect()
        heartbeatJob?.cancel()
        commandJob?.cancel()
        policySyncJob?.cancel()
        scope.cancel()
        if (!isShuttingDownIntentionally) {
            scheduleRestartAlarm()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
