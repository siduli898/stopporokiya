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
)

@JsonClass(generateAdapter = true)
data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
)

@JsonClass(generateAdapter = true)
data class RefreshRequest(
    val refreshToken: String,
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
    val parentName: String,
    val parentEmail: String,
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
    val app: String = "parent",
    val updateAvailable: Boolean = false,
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "",
    val mandatory: Boolean = false,
    val releaseNotes: String = "",
    val apkUrl: String? = null,
    val sha256: String? = null,
)
