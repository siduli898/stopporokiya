package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.NirapodApplication
import com.example.data.model.ActiveSession
import com.example.data.model.ActivityEvent
import com.example.data.model.AppSettings
import com.example.data.model.AppUpdateInfo
import com.example.data.model.AuthSession
import com.example.data.model.ChildDevice
import com.example.data.model.ChildNotification
import com.example.data.model.CoParentInvite
import com.example.data.model.CoParentLink
import com.example.data.model.ConnectionState
import com.example.data.model.DailyUsageReport
import com.example.data.model.EmergencyUnlockCode
import com.example.data.model.LicenseInfo
import com.example.data.model.LicenseStatus
import com.example.data.model.LocationIntervalPreset
import com.example.data.model.LocationPoint
import com.example.data.model.PairingCode
import com.example.data.model.ProvisioningInfo
import com.example.data.model.PushDeliveryStatus
import com.example.data.model.SafeZone
import com.example.data.model.SafetyAlert
import com.example.data.model.StreamMode
import com.example.data.model.UiResult
import com.example.data.model.VideoQualityPreset
import com.example.data.remote.SignalEvent
import com.example.data.webrtc.RtcPeerState
import com.example.notifications.AsthaFirebaseMessagingService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.webrtc.SurfaceViewRenderer
import java.util.UUID

const val DEFAULT_VPS_URL = "https://141.229.76.79.nip.io"

data class AuthFormState(
    val vpsUrl: String = DEFAULT_VPS_URL,
    val isTestingConnection: Boolean = false,
    val connectionTestMessage: String? = null,
    val connectionTestOk: Boolean? = null,
    val lastLatencyMs: Long? = null,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
)

data class PairingUiState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val pairingCode: PairingCode? = null,
    val remainingSeconds: Int = 0,
    val errorMessage: String? = null,
)

data class LiveSessionUiState(
    val isActive: Boolean = false,
    val sessionId: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val mode: StreamMode = StreamMode.SCREEN,
    val quality: VideoQualityPreset = VideoQualityPreset.ECO,
    val elapsedSeconds: Int = 0,
    val maxSeconds: Int = 300,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val audioLevels: List<Float> = List(28) { 0.08f },
    val statusNote: String? = null,
)

data class GuardUiState(
    val isUpdating: Boolean = false,
    val unlockCode: EmergencyUnlockCode? = null,
    val unlockRemainingSec: Int = 0,
    val feedbackMessage: String? = null,
    val isError: Boolean = false,
)

data class LicenseUiState(
    val isRefreshing: Boolean = false,
    val isActivating: Boolean = false,
    val feedbackMessage: String? = null,
    val isError: Boolean = false,
)

data class UpdateUiState(
    val isChecking: Boolean = false,
    val updateInfo: AppUpdateInfo? = null,
    val showDialog: Boolean = false,
    val feedbackMessage: String? = null,
    val isError: Boolean = false,
)

data class AccountSecurityUiState(
    val isLoadingSessions: Boolean = false,
    val isBusy: Boolean = false,
    val sessions: List<ActiveSession> = emptyList(),
    val feedbackMessage: String? = null,
    val isError: Boolean = false,
    val sessionsUnavailable: Boolean = false,
)

data class ResetPasswordUiState(
    val isOpen: Boolean = false,
    val step: Int = 1, // 1 = email, 2 = OTP + new password
    val email: String = "",
    val isSubmitting: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val completed: Boolean = false,
)

data class VerifyEmailUiState(
    val isSubmitting: Boolean = false,
    val isResending: Boolean = false,
    val resendCooldownSec: Int = 0,
    val message: String? = null,
    val isError: Boolean = false,
)

data class CoParentUiState(
    val isLoading: Boolean = false,
    val isBusy: Boolean = false,
    val coParents: List<CoParentLink> = emptyList(),
    val activeInvite: CoParentInvite? = null,
    val inviteRemainingSec: Int = 0,
    val feedbackMessage: String? = null,
    val isError: Boolean = false,
)

