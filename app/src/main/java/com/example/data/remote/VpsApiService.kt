package com.example.data.remote

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface VpsApiService {
    @GET("health")
    suspend fun health(): Response<HealthResponse>

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequest): Response<AuthResponse>

    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequest): Response<AuthResponse>

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body request: RefreshRequest): Response<AuthResponse>

    @POST("api/v1/auth/logout")
    suspend fun logout(@Body request: RefreshRequest): Response<Unit>

    @POST("api/v1/auth/verify-email")
    suspend fun verifyEmail(@Body request: VerifyEmailRequest): Response<VerifyEmailResponse>

    @POST("api/v1/auth/resend-verification")
    suspend fun resendVerification(): Response<SimpleOkResponse>

    @POST("api/v1/auth/forgot-password")
    suspend fun forgotPassword(@Body request: ForgotPasswordRequest): Response<SimpleOkResponse>

    @POST("api/v1/auth/reset-password")
    suspend fun resetPassword(@Body request: ResetPasswordRequest): Response<SimpleOkResponse>

    @GET("api/v1/auth/sessions")
    suspend fun getSessions(): Response<List<ActiveSessionDto>>

    @POST("api/v1/auth/logout-others")
    suspend fun logoutOthers(@Body request: LogoutOthersRequest): Response<AuthResponse>

    @DELETE("api/v1/auth/sessions/{sessionId}")
    suspend fun revokeSession(@Path("sessionId") sessionId: String): Response<SimpleOkResponse>

    @GET("api/v1/account/profile")
    suspend fun getProfile(): Response<ProfileResponse>

    @PATCH("api/v1/account/profile")
    suspend fun updateProfile(@Body request: UpdateProfileRequest): Response<UpdateProfileResponse>

    @POST("api/v1/account/change-password")
    suspend fun changePassword(@Body request: ChangePasswordRequest): Response<AuthResponse>

    @HTTP(method = "DELETE", path = "api/v1/account", hasBody = true)
    suspend fun deleteAccount(@Body request: DeleteAccountRequest): Response<SimpleOkResponse>

    @GET("api/v1/devices")
    suspend fun getDevices(): Response<List<ChildDeviceDto>>

    @DELETE("api/v1/devices/{id}")
    suspend fun unpairDevice(@Path("id") deviceId: String): Response<Unit>

    @POST("api/v1/pairing/create")
    suspend fun createPairingCode(): Response<PairingCodeResponse>

    @GET("api/v1/devices/{id}/location/history")
    suspend fun getLocationHistory(
        @Path("id") deviceId: String,
        @Query("range") range: String = "24h",
    ): Response<List<LocationPointDto>>

    @PATCH("api/v1/devices/{id}/guard")
    suspend fun toggleAntiUninstall(
        @Path("id") deviceId: String,
        @Body request: GuardToggleRequest,
    ): Response<GuardStatusResponse>

    @POST("api/v1/devices/{id}/guard/pin")
    suspend fun updateGuardPin(
        @Path("id") deviceId: String,
        @Body request: GuardPinRequest,
    ): Response<GuardStatusResponse>

    @POST("api/v1/devices/{id}/guard/unlock-code")
    suspend fun generateEmergencyUnlockCode(
        @Path("id") deviceId: String,
    ): Response<EmergencyUnlockResponse>

    @GET("api/v1/license/status")
    suspend fun getLicenseStatus(): Response<LicenseDto>

    @POST("api/v1/license/activate")
    suspend fun activateLicense(@Body request: ActivateLicenseRequest): Response<LicenseDto>

    @GET("api/v1/rtc/ice-servers")
    suspend fun getIceServers(): Response<IceServersResponse>

    @GET("api/v1/devices/{id}/notifications")
    suspend fun getNotifications(
        @Path("id") deviceId: String,
        @Query("limit") limit: Int = 50,
    ): Response<List<ChildNotificationDto>>

    @DELETE("api/v1/devices/{id}/notifications")
    suspend fun clearNotifications(
        @Path("id") deviceId: String,
    ): Response<Unit>

    @GET("api/v1/devices/{id}/safe-zones")
    suspend fun getSafeZones(
        @Path("id") deviceId: String,
    ): Response<List<SafeZoneDto>>

    @POST("api/v1/devices/{id}/safe-zones")
    suspend fun createSafeZone(
        @Path("id") deviceId: String,
        @Body request: CreateSafeZoneRequest,
    ): Response<SafeZoneDto>

    @PATCH("api/v1/devices/{id}/safe-zones/{zoneId}")
    suspend fun updateSafeZone(
        @Path("id") deviceId: String,
        @Path("zoneId") zoneId: String,
        @Body request: UpdateSafeZoneRequest,
    ): Response<SafeZoneDto>

    @DELETE("api/v1/devices/{id}/safe-zones/{zoneId}")
    suspend fun deleteSafeZone(
        @Path("id") deviceId: String,
        @Path("zoneId") zoneId: String,
    ): Response<Unit>

    @GET("api/v1/app/update")
    suspend fun checkAppUpdate(
        @Query("app") app: String,
        @Query("versionCode") versionCode: Int,
    ): Response<AppUpdateResponse>

    @GET("api/v1/pairing/provisioning-info")
    suspend fun getProvisioningInfo(): Response<ProvisioningInfoResponse>

    @GET("api/v1/account/push-status")
    suspend fun getPushStatus(): Response<PushStatusResponse>

    @POST("api/v1/account/push-token")
    suspend fun registerPushToken(@Body request: PushTokenRequest): Response<SimpleOkResponse>

    @HTTP(method = "DELETE", path = "api/v1/account/push-token", hasBody = true)
    suspend fun deletePushToken(@Body request: PushTokenRequest): Response<SimpleOkResponse>

    @GET("api/v1/alerts")
    suspend fun getAlerts(@Query("limit") limit: Int = 50): Response<AlertsResponse>

    @POST("api/v1/alerts/read-all")
    suspend fun markAllAlertsRead(): Response<UnreadCountResponse>

    @POST("api/v1/alerts/{id}/read")
    suspend fun markAlertRead(@Path("id") alertId: String): Response<UnreadCountResponse>

    @POST("api/v1/devices/{id}/lock")
    suspend fun lockDevice(
        @Path("id") deviceId: String,
        @Body request: LockDeviceRequest,
    ): Response<LockDeviceResponse>

    @POST("api/v1/devices/{id}/unlock")
    suspend fun unlockDevice(@Path("id") deviceId: String): Response<LockDeviceResponse>

    @GET("api/v1/devices/{id}/usage")
    suspend fun getUsageReport(
        @Path("id") deviceId: String,
        @Query("date") date: String? = null,
    ): Response<UsageReportResponse>

    @GET("api/v1/devices/{id}/co-parents")
    suspend fun getCoParents(@Path("id") deviceId: String): Response<List<CoParentLinkDto>>

    @POST("api/v1/devices/{id}/co-parents/invite")
    suspend fun createCoParentInvite(@Path("id") deviceId: String): Response<CoParentInviteResponse>

    @DELETE("api/v1/devices/{id}/co-parents/{linkId}")
    suspend fun revokeCoParent(
        @Path("id") deviceId: String,
        @Path("linkId") linkId: String,
    ): Response<Unit>

    @POST("api/v1/co-parents/accept")
    suspend fun acceptCoParentInvite(@Body request: AcceptCoParentInviteRequest): Response<ChildDeviceDto>

    @DELETE("api/v1/co-parents/leave/{deviceId}")
    suspend fun leaveSharedDevice(@Path("deviceId") deviceId: String): Response<Unit>
}

