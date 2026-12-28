package com.example.child.webrtc

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjection
import androidx.core.content.ContextCompat
import com.example.child.data.IceServerDto
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import java.util.concurrent.atomic.AtomicBoolean
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * On-demand WebRTC publisher for Astha Child.
 * Streams Screen, Front/Rear Camera, or Mono Audio only while requested by the Parent.
 */
class WebRtcSenderManager(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val eglBase: EglBase by lazy { EglBase.create() }

    private val factory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions(),
        )
        PeerConnectionFactory.builder()
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .createPeerConnectionFactory()
    }

    private var peerConnection: PeerConnection? = null
    private var videoCapturer: VideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    var activeSessionId: String? = null
        private set

    fun startFromOffer(
        sessionId: String,
        mode: String,
        quality: String,
        offerSdp: String,
        iceServers: List<IceServerDto>,
        mediaProjectionData: Intent?,
        includeAudio: Boolean = true,
        onAnswerCreated: (String) -> Unit,
        onIceCandidate: (sdpMid: String, sdpMLineIndex: Int, candidate: String) -> Unit,
        onEnded: (String) -> Unit,
        onProjectionRevoked: () -> Unit = {},
    ) {
        stop()
        activeSessionId = sessionId
        val endedOnce = AtomicBoolean(false)
        val notifyEnded: (String) -> Unit = { reason ->
            if (endedOnce.compareAndSet(false, true)) {
                onEnded(reason)
            }
        }

        val servers = iceServers.ifEmpty {
            listOf(IceServerDto(urls = listOf("stun:stun.l.google.com:19302")))
        }.map { dto ->
            val b = PeerConnection.IceServer.builder(dto.urls)
            if (!dto.username.isNullOrBlank()) b.setUsername(dto.username)
            if (!dto.credential.isNullOrBlank()) b.setPassword(dto.credential)
            b.createIceServer()
        }

        val config = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        val pc = factory.createPeerConnection(
            config,
            object : PeerConnection.Observer {
                override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    if (state == PeerConnection.IceConnectionState.FAILED ||
                        state == PeerConnection.IceConnectionState.CLOSED
                    ) {
                        notifyEnded("Connection closed")
                    }
                }
                override fun onIceConnectionReceivingChange(r: Boolean) {}
                override fun onIceGatheringChange(g: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(c: IceCandidate?) {
                    c ?: return
                    onIceCandidate(c.sdpMid ?: "0", c.sdpMLineIndex, c.sdp)
                }
                override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
                override fun onAddStream(s: MediaStream?) {}
                override fun onRemoveStream(s: MediaStream?) {}
                override fun onDataChannel(d: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(r: RtpReceiver?, s: Array<out MediaStream>?) {}
            },
        ) ?: run {
            notifyEnded("Could not start live connection.")
            return
        }
        peerConnection = pc

        val hasMicPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (mode == "audio" && (!includeAudio || !hasMicPermission)) {
            notifyEnded("Microphone permission is not granted on the child device.")
            stop()
            return
        }

        // Attach audio only when explicitly allowed by foreground service & runtime permission
        if (includeAudio && hasMicPermission) {
            runCatching {
                val aSource = factory.createAudioSource(MediaConstraints())
                val aTrack = factory.createAudioTrack("astha_audio", aSource)
                audioSource = aSource
                audioTrack = aTrack
                pc.addTrack(aTrack, listOf("astha_stream"))
            }
        }

        // Optional video track for Screen or Camera mode
        val isEco = quality.startsWith("eco")
        val width = if (isEco) 480 else 720
        val height = if (isEco) 640 else 1280
        val fps = if (isEco) 10 else 15

        if (mode == "camera_front" || mode == "camera_back") {
            val capturer = createCameraCapturer(preferFront = mode == "camera_front")
            if (capturer != null) {
                val ok = runCatching {
                    startVideoTrack(pc, capturer, width, height, fps)
                }.isSuccess
                if (!ok) {
                    notifyEnded("Camera could not be started on the child device.")
                    stop()
                    return
                }
            } else {
                notifyEnded("Camera permission not granted or camera unavailable.")
                stop()
                return
            }
        } else if (mode == "screen" && mediaProjectionData != null) {
            val capturer = ScreenCapturerAndroid(
                mediaProjectionData,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        onProjectionRevoked()
                        notifyEnded("Screen sharing stopped on child device.")
                        stop()
                    }
                },
            )
            val started = runCatching {
                startVideoTrack(pc, capturer, width, height, fps)
            }
            if (started.isFailure) {
                onProjectionRevoked()
                notifyEnded("Screen sharing needs fresh approval on the child device.")
                stop()
                return
            }
        } else if (mode == "screen") {
            notifyEnded("Screen sharing permission not granted yet on child device.")
            stop()
            return
        }

        val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription?) {}
                override fun onSetSuccess() {
                    pc.createAnswer(
                        object : SdpObserver {
                            override fun onCreateSuccess(answer: SessionDescription?) {
                                answer ?: return
                                pc.setLocalDescription(
                                    object : SdpObserver {
                                        override fun onCreateSuccess(p0: SessionDescription?) {}
                                        override fun onSetSuccess() = onAnswerCreated(answer.description)
                                        override fun onCreateFailure(e: String?) {}
                                        override fun onSetFailure(e: String?) = notifyEnded(e ?: "Failed local SDP")
                                    },
                                    answer,
                                )
                            }
                            override fun onSetSuccess() {}
                            override fun onCreateFailure(e: String?) = notifyEnded(e ?: "Failed answer creation")
                            override fun onSetFailure(e: String?) {}
                        },
                        MediaConstraints(),
                    )
                }
                override fun onCreateFailure(e: String?) {}
                override fun onSetFailure(e: String?) = notifyEnded(e ?: "Invalid remote offer")
            },
            remoteOffer,
        )
    }

    private fun startVideoTrack(
        pc: PeerConnection,
        capturer: VideoCapturer,
        width: Int,
        height: Int,
        fps: Int,
    ) {
        val helper = SurfaceTextureHelper.create("AsthaCaptureThread", eglBase.eglBaseContext)
        val vSource = factory.createVideoSource(capturer.isScreencast)
        capturer.initialize(helper, appContext, vSource.capturerObserver)
        capturer.startCapture(width, height, fps)
        val vTrack = factory.createVideoTrack("astha_video", vSource)
        surfaceHelper = helper
        videoCapturer = capturer
        videoSource = vSource
        videoTrack = vTrack
        pc.addTrack(vTrack, listOf("astha_stream"))
    }

    private fun createCameraCapturer(preferFront: Boolean): VideoCapturer? {
        val enumerator = Camera2Enumerator(appContext)
        val preferred = enumerator.deviceNames.firstOrNull {
            if (preferFront) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
        } ?: enumerator.deviceNames.firstOrNull()
        return preferred?.let { enumerator.createCapturer(it, null) }
    }

    fun switchCamera() {
        (videoCapturer as? CameraVideoCapturer)?.switchCamera(null)
    }

    fun updateQuality(quality: String) {
        val isEco = quality.startsWith("eco")
        val width = if (isEco) 480 else 720
        val height = if (isEco) 640 else 1280
        val fps = if (isEco) 10 else 15
        runCatching { videoCapturer?.changeCaptureFormat(width, height, fps) }
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun stop() {
        activeSessionId = null
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceHelper?.dispose() }
        surfaceHelper = null
        runCatching { videoTrack?.dispose() }
        videoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { audioTrack?.dispose() }
        audioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching {
            peerConnection?.close()
            peerConnection?.dispose()
        }
        peerConnection = null
    }
}
