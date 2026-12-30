package com.example.data.model

sealed class UiResult<out T> {
    data class Success<T>(val data: T) : UiResult<T>()
    data class Error(val message: String, val code: Int? = null) : UiResult<Nothing>()
}

enum class ConnectionState(val label: String) {
    NOT_CONFIGURED("Not configured"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    RECONNECTING("Reconnecting"),
    OFFLINE("Offline"),
}

enum class LicenseStatus(val label: String) {
    TRIAL_ACTIVE("3-Day Trial"),
    LICENSE_ACTIVE("Active License"),
    EXPIRED("Expired"),
    UNKNOWN("Unverified"),
}

enum class StreamMode(val wireValue: String, val title: String) {
    SCREEN("screen", "Live Screen Mirroring"),
    CAMERA_BACK("camera_back", "Rear Camera"),
    CAMERA_FRONT("camera_front", "Front Camera"),
    AUDIO("audio", "Live Audio Sharing"),
}

enum class VideoQualityPreset(
    val wireValue: String,
    val label: String,
    val detail: String,
    val maxBitrateKbps: Int,
) {
    ECO("eco_480p_10", "Eco", "480p • 10 fps", 400),
    BALANCED("balanced_720p_15", "Balanced", "720p • 15 fps", 750),
}

enum class LocationIntervalPreset(
    val seconds: Int,
    val label: String,
    val detail: String,
) {
    ECO(300, "Eco", "Every 5 min"),
    BALANCED(120, "Balanced", "Every 2 min"),
    LIVE(15, "Live", "Every 15 sec"),
}

data class ChildDevice(
    val id: String,
    val name: String,
    val model: String,
    val androidVersion: String,
    val isOnline: Boolean,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val signalQuality: String,
    val lastSeenAt: Long,
    val antiUninstallEnabled: Boolean,
    val deviceAdminActive: Boolean,
    val pinConfigured: Boolean,
    val pinUpdatedAt: Long,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val speedMps: Float?,
    val addressLabel: String?,
    val locationUpdatedAt: Long,
    val locationIntervalSec: Int,
    val deviceOwnerActive: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val isLocked: Boolean = false,
    val lockMessage: String? = null,
    val lockCallbackNumber: String? = null,
    val lockedAtMs: Long = 0L,
    val accessRole: String = "owner",
    val isOwner: Boolean = true,
)

data class CoParentLink(
    val id: String,
    val coParentId: String,
    val name: String,
    val email: String,
    val createdAtMs: Long,
)

data class CoParentInvite(
    val code: String,
    val deviceId: String,
    val deviceName: String,
    val expiresAtMs: Long,
)

data class LocationPoint(
    val id: Long = 0L,
    val deviceId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val addressLabel: String?,
    val recordedAt: Long,
)

data class ActivityEvent(
    val id: Long = 0L,
    val deviceId: String,
    val category: String,
    val title: String,
    val detail: String,
    val createdAt: Long,
)

data class ChildNotification(
    val id: Long,
    val deviceId: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val textPreview: String,
    val postedAtMs: Long,
)

data class PairingCode(
    val code: String,
    val qrPayload: String,
    val expiresAtMs: Long,
)

data class EmergencyUnlockCode(
    val code: String,
    val expiresAtMs: Long,
)

data class LicenseInfo(
    val status: LicenseStatus,
    val planName: String,
    val trialStartedAtMs: Long,
    val expiresAtMs: Long,
    val maxDevices: Int,
    val maskedKey: String?,
    val serverTimeMs: Long,
) {
    val isEntitled: Boolean
        get() = status == LicenseStatus.TRIAL_ACTIVE || status == LicenseStatus.LICENSE_ACTIVE
}

data class AuthSession(
    val vpsBaseUrl: String,
    val parentEmail: String,
    val parentName: String,
    val isAuthenticated: Boolean,
    val emailVerified: Boolean = true,
    val trialEligible: Boolean = true,
    val sessionId: String = "",
    val lastPingMs: Long?,
    val lastSyncAtMs: Long,
)

data class ActiveSession(
    val sessionId: String,
    val deviceLabel: String,
    val createdAtMs: Long,
    val lastUsedAtMs: Long,
    val expiresAtMs: Long,
    val isCurrent: Boolean,
)

data class AppSettings(
    val preferredQuality: VideoQualityPreset = VideoQualityPreset.ECO,
    val autoStopMinutes: Int = 5,
    val locationInterval: LocationIntervalPreset = LocationIntervalPreset.BALANCED,
    val notifyBatteryLow: Boolean = true,
    val notifyGuardChange: Boolean = true,
)

data class IceServerConfig(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

data class SafeZone(
    val id: String,
    val deviceId: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val isActive: Boolean,
    val lastState: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

data class AppUpdateInfo(
    val app: String,
    val updateAvailable: Boolean,
    val latestVersionCode: Int,
    val latestVersionName: String,
    val mandatory: Boolean,
    val releaseNotes: String,
    val apkUrl: String?,
    val sha256: String?,
)

data class SafetyAlert(
    val id: String,
    val deviceId: String,
    val deviceName: String,
    val type: String,
    val severity: String,
    val title: String,
    val message: String,
    val isRead: Boolean,
    val occurredAtMs: Long,
)

data class AppUsageEntry(
    val packageName: String,
    val appLabel: String,
    val durationMs: Long,
)

data class DailyUsageReport(
    val deviceId: String,
    val reportDate: String,
    val totalScreenTimeMs: Long,
    val usageAccessGranted: Boolean,
    val updatedAtMs: Long,
    val entries: List<AppUsageEntry>,
)

data class PushDeliveryStatus(
    val fcmServerConfigured: Boolean = false,
    val registeredTokens: Int = 0,
    val deliveryMode: String = "VPS_FALLBACK",
    val unavailable: Boolean = false,
)

data class ProvisioningInfo(
    val configured: Boolean = false,
    val apkUrl: String? = null,
    val sha256Checksum: String? = null,
    val provisioningQrPayload: String? = null,
    val requireDeviceOwnerPairing: Boolean = false,
    val adbCommand: String = "adb shell dpm set-device-owner com.aistudio.nirapodchild.mzvqkr/com.example.child.receiver.NirapodDeviceAdminReceiver",
)

