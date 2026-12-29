package com.example.ui.screens

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.SpeakerPhone
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.util.Formatters
import com.example.data.model.StreamMode
import com.example.data.webrtc.RtcPeerState
import com.example.ui.components.LiveWaveformVisualizer
import com.example.ui.components.rememberNirapodHaptics
import com.example.ui.theme.LiveVideoScrim
import com.example.ui.theme.OnlineDotGreen
import com.example.ui.theme.TabularNumericStyle
import com.example.ui.theme.ambientSageBackdrop
import com.example.ui.viewmodel.LiveSessionUiState
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

@Composable
fun LiveSessionScreen(
    state: LiveSessionUiState,
    rtcPeerState: RtcPeerState,
    hasVideoFrame: Boolean,
    eglBase: EglBase,
    onAttachRenderer: (SurfaceViewRenderer) -> Unit,
    onDetachRenderer: (SurfaceViewRenderer) -> Unit,
    onToggleQuality: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSnapshotFeedback: (String) -> Unit,
    onEndSession: () -> Unit,
) {
    BackHandler { onEndSession() }

    val context = LocalContext.current
    val haptics = rememberNirapodHaptics()
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    val isVideoMode = state.mode != StreamMode.AUDIO
    val isCameraMode = state.mode == StreamMode.CAMERA_BACK || state.mode == StreamMode.CAMERA_FRONT
    val remainingSec = (state.maxSeconds - state.elapsedSeconds).coerceAtLeast(0)

    DisposableEffect(Unit) {
        onDispose {
            rendererRef?.let {
                onDetachRenderer(it)
                it.release()
            }
            rendererRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .let { if (isVideoMode) it.background(LiveVideoScrim) else it.ambientSageBackdrop() }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Content Area
        if (isVideoMode) {
            AndroidView(
                factory = { ctx ->
                    SurfaceViewRenderer(ctx).apply {
                        init(eglBase.eglBaseContext, null)
                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                        setEnableHardwareScaler(true)
                        rendererRef = this
                        onAttachRenderer(this)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (!hasVideoFrame) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            strokeWidth = 3.dp,
                        )
                        Text(
                            text = rtcPeerState.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = state.statusNote ?: "Connecting securely to ${state.deviceName}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            // Audio-only serene sage listening canvas
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(96.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    text = state.deviceName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = state.statusNote ?: rtcPeerState.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(32.dp))
                LiveWaveformVisualizer(
                    levels = state.audioLevels,
                    isMuted = state.isMuted,
                    barColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Encrypted live audio",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Top Overlay Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onEndSession,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = if (isVideoMode) Color.Black.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = if (isVideoMode) Color.White else MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.testTag("live_back_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.mode.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isVideoMode) Color.White else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (rtcPeerState == RtcPeerState.CONNECTED) OnlineDotGreen else MaterialTheme.colorScheme.tertiary),
                    )
                    Text(
                        text = "${Formatters.formatDurationMmSs(state.elapsedSeconds)} • Auto-stop ${Formatters.formatDurationMmSs(remainingSec)}",
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumericStyle),
                        color = if (isVideoMode) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isVideoMode) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    onClick = {
                        haptics.tick()
                        onToggleQuality()
                    },
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.5f),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("live_quality_toggle"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = "Quality",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = state.quality.detail.substringBefore(" •"),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Bottom Controls Bar
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(28.dp),
            color = if (isVideoMode) Color.Black.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surface,
            tonalElevation = if (isVideoMode) 0.dp else 2.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = {
                        haptics.tick()
                        onToggleMute()
                    },
                    modifier = Modifier
                        .size(50.dp)
                        .testTag("live_mute_button"),
                ) {
                    Icon(
                        imageVector = if (state.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (state.isMuted) "Unmute audio" else "Mute audio",
                    )
                }

                if (isCameraMode) {
                    FilledTonalIconButton(
                        onClick = {
                            haptics.tap()
                            onSwitchCamera()
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("live_switch_camera_button"),
                    ) {
                        Icon(Icons.Outlined.Cameraswitch, contentDescription = stringResource(R.string.action_switch_camera))
                    }
                    FilledTonalIconButton(
                        onClick = {
                            haptics.confirm()
                            val renderer = rendererRef
                            if (renderer == null || !hasVideoFrame) {
                                onSnapshotFeedback("Wait for live video frame before saving a snapshot.")
                            } else {
                                saveRendererSnapshot(context, renderer, onSnapshotFeedback)
                            }
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("live_snapshot_button"),
                    ) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = stringResource(R.string.action_snapshot))
                    }
                } else if (!isVideoMode) {
                    FilledTonalIconButton(
                        onClick = {
                            haptics.tick()
                            onToggleSpeaker()
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("live_speaker_button"),
                    ) {
                        Icon(
                            imageVector = if (state.isSpeakerOn) Icons.Outlined.SpeakerPhone else Icons.Outlined.PhoneInTalk,
                            contentDescription = if (state.isSpeakerOn) "Speaker on" else "Earpiece",
                        )
                    }
                }

                IconButton(
                    onClick = {
                        haptics.reject()
                        onEndSession()
                    },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("live_end_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CallEnd,
                        contentDescription = stringResource(R.string.action_stop_session),
                    )
                }
            }
        }
    }
}

private fun saveRendererSnapshot(
    context: android.content.Context,
    renderer: SurfaceViewRenderer,
    onFeedback: (String) -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || renderer.width <= 0 || renderer.height <= 0) {
        onFeedback("Snapshot requires Android 8.0+ with an active video frame.")
        return
    }
    val bitmap = Bitmap.createBitmap(renderer.width, renderer.height, Bitmap.Config.ARGB_8888)
    PixelCopy.request(
        renderer,
        bitmap,
        { copyResult ->
            if (copyResult == PixelCopy.SUCCESS) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "astha_${System.currentTimeMillis()}.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AsthaFamily")
                    }
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                val saved = uri?.let {
                    runCatching {
                        context.contentResolver.openOutputStream(it)?.use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        } == true
                    }.getOrDefault(false)
                } ?: false
                onFeedback(if (saved) "Snapshot saved to Pictures/AsthaFamily." else "Could not save snapshot.")
            } else {
                onFeedback("Snapshot capture failed. Try again.")
            }
        },
        Handler(Looper.getMainLooper()),
    )
}
