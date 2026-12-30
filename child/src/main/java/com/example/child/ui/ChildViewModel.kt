package com.example.child.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.child.BuildConfig
import com.example.child.ChildApplication
import com.example.child.data.AlertUploadRequest
import com.example.child.data.AppUpdateDto
import com.example.child.data.ChildPairingState
import com.example.child.data.ClaimPairingRequest
import com.example.child.data.DEFAULT_VPS_URL
import com.example.child.data.VerifyPinRequest
import com.example.child.data.VerifyUnlockRequest
import com.example.child.receiver.BootReceiver
import com.example.child.service.ChildProtectionService
import com.example.child.util.AdminUnlockSession
import com.example.child.util.DeviceOwnerManager
import com.example.child.util.DiscreetModeHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject

sealed interface ChildStartupState {
    data object Loading : ChildStartupState
    data object Unpaired : ChildStartupState
    data object Paired : ChildStartupState
}

data class ChildUiFeedback(
    val isBusy: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

data class ChildUpdateState(
    val isChecking: Boolean = false,
    val info: AppUpdateDto? = null,
    val showDialog: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

class ChildViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ChildApplication

    private val _pairingStateRaw = app.prefs.pairingState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    private val _deviceOwnerActive = MutableStateFlow(DeviceOwnerManager.isDeviceOwner(app))
    val deviceOwnerActive: StateFlow<Boolean> = _deviceOwnerActive.asStateFlow()

    private val _appIconHidden = MutableStateFlow(DiscreetModeHelper.isAppIconHidden(app))
    val appIconHidden: StateFlow<Boolean> = _appIconHidden.asStateFlow()

    val pairingState: StateFlow<ChildPairingState> = app.prefs.pairingState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = ChildPairingState(),
        )

    val startupState: StateFlow<ChildStartupState> = combine(
        _pairingStateRaw,
        _deviceOwnerActive,
    ) { state, _ ->
        when {
            state == null -> ChildStartupState.Loading
            state.isPaired -> ChildStartupState.Paired
            else -> ChildStartupState.Unpaired
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ChildStartupState.Loading,
    )

    private val _ownerCheckMessage = MutableStateFlow<String?>(null)
    val ownerCheckMessage: StateFlow<String?> = _ownerCheckMessage.asStateFlow()

    val isWsConnected: StateFlow<Boolean> = app.signaling.isConnected

    fun refreshDeviceOwnerStatus(showErrorIfMissing: Boolean = false) {
        val active = DeviceOwnerManager.isDeviceOwner(app)
        _deviceOwnerActive.value = active
        if (active) {
            _ownerCheckMessage.value = null
            DeviceOwnerManager.applyStrictPolicies(app)
        } else if (showErrorIfMissing) {
            _ownerCheckMessage.value = "Device Owner is not active yet. Complete Option 1 (QR) or Option 2 (ADB) and tap again."
        }
    }

    private val _feedback = MutableStateFlow(ChildUiFeedback())
    val feedback: StateFlow<ChildUiFeedback> = _feedback.asStateFlow()

    private val _updateState = MutableStateFlow(ChildUpdateState())
    val updateState: StateFlow<ChildUpdateState> = _updateState.asStateFlow()

    private val _settingsUnlocked = MutableStateFlow(false)
    val settingsUnlocked: StateFlow<Boolean> = _settingsUnlocked.asStateFlow()

    private val _screen = MutableStateFlow("home") // home | pin_gate | settings | qr_scan | owner_guide | discreet_setup
    val screen: StateFlow<String> = _screen.asStateFlow()

    fun refreshAppIconStatus() {
        _appIconHidden.value = DiscreetModeHelper.isAppIconHidden(app)
    }

    fun setQuietNotifications(enabled: Boolean) {
        viewModelScope.launch {
            app.prefs.updateDiscreetMode(quietNotifications = enabled)
            if (ChildProtectionService.isRunning) {
                val intent = Intent(app, ChildProtectionService::class.java).apply {
                    action = ChildProtectionService.ACTION_REFRESH_NOTIFICATION
                }
                runCatching { app.startService(intent) }
            }
        }
    }

    fun setHideAppIcon(hidden: Boolean) {
        val applied = DiscreetModeHelper.setAppIconHidden(app, hidden)
        if (applied) {
            _appIconHidden.value = hidden
            viewModelScope.launch {
                app.prefs.updateDiscreetMode(hideAppIcon = hidden)
            }
        }
    }

    fun setCustomDialCode(rawDigits: String) {
        val clean = DiscreetModeHelper.sanitizeDialCode(rawDigits)
        if (!DiscreetModeHelper.isValidDialCode(clean)) {
            _feedback.value = ChildUiFeedback(
                message = "Enter 4 to 8 digits for your custom secret dial code.",
                isError = true,
            )
            return
        }
        viewModelScope.launch {
            app.prefs.updateDiscreetMode(customDialCode = clean)
            _feedback.value = ChildUiFeedback(
                message = "Custom dial code saved: ${DiscreetModeHelper.formatDialCode(clean)}",
                isError = false,
            )
        }
    }

    fun setAdminLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.prefs.updateDiscreetMode(adminLockEnabled = enabled)
        }
    }

    fun completeDiscreetSetup(hideIcon: Boolean) {
        val applied = DiscreetModeHelper.setAppIconHidden(app, hideIcon)
        if (applied) {
            _appIconHidden.value = hideIcon
        }
        viewModelScope.launch {
            val activeCode = DiscreetModeHelper.formatDialCode(pairingState.value.customDialCode)
            app.prefs.updateDiscreetMode(
                hideAppIcon = if (applied) hideIcon else null,
                setupCompleted = true,
            )
            _screen.value = if (_settingsUnlocked.value) "settings" else "home"
            _feedback.value = if (hideIcon && applied) {
                ChildUiFeedback(
                    message = "Icon hidden. Dial $activeCode or open Settings → Apps to reopen.",
                    isError = false,
                )
            } else {
                ChildUiFeedback()
            }
        }
    }

    fun navigate(target: String) {
        _feedback.value = ChildUiFeedback()
        _screen.value = target
    }

    fun lockAndGoHome() {
        AdminUnlockSession.lockNow()
        _settingsUnlocked.value = false
        _feedback.value = ChildUiFeedback()
        _screen.value = "home"
    }

    fun clearFeedback() {
        _feedback.value = ChildUiFeedback()
    }

    fun reportError(message: String) {
        _feedback.value = ChildUiFeedback(message = message, isError = true)
    }

    fun normalizeHttpsUrl(raw: String): String? {
        val t = raw.trim().trimEnd('/')
        if (t.isEmpty()) return null
        if (t.startsWith("http://", ignoreCase = true)) return null
        val withScheme = if (t.startsWith("https://", ignoreCase = true)) t else "https://$t"
        return withScheme.takeIf { it.matches(Regex("^https://[a-zA-Z0-9.-]+(:\\d+)?(/.*)?$")) }
    }

    fun parseQrAndClaim(rawQr: String, deviceName: String) {
        runCatching {
            val json = JSONObject(rawQr)
            val code = json.optString("code", "")
            if (code.matches(Regex("^\\d{6}$"))) {
                _screen.value = "home"
                claimPairing(code, deviceName)
            } else {
                _feedback.value = ChildUiFeedback(message = "Invalid QR code format.", isError = true)
                _screen.value = "home"
            }
        }.onFailure {
            val digits = rawQr.trim()
            if (digits.matches(Regex("^\\d{6}$"))) {
                _screen.value = "home"
                claimPairing(digits, deviceName)
            } else {
                _feedback.value = ChildUiFeedback(message = "Could not read Astha pairing QR.", isError = true)
                _screen.value = "home"
            }
        }
    }

    fun claimPairing(code: String, deviceName: String) {
        val normalized = DEFAULT_VPS_URL
        val cleanCode = code.trim()
        if (!cleanCode.matches(Regex("^\\d{6}$"))) {
            _feedback.value = ChildUiFeedback(message = "Enter the 6-digit code from the Parent App.", isError = true)
            return
        }
        val label = deviceName.trim().ifBlank { Build.MODEL ?: "Child Phone" }
        val isOwner = DeviceOwnerManager.isDeviceOwner(app)
        _deviceOwnerActive.value = isOwner

        viewModelScope.launch {
            _feedback.value = ChildUiFeedback(isBusy = true)
            runCatching {
                val resp = app.apiFactory.service(normalized).claimPairing(
                    ClaimPairingRequest(
                        code = cleanCode,
                        name = label,
                        model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                        androidVersion = Build.VERSION.RELEASE ?: "7.0+",
                        deviceOwnerActive = isOwner,
                    ),
                )
                if (resp.isSuccessful && resp.body() != null) {
                    val body = resp.body()!!
                    if (isOwner) {
                        DeviceOwnerManager.applyStrictPolicies(app)
                    }
                    app.prefs.savePairing(
                        vpsUrl = normalized,
                        deviceId = body.deviceId,
                        parentId = body.parentId,
                        deviceName = label,
                        deviceToken = body.deviceToken,
                        antiUninstall = body.policy?.antiUninstallEnabled ?: false,
                        intervalSec = body.policy?.locationIntervalSec ?: 120,
                    )
                    startProtectionService()
                    _screen.value = "discreet_setup"
                    _feedback.value = ChildUiFeedback(message = "Paired successfully!", isError = false)
                } else {
                    _feedback.value = ChildUiFeedback(
                        message = "Pairing failed (code invalid, expired, or device limit reached).",
                        isError = true,
                    )
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(
                    message = "Unable to connect right now. Check your internet connection.",
                    isError = true,
                )
            }
        }
    }

    fun verifyPin(pin: String) {
        if (!pin.matches(Regex("^\\d{4,6}$"))) {
            _feedback.value = ChildUiFeedback(message = "Enter a 4–6 digit PIN.", isError = true)
            return
        }
        viewModelScope.launch {
            _feedback.value = ChildUiFeedback(isBusy = true)
            val url = pairingState.value.vpsUrl
            runCatching {
                val resp = app.apiFactory.service(url).verifyPin(VerifyPinRequest(pin))
                if (resp.isSuccessful && resp.body()?.valid == true) {
                    app.prefs.resetFailedPin()
                    app.prefs.saveOfflinePinHash(AdminUnlockSession.hashPinForOfflineCache(pin))
                    AdminUnlockSession.grantGracePeriod(2L * 60L * 1000L)
                    _settingsUnlocked.value = true
                    _feedback.value = ChildUiFeedback()
                    _screen.value = "settings"
                } else {
                    val fails = app.prefs.incrementFailedPin()
                    if (fails >= 3) {
                        runCatching {
                            app.apiFactory.service(url).postAlert(
                                AlertUploadRequest(
                                    type = "WRONG_PIN",
                                    severity = "CRITICAL",
                                    title = "Repeated wrong settings PIN",
                                    message = "$fails incorrect PIN attempts inside Astha Bird.",
                                ),
                            )
                        }
                    }
                    _feedback.value = ChildUiFeedback(
                        message = "Incorrect PIN. Try again or use an emergency unlock code.",
                        isError = true,
                    )
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(message = "Could not verify PIN while offline.", isError = true)
            }
        }
    }

    fun verifyEmergencyUnlock(code: String) {
        val clean = code.trim().uppercase()
        if (clean.length < 6) {
            _feedback.value = ChildUiFeedback(message = "Enter the emergency unlock code.", isError = true)
            return
        }
        viewModelScope.launch {
            _feedback.value = ChildUiFeedback(isBusy = true)
            val url = pairingState.value.vpsUrl
            runCatching {
                val resp = app.apiFactory.service(url).verifyUnlock(VerifyUnlockRequest(clean))
                if (resp.isSuccessful && resp.body()?.valid == true) {
                    AdminUnlockSession.grantGracePeriod(2L * 60L * 1000L)
                    _settingsUnlocked.value = true
                    _feedback.value = ChildUiFeedback(message = "Emergency unlock accepted.", isError = false)
                    _screen.value = "settings"
                } else {
                    _feedback.value = ChildUiFeedback(message = "Invalid or expired unlock code.", isError = true)
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(message = "Unable to connect right now to verify code.", isError = true)
            }
        }
    }

    fun testVpsHealth() {
        val normalized = DEFAULT_VPS_URL
        viewModelScope.launch {
            _feedback.value = ChildUiFeedback(isBusy = true)
            runCatching {
                val resp = app.apiFactory.service(normalized).health()
                if (resp.isSuccessful) {
                    app.prefs.updateVpsUrl(normalized)
                    _feedback.value = ChildUiFeedback(message = "Connected securely.", isError = false)
                } else {
                    _feedback.value = ChildUiFeedback(message = "Unable to connect right now.", isError = true)
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(message = "Offline — check your internet connection.", isError = true)
            }
        }
    }

    fun startProtectionService() {
        val intent = Intent(app, ChildProtectionService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(isChecking = true, message = null, isError = false)
            val url = pairingState.value.vpsUrl
            runCatching {
                val resp = app.apiFactory.service(url).checkAppUpdate(
                    app = "bird",
                    versionCode = BuildConfig.VERSION_CODE,
                )
                val body = resp.body()
                if (resp.isSuccessful && body != null) {
                    _updateState.value = if (body.updateAvailable && !body.apkUrl.isNullOrBlank()) {
                        ChildUpdateState(
                            isChecking = false,
                            info = body,
                            showDialog = true,
                            message = "Update ${body.latestVersionName} available.",
                            isError = false,
                        )
                    } else {
                        ChildUpdateState(
                            isChecking = false,
                            info = body,
                            showDialog = false,
                            message = "You're on the latest version (v${BuildConfig.VERSION_NAME}).",
                            isError = false,
                        )
                    }
                } else {
                    _updateState.value = ChildUpdateState(
                        isChecking = false,
                        message = "Could not check for updates.",
                        isError = true,
                    )
                }
            }.onFailure {
                _updateState.value = ChildUpdateState(
                    isChecking = false,
                    message = "Unable to check updates right now.",
                    isError = true,
                )
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateState.value = _updateState.value.copy(showDialog = false)
    }

    fun unpairLocally() {
        viewModelScope.launch {
            app.mediaProjectionData = null
            DiscreetModeHelper.setAppIconHidden(app, false)
            _appIconHidden.value = false
            BootReceiver.cancelWatchdog(app)
            val stopIntent = Intent(app, ChildProtectionService::class.java).apply {
                action = ChildProtectionService.ACTION_STOP_PROTECTION
            }
            runCatching { app.startService(stopIntent) }
            app.stopService(Intent(app, ChildProtectionService::class.java))
            app.prefs.clearPairing()
            _settingsUnlocked.value = false
            _screen.value = "home"
            _feedback.value = ChildUiFeedback(message = "Device unpaired.", isError = false)
        }
    }
}