sealed interface AppStartupState {
    data object Loading : AppStartupState
    data object Onboarding : AppStartupState
    data object SignedOut : AppStartupState
    data object VerifyEmail : AppStartupState
    data object Ready : AppStartupState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as NirapodApplication).repository
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val webRtc = repository.webRtc

    val authSession: StateFlow<AuthSession> = repository.authSession
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AuthSession(
                vpsBaseUrl = "",
                parentEmail = "",
                parentName = "",
                isAuthenticated = false,
                lastPingMs = null,
                lastSyncAtMs = 0L,
            ),
        )

    val startupState: StateFlow<AppStartupState> = combine(
        repository.authSession,
        repository.hasCompletedOnboarding,
    ) { session, completedOnboarding ->
        when {
            session.isAuthenticated && session.emailVerified -> AppStartupState.Ready
            session.isAuthenticated && !session.emailVerified -> AppStartupState.VerifyEmail
            !completedOnboarding -> AppStartupState.Onboarding
            else -> AppStartupState.SignedOut
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AppStartupState.Loading,
    )

    private val _preferRegisterOnAuth = MutableStateFlow(false)
    val preferRegisterOnAuth: StateFlow<Boolean> = _preferRegisterOnAuth.asStateFlow()

    fun completeOnboarding(openRegister: Boolean) {
        _preferRegisterOnAuth.value = openRegister
        viewModelScope.launch {
            repository.setOnboardingCompleted(true)
        }
    }

    val licenseInfo: StateFlow<LicenseInfo> = repository.licenseInfo
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LicenseInfo(
                status = LicenseStatus.UNKNOWN,
                planName = "No active plan",
                trialStartedAtMs = 0L,
                expiresAtMs = 0L,
                maxDevices = 2,
                maskedKey = null,
                serverTimeMs = 0L,
            ),
        )

    val appSettings: StateFlow<AppSettings> = repository.appSettings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )

    val connectionState: StateFlow<ConnectionState> = repository.connectionState

    val devices: StateFlow<List<ChildDevice>> = repository.devices
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val recentEvents: StateFlow<List<ActivityEvent>> = repository.recentEvents
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val rtcPeerState: StateFlow<RtcPeerState> = webRtc.peerState
    val hasVideoFrame: StateFlow<Boolean> = webRtc.hasVideoFrame

    private val _selectedDeviceId = MutableStateFlow<String?>(null)
    val selectedDeviceId: StateFlow<String?> = _selectedDeviceId.asStateFlow()

    private val _historyRange = MutableStateFlow("24h")
    val historyRange: StateFlow<String> = _historyRange.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val locationHistory: StateFlow<List<LocationPoint>> = combine(
        _selectedDeviceId,
        _historyRange,
    ) { id, range -> id to range }
        .flatMapLatest { (id, range) ->
            val targetId = id ?: return@flatMapLatest flowOf(emptyList())
            val sinceMs = if (range == "today") {
                System.currentTimeMillis() - 12L * 3_600_000L
            } else {
                System.currentTimeMillis() - 24L * 3_600_000L
            }
            repository.observeLocationHistory(targetId, sinceMs)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private val _authForm = MutableStateFlow(AuthFormState())
    val authForm: StateFlow<AuthFormState> = _authForm.asStateFlow()

    private val _pairingState = MutableStateFlow(PairingUiState())
    val pairingState: StateFlow<PairingUiState> = _pairingState.asStateFlow()

    private val _liveSession = MutableStateFlow(LiveSessionUiState())
    val liveSession: StateFlow<LiveSessionUiState> = _liveSession.asStateFlow()

    private val _guardState = MutableStateFlow(GuardUiState())
    val guardState: StateFlow<GuardUiState> = _guardState.asStateFlow()

    private val _licenseUiState = MutableStateFlow(LicenseUiState())
    val licenseUiState: StateFlow<LicenseUiState> = _licenseUiState.asStateFlow()

    private val _isRefreshingDevices = MutableStateFlow(false)
    val isRefreshingDevices: StateFlow<Boolean> = _isRefreshingDevices.asStateFlow()

    private val _childNotifications = MutableStateFlow<List<ChildNotification>>(emptyList())
    val childNotifications: StateFlow<List<ChildNotification>> = _childNotifications.asStateFlow()

    private val _safeZones = MutableStateFlow<List<SafeZone>>(emptyList())
    val safeZones: StateFlow<List<SafeZone>> = _safeZones.asStateFlow()

    private val _safeZonesUnavailable = MutableStateFlow(false)
    val safeZonesUnavailable: StateFlow<Boolean> = _safeZonesUnavailable.asStateFlow()

    private val _locationPingStatus = MutableStateFlow<String?>(null)
    val locationPingStatus: StateFlow<String?> = _locationPingStatus.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _accountSecurity = MutableStateFlow(AccountSecurityUiState())
    val accountSecurity: StateFlow<AccountSecurityUiState> = _accountSecurity.asStateFlow()

    private val _resetPasswordState = MutableStateFlow(ResetPasswordUiState())
    val resetPasswordState: StateFlow<ResetPasswordUiState> = _resetPasswordState.asStateFlow()

    private val _verifyEmailState = MutableStateFlow(VerifyEmailUiState())
    val verifyEmailState: StateFlow<VerifyEmailUiState> = _verifyEmailState.asStateFlow()

    private val _alerts = MutableStateFlow<List<SafetyAlert>>(emptyList())
    val alerts: StateFlow<List<SafetyAlert>> = _alerts.asStateFlow()

    private val _unreadAlertCount = MutableStateFlow(0)
    val unreadAlertCount: StateFlow<Int> = _unreadAlertCount.asStateFlow()

    private val _alertsUnavailable = MutableStateFlow(false)
    val alertsUnavailable: StateFlow<Boolean> = _alertsUnavailable.asStateFlow()

    private val _isLoadingAlerts = MutableStateFlow(false)
    val isLoadingAlerts: StateFlow<Boolean> = _isLoadingAlerts.asStateFlow()

    private val _pushDeliveryStatus = MutableStateFlow(PushDeliveryStatus())
    val pushDeliveryStatus: StateFlow<PushDeliveryStatus> = _pushDeliveryStatus.asStateFlow()

    private val _usageReport = MutableStateFlow<DailyUsageReport?>(null)
    val usageReport: StateFlow<DailyUsageReport?> = _usageReport.asStateFlow()

    private val _isLoadingUsage = MutableStateFlow(false)
    val isLoadingUsage: StateFlow<Boolean> = _isLoadingUsage.asStateFlow()

    private val _usageUnavailable = MutableStateFlow(false)
    val usageUnavailable: StateFlow<Boolean> = _usageUnavailable.asStateFlow()

    private val _provisioningInfo = MutableStateFlow<ProvisioningInfo?>(null)
    val provisioningInfo: StateFlow<ProvisioningInfo?> = _provisioningInfo.asStateFlow()

    private val _isLoadingProvisioning = MutableStateFlow(false)
    val isLoadingProvisioning: StateFlow<Boolean> = _isLoadingProvisioning.asStateFlow()

    private val _lockUiBusy = MutableStateFlow(false)
    val lockUiBusy: StateFlow<Boolean> = _lockUiBusy.asStateFlow()

    private val _coParentState = MutableStateFlow(CoParentUiState())
    val coParentState: StateFlow<CoParentUiState> = _coParentState.asStateFlow()

    private val _snackbar = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbar: SharedFlow<String> = _snackbar.asSharedFlow()

    private var pairingTimerJob: Job? = null
    private var sessionTimerJob: Job? = null
    private var unlockTimerJob: Job? = null
    private var resendCooldownJob: Job? = null
    private var coParentInviteTimerJob: Job? = null

    init {
        viewModelScope.launch {
            repository.authSession.collect { session ->
                if (session.lastPingMs != null) {
                    _authForm.value = _authForm.value.copy(
                        lastLatencyMs = session.lastPingMs,
                    )
                }
                if (session.isAuthenticated && session.emailVerified) {
                    refreshAlerts()
                    refreshPushStatus()
                    AsthaFirebaseMessagingService.fetchAndSyncFcmTokenSafely(
                        context = getApplication(),
                        repository = repository,
                        scope = viewModelScope,
                    )
                }
            }
        }
        viewModelScope.launch {
            devices.collect { list ->
                if (list.isNotEmpty() && (_selectedDeviceId.value == null || list.none { it.id == _selectedDeviceId.value })) {
                    _selectedDeviceId.value = list.first().id
                } else if (list.isEmpty()) {
                    _selectedDeviceId.value = null
                    _childNotifications.value = emptyList()
                    _safeZones.value = emptyList()
                    _locationPingStatus.value = null
                    _usageReport.value = null
                }
            }
        }
        viewModelScope.launch {
            _selectedDeviceId.collect { id ->
                if (id != null) {
                    _locationPingStatus.value = null
                    repository.refreshLocationHistory(id, _historyRange.value)
                    refreshNotifications(id)
                    refreshSafeZones(id)
                    loadUsageReport(id, requestLiveRefresh = false)
                    val target = devices.value.firstOrNull { it.id == id }
                    if (target?.isOwner == true) {
                        loadCoParents(id)
                    } else {
                        coParentInviteTimerJob?.cancel()
                        _coParentState.value = CoParentUiState()
                    }
                }
            }
        }
        viewModelScope.launch {
            webRtc.remoteAudioLevel.collect { level ->
                if (_liveSession.value.isActive && _liveSession.value.mode == StreamMode.AUDIO) {
                    val updated = _liveSession.value.audioLevels.drop(1) + level.coerceIn(0.08f, 1f)
                    _liveSession.value = _liveSession.value.copy(audioLevels = updated)
                }
            }
        }
        viewModelScope.launch {
            repository.signalEvents.collect { event ->
                when (event) {
                    is SignalEvent.DeviceStatus -> {
                        val previous = devices.value.firstOrNull { it.id == event.deviceId }
                        val settings = appSettings.value
                        if (previous != null) {
                            if (settings.notifyBatteryLow &&
                                !event.isCharging &&
                                previous.batteryPercent > 20 &&
                                event.batteryPercent in 1..20
                            ) {
                                _snackbar.tryEmit("Low battery alert: ${previous.name} is at ${event.batteryPercent}%.")
                            }
                            if (settings.notifyGuardChange &&
                                previous.deviceAdminActive &&
                                !event.deviceAdminActive
                            ) {
                                _snackbar.tryEmit("Guard alert: Device Admin was turned off on ${previous.name}.")
                            }
                        }
                    }
                    is SignalEvent.DevicePaired -> {
                        if (_pairingState.value.isOpen) {
                            closePairingSheet()
                        }
                        _selectedDeviceId.value = event.deviceId
                        _snackbar.tryEmit("${event.name} paired successfully.")
                    }
                    is SignalEvent.WebRtcAnswer -> {
                        if (_liveSession.value.isActive && event.sessionId == _liveSession.value.sessionId) {
                            webRtc.applyRemoteAnswer(event.sdp)
                        }
                    }
                    is SignalEvent.WebRtcIce -> {
                        if (_liveSession.value.isActive && event.sessionId == _liveSession.value.sessionId) {
                            webRtc.addRemoteIceCandidate(event.sdpMid, event.sdpMLineIndex, event.candidate)
                        }
                    }
                    is SignalEvent.AudioLevel -> {
                        if (_liveSession.value.isActive && event.sessionId == _liveSession.value.sessionId) {
                            val updated = _liveSession.value.audioLevels.drop(1) + event.level.coerceIn(0.06f, 1f)
                            _liveSession.value = _liveSession.value.copy(audioLevels = updated)
                        }
                    }
                    is SignalEvent.NotificationReceived -> {
                        if (event.deviceId == _selectedDeviceId.value) {
                            val item = ChildNotification(
                                id = event.id,
                                deviceId = event.deviceId,
                                packageName = event.packageName,
                                appLabel = event.appLabel,
                                title = event.title,
                                textPreview = event.textPreview,
                                postedAtMs = event.postedAtMs,
                            )
                            _childNotifications.value = (listOf(item) + _childNotifications.value).take(50)
                        }
                    }
                    is SignalEvent.StreamEnded -> {
                        if (_liveSession.value.isActive && event.sessionId == _liveSession.value.sessionId) {
                            _liveSession.value = _liveSession.value.copy(statusNote = event.reason)
                            stopLiveSession(sendStopCommand = false)
                            _snackbar.tryEmit(event.reason)
                        }
                    }
                    is SignalEvent.GeofenceAlert -> {
                        val verb = if (event.transition == "exit") "left" else "entered"
                        _snackbar.tryEmit("Safe Zone: ${event.deviceName} $verb ${event.zoneName}.")
                        if (event.deviceId == _selectedDeviceId.value) {
                            refreshSafeZones(event.deviceId)
                        }
                    }
                    is SignalEvent.LocationStatus -> {
                        if (event.deviceId == _selectedDeviceId.value) {
                            _locationPingStatus.value = event.message.ifBlank { null }
                            if (event.status != "ok" && event.message.isNotBlank()) {
                                _snackbar.tryEmit(event.message)
                            }
                        }
                    }
                    is SignalEvent.LocationUpdate -> {
                        if (event.deviceId == _selectedDeviceId.value) {
                            _locationPingStatus.value = "Updated just now."
                        }
                    }
                    is SignalEvent.AlertReceived -> {
                        val incoming = SafetyAlert(
                            id = event.id,
                            deviceId = event.deviceId,
                            deviceName = event.deviceName,
                            type = event.type,
                            severity = event.severity,
                            title = event.title,
                            message = event.message,
                            isRead = event.isRead,
                            occurredAtMs = event.occurredAtMs,
                        )
                        if (_alerts.value.none { it.id == incoming.id }) {
                            _alerts.value = (listOf(incoming) + _alerts.value).take(50)
                            if (!incoming.isRead) {
                                _unreadAlertCount.value += 1
                            }
                        }
                        _snackbar.tryEmit("${incoming.title}: ${incoming.message}")
                    }
                    is SignalEvent.UsageUpdated -> {
                        if (event.deviceId == _selectedDeviceId.value) {
                            loadUsageReport(event.deviceId, requestLiveRefresh = false)
                        }
                    }
                    is SignalEvent.CoParentJoined -> {
                        val label = event.coParentName.ifBlank { event.coParentEmail }.ifBlank { "A co-parent" }
                        _snackbar.tryEmit("$label joined as a co-parent.")
                        if (event.deviceId == _selectedDeviceId.value) {
                            loadCoParents(event.deviceId)
                        }
                    }
                    is SignalEvent.CoParentRevoked -> {
                        _snackbar.tryEmit("Access to a shared child device was removed.")
                        refreshDevices()
                    }
                    else -> Unit
                }
            }
        }
    }

    fun selectDevice(deviceId: String) {
        if (_selectedDeviceId.value == deviceId) {
            viewModelScope.launch {
                repository.refreshLocationHistory(deviceId, _historyRange.value)
                refreshNotifications(deviceId)
                refreshSafeZones(deviceId)
            }
        } else {
            _selectedDeviceId.value = deviceId
        }
    }

    fun refreshSafeZones(deviceId: String) {
        viewModelScope.launch {
            when (val res = repository.fetchSafeZones(deviceId)) {
                is UiResult.Success -> {
                    _safeZonesUnavailable.value = false
                    _safeZones.value = res.data
                }
                is UiResult.Error -> {
                    if (res.code == 404) {
                        // Graceful handling when the VPS server hasn't been updated yet
                        _safeZonesUnavailable.value = true
                        _safeZones.value = emptyList()
                    } else if (res.code != 401) {
                        _snackbar.tryEmit(res.message)
                    }
                }
            }
        }
    }

    fun createSafeZone(deviceId: String, name: String, latitude: Double, longitude: Double, radiusMeters: Int) {
        if (name.isBlank()) {
            _snackbar.tryEmit("Enter a name for the safe zone.")
            return
        }
        viewModelScope.launch {
            when (val res = repository.createSafeZone(deviceId, name, latitude, longitude, radiusMeters)) {
                is UiResult.Success -> {
                    _safeZones.value = listOf(res.data) + _safeZones.value
                    _snackbar.tryEmit("Safe zone \"${res.data.name}\" added.")
                }
                is UiResult.Error -> _snackbar.tryEmit(res.message)
            }
        }
    }

    fun toggleSafeZone(deviceId: String, zoneId: String, isActive: Boolean) {
        viewModelScope.launch {
            when (val res = repository.toggleSafeZone(deviceId, zoneId, isActive)) {
                is UiResult.Success -> {
                    _safeZones.value = _safeZones.value.map { if (it.id == zoneId) res.data else it }
                }
                is UiResult.Error -> _snackbar.tryEmit(res.message)
            }
        }
    }

    fun deleteSafeZone(deviceId: String, zoneId: String) {
        viewModelScope.launch {
            when (val res = repository.deleteSafeZone(deviceId, zoneId)) {
                is UiResult.Success -> {
                    _safeZones.value = _safeZones.value.filterNot { it.id == zoneId }
                    _snackbar.tryEmit("Safe zone removed.")
                }
                is UiResult.Error -> _snackbar.tryEmit(res.message)
            }
        }
    }

    fun refreshNotifications(deviceId: String) {
        viewModelScope.launch {
            when (val res = repository.fetchNotifications(deviceId)) {
                is UiResult.Success -> _childNotifications.value = res.data
                is UiResult.Error -> if (res.code != 404 && res.code != 401) _snackbar.tryEmit(res.message)
            }
        }
    }

    fun clearNotifications(deviceId: String) {
        viewModelScope.launch {
            when (val res = repository.clearNotifications(deviceId)) {
                is UiResult.Success -> {
                    _childNotifications.value = emptyList()
                    _snackbar.tryEmit("Notification log cleared.")
                }
                is UiResult.Error -> _snackbar.tryEmit(res.message)
            }
        }
    }

    fun updateVpsUrlInput(url: String) {
        _authForm.value = _authForm.value.copy(
            vpsUrl = url,
            connectionTestMessage = null,
            connectionTestOk = null,
            errorMessage = null,
        )
    }

    fun testVpsConnection() {
        val url = _authForm.value.vpsUrl
        viewModelScope.launch {
            _authForm.value = _authForm.value.copy(
                isTestingConnection = true,
                connectionTestMessage = null,
                connectionTestOk = null,
                errorMessage = null,
            )
            when (val result = repository.testVpsConnection(url)) {
                is UiResult.Success -> {
                    _authForm.value = _authForm.value.copy(
                        isTestingConnection = false,
                        connectionTestOk = true,
                        lastLatencyMs = result.data,
                        connectionTestMessage = "Connected (${result.data} ms)",
                    )
                }
                is UiResult.Error -> {
                    _authForm.value = _authForm.value.copy(
                        isTestingConnection = false,
                        connectionTestOk = false,
                        connectionTestMessage = result.message,
                    )
                }
            }
        }
    }

    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.length < 6) {
            _authForm.value = _authForm.value.copy(errorMessage = "Enter your email and password.")
            return
        }
        viewModelScope.launch {
            _authForm.value = _authForm.value.copy(isSubmitting = true, errorMessage = null)
            when (val result = repository.login(DEFAULT_VPS_URL, email, password)) {
                is UiResult.Success -> {
                    _authForm.value = _authForm.value.copy(isSubmitting = false, errorMessage = null)
                    if (result.data) {
                        _snackbar.tryEmit("Signed in to Astha Nest.")
                    } else {
                        _verifyEmailState.value = VerifyEmailUiState(
                            message = "Enter the 6-digit code sent to your email to unlock your account.",
                        )
                    }
                }
                is UiResult.Error -> {
                    _authForm.value = _authForm.value.copy(isSubmitting = false, errorMessage = result.message)
                }
            }
        }
    }

    fun register(name: String, email: String, password: String) {
        if (name.trim().length < 2 || email.isBlank() || password.length < 8) {
            _authForm.value = _authForm.value.copy(errorMessage = "Enter your name, email, and an 8+ character password.")
            return
        }
        viewModelScope.launch {
            _authForm.value = _authForm.value.copy(isSubmitting = true, errorMessage = null)
            when (val result = repository.register(DEFAULT_VPS_URL, name, email, password)) {
                is UiResult.Success -> {
                    val (verified, sent) = result.data
                    _authForm.value = _authForm.value.copy(isSubmitting = false, errorMessage = null)
                    if (verified) {
                        _snackbar.tryEmit("Welcome to Astha Nest.")
                    } else {
                        _verifyEmailState.value = VerifyEmailUiState(
                            message = if (sent) {
                                "We sent a 6-digit code to your email. Verify to unlock your 3-day trial."
                            } else {
                                "Account created. Email delivery isn't active yet — enter a code once sent or contact support."
                            },
                            isError = false,
                        )
                        if (sent) startResendCooldown(60)
                    }
                }
                is UiResult.Error -> {
                    _authForm.value = _authForm.value.copy(isSubmitting = false, errorMessage = result.message)
                }
            }
        }
    }

    fun verifyEmailOtp(code: String) {
        if (!code.trim().matches(Regex("^\\d{6}$"))) {
            _verifyEmailState.value = _verifyEmailState.value.copy(
                message = "Enter the 6-digit code.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _verifyEmailState.value = _verifyEmailState.value.copy(isSubmitting = true, message = null, isError = false)
            when (val res = repository.verifyEmailOtp(code)) {
                is UiResult.Success -> {
                    _verifyEmailState.value = VerifyEmailUiState()
                    _snackbar.tryEmit(
                        if (res.data) {
                            "Email verified! Your 3-day free trial is now active."
                        } else {
                            "Email verified! Activate a license key to unlock live monitoring."
                        },
                    )
                }
                is UiResult.Error -> {
                    _verifyEmailState.value = _verifyEmailState.value.copy(
                        isSubmitting = false,
                        message = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun resendVerificationOtp() {
        if (_verifyEmailState.value.resendCooldownSec > 0) return
        viewModelScope.launch {
            _verifyEmailState.value = _verifyEmailState.value.copy(isResending = true, message = null, isError = false)
            when (val res = repository.resendVerificationOtp()) {
                is UiResult.Success -> {
                    _verifyEmailState.value = _verifyEmailState.value.copy(
                        isResending = false,
                        message = res.data,
                        isError = false,
                    )
                    startResendCooldown(60)
                }
                is UiResult.Error -> {
                    _verifyEmailState.value = _verifyEmailState.value.copy(
                        isResending = false,
                        message = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    private fun startResendCooldown(seconds: Int) {
        resendCooldownJob?.cancel()
        resendCooldownJob = viewModelScope.launch {
            for (sec in seconds downTo 0) {
                _verifyEmailState.value = _verifyEmailState.value.copy(resendCooldownSec = sec)
                if (sec == 0) break
                delay(1_000L)
            }
        }
    }

    fun openForgotPassword(initialEmail: String = "") {
        _resetPasswordState.value = ResetPasswordUiState(
            isOpen = true,
            step = 1,
            email = initialEmail.trim(),
        )
    }

    fun dismissForgotPassword() {
        _resetPasswordState.value = ResetPasswordUiState(isOpen = false)
    }

    fun requestPasswordReset(email: String) {
        if (email.isBlank()) {
            _resetPasswordState.value = _resetPasswordState.value.copy(
                message = "Enter your registered email address.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _resetPasswordState.value = _resetPasswordState.value.copy(
                email = email.trim(),
                isSubmitting = true,
                message = null,
                isError = false,
            )
            when (val res = repository.requestPasswordReset(DEFAULT_VPS_URL, email)) {
                is UiResult.Success -> {
                    _resetPasswordState.value = _resetPasswordState.value.copy(
                        step = 2,
                        isSubmitting = false,
                        message = res.data,
                        isError = false,
                    )
                }
                is UiResult.Error -> {
                    _resetPasswordState.value = _resetPasswordState.value.copy(
                        isSubmitting = false,
                        message = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun confirmPasswordReset(code: String, newPassword: String) {
        val email = _resetPasswordState.value.email
        if (!code.trim().matches(Regex("^\\d{6}$"))) {
            _resetPasswordState.value = _resetPasswordState.value.copy(
                message = "Enter the 6-digit reset code.",
                isError = true,
            )
            return
        }
        if (newPassword.length < 8) {
            _resetPasswordState.value = _resetPasswordState.value.copy(
                message = "New password must be at least 8 characters.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _resetPasswordState.value = _resetPasswordState.value.copy(isSubmitting = true, message = null, isError = false)
            when (val res = repository.confirmPasswordReset(DEFAULT_VPS_URL, email, code, newPassword)) {
                is UiResult.Success -> {
                    _resetPasswordState.value = ResetPasswordUiState(isOpen = false, completed = true)
                    _snackbar.tryEmit(res.data)
                }
                is UiResult.Error -> {
                    _resetPasswordState.value = _resetPasswordState.value.copy(
                        isSubmitting = false,
                        message = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun loadActiveSessions() {
        viewModelScope.launch {
            _accountSecurity.value = _accountSecurity.value.copy(isLoadingSessions = true, feedbackMessage = null)
            when (val res = repository.fetchActiveSessions()) {
                is UiResult.Success -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isLoadingSessions = false,
                        sessions = res.data,
                        sessionsUnavailable = false,
                    )
                }
                is UiResult.Error -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isLoadingSessions = false,
                        sessionsUnavailable = res.code == 404,
                        feedbackMessage = if (res.code == 404) null else res.message,
                        isError = res.code != 404,
                    )
                }
            }
        }
    }

    fun revokeSession(sessionId: String) {
        viewModelScope.launch {
            _accountSecurity.value = _accountSecurity.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.revokeSession(sessionId)) {
                is UiResult.Success -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        sessions = _accountSecurity.value.sessions.filterNot { it.sessionId == sessionId },
                        feedbackMessage = "Device signed out.",
                        isError = false,
                    )
                }
                is UiResult.Error -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun logoutOtherSessions() {
        viewModelScope.launch {
            _accountSecurity.value = _accountSecurity.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.logoutOtherSessions()) {
                is UiResult.Success -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = "All other signed-in devices were logged out.",
                        isError = false,
                    )
                    loadActiveSessions()
                }
                is UiResult.Error -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun updateProfileName(newName: String, onDone: () -> Unit = {}) {
        if (newName.trim().length < 2) {
            _accountSecurity.value = _accountSecurity.value.copy(
                feedbackMessage = "Name must be at least 2 characters.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _accountSecurity.value = _accountSecurity.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.updateProfileName(newName)) {
                is UiResult.Success -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = "Profile name updated.",
                        isError = false,
                    )
                    onDone()
                }
                is UiResult.Error -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun changePassword(currentPassword: String, newPassword: String, onDone: () -> Unit = {}) {
        if (currentPassword.isBlank() || newPassword.length < 8) {
            _accountSecurity.value = _accountSecurity.value.copy(
                feedbackMessage = "Enter current password and an 8+ character new password.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _accountSecurity.value = _accountSecurity.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.changePassword(currentPassword, newPassword)) {
                is UiResult.Success -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = "Password changed. Other devices were signed out.",
                        isError = false,
                    )
                    onDone()
                    loadActiveSessions()
                }
                is UiResult.Error -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun deleteAccount(currentPassword: String, onDone: () -> Unit = {}) {
        if (currentPassword.isBlank()) {
            _accountSecurity.value = _accountSecurity.value.copy(
                feedbackMessage = "Enter your password to confirm deletion.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _accountSecurity.value = _accountSecurity.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.deleteAccount(currentPassword)) {
                is UiResult.Success -> {
                    stopLiveSession(sendStopCommand = true)
                    _accountSecurity.value = AccountSecurityUiState()
                    onDone()
                    _snackbar.tryEmit("Account deleted.")
                }
                is UiResult.Error -> {
                    _accountSecurity.value = _accountSecurity.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun refreshDevices() {
        viewModelScope.launch {
            _isRefreshingDevices.value = true
            when (val result = repository.refreshDevices()) {
                is UiResult.Success -> _snackbar.tryEmit("Synced ${result.data.size} device(s).")
                is UiResult.Error -> _snackbar.tryEmit(result.message)
            }
            _isRefreshingDevices.value = false
        }
    }

    fun unpairDevice(deviceId: String) {
        viewModelScope.launch {
            when (val result = repository.unpairDevice(deviceId)) {
                is UiResult.Success -> _snackbar.tryEmit("Device unpaired.")
                is UiResult.Error -> _snackbar.tryEmit(result.message)
            }
        }
    }

    fun openPairingSheet() {
        _pairingState.value = PairingUiState(isOpen = true, isLoading = false)
        generatePairingCode()
        loadProvisioningInfo()
    }

    fun closePairingSheet() {
        pairingTimerJob?.cancel()
        _pairingState.value = PairingUiState(isOpen = false)
    }

    fun generatePairingCode() {
        viewModelScope.launch {
            pairingTimerJob?.cancel()
            _pairingState.value = _pairingState.value.copy(
                isOpen = true,
                isLoading = true,
                errorMessage = null,
                pairingCode = null,
                remainingSeconds = 0,
            )
            when (val result = repository.createPairingCode()) {
                is UiResult.Success -> {
                    val code = result.data
                    _pairingState.value = _pairingState.value.copy(
                        isLoading = false,
                        pairingCode = code,
                        errorMessage = null,
                    )
                    pairingTimerJob = launch {
                        while (true) {
                            val remain = ((code.expiresAtMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                            _pairingState.value = _pairingState.value.copy(remainingSeconds = remain)
                            if (remain == 0) break
                            delay(1_000L)
                        }
                    }
                }
                is UiResult.Error -> {
                    _pairingState.value = _pairingState.value.copy(
                        isLoading = false,
                        errorMessage = result.message,
                    )
                }
            }
        }
    }

    fun startLiveSession(device: ChildDevice, mode: StreamMode): Boolean {
        val currentLicense = licenseInfo.value
        if (currentLicense.status == LicenseStatus.EXPIRED) {
            _snackbar.tryEmit("Your 3-day trial has expired. Activate a license key to start live sessions.")
            return false
        }
        val settings = appSettings.value
        val sessionId = UUID.randomUUID().toString()
        val quality = settings.preferredQuality
        val maxSec = settings.autoStopMinutes * 60

        _liveSession.value = LiveSessionUiState(
            isActive = true,
            sessionId = sessionId,
            deviceId = device.id,
            deviceName = device.name,
            mode = mode,
            quality = quality,
            elapsedSeconds = 0,
            maxSeconds = maxSec,
            isMuted = false,
            isSpeakerOn = true,
            statusNote = "Connecting to device…",
        )
        applyAudioRoute(useSpeaker = true)

        val receiveVideo = mode != StreamMode.AUDIO
        viewModelScope.launch {
            val iceServers = repository.fetchIceServers()
            val requested = repository.signaling.requestStream(device.id, sessionId, mode, quality)
            if (!requested) {
                _liveSession.value = _liveSession.value.copy(
                    statusNote = "Connection lost. Waiting to reconnect…",
                )
            }
            webRtc.startReceiveSession(
                iceServerConfigs = iceServers,
                receiveVideo = receiveVideo,
                onLocalOfferCreated = { sdp ->
                    repository.signaling.sendWebRtcOffer(device.id, sessionId, sdp)
                    _liveSession.value = _liveSession.value.copy(statusNote = "Waiting for ${device.name} to accept…")
                },
                onLocalIceCandidate = { sdpMid, sdpMLineIndex, candidate ->
                    repository.signaling.sendIceCandidate(device.id, sessionId, sdpMid, sdpMLineIndex, candidate)
                },
                onFailure = { error ->
                    _liveSession.value = _liveSession.value.copy(statusNote = error)
                },
            )
        }

        sessionTimerJob?.cancel()
        sessionTimerJob = viewModelScope.launch {
            while (_liveSession.value.isActive) {
                delay(1_000L)
                val current = _liveSession.value
                val nextElapsed = current.elapsedSeconds + 1
                if (nextElapsed >= current.maxSeconds) {
                    _snackbar.tryEmit("Session ended automatically to save battery and data.")
                    stopLiveSession(sendStopCommand = true)
                    break
                } else {
                    _liveSession.value = current.copy(elapsedSeconds = nextElapsed)
                }
            }
        }
        return true
    }

    fun attachVideoRenderer(renderer: SurfaceViewRenderer) {
        webRtc.attachVideoRenderer(renderer)
    }

    fun detachVideoRenderer(renderer: SurfaceViewRenderer) {
        webRtc.detachVideoRenderer(renderer)
    }

    fun toggleSessionQuality() {
        val current = _liveSession.value
        val next = if (current.quality == VideoQualityPreset.ECO) {
            VideoQualityPreset.BALANCED
        } else {
            VideoQualityPreset.ECO
        }
        _liveSession.value = current.copy(quality = next)
        repository.signaling.sendStreamCommand(current.deviceId, current.sessionId, "quality", next.wireValue)
    }

    fun switchCameraLens() {
        val current = _liveSession.value
        val nextMode = if (current.mode == StreamMode.CAMERA_BACK) {
            StreamMode.CAMERA_FRONT
        } else {
            StreamMode.CAMERA_BACK
        }
        _liveSession.value = current.copy(mode = nextMode)
        repository.signaling.sendStreamCommand(current.deviceId, current.sessionId, "switch_camera", nextMode.wireValue)
    }

    fun toggleMute() {
        val current = _liveSession.value
        val next = !current.isMuted
        _liveSession.value = current.copy(isMuted = next)
        webRtc.setAudioMuted(next)
    }

    fun toggleSpeakerRoute() {
        val current = _liveSession.value
        val nextSpeaker = !current.isSpeakerOn
        _liveSession.value = current.copy(isSpeakerOn = nextSpeaker)
        applyAudioRoute(useSpeaker = nextSpeaker)
    }

    private fun applyAudioRoute(useSpeaker: Boolean) {
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (useSpeaker) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (device != null) {
                    audioManager.setCommunicationDevice(device)
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = useSpeaker
            }
        }
    }

    private fun resetAudioRoute() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        }
    }

    fun stopLiveSession(sendStopCommand: Boolean = true) {
        val current = _liveSession.value
        sessionTimerJob?.cancel()
        if (sendStopCommand && current.isActive) {
            repository.signaling.sendStreamCommand(current.deviceId, current.sessionId, "stop")
        }
        webRtc.releaseSession()
        resetAudioRoute()
        _liveSession.value = LiveSessionUiState(isActive = false)
    }

    fun setHistoryRange(range: String) {
        _historyRange.value = range
        val deviceId = _selectedDeviceId.value ?: return
        viewModelScope.launch {
            repository.refreshLocationHistory(deviceId, range)
        }
    }

    fun pingLocation(deviceId: String) {
        val sent = repository.signaling.pingLocation(deviceId)
        _locationPingStatus.value = if (sent) "Requesting live GPS fix…" else "Offline. Reconnect to ping."
        _snackbar.tryEmit(
            if (sent) "Live location requested." else "You're offline. Reconnect to request live location.",
        )
    }

    fun setLocationInterval(deviceId: String, preset: LocationIntervalPreset) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(locationInterval = preset) }
            val sent = repository.signaling.setLocationInterval(deviceId, preset.seconds)
            _snackbar.tryEmit(
                if (sent) "Updated GPS interval to ${preset.detail}." else "Saved locally. Will sync when online.",
            )
        }
    }

    fun toggleAntiUninstall(deviceId: String, enabled: Boolean) {
        viewModelScope.launch {
            _guardState.value = _guardState.value.copy(isUpdating = true, feedbackMessage = null)
            when (val result = repository.toggleAntiUninstall(deviceId, enabled)) {
                is UiResult.Success -> {
                    _guardState.value = _guardState.value.copy(
                        isUpdating = false,
                        isError = false,
                        feedbackMessage = if (enabled) "Anti-uninstall lock enabled." else "Anti-uninstall lock paused.",
                    )
                }
                is UiResult.Error -> {
                    _guardState.value = _guardState.value.copy(
                        isUpdating = false,
                        isError = true,
                        feedbackMessage = result.message,
                    )
                }
            }
        }
    }

    fun updateGuardPin(deviceId: String, pin: String) {
        if (!pin.matches(Regex("^\\d{4,6}$"))) {
            _guardState.value = _guardState.value.copy(
                isError = true,
                feedbackMessage = "PIN must be 4 to 6 numeric digits.",
            )
            return
        }
        viewModelScope.launch {
            _guardState.value = _guardState.value.copy(isUpdating = true, feedbackMessage = null)
            when (val result = repository.updateGuardPin(deviceId, pin)) {
                is UiResult.Success -> {
                    _guardState.value = _guardState.value.copy(
                        isUpdating = false,
                        isError = false,
                        feedbackMessage = "Protection PIN updated.",
                    )
                }
                is UiResult.Error -> {
                    _guardState.value = _guardState.value.copy(
                        isUpdating = false,
                        isError = true,
                        feedbackMessage = result.message,
                    )
                }
            }
        }
    }

    fun generateEmergencyUnlock(deviceId: String) {
        viewModelScope.launch {
            unlockTimerJob?.cancel()
            _guardState.value = _guardState.value.copy(isUpdating = true, feedbackMessage = null)
            when (val result = repository.generateEmergencyUnlockCode(deviceId)) {
                is UiResult.Success -> {
                    val unlock = result.data
                    _guardState.value = _guardState.value.copy(
                        isUpdating = false,
                        isError = false,
                        unlockCode = unlock,
                        feedbackMessage = "One-time unlock code ready.",
                    )
                    unlockTimerJob = launch {
                        while (true) {
                            val remain = ((unlock.expiresAtMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                            _guardState.value = _guardState.value.copy(unlockRemainingSec = remain)
                            if (remain == 0) break
                            delay(1_000L)
                        }
                    }
                }
                is UiResult.Error -> {
                    _guardState.value = _guardState.value.copy(
                        isUpdating = false,
                        isError = true,
                        feedbackMessage = result.message,
                    )
                }
            }
        }
    }

    fun refreshLicense() {
        viewModelScope.launch {
            _licenseUiState.value = _licenseUiState.value.copy(isRefreshing = true, feedbackMessage = null)
            when (val result = repository.refreshLicenseStatus()) {
                is UiResult.Success -> {
                    _licenseUiState.value = _licenseUiState.value.copy(
                        isRefreshing = false,
                        isError = false,
                        feedbackMessage = "License status updated.",
                    )
                }
                is UiResult.Error -> {
                    _licenseUiState.value = _licenseUiState.value.copy(
                        isRefreshing = false,
                        isError = true,
                        feedbackMessage = result.message,
                    )
                }
            }
        }
    }

    fun activateLicense(key: String) {
        if (key.trim().length < 8) {
            _licenseUiState.value = _licenseUiState.value.copy(
                isError = true,
                feedbackMessage = "Enter a valid license key (e.g., ASTH-XXXX-XXXX-XXXX).",
            )
            return
        }
        viewModelScope.launch {
            _licenseUiState.value = _licenseUiState.value.copy(isActivating = true, feedbackMessage = null)
            when (val result = repository.activateLicense(key)) {
                is UiResult.Success -> {
                    _licenseUiState.value = _licenseUiState.value.copy(
                        isActivating = false,
                        isError = false,
                        feedbackMessage = "License activated: ${result.data.planName}",
                    )
                }
                is UiResult.Error -> {
                    _licenseUiState.value = _licenseUiState.value.copy(
                        isActivating = false,
                        isError = true,
                        feedbackMessage = result.message,
                    )
                }
            }
        }
    }

    fun updateQualityDefault(preset: VideoQualityPreset) {
        viewModelScope.launch { repository.updateSettings { it.copy(preferredQuality = preset) } }
    }

    fun updateAutoStopMinutes(minutes: Int) {
        viewModelScope.launch { repository.updateSettings { it.copy(autoStopMinutes = minutes) } }
    }

    fun toggleNotifyBatteryLow(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(notifyBatteryLow = enabled) } }
    }

    fun toggleNotifyGuardChange(enabled: Boolean) {
        viewModelScope.launch { repository.updateSettings { it.copy(notifyGuardChange = enabled) } }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(isChecking = true, feedbackMessage = null, isError = false)
            when (val res = repository.checkAppUpdate(BuildConfig.VERSION_CODE)) {
                is UiResult.Success -> {
                    val info = res.data
                    _updateState.value = if (info.updateAvailable) {
                        UpdateUiState(
                            isChecking = false,
                            updateInfo = info,
                            showDialog = true,
                            feedbackMessage = "Update ${info.latestVersionName} available.",
                            isError = false,
                        )
                    } else {
                        UpdateUiState(
                            isChecking = false,
                            updateInfo = info,
                            showDialog = false,
                            feedbackMessage = "You're on the latest version (v${BuildConfig.VERSION_NAME}).",
                            isError = false,
                        )
                    }
                }
                is UiResult.Error -> {
                    _updateState.value = UpdateUiState(
                        isChecking = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateState.value = _updateState.value.copy(showDialog = false)
    }

    fun clearLocalCache() {
        viewModelScope.launch {
            repository.clearLocalCache()
            _snackbar.tryEmit("Offline cache cleared.")
        }
    }

    fun signOut() {
        viewModelScope.launch {
            stopLiveSession(sendStopCommand = true)
            repository.signOut(keepServerUrl = true)
        }
    }

    fun refreshAlerts() {
        viewModelScope.launch {
            _isLoadingAlerts.value = true
            when (val res = repository.fetchAlerts(limit = 50)) {
                is UiResult.Success -> {
                    _alertsUnavailable.value = false
                    _alerts.value = res.data.first
                    _unreadAlertCount.value = res.data.second
                }
                is UiResult.Error -> {
                    if (res.code == 404) {
                        _alertsUnavailable.value = true
                        _alerts.value = emptyList()
                        _unreadAlertCount.value = 0
                    }
                }
            }
            _isLoadingAlerts.value = false
        }
    }

    fun markAllAlertsRead() {
        viewModelScope.launch {
            when (repository.markAllAlertsRead()) {
                is UiResult.Success -> {
                    _alerts.value = _alerts.value.map { it.copy(isRead = true) }
                    _unreadAlertCount.value = 0
                }
                is UiResult.Error -> _snackbar.tryEmit("Could not mark alerts read.")
            }
        }
    }

    fun markAlertRead(alertId: String) {
        viewModelScope.launch {
            val target = _alerts.value.firstOrNull { it.id == alertId }
            if (target == null || target.isRead) return@launch
            when (val res = repository.markAlertRead(alertId)) {
                is UiResult.Success -> {
                    _alerts.value = _alerts.value.map { if (it.id == alertId) it.copy(isRead = true) else it }
                    _unreadAlertCount.value = res.data
                }
                is UiResult.Error -> Unit
            }
        }
    }

    fun refreshPushStatus() {
        viewModelScope.launch {
            when (val res = repository.fetchPushStatus()) {
                is UiResult.Success -> _pushDeliveryStatus.value = res.data
                is UiResult.Error -> Unit
            }
        }
    }

    fun syncFcmToken() {
        AsthaFirebaseMessagingService.fetchAndSyncFcmTokenSafely(
            context = getApplication(),
            repository = repository,
            scope = viewModelScope,
        )
        refreshPushStatus()
    }

    fun lockDevice(deviceId: String, message: String, callbackNumber: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _lockUiBusy.value = true
            when (val res = repository.lockDevice(deviceId, message, callbackNumber)) {
                is UiResult.Success -> {
                    _snackbar.tryEmit(
                        if (res.data) "Lock command delivered to child phone."
                        else "Device is offline; lock will apply when it reconnects.",
                    )
                    onDone()
                }
                is UiResult.Error -> _snackbar.tryEmit(res.message)
            }
            _lockUiBusy.value = false
        }
    }

    fun unlockDevice(deviceId: String) {
        viewModelScope.launch {
            _lockUiBusy.value = true
            when (val res = repository.unlockDevice(deviceId)) {
                is UiResult.Success -> {
                    _snackbar.tryEmit(
                        if (res.data) "Child phone unlocked."
                        else "Unlock saved; will sync when child phone reconnects.",
                    )
                }
                is UiResult.Error -> _snackbar.tryEmit(res.message)
            }
            _lockUiBusy.value = false
        }
    }

    fun loadUsageReport(deviceId: String, requestLiveRefresh: Boolean = true) {
        viewModelScope.launch {
            _isLoadingUsage.value = true
            if (requestLiveRefresh) {
                repository.requestUsageRefresh(deviceId)
            }
            when (val res = repository.fetchUsageReport(deviceId)) {
                is UiResult.Success -> {
                    _usageUnavailable.value = false
                    _usageReport.value = res.data
                }
                is UiResult.Error -> {
                    if (res.code == 404) {
                        _usageUnavailable.value = true
                        _usageReport.value = null
                    }
                }
            }
            _isLoadingUsage.value = false
        }
    }

    fun loadProvisioningInfo() {
        viewModelScope.launch {
            _isLoadingProvisioning.value = true
            when (val res = repository.fetchProvisioningInfo()) {
                is UiResult.Success -> _provisioningInfo.value = res.data
                is UiResult.Error -> {
                    if (_provisioningInfo.value == null) {
                        _provisioningInfo.value = ProvisioningInfo(configured = false)
                    }
                }
            }
            _isLoadingProvisioning.value = false
        }
    }

    fun loadCoParents(deviceId: String) {
        viewModelScope.launch {
            _coParentState.value = _coParentState.value.copy(isLoading = true)
            when (val res = repository.getCoParents(deviceId)) {
                is UiResult.Success -> {
                    _coParentState.value = _coParentState.value.copy(
                        isLoading = false,
                        coParents = res.data,
                    )
                }
                is UiResult.Error -> {
                    _coParentState.value = _coParentState.value.copy(
                        isLoading = false,
                    )
                }
            }
        }
    }

    fun createCoParentInvite(deviceId: String) {
        viewModelScope.launch {
            coParentInviteTimerJob?.cancel()
            _coParentState.value = _coParentState.value.copy(
                isBusy = true,
                feedbackMessage = null,
                isError = false,
            )
            when (val res = repository.createCoParentInvite(deviceId)) {
                is UiResult.Success -> {
                    val invite = res.data
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        activeInvite = invite,
                        feedbackMessage = "Share this 6-character code with the co-parent.",
                        isError = false,
                    )
                    coParentInviteTimerJob = launch {
                        while (true) {
                            val remain = ((invite.expiresAtMs - System.currentTimeMillis()) / 1000L)
                                .toInt()
                                .coerceAtLeast(0)
                            _coParentState.value = _coParentState.value.copy(inviteRemainingSec = remain)
                            if (remain == 0) break
                            delay(1_000L)
                        }
                    }
                }
                is UiResult.Error -> {
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun revokeCoParent(deviceId: String, linkId: String) {
        viewModelScope.launch {
            _coParentState.value = _coParentState.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.revokeCoParent(deviceId, linkId)) {
                is UiResult.Success -> {
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        coParents = _coParentState.value.coParents.filterNot { it.id == linkId },
                        feedbackMessage = "Co-parent access removed.",
                        isError = false,
                    )
                }
                is UiResult.Error -> {
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun acceptCoParentInvite(code: String, onSuccess: () -> Unit = {}) {
        val clean = code.trim().uppercase()
        if (!clean.matches(Regex("^[A-Z0-9]{6}$"))) {
            _coParentState.value = _coParentState.value.copy(
                feedbackMessage = "Enter the 6-character invite code.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            _coParentState.value = _coParentState.value.copy(
                isBusy = true,
                feedbackMessage = null,
                isError = false,
            )
            when (val res = repository.acceptCoParentInvite(clean)) {
                is UiResult.Success -> {
                    _selectedDeviceId.value = res.data.id
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        feedbackMessage = null,
                        isError = false,
                    )
                    _snackbar.tryEmit("Now monitoring ${res.data.name} as a co-parent.")
                    refreshDevices()
                    onSuccess()
                }
                is UiResult.Error -> {
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun leaveSharedDevice(deviceId: String) {
        viewModelScope.launch {
            _coParentState.value = _coParentState.value.copy(isBusy = true, feedbackMessage = null)
            when (val res = repository.leaveSharedDevice(deviceId)) {
                is UiResult.Success -> {
                    _coParentState.value = CoParentUiState()
                    _snackbar.tryEmit("Left shared child device.")
                    refreshDevices()
                }
                is UiResult.Error -> {
                    _coParentState.value = _coParentState.value.copy(
                        isBusy = false,
                        feedbackMessage = res.message,
                        isError = true,
                    )
                }
            }
        }
    }

    fun clearCoParentFeedback() {
        _coParentState.value = _coParentState.value.copy(feedbackMessage = null, isError = false)
    }

    fun emitMessage(message: String) {
        _snackbar.tryEmit(message)
    }

    override fun onCleared() {
        pairingTimerJob?.cancel()
        sessionTimerJob?.cancel()
        unlockTimerJob?.cancel()
        resendCooldownJob?.cancel()
        coParentInviteTimerJob?.cancel()
        webRtc.releaseSession()
        resetAudioRoute()
        super.onCleared()
    }
}
