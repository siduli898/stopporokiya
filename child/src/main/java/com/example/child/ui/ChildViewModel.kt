package com.example.child.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.child.BuildConfig
import com.example.child.ChildApplication
import com.example.child.data.AppUpdateDto
import com.example.child.data.ChildPairingState
import com.example.child.data.ClaimPairingRequest
import com.example.child.data.DEFAULT_VPS_URL
import com.example.child.data.VerifyPinRequest
import com.example.child.data.VerifyUnlockRequest
import com.example.child.service.ChildProtectionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject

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

    val pairingState: StateFlow<ChildPairingState> = app.prefs.pairingState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ChildPairingState(),
        )

    val isWsConnected: StateFlow<Boolean> = app.signaling.isConnected

    private val _feedback = MutableStateFlow(ChildUiFeedback())
    val feedback: StateFlow<ChildUiFeedback> = _feedback.asStateFlow()

    private val _updateState = MutableStateFlow(ChildUpdateState())
    val updateState: StateFlow<ChildUpdateState> = _updateState.asStateFlow()

    private val _settingsUnlocked = MutableStateFlow(false)
    val settingsUnlocked: StateFlow<Boolean> = _settingsUnlocked.asStateFlow()

    private val _screen = MutableStateFlow("home") // home | pin_gate | settings | qr_scan
    val screen: StateFlow<String> = _screen.asStateFlow()

    fun navigate(target: String) {
        _feedback.value = ChildUiFeedback()
        _screen.value = target
    }

    fun lockAndGoHome() {
        _settingsUnlocked.value = false
        _feedback.value = ChildUiFeedback()
        _screen.value = "home"
    }

    fun clearFeedback() {
        _feedback.value = ChildUiFeedback()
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
            val server = json.optString("server", DEFAULT_VPS_URL)
            val code = json.optString("code", "")
            if (code.matches(Regex("^\\d{6}$"))) {
                _screen.value = "home"
                claimPairing(server, code, deviceName)
            } else {
                _feedback.value = ChildUiFeedback(message = "Invalid QR code format.", isError = true)
                _screen.value = "home"
            }
        }.onFailure {
            val digits = rawQr.trim()
            if (digits.matches(Regex("^\\d{6}$"))) {
                _screen.value = "home"
                claimPairing(pairingState.value.vpsUrl, digits, deviceName)
            } else {
                _feedback.value = ChildUiFeedback(message = "Could not read Astha pairing QR.", isError = true)
                _screen.value = "home"
            }
        }
    }

    fun claimPairing(rawUrl: String, code: String, deviceName: String) {
        val normalized = normalizeHttpsUrl(rawUrl)
        if (normalized == null) {
            _feedback.value = ChildUiFeedback(message = "Enter a valid HTTPS server URL.", isError = true)
            return
        }
        val cleanCode = code.trim()
        if (!cleanCode.matches(Regex("^\\d{6}$"))) {
            _feedback.value = ChildUiFeedback(message = "Enter the 6-digit code from the Parent App.", isError = true)
            return
        }
        val label = deviceName.trim().ifBlank { Build.MODEL ?: "Child Phone" }

        viewModelScope.launch {
            _feedback.value = ChildUiFeedback(isBusy = true)
            runCatching {
                val resp = app.apiFactory.service(normalized).claimPairing(
                    ClaimPairingRequest(
                        code = cleanCode,
                        name = label,
                        model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                        androidVersion = Build.VERSION.RELEASE ?: "7.0+",
                    ),
                )
                if (resp.isSuccessful && resp.body() != null) {
                    val body = resp.body()!!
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
                    _feedback.value = ChildUiFeedback(message = "Paired successfully!", isError = false)
                } else {
                    _feedback.value = ChildUiFeedback(
                        message = "Pairing failed (code invalid, expired, or device limit reached).",
                        isError = true,
                    )
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(
                    message = "Unable to reach the server. Check your internet connection.",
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
                    _settingsUnlocked.value = true
                    _feedback.value = ChildUiFeedback()
                    _screen.value = "settings"
                } else {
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
                    _settingsUnlocked.value = true
                    _feedback.value = ChildUiFeedback(message = "Emergency unlock accepted.", isError = false)
                    _screen.value = "settings"
                } else {
                    _feedback.value = ChildUiFeedback(message = "Invalid or expired unlock code.", isError = true)
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(message = "Unable to reach the server to verify code.", isError = true)
            }
        }
    }

    fun testVpsHealth(rawUrl: String) {
        val normalized = normalizeHttpsUrl(rawUrl) ?: run {
            _feedback.value = ChildUiFeedback(message = "Enter a valid HTTPS URL.", isError = true)
            return
        }
        viewModelScope.launch {
            _feedback.value = ChildUiFeedback(isBusy = true)
            runCatching {
                val start = System.currentTimeMillis()
                val resp = app.apiFactory.service(normalized).health()
                val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (resp.isSuccessful) {
                    val previousUrl = pairingState.value.vpsUrl
                    app.prefs.updateVpsUrl(normalized)
                    if (pairingState.value.isPaired && previousUrl != normalized) {
                        val token = app.prefs.getDeviceToken()
                        if (token.isNotEmpty()) {
                            app.signaling.connect(normalized, token)
                        }
                    }
                    _feedback.value = ChildUiFeedback(message = "Connected (${ms} ms).", isError = false)
                } else {
                    _feedback.value = ChildUiFeedback(message = "HTTP ${resp.code()} error.", isError = true)
                }
            }.onFailure {
                _feedback.value = ChildUiFeedback(message = "Server unreachable.", isError = true)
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
                    app = "child",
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
                    message = "Unable to reach server to check updates.",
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
            app.stopService(Intent(app, ChildProtectionService::class.java))
            app.prefs.clearPairing()
            _settingsUnlocked.value = false
            _screen.value = "home"
            _feedback.value = ChildUiFeedback(message = "Device unpaired.", isError = false)
        }
    }
}