class VpsClientFactory(
    private val tokenProvider: suspend () -> String,
    private val tokenRefresher: suspend (baseUrl: String) -> String?,
) {
    val moshi: Moshi = Moshi.Builder().build()

    private val baseOkHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                    },
                )
            }
        }
        .build()

    @Volatile
    private var cachedUrl: String? = null

    @Volatile
    private var cachedService: VpsApiService? = null

    @Volatile
    private var cachedUnauthService: VpsApiService? = null

    @Volatile
    private var cachedUnauthUrl: String? = null

    fun createOkHttpForWebSocket(): OkHttpClient = baseOkHttp

    /** Unauthenticated Retrofit instance used internally for refresh/logout without recursion. */
    fun getUnauthenticatedService(baseUrl: String): VpsApiService {
        val normalized = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val existing = cachedUnauthService
        if (existing != null && cachedUnauthUrl == normalized) return existing
        val retrofit = Retrofit.Builder()
            .baseUrl(normalized)
            .client(baseOkHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        return retrofit.create(VpsApiService::class.java).also {
            cachedUnauthUrl = normalized
            cachedUnauthService = it
        }
    }

    fun getService(baseUrl: String): VpsApiService {
        val normalized = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val existing = cachedService
        if (existing != null && cachedUrl == normalized) return existing

        val authClient = baseOkHttp.newBuilder()
            .addInterceptor { chain ->
                val token = kotlinx.coroutines.runBlocking { tokenProvider() }
                val request = if (token.isNotEmpty()) {
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer $token")
                        .header("Accept", "application/json")
                        .build()
                } else {
                    chain.request().newBuilder()
                        .header("Accept", "application/json")
                        .build()
                }
                chain.proceed(request)
            }
            .authenticator { _, response ->
                val path = response.request.url.encodedPath
                if (path.contains("/auth/login") ||
                    path.contains("/auth/register") ||
                    path.contains("/auth/refresh") ||
                    path.contains("/auth/forgot-password") ||
                    path.contains("/auth/reset-password")
                ) {
                    return@authenticator null
                }
                if (responseCount(response) >= 2) return@authenticator null
                val newAccessToken = kotlinx.coroutines.runBlocking { tokenRefresher(normalized) }
                    ?: return@authenticator null
                response.request.newBuilder()
                    .header("Authorization", "Bearer $newAccessToken")
                    .build()
            }
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(normalized)
            .client(authClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()

        return retrofit.create(VpsApiService::class.java).also {
            cachedUrl = normalized
            cachedService = it
        }
    }

    private fun responseCount(response: okhttp3.Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count += 1
            prior = prior.priorResponse
        }
        return count
    }

    fun parseError(errorBody: String?, fallback: String): String {
        if (errorBody.isNullOrBlank()) return fallback
        return runCatching {
            val adapter = moshi.adapter(SimpleErrorResponse::class.java)
            val parsed = adapter.fromJson(errorBody)
            parsed?.message?.takeIf { it.isNotBlank() }
                ?: parsed?.error?.takeIf { it.isNotBlank() }
                ?: fallback
        }.getOrDefault(fallback)
    }
}
