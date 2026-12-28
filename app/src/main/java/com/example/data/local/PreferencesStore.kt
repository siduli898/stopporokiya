package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.AuthSession
import com.example.data.model.LicenseInfo
import com.example.data.model.LicenseStatus
import com.example.data.model.LocationIntervalPreset
import com.example.data.model.VideoQualityPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.nirapodDataStore: DataStore<Preferences> by preferencesDataStore(name = "nirapod_prefs")

class PreferencesStore(private val context: Context) {

    private object Keys {
        val VPS_BASE_URL = stringPreferencesKey("vps_base_url")
        val PARENT_EMAIL = stringPreferencesKey("parent_email")
        val PARENT_NAME = stringPreferencesKey("parent_name")
        val ACCESS_TOKEN_ENC = stringPreferencesKey("access_token_enc")
        val REFRESH_TOKEN_ENC = stringPreferencesKey("refresh_token_enc")
        val LAST_PING_MS = longPreferencesKey("last_ping_ms")
        val LAST_SYNC_AT_MS = longPreferencesKey("last_sync_at_ms")
        val EMAIL_VERIFIED = booleanPreferencesKey("email_verified")
        val TRIAL_ELIGIBLE = booleanPreferencesKey("trial_eligible")
        val SESSION_ID = stringPreferencesKey("session_id")

        val LICENSE_STATUS = stringPreferencesKey("license_status")
        val LICENSE_PLAN = stringPreferencesKey("license_plan")
        val LICENSE_TRIAL_START = longPreferencesKey("license_trial_start")
        val LICENSE_EXPIRES_AT = longPreferencesKey("license_expires_at")
        val LICENSE_MAX_DEVICES = intPreferencesKey("license_max_devices")
        val LICENSE_MASKED_KEY = stringPreferencesKey("license_masked_key")
        val LICENSE_SERVER_TIME = longPreferencesKey("license_server_time")

        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val AUTO_STOP_MINUTES = intPreferencesKey("auto_stop_minutes")
        val LOCATION_INTERVAL_SEC = intPreferencesKey("location_interval_sec")
        val NOTIFY_BATTERY_LOW = booleanPreferencesKey("notify_battery_low")
        val NOTIFY_GUARD_CHANGE = booleanPreferencesKey("notify_guard_change")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    }

    val authSession: Flow<AuthSession> = context.nirapodDataStore.data.map { prefs ->
        val tokenEnc = prefs[Keys.ACCESS_TOKEN_ENC].orEmpty()
        val hasToken = tokenEnc.isNotEmpty()
        AuthSession(
            vpsBaseUrl = prefs[Keys.VPS_BASE_URL].orEmpty(),
            parentEmail = prefs[Keys.PARENT_EMAIL].orEmpty(),
            parentName = prefs[Keys.PARENT_NAME].orEmpty(),
            isAuthenticated = hasToken && prefs[Keys.VPS_BASE_URL].orEmpty().isNotEmpty(),
            // Default to true for legacy sessions so existing users aren't blocked before backend sync
            emailVerified = prefs[Keys.EMAIL_VERIFIED] ?: true,
            trialEligible = prefs[Keys.TRIAL_ELIGIBLE] ?: true,
            sessionId = prefs[Keys.SESSION_ID].orEmpty(),
            lastPingMs = prefs[Keys.LAST_PING_MS],
            lastSyncAtMs = prefs[Keys.LAST_SYNC_AT_MS] ?: 0L,
        )
    }

    val hasCompletedOnboarding: Flow<Boolean> = context.nirapodDataStore.data.map { prefs ->
        val hasToken = prefs[Keys.ACCESS_TOKEN_ENC].orEmpty().isNotEmpty()
        (prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false) || hasToken
    }

    val licenseInfo: Flow<LicenseInfo> = context.nirapodDataStore.data.map { prefs ->
        val statusRaw = prefs[Keys.LICENSE_STATUS].orEmpty()
        val status = runCatching { LicenseStatus.valueOf(statusRaw) }.getOrDefault(LicenseStatus.UNKNOWN)
        LicenseInfo(
            status = status,
            planName = prefs[Keys.LICENSE_PLAN].orEmpty().ifBlank { "No active plan" },
            trialStartedAtMs = prefs[Keys.LICENSE_TRIAL_START] ?: 0L,
            expiresAtMs = prefs[Keys.LICENSE_EXPIRES_AT] ?: 0L,
            maxDevices = prefs[Keys.LICENSE_MAX_DEVICES] ?: 2,
            maskedKey = prefs[Keys.LICENSE_MASKED_KEY],
            serverTimeMs = prefs[Keys.LICENSE_SERVER_TIME] ?: 0L,
        )
    }

    val appSettings: Flow<AppSettings> = context.nirapodDataStore.data.map { prefs ->
        val quality = runCatching {
            VideoQualityPreset.valueOf(prefs[Keys.PREFERRED_QUALITY] ?: VideoQualityPreset.ECO.name)
        }.getOrDefault(VideoQualityPreset.ECO)
        val intervalSec = prefs[Keys.LOCATION_INTERVAL_SEC] ?: LocationIntervalPreset.BALANCED.seconds
        val interval = LocationIntervalPreset.entries.firstOrNull { it.seconds == intervalSec }
            ?: LocationIntervalPreset.BALANCED
        AppSettings(
            preferredQuality = quality,
            autoStopMinutes = prefs[Keys.AUTO_STOP_MINUTES] ?: 5,
            locationInterval = interval,
            notifyBatteryLow = prefs[Keys.NOTIFY_BATTERY_LOW] ?: true,
            notifyGuardChange = prefs[Keys.NOTIFY_GUARD_CHANGE] ?: true,
        )
    }

