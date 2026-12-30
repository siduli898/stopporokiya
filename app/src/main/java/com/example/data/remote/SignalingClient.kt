package com.example.data.remote

import com.example.core.util.Formatters
import com.example.data.model.ConnectionState
import com.example.data.model.StreamMode
import com.example.data.model.VideoQualityPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder

sealed class SignalEvent {
    data class DevicePaired(val deviceId: String, val name: String) : SignalEvent()
    data class DeviceStatus(
        val deviceId: String,
        val isOnline: Boolean,
        val batteryPercent: Int,
        val isCharging: Boolean,
        val signalQuality: String,
        val deviceAdminActive: Boolean,
        val timestampMs: Long,
        val deviceOwnerActive: Boolean = false,
        val usageAccessGranted: Boolean = false,
    ) : SignalEvent()
    data class LocationUpdate(
        val deviceId: String,
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float,
        val speedMps: Float,
        val addressLabel: String?,
        val recordedAtMs: Long,
    ) : SignalEvent()
    data class WebRtcAnswer(val deviceId: String, val sessionId: String, val sdp: String) : SignalEvent()
    data class WebRtcIce(
        val deviceId: String,
        val sessionId: String,
        val sdpMid: String,
        val sdpMLineIndex: Int,
        val candidate: String,
    ) : SignalEvent()
    data class AudioLevel(val deviceId: String, val sessionId: String, val level: Float) : SignalEvent()
    data class NotificationReceived(
        val id: Long,
        val deviceId: String,
        val packageName: String,
        val appLabel: String,
        val title: String,
        val textPreview: String,
        val postedAtMs: Long,
    ) : SignalEvent()
    data class StreamEnded(val deviceId: String, val sessionId: String, val reason: String) : SignalEvent()
    data class GeofenceAlert(
        val zoneId: String,
        val zoneName: String,
        val deviceId: String,
        val deviceName: String,
        val transition: String,
        val latitude: Double,
        val longitude: Double,
        val distanceMeters: Int,
        val occurredAtMs: Long,
    ) : SignalEvent()
    data class LocationStatus(
        val deviceId: String,
        val status: String,
        val message: String,
        val occurredAtMs: Long,
    ) : SignalEvent()
    data class AlertReceived(
        val id: String,
        val deviceId: String,
        val deviceName: String,
        val type: String,
        val severity: String,
        val title: String,
        val message: String,
        val isRead: Boolean,
        val occurredAtMs: Long,
    ) : SignalEvent()
    data class LockStateChanged(
        val deviceId: String,
        val isLocked: Boolean,
        val lockMessage: String?,
        val lockCallbackNumber: String?,
        val lockedAtMs: Long,
    ) : SignalEvent()
    data class UsageUpdated(
        val deviceId: String,
        val reportDate: String,
        val totalScreenTimeMs: Long,
        val updatedAtMs: Long,
    ) : SignalEvent()
    data class CoParentJoined(
        val deviceId: String,
        val coParentName: String,
        val coParentEmail: String,
    ) : SignalEvent()
    data class CoParentRevoked(
        val deviceId: String,
    ) : SignalEvent()
}

