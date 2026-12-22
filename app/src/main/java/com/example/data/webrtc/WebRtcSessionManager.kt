package com.example.data.webrtc

import android.content.Context
import com.example.data.model.IceServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

enum class RtcPeerState(val label: String) {
    IDLE("Idle"),
    NEGOTIATING("Connecting…"),
    CONNECTING("Establishing stream…"),
    CONNECTED("Live"),
    DISCONNECTED("Reconnecting…"),
    FAILED("Connection failed"),
    CLOSED("Session ended"),
}

/**
 * Receive-only P2P WebRTC session manager for the Parent App.
 * Uses stream-webrtc-android (API 24+) to render child screen/camera VideoTrack
 * and play Opus mono AudioTrack with low battery and VPS relay overhead.
 */
class WebRtcSessionManager(
    context: Context,
) {
    private val appContext = context.applicationContext

    val eglBase: EglBase by lazy { EglBase.create() }

    private val peerConnectionFactory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions(),
        )
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        PeerConnectionFactory.builder()
            .setVideoDecoderFactory(decoderFactory)
            .setVideoEncoderFactory(encoderFactory)
            .createPeerConnectionFactory()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var statsJob: Job? = null

    private var peerConnection: PeerConnection? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null
    private var attachedRenderer: SurfaceViewRenderer? = null

    private val _peerState = MutableStateFlow(RtcPeerState.IDLE)
    val peerState: StateFlow<RtcPeerState> = _peerState.asStateFlow()

    private val _hasVideoFrame = MutableStateFlow(false)
    val hasVideoFrame: StateFlow<Boolean> = _hasVideoFrame.asStateFlow()

    private val _remoteAudioLevel = MutableStateFlow(0.08f)
    val remoteAudioLevel: StateFlow<Float> = _remoteAudioLevel.asStateFlow()

    fun startReceiveSession(
        iceServerConfigs: List<IceServerConfig>,
        receiveVideo: Boolean,
        onLocalOfferCreated: (String) -> Unit,
        onLocalIceCandidate: (sdpMid: String, sdpMLineIndex: Int, candidate: String) -> Unit,
        onFailure: (String) -> Unit,
    ) {
        releaseSession()
        _peerState.value = RtcPeerState.NEGOTIATING
        _hasVideoFrame.value = false

        val servers = iceServerConfigs.ifEmpty {
            listOf(IceServerConfig(urls = listOf("stun:stun.l.google.com:19302")))
        }.map { cfg ->
            val builder = PeerConnection.IceServer.builder(cfg.urls)
            if (!cfg.username.isNullOrBlank()) builder.setUsername(cfg.username)
            if (!cfg.credential.isNullOrBlank()) builder.setPassword(cfg.credential)
            builder.createIceServer()
        }

        val rtcConfig = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = peerConnectionFactory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {}

                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    _peerState.value = when (state) {
                        PeerConnection.IceConnectionState.CHECKING -> RtcPeerState.CONNECTING
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED,
                        -> {
                            startAudioLevelPolling()
                            RtcPeerState.CONNECTED
                        }
                        PeerConnection.IceConnectionState.DISCONNECTED -> RtcPeerState.DISCONNECTED
                        PeerConnection.IceConnectionState.FAILED -> RtcPeerState.FAILED
                        PeerConnection.IceConnectionState.CLOSED -> RtcPeerState.CLOSED
                        else -> _peerState.value
                    }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}

                override fun onIceCandidate(candidate: IceCandidate?) {
                    candidate ?: return
                    onLocalIceCandidate(candidate.sdpMid ?: "0", candidate.sdpMLineIndex, candidate.sdp)
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: DataChannel?) {}
                override fun onRenegotiationNeeded() {}

                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track() ?: return
                    when (track) {
                        is VideoTrack -> {
                            remoteVideoTrack = track
                            track.setEnabled(true)
                            attachedRenderer?.let { renderer ->
                                track.addSink(renderer)
                                _hasVideoFrame.value = true
                            }
                        }
                        is AudioTrack -> {
                            remoteAudioTrack = track
                            track.setEnabled(true)
                        }
                    }
                }
            },
        )

        if (pc == null) {
            _peerState.value = RtcPeerState.FAILED
            onFailure("Could not start live connection.")
            return
        }

        peerConnection = pc

        val recvOnly = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        if (receiveVideo) {
            pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, recvOnly)
        }
        pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, recvOnly)

        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(
                MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (receiveVideo) "true" else "false"),
            )
        }

        pc.createOffer(
            object : SdpObserver {
                override fun onCreateSuccess(desc: SessionDescription?) {
                    desc ?: return
                    pc.setLocalDescription(
                        object : SdpObserver {
                            override fun onCreateSuccess(p0: SessionDescription?) {}
                            override fun onSetSuccess() {
                                onLocalOfferCreated(desc.description)
                            }
                            override fun onCreateFailure(error: String?) {}
                            override fun onSetFailure(error: String?) {
                                _peerState.value = RtcPeerState.FAILED
                                onFailure(error ?: "Failed to apply local SDP")
                            }
                        },
                        desc,
                    )
                }

                override fun onSetSuccess() {}
                override fun onCreateFailure(error: String?) {
                    _peerState.value = RtcPeerState.FAILED
                    onFailure(error ?: "Could not start live session.")
                }
                override fun onSetFailure(error: String?) {}
            },
            constraints,
        )
    }

    fun applyRemoteAnswer(sdp: String) {
        val pc = peerConnection ?: return
        val answer = SessionDescription(SessionDescription.Type.ANSWER, sdp)
        pc.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription?) {}
                override fun onSetSuccess() {
                    _peerState.value = RtcPeerState.CONNECTING
                }
                override fun onCreateFailure(error: String?) {}
                override fun onSetFailure(error: String?) {
                    _peerState.value = RtcPeerState.FAILED
                }
            },
            answer,
        )
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        val pc = peerConnection ?: return
        pc.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun attachVideoRenderer(renderer: SurfaceViewRenderer) {
        attachedRenderer = renderer
        remoteVideoTrack?.let { track ->
            track.addSink(renderer)
            _hasVideoFrame.value = true
        }
    }

    fun detachVideoRenderer(renderer: SurfaceViewRenderer) {
        remoteVideoTrack?.removeSink(renderer)
        if (attachedRenderer == renderer) {
            attachedRenderer = null
        }
    }

    fun setAudioMuted(muted: Boolean) {
        remoteAudioTrack?.setEnabled(!muted)
    }

    private fun startAudioLevelPolling() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (peerConnection != null) {
                val pc = peerConnection ?: break
                pc.getStats { report ->
                    var foundLevel: Float? = null
                    for (stat in report.statsMap.values) {
                        if (stat.type == "inbound-rtp" && stat.members["kind"] == "audio") {
                            val raw = (stat.members["audioLevel"] as? Number)?.toDouble()
                            if (raw != null) {
                                // Gentle perceptual boost so quiet speech animates clearly
                                foundLevel = Math.sqrt(raw.coerceIn(0.0, 1.0)).toFloat().coerceIn(0.08f, 1f)
                                break
                            }
                        }
                    }
                    if (foundLevel != null) {
                        _remoteAudioLevel.value = foundLevel
                    }
                }
                delay(220L)
            }
        }
    }

    fun releaseSession() {
        statsJob?.cancel()
        statsJob = null
        attachedRenderer?.let { renderer ->
            remoteVideoTrack?.removeSink(renderer)
        }
        remoteVideoTrack = null
        remoteAudioTrack = null
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnection = null
        _hasVideoFrame.value = false
        _remoteAudioLevel.value = 0.08f
        _peerState.value = RtcPeerState.IDLE
    }
}
