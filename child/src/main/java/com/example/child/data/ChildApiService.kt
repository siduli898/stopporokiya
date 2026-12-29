package com.example.child.data

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class HealthDto(val status: String = "ok", val serverTimeMs: Long = 0L)

@JsonClass(generateAdapter = true)
data class ClaimPairingRequest(
    val code: String,
    val name: String,
    val model: String,
    val androidVersion: String,
    val deviceOwnerActive: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class PolicyDto(
    val antiUninstallEnabled: Boolean = false,
    val pinConfigured: Boolean = false,
    val pinUpdatedAtMs: Long = 0L,
    val locationIntervalSec: Int = 120,
    val isLocked: Boolean = false,
    val lockMessage: String? = null,
    val lockCallbackNumber: String? = null,
    val lockedAtMs: Long = 0L,
)

@JsonClass(generateAdapter = true)
data class ClaimPairingResponse(
    val deviceId: String,
    val parentId: String,
    val deviceToken: String,
    val policy: PolicyDto? = null,
)

@JsonClass(generateAdapter = true)
data class HeartbeatRequest(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val signalQuality: String,
    val deviceAdminActive: Boolean,
    val deviceOwnerActive: Boolean = false,
    val usageAccessGranted: Boolean = false,
    val isOnline: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class AlertUploadRequest(
    val type: String,
    val severity: String,
    val title: String,
    val message: String,
    val occurredAtMs: Long = System.currentTimeMillis(),
)

@JsonClass(generateAdapter = true)
data class LockAckRequest(val isLocked: Boolean)

@JsonClass(generateAdapter = true)
data class AppUsageEntryDto(
    val packageName: String,
    val appLabel: String,
    val foregroundMs: Long,
    val lastUsedAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class UsageUploadRequest(
    val reportDate: String,
    val totalScreenTimeMs: Long,
    val usageAccessGranted: Boolean,
    val entries: List<AppUsageEntryDto>,
)

@JsonClass(generateAdapter = true)
data class LocationUploadRequest(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val addressLabel: String? = null,
    val recordedAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class NotificationUploadRequest(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val textPreview: String,
    val postedAtMs: Long,
)

@JsonClass(generateAdapter = true)
data class VerifyPinRequest(val pin: String)

@JsonClass(generateAdapter = true)
data class VerifyUnlockRequest(val code: String)

@JsonClass(generateAdapter = true)
data class VerifyResponse(val valid: Boolean = false)

@JsonClass(generateAdapter = true)
data class IceServerDto(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

@JsonClass(generateAdapter = true)
data class IceServersResponse(val iceServers: List<IceServerDto> = emptyList())

@JsonClass(generateAdapter = true)
data class AppUpdateDto(
    val app: String = "bird",
    val updateAvailable: Boolean = false,
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "",
    val mandatory: Boolean = false,
    val releaseNotes: String = "",
    val apkUrl: String? = null,
    val sha256: String? = null,
)

interface ChildApiService {
    @GET("health")
    suspend fun health(): Response<HealthDto>

    @POST("api/v1/pairing/claim")
    suspend fun claimPairing(@Body request: ClaimPairingRequest): Response<ClaimPairingResponse>

    @GET("api/v1/child/policy")
    suspend fun getPolicy(): Response<PolicyDto>

    @POST("api/v1/child/heartbeat")
    suspend fun sendHeartbeat(@Body request: HeartbeatRequest): Response<Unit>

    @POST("api/v1/child/location")
    suspend fun uploadLocation(@Body request: LocationUploadRequest): Response<Unit>

    @POST("api/v1/child/notifications")
    suspend fun uploadNotification(@Body request: NotificationUploadRequest): Response<Unit>

    @POST("api/v1/child/alerts")
    suspend fun postAlert(@Body request: AlertUploadRequest): Response<Unit>

    @POST("api/v1/child/lock-ack")
    suspend fun sendLockAck(@Body request: LockAckRequest): Response<Unit>

    @POST("api/v1/child/usage")
    suspend fun uploadUsage(@Body request: UsageUploadRequest): Response<Unit>

    @POST("api/v1/child/guard/verify-pin")
    suspend fun verifyPin(@Body request: VerifyPinRequest): Response<VerifyResponse>

    @POST("api/v1/child/guard/verify-unlock")
    suspend fun verifyUnlock(@Body request: VerifyUnlockRequest): Response<VerifyResponse>

    @GET("api/v1/rtc/ice-servers")
    suspend fun getIceServers(): Response<IceServersResponse>

    @GET("api/v1/app/update")
    suspend fun checkAppUpdate(
        @Query("app") app: String = "bird",
        @Query("versionCode") versionCode: Int,
    ): Response<AppUpdateDto>
}

class ChildApiFactory(
    private val tokenProvider: suspend () -> String,
) {
    private val moshi = Moshi.Builder().build()
    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedUrl: String? = null

    @Volatile
    private var cachedService: ChildApiService? = null

    fun service(baseUrl: String): ChildApiService {
        val normalized = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val existing = cachedService
        if (existing != null && cachedUrl == normalized) return existing

        val authClient = okHttp.newBuilder()
            .addInterceptor { chain ->
                val token = kotlinx.coroutines.runBlocking { tokenProvider() }
                val req = if (token.isNotEmpty()) {
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer $token")
                        .header("Accept", "application/json")
                        .build()
                } else {
                    chain.request()
                }
                chain.proceed(req)
            }
            .build()

        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(authClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(ChildApiService::class.java)
            .also {
                cachedUrl = normalized
                cachedService = it
            }
    }
}
