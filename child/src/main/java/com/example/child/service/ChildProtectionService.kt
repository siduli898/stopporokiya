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
import com.example.child.data.ChildSignalCommand
import com.example.child.data.HeartbeatRequest
import com.example.child.data.LocationUploadRequest
import com.example.child.receiver.BootReceiver
import com.example.child.receiver.NirapodDeviceAdminReceiver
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
        private const val CHANNEL_ID = "astha_child_status"
        private const val NOTIF_ID = 4201
        private const val RESTART_REQUEST_CODE = 4299
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var commandJob: Job? = null
    private var policySyncJob: Job? = null
    private var pendingMode: String = "screen"
    private var pendingQuality: String = "eco_480p_10"
    private var currentIntervalSec: Int = 120

    private var locationManager: LocationManager? = null
    private var fusedClient: FusedLocationProviderClient? = null
    private var connectivityManager: ConnectivityManager? = null
    private var activeCancellationToken: CancellationTokenSource? = null
    private var isForegroundStarted = false
    private var isNetworkCallbackRegistered = false
    private var isShuttingDownIntentionally = false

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
        createNotificationChannel()
        ensureForeground()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        fusedClient = runCatching { LocationServices.getFusedLocationProviderClient(this) }.getOrNull()
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        registerNetworkWatcher()
        startLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        scope.launch {
            val app = application as ChildApplication
            val state = app.prefs.pairingState.first()
            val token = app.prefs.getDeviceToken()
            if (!state.isPaired || token.isEmpty()) {
                isShuttingDownIntentionally = true
                LiveSessionService.stop(this@ChildProtectionService)
                stopSelf()
                return@launch
            }
            currentIntervalSec = state.locationIntervalSec
            app.signaling.connect(state.vpsUrl, token)
            registerLocationUpdates(state.locationIntervalSec)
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

    private fun ensureForeground() {
        val fgType = resolveCalmForegroundType()
        val ok = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                buildNotification(),
                fgType,
            )
            true
        }.getOrDefault(false)
        if (ok) {
            isForegroundStarted = true
        } else if (!isForegroundStarted) {
            // Fallback to pure dataSync if location FGS type is blocked by OS state
            val fallbackType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            runCatching {
                ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), fallbackType)
                isForegroundStarted = true
            }.onFailure {
                Log.e(TAG, "Unable to start foreground protection service", it)
            }
        }
    }

    private fun resolveCalmForegroundType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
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
                                        if (modeSnapshot == "screen") {
                                            app.mediaProjectionData = null
                                        }
                                        LiveSessionService.stop(this@ChildProtectionService)
                                        app.signaling.sendStreamEnded(cmd.sessionId, reason)
                                    },
                                )
                            },
                            onFailed = { reason ->
                                if (modeSnapshot == "screen") {
                                    app.mediaProjectionData = null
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
                                app.webRtcSender.stop()
                                if (pendingMode == "screen") {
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
            }
        }
    }

    private suspend fun sendHeartbeatAndSync() {
        val app = application as ChildApplication
        val state = app.prefs.pairingState.first()
        if (!state.isPaired) return
        val battery = readBatteryStatus()
        val adminActive = isDeviceAdminActive()
        runCatching {
            app.apiFactory.service(state.vpsUrl).sendHeartbeat(
                HeartbeatRequest(
                    batteryPercent = battery.first,
                    isCharging = battery.second,
                    signalQuality = if (hasAnyLocationPermission()) "Good" else "No GPS",
                    deviceAdminActive = adminActive,
                    isOnline = true,
                ),
            )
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
                        message = "Got GPS fix, but could not upload it to the server.",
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
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(getString(R.string.notification_active_title))
            .setContentText(getString(R.string.notification_active_body))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        val app = application as ChildApplication
        activeCancellationToken?.cancel()
        if (isNetworkCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            isNetworkCallbackRegistered = false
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
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
