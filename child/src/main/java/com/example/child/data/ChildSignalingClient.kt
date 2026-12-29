package com.example.child.data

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

sealed class ChildSignalCommand {
    data class StreamRequest(val sessionId: String, val mode: String, val quality: String, val maxBitrateKbps: Int) : ChildSignalCommand()
    data class WebRtcOffer(val sessionId: String, val sdp: String) : ChildSignalCommand()
    data class WebRtcIce(val sessionId: String, val sdpMid: String, val sdpMLineIndex: Int, val candidate: String) : ChildSignalCommand()
    data class StreamCommand(val sessionId: String, val command: String, val value: String?) : ChildSignalCommand()
    data object LocationPing : ChildSignalCommand()
    data class LocationInterval(val intervalSec: Int) : ChildSignalCommand()
    data class GuardPolicy(val antiUninstallEnabled: Boolean) : ChildSignalCommand()
    data object PinUpdated : ChildSignalCommand()
    data class DeviceLock(val message: String, val callbackNumber: String, val lockedAtMs: Long) : ChildSignalCommand()
    data object DeviceUnlock : ChildSignalCommand()
    data object UsageRequest : ChildSignalCommand()
}

class ChildSignalingClient(
    private val okHttp: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var shouldReconnect = false
    private var baseUrl = ""
    private var token = ""
    private var attempt = 0

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _commands = MutableSharedFlow<ChildSignalCommand>(extraBufferCapacity = 64)
    val commands: SharedFlow<ChildSignalCommand> = _commands.asSharedFlow()

    fun connect(vpsBaseUrl: String, deviceToken: String) {
        if (vpsBaseUrl.isBlank() || deviceToken.isBlank()) return
        if (baseUrl == vpsBaseUrl && token == deviceToken && socket != null) return
        disconnect()
        baseUrl = vpsBaseUrl.trimEnd('/')
        token = deviceToken
        shouldReconnect = true
        attempt = 0
        open()
    }

    private fun open() {
        val wsBase = baseUrl.replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "wss://")
        val encoded = runCatching { URLEncoder.encode(token, "UTF-8") }.getOrDefault(token)
        val req = Request.Builder().url("$wsBase/ws/signal?token=$encoded").build()
        socket = okHttp.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                attempt = 0
                _isConnected.value = true
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parse(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socket = null
                _isConnected.value = false
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socket = null
                _isConnected.value = false
                if (code == 4002) {
                    shouldReconnect = false
                } else {
                    scheduleReconnect()
                }
            }
        })
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        reconnectJob?.cancel()
        val waitMs = (3_000L shl attempt.coerceAtMost(4)).coerceAtMost(45_000L)
        attempt += 1
        reconnectJob = scope.launch {
            delay(waitMs)
            if (shouldReconnect && socket == null) open()
        }
    }

    fun reconnectNow() {
        if (!shouldReconnect || baseUrl.isBlank() || token.isBlank()) return
        if (socket != null && _isConnected.value) return
        reconnectJob?.cancel()
        attempt = 0
        runCatching { socket?.cancel() }
        socket = null
        open()
    }

    fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        socket?.close(1000, "Closed")
        socket = null
        _isConnected.value = false
        baseUrl = ""
        token = ""
    }

    fun sendAnswer(sessionId: String, sdp: String) {
        send(JSONObject().put("type", "webrtc.answer").put("sessionId", sessionId).put("sdp", sdp))
    }

    fun sendIce(sessionId: String, sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        send(
            JSONObject()
                .put("type", "webrtc.ice")
                .put("sessionId", sessionId)
                .put("sdpMid", sdpMid)
                .put("sdpMLineIndex", sdpMLineIndex)
                .put("candidate", candidate),
        )
    }

    fun sendStreamEnded(sessionId: String, reason: String) {
        send(JSONObject().put("type", "stream.ended").put("sessionId", sessionId).put("reason", reason))
    }

    fun sendAudioLevel(sessionId: String, level: Float) {
        send(JSONObject().put("type", "audio.level").put("sessionId", sessionId).put("level", level.toDouble()))
    }

    fun sendLocationStatus(status: String, message: String) {
        send(
            JSONObject()
                .put("type", "location.status")
                .put("status", status)
                .put("message", message)
                .put("occurredAtMs", System.currentTimeMillis()),
        )
    }

    fun sendLockState(isLocked: Boolean) {
        send(
            JSONObject()
                .put("type", "lock.state")
                .put("isLocked", isLocked),
        )
    }

    private fun send(json: JSONObject) {
        socket?.send(json.toString())
    }

    private fun parse(raw: String) {
        runCatching {
            val j = JSONObject(raw)
            when (j.optString("type")) {
                "stream.request" -> _commands.tryEmit(
                    ChildSignalCommand.StreamRequest(
                        sessionId = j.optString("sessionId"),
                        mode = j.optString("mode", "screen"),
                        quality = j.optString("quality", "eco_480p_10"),
                        maxBitrateKbps = j.optInt("maxBitrateKbps", 400),
                    ),
                )
                "webrtc.offer" -> _commands.tryEmit(
                    ChildSignalCommand.WebRtcOffer(
                        sessionId = j.optString("sessionId"),
                        sdp = j.optString("sdp"),
                    ),
                )
                "webrtc.ice" -> _commands.tryEmit(
                    ChildSignalCommand.WebRtcIce(
                        sessionId = j.optString("sessionId"),
                        sdpMid = j.optString("sdpMid"),
                        sdpMLineIndex = j.optInt("sdpMLineIndex", 0),
                        candidate = j.optString("candidate"),
                    ),
                )
                "stream.command" -> _commands.tryEmit(
                    ChildSignalCommand.StreamCommand(
                        sessionId = j.optString("sessionId"),
                        command = j.optString("command"),
                        value = j.optString("value").takeIf { it.isNotBlank() },
                    ),
                )
                "location.ping" -> _commands.tryEmit(ChildSignalCommand.LocationPing)
                "location.interval" -> _commands.tryEmit(
                    ChildSignalCommand.LocationInterval(j.optInt("intervalSec", 120)),
                )
                "guard.policy" -> _commands.tryEmit(
                    ChildSignalCommand.GuardPolicy(j.optBoolean("antiUninstallEnabled", false)),
                )
                "guard.pin_updated" -> _commands.tryEmit(ChildSignalCommand.PinUpdated)
                "device.lock" -> _commands.tryEmit(
                    ChildSignalCommand.DeviceLock(
                        message = j.optString("message", "Phone locked by parent. Please return home or call immediately."),
                        callbackNumber = j.optString("callbackNumber", ""),
                        lockedAtMs = j.optLong("lockedAtMs", System.currentTimeMillis()),
                    ),
                )
                "device.unlock" -> _commands.tryEmit(ChildSignalCommand.DeviceUnlock)
                "usage.request" -> _commands.tryEmit(ChildSignalCommand.UsageRequest)
            }
        }
    }
}