/** Lightweight OkHttp WebSocket client for VPS signaling, live GPS, and WebRTC negotiation. */
class SignalingClient(
    private val okHttpClient: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(ConnectionState.NOT_CONFIGURED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<SignalEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<SignalEvent> = _events.asSharedFlow()

    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var shouldReconnect = false
    private var currentBaseUrl: String = ""
    private var currentToken: String = ""
    private var attempt = 0

    fun connect(vpsBaseUrl: String, accessToken: String) {
        if (vpsBaseUrl.isBlank() || accessToken.isBlank()) {
            _connectionState.value = ConnectionState.NOT_CONFIGURED
            return
        }
        if (currentBaseUrl == vpsBaseUrl && currentToken == accessToken && webSocket != null) {
            return
        }
        disconnect()
        currentBaseUrl = vpsBaseUrl
        currentToken = accessToken
        shouldReconnect = true
        attempt = 0
        openSocket()
    }

    private fun openSocket() {
        val encodedToken = runCatching { URLEncoder.encode(currentToken, "UTF-8") }.getOrDefault(currentToken)
        val wsUrl = "${Formatters.toWebSocketUrl(currentBaseUrl)}?token=$encodedToken"
        _connectionState.value = if (attempt == 0) ConnectionState.CONNECTING else ConnectionState.RECONNECTING

        val request = Request.Builder().url(wsUrl).build()
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                attempt = 0
                _connectionState.value = ConnectionState.CONNECTED
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parseAndEmit(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                this@SignalingClient.webSocket = null
                _connectionState.value = ConnectionState.OFFLINE
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                this@SignalingClient.webSocket = null
                if (shouldReconnect) {
                    _connectionState.value = ConnectionState.RECONNECTING
                    scheduleReconnect()
                } else {
                    _connectionState.value = ConnectionState.OFFLINE
                }
            }
        })
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        reconnectJob?.cancel()
        val delayMs = (2_000L shl attempt.coerceAtMost(4)).coerceAtMost(30_000L)
        attempt += 1
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldReconnect && webSocket == null) {
                openSocket()
            }
        }
    }

    fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "Client closed")
        webSocket = null
        currentBaseUrl = ""
        currentToken = ""
        _connectionState.value = ConnectionState.NOT_CONFIGURED
    }

    private fun sendJson(obj: JSONObject): Boolean {
        val socket = webSocket ?: return false
        return socket.send(obj.toString())
    }

    fun requestStream(
        deviceId: String,
        sessionId: String,
        mode: StreamMode,
        quality: VideoQualityPreset,
    ): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "stream.request")
                put("deviceId", deviceId)
                put("sessionId", sessionId)
                put("mode", mode.wireValue)
                put("quality", quality.wireValue)
                put("maxBitrateKbps", quality.maxBitrateKbps)
            },
        )
    }

    fun sendWebRtcOffer(deviceId: String, sessionId: String, sdp: String): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "webrtc.offer")
                put("deviceId", deviceId)
                put("sessionId", sessionId)
                put("sdp", sdp)
            },
        )
    }

    fun sendIceCandidate(
        deviceId: String,
        sessionId: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String,
    ): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "webrtc.ice")
                put("deviceId", deviceId)
                put("sessionId", sessionId)
                put("sdpMid", sdpMid)
                put("sdpMLineIndex", sdpMLineIndex)
                put("candidate", candidate)
            },
        )
    }

    fun sendStreamCommand(deviceId: String, sessionId: String, command: String, value: String? = null): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "stream.command")
                put("deviceId", deviceId)
                put("sessionId", sessionId)
                put("command", command)
                if (value != null) put("value", value)
            },
        )
    }

    fun pingLocation(deviceId: String): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "location.ping")
                put("deviceId", deviceId)
            },
        )
    }

    fun setLocationInterval(deviceId: String, intervalSec: Int): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "location.interval")
                put("deviceId", deviceId)
                put("intervalSec", intervalSec)
            },
        )
    }

    fun requestUsageReport(deviceId: String): Boolean {
        return sendJson(
            JSONObject().apply {
                put("type", "usage.request")
                put("deviceId", deviceId)
            },
        )
    }

    private fun parseAndEmit(raw: String) {
        runCatching {
            val json = JSONObject(raw)
            when (json.optString("type")) {
                "device.paired" -> _events.tryEmit(
                    SignalEvent.DevicePaired(
                        deviceId = json.optString("deviceId"),
                        name = json.optString("name", "Child Device"),
                    ),
                )
                "device.status" -> _events.tryEmit(
                    SignalEvent.DeviceStatus(
                        deviceId = json.optString("deviceId"),
                        isOnline = json.optBoolean("isOnline", false),
                        batteryPercent = json.optInt("batteryPercent", 0),
                        isCharging = json.optBoolean("isCharging", false),
                        signalQuality = json.optString("signalQuality", "Fair"),
                        deviceAdminActive = json.optBoolean("deviceAdminActive", false),
                        timestampMs = json.optLong("timestampMs", System.currentTimeMillis()),
                        deviceOwnerActive = json.optBoolean("deviceOwnerActive", false),
                        usageAccessGranted = json.optBoolean("usageAccessGranted", false),
                    ),
                )
                "location.update" -> _events.tryEmit(
                    SignalEvent.LocationUpdate(
                        deviceId = json.optString("deviceId"),
                        latitude = json.optDouble("latitude"),
                        longitude = json.optDouble("longitude"),
                        accuracyMeters = json.optDouble("accuracyMeters", 0.0).toFloat(),
                        speedMps = json.optDouble("speedMps", 0.0).toFloat(),
                        addressLabel = json.optString("addressLabel").takeIf { it.isNotBlank() },
                        recordedAtMs = json.optLong("recordedAtMs", System.currentTimeMillis()),
                    ),
                )
                "webrtc.answer" -> _events.tryEmit(
                    SignalEvent.WebRtcAnswer(
                        deviceId = json.optString("deviceId"),
                        sessionId = json.optString("sessionId"),
                        sdp = json.optString("sdp"),
                    ),
                )
                "webrtc.ice" -> _events.tryEmit(
                    SignalEvent.WebRtcIce(
                        deviceId = json.optString("deviceId"),
                        sessionId = json.optString("sessionId"),
                        sdpMid = json.optString("sdpMid"),
                        sdpMLineIndex = json.optInt("sdpMLineIndex", 0),
                        candidate = json.optString("candidate"),
                    ),
                )
                "audio.level" -> _events.tryEmit(
                    SignalEvent.AudioLevel(
                        deviceId = json.optString("deviceId"),
                        sessionId = json.optString("sessionId"),
                        level = json.optDouble("level", 0.0).toFloat().coerceIn(0f, 1f),
                    ),
                )
                "notification.new" -> _events.tryEmit(
                    SignalEvent.NotificationReceived(
                        id = json.optLong("id", System.currentTimeMillis()),
                        deviceId = json.optString("deviceId"),
                        packageName = json.optString("packageName"),
                        appLabel = json.optString("appLabel", "App"),
                        title = json.optString("title"),
                        textPreview = json.optString("textPreview"),
                        postedAtMs = json.optLong("postedAtMs", System.currentTimeMillis()),
                    ),
                )
                "stream.ended" -> _events.tryEmit(
                    SignalEvent.StreamEnded(
                        deviceId = json.optString("deviceId"),
                        sessionId = json.optString("sessionId"),
                        reason = json.optString("reason", "Session ended by device"),
                    ),
                )
                "geofence.alert" -> _events.tryEmit(
                    SignalEvent.GeofenceAlert(
                        zoneId = json.optString("zoneId"),
                        zoneName = json.optString("zoneName", "Safe Zone"),
                        deviceId = json.optString("deviceId"),
                        deviceName = json.optString("deviceName", "Child Device"),
                        transition = json.optString("transition", "exit"),
                        latitude = json.optDouble("latitude", 0.0),
                        longitude = json.optDouble("longitude", 0.0),
                        distanceMeters = json.optInt("distanceMeters", 0),
                        occurredAtMs = json.optLong("occurredAtMs", System.currentTimeMillis()),
                    ),
                )
                "location.status" -> _events.tryEmit(
                    SignalEvent.LocationStatus(
                        deviceId = json.optString("deviceId"),
                        status = json.optString("status", "unknown"),
                        message = json.optString("message"),
                        occurredAtMs = json.optLong("occurredAtMs", System.currentTimeMillis()),
                    ),
                )
                "alert.new" -> {
                    val a = json.optJSONObject("alert") ?: json
                    _events.tryEmit(
                        SignalEvent.AlertReceived(
                            id = a.optString("id", System.currentTimeMillis().toString()),
                            deviceId = a.optString("deviceId"),
                            deviceName = a.optString("deviceName", "Child Device"),
                            type = a.optString("type", "INFO"),
                            severity = a.optString("severity", "INFO"),
                            title = a.optString("title", "Safety alert"),
                            message = a.optString("message"),
                            isRead = a.optBoolean("isRead", false),
                            occurredAtMs = a.optLong("occurredAtMs", System.currentTimeMillis()),
                        ),
                    )
                }
                "lock.state" -> _events.tryEmit(
                    SignalEvent.LockStateChanged(
                        deviceId = json.optString("deviceId"),
                        isLocked = json.optBoolean("isLocked", false),
                        lockMessage = json.optString("lockMessage").takeIf { it.isNotBlank() && it != "null" },
                        lockCallbackNumber = json.optString("lockCallbackNumber").takeIf { it.isNotBlank() && it != "null" },
                        lockedAtMs = json.optLong("lockedAtMs", 0L),
                    ),
                )
                "usage.updated" -> _events.tryEmit(
                    SignalEvent.UsageUpdated(
                        deviceId = json.optString("deviceId"),
                        reportDate = json.optString("reportDate"),
                        totalScreenTimeMs = json.optLong("totalScreenTimeMs", 0L),
                        updatedAtMs = json.optLong("updatedAtMs", System.currentTimeMillis()),
                    ),
                )
                "coparent.joined" -> _events.tryEmit(
                    SignalEvent.CoParentJoined(
                        deviceId = json.optString("deviceId"),
                        coParentName = json.optString("coParentName"),
                        coParentEmail = json.optString("coParentEmail"),
                    ),
                )
                "coparent.revoked" -> _events.tryEmit(
                    SignalEvent.CoParentRevoked(
                        deviceId = json.optString("deviceId"),
                    ),
                )
            }
        }
    }
}