    suspend fun getVpsUrl(): String = context.nirapodDataStore.data.first()[Keys.VPS_BASE_URL].orEmpty()

    suspend fun getAccessToken(): String {
        val enc = context.nirapodDataStore.data.first()[Keys.ACCESS_TOKEN_ENC].orEmpty()
        return TokenCrypto.decrypt(enc)
    }

    suspend fun getRefreshToken(): String {
        val enc = context.nirapodDataStore.data.first()[Keys.REFRESH_TOKEN_ENC].orEmpty()
        return TokenCrypto.decrypt(enc)
    }

    suspend fun saveVpsUrl(url: String, pingMs: Long?) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.VPS_BASE_URL] = url
            if (pingMs != null) prefs[Keys.LAST_PING_MS] = pingMs
        }
    }

    suspend fun saveAuth(
        vpsBaseUrl: String,
        email: String,
        name: String,
        accessToken: String,
        refreshToken: String,
        emailVerified: Boolean = true,
        trialEligible: Boolean = true,
        sessionId: String = "",
    ) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.VPS_BASE_URL] = vpsBaseUrl
            prefs[Keys.PARENT_EMAIL] = email
            prefs[Keys.PARENT_NAME] = name
            prefs[Keys.ACCESS_TOKEN_ENC] = TokenCrypto.encrypt(accessToken)
            prefs[Keys.REFRESH_TOKEN_ENC] = TokenCrypto.encrypt(refreshToken)
            prefs[Keys.EMAIL_VERIFIED] = emailVerified
            prefs[Keys.TRIAL_ELIGIBLE] = trialEligible
            prefs[Keys.SESSION_ID] = sessionId
            prefs[Keys.LAST_SYNC_AT_MS] = System.currentTimeMillis()
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = true
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean = true) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = completed
        }
    }

    suspend fun saveTokens(
        accessToken: String,
        refreshToken: String,
        sessionId: String? = null,
        emailVerified: Boolean? = null,
        trialEligible: Boolean? = null,
    ) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN_ENC] = TokenCrypto.encrypt(accessToken)
            prefs[Keys.REFRESH_TOKEN_ENC] = TokenCrypto.encrypt(refreshToken)
            if (sessionId != null) prefs[Keys.SESSION_ID] = sessionId
            if (emailVerified != null) prefs[Keys.EMAIL_VERIFIED] = emailVerified
            if (trialEligible != null) prefs[Keys.TRIAL_ELIGIBLE] = trialEligible
        }
    }

    suspend fun setEmailVerified(verified: Boolean) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.EMAIL_VERIFIED] = verified
        }
    }

    suspend fun saveParentName(name: String) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.PARENT_NAME] = name
        }
    }

    suspend fun saveLastSync(nowMs: Long = System.currentTimeMillis()) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_AT_MS] = nowMs
        }
    }

    suspend fun saveLicense(info: LicenseInfo) {
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.LICENSE_STATUS] = info.status.name
            prefs[Keys.LICENSE_PLAN] = info.planName
            prefs[Keys.LICENSE_TRIAL_START] = info.trialStartedAtMs
            prefs[Keys.LICENSE_EXPIRES_AT] = info.expiresAtMs
            prefs[Keys.LICENSE_MAX_DEVICES] = info.maxDevices
            if (info.maskedKey != null) {
                prefs[Keys.LICENSE_MASKED_KEY] = info.maskedKey
            } else {
                prefs.remove(Keys.LICENSE_MASKED_KEY)
            }
            prefs[Keys.LICENSE_SERVER_TIME] = info.serverTimeMs
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val current = appSettings.first()
        val next = transform(current)
        context.nirapodDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_QUALITY] = next.preferredQuality.name
            prefs[Keys.AUTO_STOP_MINUTES] = next.autoStopMinutes
            prefs[Keys.LOCATION_INTERVAL_SEC] = next.locationInterval.seconds
            prefs[Keys.NOTIFY_BATTERY_LOW] = next.notifyBatteryLow
            prefs[Keys.NOTIFY_GUARD_CHANGE] = next.notifyGuardChange
        }
    }

    suspend fun clearSession(keepServerUrl: Boolean = true) {
        context.nirapodDataStore.edit { prefs ->
            val savedUrl = prefs[Keys.VPS_BASE_URL].orEmpty()
            prefs.remove(Keys.PARENT_EMAIL)
            prefs.remove(Keys.PARENT_NAME)
            prefs.remove(Keys.ACCESS_TOKEN_ENC)
            prefs.remove(Keys.REFRESH_TOKEN_ENC)
            prefs.remove(Keys.LAST_SYNC_AT_MS)
            prefs.remove(Keys.EMAIL_VERIFIED)
            prefs.remove(Keys.TRIAL_ELIGIBLE)
            prefs.remove(Keys.SESSION_ID)
            prefs.remove(Keys.LICENSE_STATUS)
            prefs.remove(Keys.LICENSE_PLAN)
            prefs.remove(Keys.LICENSE_TRIAL_START)
            prefs.remove(Keys.LICENSE_EXPIRES_AT)
            prefs.remove(Keys.LICENSE_MASKED_KEY)
            prefs.remove(Keys.LICENSE_SERVER_TIME)
            if (!keepServerUrl) {
                prefs.remove(Keys.VPS_BASE_URL)
                prefs.remove(Keys.LAST_PING_MS)
            } else if (savedUrl.isNotEmpty()) {
                prefs[Keys.VPS_BASE_URL] = savedUrl
            }
        }
    }
}
