package com.example.child.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.child.ChildApplication
import com.example.child.R
import com.example.child.data.ChildSignalCommand
import com.example.child.data.HeartbeatRequest
import com.example.child.data.LocationUploadRequest
import com.example.child.receiver.NirapodDeviceAdminReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Low-battery foreground service for Nirapod Child.
 * Manages WebSocket signaling, periodic battery/admin heartbeats, adaptive GPS reports,
 * and on-demand WebRTC media publishing.
 */
class ChildProtectionService : Service() {
    companion object {
        private const val CHANNEL_ID = "nirapod_child_status"
        private const val NOTIF_ID = 4201
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var commandJob: Job? = null
    private var policySyncJob: Job? = null
    private var pendingMode: String = "screen"
    private var pendingQuality: String = "eco_480p_10"
    private var locationManager: LocationManager? = null

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            uploadLocation(location)
        }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        startLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scope.launch {
            val app = application as ChildApplication
            val state = app.prefs.pairingState.first()
            val token = app.prefs.getDeviceToken()
            if (!state.isPaired || token.isEmpty()) {
                stopSelf()
                return@launch
            }
            app.signaling.connect(state.vpsUrl, token)
            registerLocationUpdates(state.locationIntervalSec)
        }
        return START_STICKY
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
                        val state = app.prefs.pairingState.first()
                        val iceResp = runCatching {
                            app.apiFactory.service(state.vpsUrl).getIceServers().body()?.iceServers.orEmpty()
                        }.getOrDefault(emptyList())
                        app.webRtcSender.startFromOffer(
                            sessionId = cmd.sessionId,
                            mode = pendingMode,
                            quality = pendingQuality,
                            offerSdp = cmd.sdp,
                            iceServers = iceResp,
                            mediaProjectionData = app.mediaProjectionData,
                            onAnswerCreated = { sdp -> app.signaling.sendAnswer(cmd.sessionId, sdp) },
                            onIceCandidate = { mid, idx, cand -> app.signaling.sendIce(cmd.sessionId, mid, idx, cand) },
                            onEnded = { reason ->
                                if (pendingMode == "screen") {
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
                            }
                            "switch_camera" -> app.webRtcSender.switchCamera()
                            "quality" -> cmd.value?.let {
                                pendingQuality = it
                                app.webRtcSender.updateQuality(it)
                            }
                        }
                    }
                    ChildSignalCommand.LocationPing -> pushLastKnownLocation()
                    is ChildSignalCommand.LocationInterval -> {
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
                    signalQuality = "Good",
                    deviceAdminActive = adminActive,
                    isOnline = true,
                ),
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationUpdates(intervalSec: Int) {
        val lm = locationManager ?: return
        runCatching { lm.removeUpdates(locationListener) }
        val minTimeMs = (intervalSec.coerceAtLeast(15) * 1000L)
        runCatching {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, minTimeMs, 20f, locationListener, mainLooper)
            }
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, minTimeMs, 20f, locationListener, mainLooper)
            }
        }
        pushLastKnownLocation()
    }

    @SuppressLint("MissingPermission")
    private fun pushLastKnownLocation() {
        val lm = locationManager ?: return
        val best = runCatching {
            listOfNotNull(
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER),
                lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
            ).maxByOrNull { it.time }
        }.getOrNull() ?: return
        uploadLocation(best)
    }

    private fun uploadLocation(loc: Location) {
        val app = application as ChildApplication
        scope.launch {
            runCatching {
                val state = app.prefs.pairingState.first()
                if (!state.isPaired) return@launch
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
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.notification_active_title))
            .setContentText(getString(R.string.notification_active_body))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        val app = application as ChildApplication
        runCatching { locationManager?.removeUpdates(locationListener) }
        app.webRtcSender.stop()
        app.signaling.disconnect()
        heartbeatJob?.cancel()
        commandJob?.cancel()
        policySyncJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
