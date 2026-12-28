package com.example.child.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.child.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Dedicated foreground service for active on-demand family check-ins ONLY
 * (screen share, camera, or audio). Keeps the idle ChildProtectionService free
 * of camera/microphone/mediaProjection flags so Android never fires alarming
 * "recording/monitoring" notifications during normal phone calls or voice notes.
 */
class LiveSessionService : Service() {
    companion object {
        private const val CHANNEL_ID = "astha_live_checkin"
        private const val NOTIF_ID = 4202
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_HAS_PROJECTION = "extra_has_projection"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var pendingOnReady: ((micIncluded: Boolean) -> Unit)? = null

        @Volatile
        private var pendingOnFailed: ((String) -> Unit)? = null

        @Volatile
        private var activeMode: String = "screen"

        @Volatile
        private var activeHasProjection: Boolean = false

        fun start(
            context: Context,
            mode: String,
            hasProjection: Boolean = false,
            onReady: (micIncluded: Boolean) -> Unit,
            onFailed: (String) -> Unit = {},
        ) {
            if (mode == "screen" && !hasProjection) {
                onFailed("Screen sharing needs one-time approval on the child device first.")
                return
            }
            activeMode = mode
            activeHasProjection = hasProjection
            pendingOnReady = onReady
            pendingOnFailed = onFailed
            val intent = Intent(context, LiveSessionService::class.java).apply {
                putExtra(EXTRA_MODE, mode)
                putExtra(EXTRA_HAS_PROJECTION, hasProjection)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                val fail = pendingOnFailed
                pendingOnReady = null
                pendingOnFailed = null
                fail?.invoke(describeStartFailure(mode, err))
            }
        }

        fun stop(context: Context) {
            pendingOnReady = null
            pendingOnFailed = null
            activeHasProjection = false
            runCatching {
                context.stopService(Intent(context, LiveSessionService::class.java))
            }
        }

        private fun describeStartFailure(mode: String, err: Throwable?): String {
            return when {
                err is SecurityException && mode == "screen" ->
                    "Screen sharing needs fresh approval on the child device."
                err is SecurityException ->
                    "Required camera or microphone permission is missing on the child device."
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    err is android.app.ForegroundServiceStartNotAllowedException ->
                    "Android paused background ${if (mode == "screen") "screen sharing" else "live access"} — open Astha Bird once to resume."
                else -> "Could not start live check-in on the child device."
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: activeMode
        val hasProjection = intent?.getBooleanExtra(EXTRA_HAS_PROJECTION, activeHasProjection) ?: activeHasProjection
        activeMode = mode
        activeHasProjection = hasProjection

        val hasCam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        val primaryType = resolveForegroundType(mode, hasProjection, hasCam, hasMic)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && primaryType == 0) {
            val reason = when (mode) {
                "screen" -> "Screen sharing needs one-time approval on the child device first."
                "audio" -> "Microphone permission is not granted on the child device."
                else -> "Camera permission is not granted on the child device."
            }
            failAndStop(reason)
            return START_NOT_STICKY
        }

        var micIncluded = hasMic && (mode == "audio" || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && (primaryType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) != 0))
        var startError: Throwable? = null
        var started = runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(mode), primaryType)
        }.onFailure { startError = it }.isSuccess

        // If Android 14+ rejects combined media+mic from background, retry video/screen-only
        if (!started && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mode != "audio") {
            val videoOnlyType = resolveVideoOnlyForegroundType(mode, hasProjection, hasCam)
            if (videoOnlyType != 0 && videoOnlyType != primaryType) {
                started = runCatching {
                    ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(mode), videoOnlyType)
                }.onFailure { startError = it }.isSuccess
                if (started) {
                    micIncluded = false
                }
            }
        }

        if (!started) {
            failAndStop(describeStartFailure(mode, startError))
            return START_NOT_STICKY
        }

        val callback = pendingOnReady
        pendingOnReady = null
        pendingOnFailed = null
        if (callback != null) {
            scope.launch { callback(micIncluded) }
        }

        return START_NOT_STICKY
    }

    private fun failAndStop(reason: String) {
        val fail = pendingOnFailed
        pendingOnReady = null
        pendingOnFailed = null
        stopSelf()
        if (fail != null) {
            scope.launch { fail(reason) }
        }
    }

    private fun resolveForegroundType(
        mode: String,
        hasProjection: Boolean,
        hasCam: Boolean,
        hasMic: Boolean,
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return when (mode) {
            "screen" -> {
                if (!hasProjection) return 0
                var mask = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                if (hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                mask
            }
            "audio" -> {
                if (hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                }
            }
            else -> {
                var mask = 0
                if (hasCam && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                }
                if (hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    mask = mask or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                mask
            }
        }
    }

    private fun resolveVideoOnlyForegroundType(
        mode: String,
        hasProjection: Boolean,
        hasCam: Boolean,
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return when (mode) {
            "screen" -> if (hasProjection) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            "audio" -> 0
            else -> if (hasCam && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                0
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.live_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(mode: String): Notification {
        val textRes = when (mode) {
            "screen" -> R.string.live_session_screen
            "audio" -> R.string.live_session_audio
            else -> R.string.live_session_camera
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_online)
            .setContentTitle(getString(R.string.live_session_title))
            .setContentText(getString(textRes))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        pendingOnReady = null
        pendingOnFailed = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
