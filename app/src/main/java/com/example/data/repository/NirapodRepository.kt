package com.example.data.repository

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.core.util.Formatters
import com.example.data.local.ActivityEventEntity
import com.example.data.local.AppDatabase
import com.example.data.local.DeviceEntity
import com.example.data.local.LocationPointEntity
import com.example.data.local.PreferencesStore
import com.example.data.model.ActiveSession
import com.example.data.model.ActivityEvent
import com.example.data.model.AppSettings
import com.example.data.model.AppUpdateInfo
import com.example.data.model.AppUsageEntry
import com.example.data.model.AuthSession
import com.example.data.model.ChildDevice
import com.example.data.model.ChildNotification
import com.example.data.model.ConnectionState
import com.example.data.model.DailyUsageReport
import com.example.data.model.EmergencyUnlockCode
import com.example.data.model.IceServerConfig
import com.example.data.model.LicenseInfo
import com.example.data.model.LicenseStatus
import com.example.data.model.LocationPoint
import com.example.data.model.PairingCode
import com.example.data.model.ProvisioningInfo
import com.example.data.model.PushDeliveryStatus
import com.example.data.model.SafeZone
import com.example.data.model.SafetyAlert
import com.example.data.model.UiResult
import com.example.data.remote.ActivateLicenseRequest
import com.example.data.remote.ChangePasswordRequest
import com.example.data.remote.ChildDeviceDto
import com.example.data.remote.CreateSafeZoneRequest
import com.example.data.remote.DeleteAccountRequest
import com.example.data.remote.ForgotPasswordRequest
import com.example.data.remote.GuardPinRequest
import com.example.data.remote.GuardToggleRequest
import com.example.data.remote.LicenseDto
import com.example.data.remote.LockDeviceRequest
import com.example.data.remote.LoginRequest
import com.example.data.remote.LogoutOthersRequest
import com.example.data.remote.PushTokenRequest
import com.example.data.remote.RefreshRequest
import com.example.data.remote.RegisterRequest
import com.example.data.remote.ResetPasswordRequest
import com.example.data.remote.SafeZoneDto
import com.example.data.remote.SignalEvent
import com.example.data.remote.UpdateProfileRequest
import com.example.data.remote.UpdateSafeZoneRequest
import com.example.data.remote.VerifyEmailRequest
import com.example.data.remote.VpsClientFactory
import com.example.data.webrtc.WebRtcSessionManager
import com.example.notifications.AlertNotifier
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

