package com.example.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String = "ok",
    val version: String = "1.0.0",
    val serverTimeMs: Long = System.currentTimeMillis(),
)

@JsonClass(generateAdapter = true)
data class LoginRequest(
    val email: String,
    val password: String,
    val deviceLabel: String? = null,
)

@JsonClass(generateAdapter = true)
data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
    val deviceFingerprint: String? = null,
    val deviceLabel: String? = null,
)

@JsonClass(generateAdapter = true)
data class RefreshRequest(
    val refreshToken: String,
    val deviceLabel: String? = null,
)

@JsonClass(generateAdapter = true)
data class LicenseDto(
    val status: String,
    val planName: String,
    val trialStartedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val maxDevices: Int = 2,
    val maskedKey: String? = null,
    val serverTimeMs: Long = System.currentTimeMillis(),
)

@JsonClass(generateAdapter = true)
data class AuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val sessionId: String = "",
    val parentName: String,
    val parentEmail: String,
    val emailVerified: Boolean = true,
    val trialEligible: Boolean = true,
    val verificationSent: Boolean = false,
    val license: LicenseDto? = null,
)

@JsonClass(generateAdapter = true)
data class ChildDeviceDto(
    val id: String,
    val name: String,
    val model: String = "Android Device",
    val androidVersion: String = "7.0+",
    val isOnline: Boolean = false,
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val signalQuality: String = "Unknown",
    val lastSeenAtMs: Long = 0L,
    val antiUninstallEnabled: Boolean = false,
    val deviceAdminActive: Boolean = false,
    val pinConfigured: Boolean = false,
    val pinUpdatedAtMs: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Float? = null,
    val speedMps: Float? = null,
    val addressLabel: String? = null,
    val locationUpdatedAtMs: Long = 0L,
    val locationIntervalSec: Int = 120,
    val deviceOwnerActive: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val isLocked: Boolean = false,
    val lockMessage: String? = null,
    val lockCallbackNumber: String? = null,
    val lockedAtMs: Long = 0L,
    val accessRole: String = "owner",
    val isOwner: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class PairingCodeResponse(
    val code: String,
    val qrPayload: String,
    val expiresAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class LocationPointDto(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float = 0f,
    val speedMps: Float = 0f,
    val addressLabel: String? = null,
    val recordedAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class GuardToggleRequest(
    val antiUninstallEnabled: Boolean,
)

@JsonClass(generateAdapter = true)
data class GuardPinRequest(
    val pin: String,
)

@JsonClass(generateAdapter = true)
data class GuardStatusResponse(
    val antiUninstallEnabled: Boolean,
    val pinConfigured: Boolean,
    val pinUpdatedAtMs: Long = System.currentTimeMillis(),
)

@JsonClass(generateAdapter = true)
data class EmergencyUnlockResponse(
    val code: String,
    val expiresAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class ActivateLicenseRequest(
    val licenseKey: String,
)

@JsonClass(generateAdapter = true)
data class IceServerDto(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

@JsonClass(generateAdapter = true)
data class IceServersResponse(
    val iceServers: List<IceServerDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ChildNotificationDto(
    val id: Long,
    val deviceId: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val textPreview: String,
    val postedAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class SimpleErrorResponse(
    val error: String? = null,
    val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class SafeZoneDto(
    val id: String,
    val deviceId: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val isActive: Boolean = true,
    val lastState: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class CreateSafeZoneRequest(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
)

@JsonClass(generateAdapter = true)
data class UpdateSafeZoneRequest(
    val name: String? = null,
    val radiusMeters: Int? = null,
    val isActive: Boolean? = null,
)

@JsonClass(generateAdapter = true)
data class AppUpdateResponse(
    val app: String = "nest",
    val updateAvailable: Boolean = false,
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "",
    val mandatory: Boolean = false,
    val releaseNotes: String = "",
    val apkUrl: String? = null,
    val sha256: String? = null,
)

@JsonClass(generateAdapter = true)
data class VerifyEmailRequest(
    val code: String,
    val deviceFingerprint: String? = null,
)

@JsonClass(generateAdapter = true)
data class VerifyEmailResponse(
    val ok: Boolean = false,
    val emailVerified: Boolean = false,
    val trialGranted: Boolean = false,
    val license: LicenseDto? = null,
)

@JsonClass(generateAdapter = true)
data class ForgotPasswordRequest(
    val email: String,
)

@JsonClass(generateAdapter = true)
data class ResetPasswordRequest(
    val email: String,
    val code: String,
    val newPassword: String,
)

@JsonClass(generateAdapter = true)
data class SimpleOkResponse(
    val ok: Boolean = false,
    val sent: Boolean = false,
    val smtpConfigured: Boolean = false,
    val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class ActiveSessionDto(
    val sessionId: String,
    val deviceLabel: String = "Astha Nest Device",
    val createdAtMs: Long = 0L,
    val lastUsedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val isCurrent: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class LogoutOthersRequest(
    val deviceLabel: String? = null,
)

@JsonClass(generateAdapter = true)
data class UpdateProfileRequest(
    val name: String,
)

@JsonClass(generateAdapter = true)
data class UpdateProfileResponse(
    val ok: Boolean = false,
    val name: String = "",
)

@JsonClass(generateAdapter = true)
data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
    val deviceLabel: String? = null,
)

@JsonClass(generateAdapter = true)
data class DeleteAccountRequest(
    val currentPassword: String,
)

@JsonClass(generateAdapter = true)
data class ProfileResponse(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val emailVerified: Boolean = true,
    val activeSessionCount: Int = 1,
    val license: LicenseDto? = null,
)

@JsonClass(generateAdapter = true)
data class ProvisioningInfoResponse(
    val configured: Boolean = false,
    val apkUrl: String? = null,
    val sha256Checksum: String? = null,
    val provisioningQrPayload: String? = null,
    val requireDeviceOwnerPairing: Boolean = false,
    val adbCommand: String = "adb shell dpm set-device-owner com.aistudio.nirapodchild.mzvqkr/com.example.child.receiver.NirapodDeviceAdminReceiver",
)

@JsonClass(generateAdapter = true)
data class PushStatusResponse(
    val fcmServerConfigured: Boolean = false,
    val registeredTokens: Int = 0,
    val deliveryMode: String = "VPS_FALLBACK",
)

@JsonClass(generateAdapter = true)
data class PushTokenRequest(
    val fcmToken: String,
    val platform: String = "android",
)

@JsonClass(generateAdapter = true)
data class SafetyAlertDto(
    val id: String,
    val deviceId: String = "",
    val deviceName: String = "Child Device",
    val type: String = "INFO",
    val severity: String = "INFO",
    val title: String = "Safety alert",
    val message: String = "",
    val isRead: Boolean = false,
    val occurredAtMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class AlertsResponse(
    val alerts: List<SafetyAlertDto> = emptyList(),
    val unreadCount: Int = 0,
    val fcmServerConfigured: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class UnreadCountResponse(
    val ok: Boolean = false,
    val unreadCount: Int = 0,
)

@JsonClass(generateAdapter = true)
data class LockDeviceRequest(
    val message: String,
    val callbackNumber: String? = null,
)

@JsonClass(generateAdapter = true)
data class LockDeviceResponse(
    val ok: Boolean = false,
    val delivered: Boolean = false,
    val isLocked: Boolean = false,
    val lockMessage: String? = null,
    val lockCallbackNumber: String? = null,
    val lockedAtMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class AppUsageEntryDto(
    val packageName: String = "",
    val appLabel: String = "",
    val durationMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class UsageReportResponse(
    val deviceId: String = "",
    val reportDate: String = "",
    val totalScreenTimeMs: Long = 0L,
    val usageAccessGranted: Boolean = false,
    val updatedAtMs: Long = 0L,
    val entries: List<AppUsageEntryDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class CoParentLinkDto(
    val id: String,
    val coParentId: String = "",
    val name: String = "",
    val email: String = "",
    val createdAtMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class CoParentInviteResponse(
    val code: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val expiresAtMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class AcceptCoParentInviteRequest(
    val code: String,
)