class NirapodRepository(
    private val context: Context,
) {
    private val db = AppDatabase.getInstance(context)
    val prefs = PreferencesStore(context)
    private val clientFactory: VpsClientFactory = VpsClientFactory(
        tokenProvider = { prefs.getAccessToken() },
        tokenRefresher = { baseUrl -> refreshAccessToken(baseUrl) },
    )
    val signaling = com.example.data.remote.SignalingClient(clientFactory.createOkHttpForWebSocket())
    val webRtc = WebRtcSessionManager(context)

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val authSession: Flow<AuthSession> = prefs.authSession
    val hasCompletedOnboarding: Flow<Boolean> = prefs.hasCompletedOnboarding
    val licenseInfo: Flow<LicenseInfo> = prefs.licenseInfo
    val appSettings: Flow<AppSettings> = prefs.appSettings
    val connectionState: StateFlow<ConnectionState> = signaling.connectionState
    val signalEvents: SharedFlow<SignalEvent> = signaling.events

    val devices: Flow<List<ChildDevice>> = db.deviceDao().observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val recentEvents: Flow<List<ActivityEvent>> = db.activityEventDao().observeRecent().map { list ->
        list.map { it.toDomain() }
    }

    init {
        repoScope.launch {
            signaling.events.collect { event ->
                handleSignalEvent(event)
            }
        }
        repoScope.launch {
            val session = prefs.authSession.first()
            if (session.isAuthenticated) {
                val token = prefs.getAccessToken()
                if (token.isNotEmpty()) {
                    signaling.connect(session.vpsBaseUrl, token)
                }
            }
        }
    }

    fun observeLocationHistory(deviceId: String, sinceMs: Long): Flow<List<LocationPoint>> {
        return db.locationDao().observeForDeviceSince(deviceId, sinceMs).map { list ->
            list.map { it.toDomain() }
        }
    }

    private suspend fun handleSignalEvent(event: SignalEvent) {
        when (event) {
            is SignalEvent.DevicePaired -> {
                db.activityEventDao().insert(
                    ActivityEventEntity(
                        deviceId = event.deviceId,
                        category = "pairing",
                        title = "Device paired",
                        detail = "${event.name} joined your family account.",
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                refreshDevices()
            }
            is SignalEvent.DeviceStatus -> {
                val existing = db.deviceDao().getById(event.deviceId)
                if (existing != null) {
                    db.deviceDao().upsert(
                        existing.copy(
                            isOnline = event.isOnline,
                            batteryPercent = event.batteryPercent,
                            isCharging = event.isCharging,
                            signalQuality = event.signalQuality,
                            deviceAdminActive = event.deviceAdminActive,
                            deviceOwnerActive = event.deviceOwnerActive,
                            usageAccessGranted = event.usageAccessGranted,
                            lastSeenAt = event.timestampMs,
                        ),
                    )
                }
            }
            is SignalEvent.LocationUpdate -> {
                val existing = db.deviceDao().getById(event.deviceId)
                if (existing != null) {
                    db.deviceDao().upsert(
                        existing.copy(
                            latitude = event.latitude,
                            longitude = event.longitude,
                            accuracyMeters = event.accuracyMeters,
                            speedMps = event.speedMps,
                            addressLabel = event.addressLabel ?: existing.addressLabel,
                            locationUpdatedAt = event.recordedAtMs,
                            lastSeenAt = maxOf(existing.lastSeenAt, event.recordedAtMs),
                        ),
                    )
                }
                db.locationDao().insert(
                    LocationPointEntity(
                        deviceId = event.deviceId,
                        latitude = event.latitude,
                        longitude = event.longitude,
                        accuracyMeters = event.accuracyMeters,
                        speedMps = event.speedMps,
                        addressLabel = event.addressLabel,
                        recordedAt = event.recordedAtMs,
                    ),
                )
                val sevenDaysAgo = System.currentTimeMillis() - 7L * 24L * 3_600_000L
                db.locationDao().pruneOlderThan(sevenDaysAgo)
            }
            is SignalEvent.GeofenceAlert -> {
                val verb = if (event.transition == "exit") "left" else "entered"
                db.activityEventDao().insert(
                    ActivityEventEntity(
                        deviceId = event.deviceId,
                        category = "geofence",
                        title = "${event.deviceName} $verb ${event.zoneName}",
                        detail = if (event.transition == "exit") {
                            "Outside safe zone (${event.distanceMeters} m away)."
                        } else {
                            "Back inside safe zone."
                        },
                        createdAt = event.occurredAtMs,
                    ),
                )
            }
            is SignalEvent.AlertReceived -> {
                db.activityEventDao().insert(
                    ActivityEventEntity(
                        deviceId = event.deviceId,
                        category = "alert",
                        title = event.title,
                        detail = event.message,
                        createdAt = event.occurredAtMs,
                    ),
                )
                AlertNotifier.showAlert(
                    context = context,
                    notificationId = event.id.hashCode(),
                    title = event.title,
                    message = event.message,
                    severity = event.severity,
                )
            }
            is SignalEvent.LockStateChanged -> {
                val existing = db.deviceDao().getById(event.deviceId)
                if (existing != null) {
                    db.deviceDao().upsert(
                        existing.copy(
                            isLocked = event.isLocked,
                            lockMessage = event.lockMessage,
                            lockCallbackNumber = event.lockCallbackNumber,
                            lockedAtMs = event.lockedAtMs,
                        ),
                    )
                }
            }
            else -> Unit
        }
    }

    suspend fun testVpsConnection(rawUrl: String): UiResult<Long> = withContext(Dispatchers.IO) {
        val normalized = Formatters.normalizeVpsUrl(rawUrl)
            ?: return@withContext UiResult.Error(
                "Enter a valid HTTPS server URL (e.g. https://api.yourdomain.com).",
            )
        runCatching {
            val service = clientFactory.getService(normalized)
            val start = System.currentTimeMillis()
            val response = service.health()
            val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            if (response.isSuccessful) {
                prefs.saveVpsUrl(normalized, latencyMs)
                UiResult.Success(latencyMs)
            } else {
                UiResult.Error("Server responded with HTTP ${response.code()}", response.code())
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    private fun deviceLabel(): String {
        val mfg = Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty().trim()
        return listOf(mfg, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Astha Nest Device" }
    }

    @SuppressLint("HardwareIds")
    private fun deviceFingerprint(): String? {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().trim()
        if (androidId.length < 4) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("astha_nest_trial_v1:$androidId".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun login(rawUrl: String, email: String, password: String): UiResult<Boolean> =
        withContext(Dispatchers.IO) {
            val normalized = Formatters.normalizeVpsUrl(rawUrl)
                ?: return@withContext UiResult.Error("Service connection is unavailable.")
            runCatching {
                val service = clientFactory.getService(normalized)
                val response = service.login(LoginRequest(email.trim(), password, deviceLabel()))
                if (response.isSuccessful && response.body() != null) {
                    val body = response.body()!!
                    prefs.saveAuth(
                        vpsBaseUrl = normalized,
                        email = body.parentEmail,
                        name = body.parentName,
                        accessToken = body.accessToken,
                        refreshToken = body.refreshToken,
                        emailVerified = body.emailVerified,
                        trialEligible = body.trialEligible,
                        sessionId = body.sessionId,
                    )
                    body.license?.let { prefs.saveLicense(it.toDomain()) }
                    if (body.emailVerified) {
                        signaling.connect(normalized, body.accessToken)
                        refreshDevices()
                    }
                    UiResult.Success(body.emailVerified)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Invalid email or password."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun register(rawUrl: String, name: String, email: String, password: String): UiResult<Pair<Boolean, Boolean>> =
        withContext(Dispatchers.IO) {
            val normalized = Formatters.normalizeVpsUrl(rawUrl)
                ?: return@withContext UiResult.Error("Service connection is unavailable.")
            runCatching {
                val service = clientFactory.getService(normalized)
                val response = service.register(
                    RegisterRequest(
                        name = name.trim(),
                        email = email.trim(),
                        password = password,
                        deviceFingerprint = deviceFingerprint(),
                        deviceLabel = deviceLabel(),
                    ),
                )
                if (response.isSuccessful && response.body() != null) {
                    val body = response.body()!!
                    prefs.saveAuth(
                        vpsBaseUrl = normalized,
                        email = body.parentEmail,
                        name = body.parentName,
                        accessToken = body.accessToken,
                        refreshToken = body.refreshToken,
                        emailVerified = body.emailVerified,
                        trialEligible = body.trialEligible,
                        sessionId = body.sessionId,
                    )
                    body.license?.let { prefs.saveLicense(it.toDomain()) }
                    if (body.emailVerified) {
                        signaling.connect(normalized, body.accessToken)
                    }
                    UiResult.Success(body.emailVerified to body.verificationSent)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not create account."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun verifyEmailOtp(code: String): UiResult<Boolean> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url)
                .verifyEmail(VerifyEmailRequest(code.trim(), deviceFingerprint()))
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                prefs.setEmailVerified(body.emailVerified)
                body.license?.let { prefs.saveLicense(it.toDomain()) }
                val token = prefs.getAccessToken()
                if (token.isNotEmpty()) {
                    signaling.connect(url, token)
                    refreshDevices()
                }
                UiResult.Success(body.trialGranted)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Incorrect or expired verification code."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun resendVerificationOtp(): UiResult<String> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).resendVerification()
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(
                    response.body()!!.message ?: "Verification code requested.",
                )
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not resend code."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun requestPasswordReset(rawUrl: String, email: String): UiResult<String> = withContext(Dispatchers.IO) {
        val normalized = Formatters.normalizeVpsUrl(rawUrl)
            ?: return@withContext UiResult.Error("Service connection is unavailable.")
        runCatching {
            val response = clientFactory.getUnauthenticatedService(normalized)
                .forgotPassword(ForgotPasswordRequest(email.trim()))
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(
                    response.body()!!.message ?: "If an account exists, a 6-digit reset code was sent.",
                )
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not request password reset."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun confirmPasswordReset(
        rawUrl: String,
        email: String,
        code: String,
        newPassword: String,
    ): UiResult<String> = withContext(Dispatchers.IO) {
        val normalized = Formatters.normalizeVpsUrl(rawUrl)
            ?: return@withContext UiResult.Error("Service connection is unavailable.")
        runCatching {
            val response = clientFactory.getUnauthenticatedService(normalized)
                .resetPassword(ResetPasswordRequest(email.trim(), code.trim(), newPassword))
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(response.body()!!.message ?: "Password updated. Sign in with your new password.")
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Invalid or expired reset code."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun fetchActiveSessions(): UiResult<List<ActiveSession>> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).getSessions()
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(
                    response.body()!!.map {
                        ActiveSession(
                            sessionId = it.sessionId,
                            deviceLabel = it.deviceLabel,
                            createdAtMs = it.createdAtMs,
                            lastUsedAtMs = it.lastUsedAtMs,
                            expiresAtMs = it.expiresAtMs,
                            isCurrent = it.isCurrent,
                        )
                    },
                )
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not load active sessions."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun revokeSession(sessionId: String): UiResult<Unit> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).revokeSession(sessionId)
            if (response.isSuccessful) UiResult.Success(Unit)
            else UiResult.Error(
                clientFactory.parseError(response.errorBody()?.string(), "Could not sign out that device."),
                response.code(),
            )
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun logoutOtherSessions(): UiResult<Unit> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).logoutOthers(LogoutOthersRequest(deviceLabel()))
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                prefs.saveTokens(
                    accessToken = body.accessToken,
                    refreshToken = body.refreshToken,
                    sessionId = body.sessionId,
                    emailVerified = body.emailVerified,
                    trialEligible = body.trialEligible,
                )
                body.license?.let { prefs.saveLicense(it.toDomain()) }
                signaling.connect(url, body.accessToken)
                UiResult.Success(Unit)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not sign out other devices."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun updateProfileName(newName: String): UiResult<String> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).updateProfile(UpdateProfileRequest(newName.trim()))
            if (response.isSuccessful && response.body() != null) {
                val saved = response.body()!!.name.ifBlank { newName.trim() }
                prefs.saveParentName(saved)
                UiResult.Success(saved)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not update profile name."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun changePassword(currentPassword: String, newPassword: String): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url)
                    .changePassword(ChangePasswordRequest(currentPassword, newPassword, deviceLabel()))
                if (response.isSuccessful && response.body() != null) {
                    val body = response.body()!!
                    prefs.saveTokens(
                        accessToken = body.accessToken,
                        refreshToken = body.refreshToken,
                        sessionId = body.sessionId,
                        emailVerified = body.emailVerified,
                        trialEligible = body.trialEligible,
                    )
                    signaling.connect(url, body.accessToken)
                    UiResult.Success(Unit)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not change password."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun deleteAccount(currentPassword: String): UiResult<Unit> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).deleteAccount(DeleteAccountRequest(currentPassword))
            if (response.isSuccessful) {
                webRtc.releaseSession()
                signaling.disconnect()
                clearLocalCache()
                prefs.clearSession(keepServerUrl = true)
                UiResult.Success(Unit)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not delete account."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun refreshDevices(): UiResult<List<ChildDevice>> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).getDevices()
            if (response.isSuccessful && response.body() != null) {
                val mapped = response.body()!!.map { it.toEntity() }
                if (mapped.isEmpty()) {
                    db.deviceDao().clearAll()
                } else {
                    db.deviceDao().deleteNotIn(mapped.map { it.id })
                    db.deviceDao().upsertAll(mapped)
                }
                prefs.saveLastSync()
                UiResult.Success(mapped.map { it.toDomain() })
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Unable to sync devices."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun createPairingCode(): UiResult<PairingCode> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).createPairingCode()
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                UiResult.Success(PairingCode(body.code, body.qrPayload, body.expiresAtMs))
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not generate pairing code."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun unpairDevice(deviceId: String): UiResult<Unit> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).unpairDevice(deviceId)
            if (response.isSuccessful) {
                db.deviceDao().deleteById(deviceId)
                UiResult.Success(Unit)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Failed to unpair device."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun refreshLocationHistory(deviceId: String, range: String = "24h"): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).getLocationHistory(deviceId, range)
                if (response.isSuccessful && response.body() != null) {
                    val sinceMs = if (range == "today") {
                        System.currentTimeMillis() - 12L * 3_600_000L
                    } else {
                        System.currentTimeMillis() - 24L * 3_600_000L
                    }
                    val entities = response.body()!!.map {
                        LocationPointEntity(
                            deviceId = deviceId,
                            latitude = it.latitude,
                            longitude = it.longitude,
                            accuracyMeters = it.accuracyMeters,
                            speedMps = it.speedMps,
                            addressLabel = it.addressLabel,
                            recordedAt = it.recordedAtMs,
                        )
                    }
                    db.locationDao().replaceRange(deviceId, sinceMs)
                    db.locationDao().insertAll(entities)
                    UiResult.Success(Unit)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Failed to load route history."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun toggleAntiUninstall(deviceId: String, enabled: Boolean): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url)
                    .toggleAntiUninstall(deviceId, GuardToggleRequest(enabled))
                if (response.isSuccessful && response.body() != null) {
                    val status = response.body()!!
                    val existing = db.deviceDao().getById(deviceId)
                    if (existing != null) {
                        db.deviceDao().upsert(
                            existing.copy(
                                antiUninstallEnabled = status.antiUninstallEnabled,
                                pinConfigured = status.pinConfigured,
                                pinUpdatedAt = status.pinUpdatedAtMs,
                            ),
                        )
                    }
                    db.activityEventDao().insert(
                        ActivityEventEntity(
                            deviceId = deviceId,
                            category = "guard",
                            title = if (enabled) "Anti-uninstall enabled" else "Anti-uninstall paused",
                            detail = "Protection policy updated.",
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                    UiResult.Success(Unit)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not update lock policy."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun updateGuardPin(deviceId: String, pin: String): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).updateGuardPin(deviceId, GuardPinRequest(pin))
                if (response.isSuccessful && response.body() != null) {
                    val status = response.body()!!
                    val existing = db.deviceDao().getById(deviceId)
                    if (existing != null) {
                        db.deviceDao().upsert(
                            existing.copy(
                                pinConfigured = status.pinConfigured,
                                pinUpdatedAt = status.pinUpdatedAtMs,
                            ),
                        )
                    }
                    UiResult.Success(Unit)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Failed to update Child PIN."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun generateEmergencyUnlockCode(deviceId: String): UiResult<EmergencyUnlockCode> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).generateEmergencyUnlockCode(deviceId)
                if (response.isSuccessful && response.body() != null) {
                    val body = response.body()!!
                    UiResult.Success(EmergencyUnlockCode(body.code, body.expiresAtMs))
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not create unlock code."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun refreshLicenseStatus(): UiResult<LicenseInfo> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).getLicenseStatus()
            if (response.isSuccessful && response.body() != null) {
                val info = response.body()!!.toDomain()
                prefs.saveLicense(info)
                UiResult.Success(info)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Unable to verify license."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun activateLicense(licenseKey: String): UiResult<LicenseInfo> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).activateLicense(ActivateLicenseRequest(licenseKey.trim().uppercase()))
            if (response.isSuccessful && response.body() != null) {
                val info = response.body()!!.toDomain()
                prefs.saveLicense(info)
                UiResult.Success(info)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Invalid or already redeemed license key."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun fetchIceServers(): List<IceServerConfig> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext listOf(IceServerConfig(listOf("stun:stun.l.google.com:19302")))
        runCatching {
            val response = clientFactory.getService(url).getIceServers()
            if (response.isSuccessful && response.body() != null) {
                val list = response.body()!!.iceServers.map {
                    IceServerConfig(it.urls, it.username, it.credential)
                }
                list.ifEmpty { listOf(IceServerConfig(listOf("stun:stun.l.google.com:19302"))) }
            } else {
                listOf(IceServerConfig(listOf("stun:stun.l.google.com:19302")))
            }
        }.getOrDefault(listOf(IceServerConfig(listOf("stun:stun.l.google.com:19302"))))
    }

    suspend fun fetchNotifications(deviceId: String): UiResult<List<ChildNotification>> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).getNotifications(deviceId)
                if (response.isSuccessful && response.body() != null) {
                    UiResult.Success(
                        response.body()!!.map {
                            ChildNotification(
                                id = it.id,
                                deviceId = it.deviceId,
                                packageName = it.packageName,
                                appLabel = it.appLabel,
                                title = it.title,
                                textPreview = it.textPreview,
                                postedAtMs = it.postedAtMs,
                            )
                        },
                    )
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not load notifications."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun clearNotifications(deviceId: String): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).clearNotifications(deviceId)
                if (response.isSuccessful) UiResult.Success(Unit)
                else UiResult.Error("Failed to clear notifications.", response.code())
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun fetchSafeZones(deviceId: String): UiResult<List<SafeZone>> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).getSafeZones(deviceId)
                if (response.isSuccessful && response.body() != null) {
                    UiResult.Success(response.body()!!.map { it.toDomain() })
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not load safe zones."),
                        response.code(),
                    )
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun createSafeZone(
        deviceId: String,
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Int,
    ): UiResult<SafeZone> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).createSafeZone(
                deviceId = deviceId,
                request = CreateSafeZoneRequest(name.trim(), latitude, longitude, radiusMeters),
            )
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(response.body()!!.toDomain())
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not create safe zone."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun toggleSafeZone(
        deviceId: String,
        zoneId: String,
        isActive: Boolean,
    ): UiResult<SafeZone> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).updateSafeZone(
                deviceId = deviceId,
                zoneId = zoneId,
                request = UpdateSafeZoneRequest(isActive = isActive),
            )
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(response.body()!!.toDomain())
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not update safe zone."),
                    response.code(),
                )
            }
        }.getOrElse { ex ->
            UiResult.Error(friendlyNetworkError(ex))
        }
    }

    suspend fun deleteSafeZone(deviceId: String, zoneId: String): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).deleteSafeZone(deviceId, zoneId)
                if (response.isSuccessful) UiResult.Success(Unit)
                else UiResult.Error("Could not remove safe zone.", response.code())
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun checkAppUpdate(currentVersionCode: Int): UiResult<AppUpdateInfo> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getUnauthenticatedService(url)
                    .checkAppUpdate(app = "nest", versionCode = currentVersionCode)
                if (response.isSuccessful && response.body() != null) {
                    val body = response.body()!!
                    UiResult.Success(
                        AppUpdateInfo(
                            app = body.app,
                            updateAvailable = body.updateAvailable,
                            latestVersionCode = body.latestVersionCode,
                            latestVersionName = body.latestVersionName,
                            mandatory = body.mandatory,
                            releaseNotes = body.releaseNotes,
                            apkUrl = body.apkUrl,
                            sha256 = body.sha256,
                        ),
                    )
                } else {
                    UiResult.Error("Could not check for updates.", response.code())
                }
            }.getOrElse { ex ->
                UiResult.Error(friendlyNetworkError(ex))
            }
        }

    suspend fun fetchProvisioningInfo(): UiResult<ProvisioningInfo> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).getProvisioningInfo()
            if (response.isSuccessful && response.body() != null) {
                val b = response.body()!!
                UiResult.Success(
                    ProvisioningInfo(
                        configured = b.configured,
                        apkUrl = b.apkUrl,
                        sha256Checksum = b.sha256Checksum,
                        provisioningQrPayload = b.provisioningQrPayload,
                        requireDeviceOwnerPairing = b.requireDeviceOwnerPairing,
                        adbCommand = b.adbCommand,
                    ),
                )
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not load provisioning QR."),
                    response.code(),
                )
            }
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun fetchPushStatus(): UiResult<PushDeliveryStatus> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).getPushStatus()
            if (response.isSuccessful && response.body() != null) {
                val b = response.body()!!
                UiResult.Success(
                    PushDeliveryStatus(
                        fcmServerConfigured = b.fcmServerConfigured,
                        registeredTokens = b.registeredTokens,
                        deliveryMode = b.deliveryMode,
                        unavailable = false,
                    ),
                )
            } else if (response.code() == 404) {
                UiResult.Success(PushDeliveryStatus(unavailable = true))
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not load alert delivery status."),
                    response.code(),
                )
            }
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun registerPushToken(token: String): UiResult<Unit> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (clean.length < 20) return@withContext UiResult.Error("Invalid push token.")
        val url = prefs.getVpsUrl()
        val access = prefs.getAccessToken()
        if (url.isBlank() || access.isBlank()) return@withContext UiResult.Error("Not signed in.")
        runCatching {
            val response = clientFactory.getService(url).registerPushToken(PushTokenRequest(clean))
            if (response.isSuccessful) UiResult.Success(Unit)
            else UiResult.Error("Could not register push token.", response.code())
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun fetchAlerts(limit: Int = 50): UiResult<Pair<List<SafetyAlert>, Int>> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).getAlerts(limit)
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                val mapped = body.alerts.map {
                    SafetyAlert(
                        id = it.id,
                        deviceId = it.deviceId,
                        deviceName = it.deviceName,
                        type = it.type,
                        severity = it.severity,
                        title = it.title,
                        message = it.message,
                        isRead = it.isRead,
                        occurredAtMs = it.occurredAtMs,
                    )
                }
                UiResult.Success(mapped to body.unreadCount)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not load alerts."),
                    response.code(),
                )
            }
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun markAllAlertsRead(): UiResult<Unit> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).markAllAlertsRead()
            if (response.isSuccessful) UiResult.Success(Unit)
            else UiResult.Error("Could not mark alerts read.", response.code())
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun markAlertRead(alertId: String): UiResult<Int> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).markAlertRead(alertId)
            if (response.isSuccessful && response.body() != null) {
                UiResult.Success(response.body()!!.unreadCount)
            } else {
                UiResult.Error("Could not update alert.", response.code())
            }
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun lockDevice(
        deviceId: String,
        message: String,
        callbackNumber: String?,
    ): UiResult<Boolean> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        val cleanMsg = message.trim().take(180).ifBlank {
            "Phone locked by parent. Please return home or call immediately."
        }
        val cleanPhone = callbackNumber?.trim()?.take(24)?.takeIf { it.isNotEmpty() }
        runCatching {
            val response = clientFactory.getService(url).lockDevice(
                deviceId = deviceId,
                request = LockDeviceRequest(message = cleanMsg, callbackNumber = cleanPhone),
            )
            if (response.isSuccessful && response.body() != null) {
                val b = response.body()!!
                val existing = db.deviceDao().getById(deviceId)
                if (existing != null) {
                    db.deviceDao().upsert(
                        existing.copy(
                            isLocked = true,
                            lockMessage = b.lockMessage ?: cleanMsg,
                            lockCallbackNumber = b.lockCallbackNumber ?: cleanPhone,
                            lockedAtMs = b.lockedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        ),
                    )
                }
                UiResult.Success(b.delivered)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not lock phone."),
                    response.code(),
                )
            }
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun unlockDevice(deviceId: String): UiResult<Boolean> = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
        runCatching {
            val response = clientFactory.getService(url).unlockDevice(deviceId)
            if (response.isSuccessful && response.body() != null) {
                val existing = db.deviceDao().getById(deviceId)
                if (existing != null) {
                    db.deviceDao().upsert(
                        existing.copy(
                            isLocked = false,
                            lockMessage = null,
                            lockCallbackNumber = null,
                            lockedAtMs = 0L,
                        ),
                    )
                }
                UiResult.Success(response.body()!!.delivered)
            } else {
                UiResult.Error(
                    clientFactory.parseError(response.errorBody()?.string(), "Could not unlock phone."),
                    response.code(),
                )
            }
        }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
    }

    suspend fun fetchUsageReport(deviceId: String, date: String? = null): UiResult<DailyUsageReport> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Server connection is unavailable.")
            runCatching {
                val response = clientFactory.getService(url).getUsageReport(deviceId, date)
                if (response.isSuccessful && response.body() != null) {
                    val b = response.body()!!
                    UiResult.Success(
                        DailyUsageReport(
                            deviceId = b.deviceId.ifBlank { deviceId },
                            reportDate = b.reportDate,
                            totalScreenTimeMs = b.totalScreenTimeMs,
                            usageAccessGranted = b.usageAccessGranted,
                            updatedAtMs = b.updatedAtMs,
                            entries = b.entries.map {
                                AppUsageEntry(it.packageName, it.appLabel, it.durationMs)
                            },
                        ),
                    )
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not load app usage."),
                        response.code(),
                    )
                }
            }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
        }

    fun requestUsageRefresh(deviceId: String): Boolean {
        return signaling.requestUsageReport(deviceId)
    }

    suspend fun getCoParents(deviceId: String): UiResult<List<com.example.data.model.CoParentLink>> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Not connected to server.")
            runCatching {
                val response = clientFactory.getService(url).getCoParents(deviceId)
                if (response.isSuccessful && response.body() != null) {
                    UiResult.Success(
                        response.body()!!.map {
                            com.example.data.model.CoParentLink(
                                id = it.id,
                                coParentId = it.coParentId,
                                name = it.name,
                                email = it.email,
                                createdAtMs = it.createdAtMs,
                            )
                        },
                    )
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not load co-parents."),
                        response.code(),
                    )
                }
            }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
        }

    suspend fun createCoParentInvite(deviceId: String): UiResult<com.example.data.model.CoParentInvite> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Not connected to server.")
            runCatching {
                val response = clientFactory.getService(url).createCoParentInvite(deviceId)
                if (response.isSuccessful && response.body() != null) {
                    val b = response.body()!!
                    UiResult.Success(
                        com.example.data.model.CoParentInvite(
                            code = b.code,
                            deviceId = b.deviceId,
                            deviceName = b.deviceName,
                            expiresAtMs = b.expiresAtMs,
                        ),
                    )
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not create invite code."),
                        response.code(),
                    )
                }
            }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
        }

    suspend fun revokeCoParent(deviceId: String, linkId: String): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Not connected to server.")
            runCatching {
                val response = clientFactory.getService(url).revokeCoParent(deviceId, linkId)
                if (response.isSuccessful) {
                    UiResult.Success(Unit)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not remove co-parent."),
                        response.code(),
                    )
                }
            }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
        }

    suspend fun acceptCoParentInvite(code: String): UiResult<ChildDevice> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Not connected to server.")
            runCatching {
                val response = clientFactory.getService(url)
                    .acceptCoParentInvite(com.example.data.remote.AcceptCoParentInviteRequest(code.trim().uppercase()))
                if (response.isSuccessful && response.body() != null) {
                    val entity = response.body()!!.toEntity()
                    db.deviceDao().upsert(entity)
                    db.activityEventDao().insert(
                        ActivityEventEntity(
                            deviceId = entity.id,
                            category = "co_parent",
                            title = "Joined shared device",
                            detail = "${entity.name} is now available for co-parent monitoring.",
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                    UiResult.Success(entity.toDomain())
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Invalid or expired invite code."),
                        response.code(),
                    )
                }
            }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
        }

    suspend fun leaveSharedDevice(deviceId: String): UiResult<Unit> =
        withContext(Dispatchers.IO) {
            val url = prefs.getVpsUrl()
            if (url.isBlank()) return@withContext UiResult.Error("Not connected to server.")
            runCatching {
                val response = clientFactory.getService(url).leaveSharedDevice(deviceId)
                if (response.isSuccessful) {
                    db.deviceDao().deleteById(deviceId)
                    UiResult.Success(Unit)
                } else {
                    UiResult.Error(
                        clientFactory.parseError(response.errorBody()?.string(), "Could not leave shared device."),
                        response.code(),
                    )
                }
            }.getOrElse { ex -> UiResult.Error(friendlyNetworkError(ex)) }
        }

    suspend fun setOnboardingCompleted(completed: Boolean = true) {
        prefs.setOnboardingCompleted(completed)
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        prefs.updateSettings(transform)
    }

    private val refreshMutex = Mutex()

    private suspend fun refreshAccessToken(baseUrl: String): String? = refreshMutex.withLock {
        val currentRefresh = prefs.getRefreshToken()
        if (currentRefresh.isBlank()) return@withLock null
        runCatching {
            val response = clientFactory.getUnauthenticatedService(baseUrl)
                .refresh(RefreshRequest(currentRefresh, deviceLabel()))
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                prefs.saveTokens(
                    accessToken = body.accessToken,
                    refreshToken = body.refreshToken,
                    sessionId = body.sessionId,
                    emailVerified = body.emailVerified,
                    trialEligible = body.trialEligible,
                )
                body.license?.let { prefs.saveLicense(it.toDomain()) }
                val cleanUrl = baseUrl.trimEnd('/')
                signaling.connect(cleanUrl, body.accessToken)
                body.accessToken
            } else {
                null
            }
        }.getOrNull()
    }

    suspend fun clearLocalCache() = withContext(Dispatchers.IO) {
        db.deviceDao().clearAll()
        db.locationDao().clearAll()
        db.activityEventDao().clearAll()
    }

    suspend fun signOut(keepServerUrl: Boolean = true) = withContext(Dispatchers.IO) {
        val url = prefs.getVpsUrl()
        val refreshToken = prefs.getRefreshToken()
        if (url.isNotBlank() && refreshToken.isNotBlank()) {
            runCatching {
                clientFactory.getUnauthenticatedService(url).logout(RefreshRequest(refreshToken))
            }
        }
        webRtc.releaseSession()
        signaling.disconnect()
        clearLocalCache()
        prefs.clearSession(keepServerUrl)
    }

    private fun friendlyNetworkError(ex: Throwable): String {
        return when (ex) {
            is IOException -> "Unable to connect right now. Please check your internet connection."
            else -> ex.localizedMessage ?: "Unexpected connection error."
        }
    }

    private fun ChildDeviceDto.toEntity() = DeviceEntity(
        id = id,
        name = name,
        model = model,
        androidVersion = androidVersion,
        isOnline = isOnline,
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        signalQuality = signalQuality,
        lastSeenAt = lastSeenAtMs,
        antiUninstallEnabled = antiUninstallEnabled,
        deviceAdminActive = deviceAdminActive,
        pinConfigured = pinConfigured,
        pinUpdatedAt = pinUpdatedAtMs,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        speedMps = speedMps,
        addressLabel = addressLabel,
        locationUpdatedAt = locationUpdatedAtMs,
        locationIntervalSec = locationIntervalSec,
        deviceOwnerActive = deviceOwnerActive,
        usageAccessGranted = usageAccessGranted,
        isLocked = isLocked,
        lockMessage = lockMessage,
        lockCallbackNumber = lockCallbackNumber,
        lockedAtMs = lockedAtMs,
        accessRole = accessRole,
        isOwner = isOwner,
    )

    private fun LicenseDto.toDomain(): LicenseInfo {
        val mapped = when (status.uppercase()) {
            "TRIAL_ACTIVE", "TRIAL" -> LicenseStatus.TRIAL_ACTIVE
            "LICENSE_ACTIVE", "ACTIVE" -> LicenseStatus.LICENSE_ACTIVE
            "EXPIRED" -> LicenseStatus.EXPIRED
            else -> LicenseStatus.UNKNOWN
        }
        return LicenseInfo(
            status = mapped,
            planName = planName,
            trialStartedAtMs = trialStartedAtMs,
            expiresAtMs = expiresAtMs,
            maxDevices = maxDevices,
            maskedKey = maskedKey,
            serverTimeMs = serverTimeMs,
        )
    }

    private fun SafeZoneDto.toDomain() = SafeZone(
        id = id,
        deviceId = deviceId,
        name = name,
        latitude = latitude,
        longitude = longitude,
        radiusMeters = radiusMeters,
        isActive = isActive,
        lastState = lastState,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )
}
