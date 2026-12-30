package com.example.child.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

const val DEFAULT_VPS_URL = "https://141.229.76.79.nip.io"

data class ChildPairingState(
    val vpsUrl: String = DEFAULT_VPS_URL,
    val deviceId: String = "",
    val parentId: String = "",
    val deviceName: String = "",
    val isPaired: Boolean = false,
    val antiUninstallEnabled: Boolean = false,
    val locationIntervalSec: Int = 120,
    val isLocked: Boolean = false,
    val lockMessage: String = "",
    val lockCallbackNumber: String = "",
    val lockedAtMs: Long = 0L,
    val quietNotifications: Boolean = false,
    val hideAppIcon: Boolean = false,
    val discreetSetupCompleted: Boolean = false,
    val customDialCode: String = "27842",
    val adminLockEnabled: Boolean = true,
)

private val Context.childDataStore: DataStore<Preferences> by preferencesDataStore(name = "nirapod_child_prefs")

object ChildTokenCrypto {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "nirapod_child_token_v1"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun getKey(): SecretKey {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, getKey())
            val iv = cipher.iv
            val bytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val out = ByteArray(1 + iv.size + bytes.size)
            out[0] = iv.size.toByte()
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(bytes, 0, out, 1 + iv.size, bytes.size)
            Base64.encodeToString(out, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val bytes = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(bytes), Charsets.UTF_8)
        }.getOrDefault("")
    }
}

class ChildPreferences(private val context: Context) {
    private object Keys {
        val VPS_URL = stringPreferencesKey("vps_url")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val PARENT_ID = stringPreferencesKey("parent_id")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val DEVICE_TOKEN_ENC = stringPreferencesKey("device_token_enc")
        val ANTI_UNINSTALL = booleanPreferencesKey("anti_uninstall")
        val LOCATION_INTERVAL = intPreferencesKey("location_interval_sec")
        val IS_LOCKED = booleanPreferencesKey("is_locked")
        val LOCK_MESSAGE = stringPreferencesKey("lock_message")
        val LOCK_CALLBACK = stringPreferencesKey("lock_callback")
        val LOCKED_AT_MS = longPreferencesKey("locked_at_ms")
        val SIM_HASH_BASELINE = stringPreferencesKey("sim_hash_baseline")
        val FAILED_PIN_COUNT = intPreferencesKey("failed_pin_count")
        val QUIET_NOTIFICATIONS = booleanPreferencesKey("quiet_notifications")
        val HIDE_APP_ICON = booleanPreferencesKey("hide_app_icon")
        val DISCREET_SETUP_COMPLETED = booleanPreferencesKey("discreet_setup_completed")
        val CUSTOM_DIAL_CODE = stringPreferencesKey("custom_dial_code")
        val ADMIN_LOCK_ENABLED = booleanPreferencesKey("admin_lock_enabled")
        val OFFLINE_PIN_HASH_ENC = stringPreferencesKey("offline_pin_hash_enc")
    }

    val pairingState: Flow<ChildPairingState> = context.childDataStore.data.map { p ->
        val tokenEnc = p[Keys.DEVICE_TOKEN_ENC].orEmpty()
        val deviceId = p[Keys.DEVICE_ID].orEmpty()
        ChildPairingState(
            vpsUrl = p[Keys.VPS_URL].orEmpty().ifBlank { DEFAULT_VPS_URL },
            deviceId = deviceId,
            parentId = p[Keys.PARENT_ID].orEmpty(),
            deviceName = p[Keys.DEVICE_NAME].orEmpty(),
            isPaired = tokenEnc.isNotEmpty() && deviceId.isNotEmpty(),
            antiUninstallEnabled = p[Keys.ANTI_UNINSTALL] ?: false,
            locationIntervalSec = p[Keys.LOCATION_INTERVAL] ?: 120,
            isLocked = p[Keys.IS_LOCKED] ?: false,
            lockMessage = p[Keys.LOCK_MESSAGE].orEmpty(),
            lockCallbackNumber = p[Keys.LOCK_CALLBACK].orEmpty(),
            lockedAtMs = p[Keys.LOCKED_AT_MS] ?: 0L,
            quietNotifications = p[Keys.QUIET_NOTIFICATIONS] ?: false,
            hideAppIcon = p[Keys.HIDE_APP_ICON] ?: false,
            discreetSetupCompleted = p[Keys.DISCREET_SETUP_COMPLETED] ?: false,
            customDialCode = p[Keys.CUSTOM_DIAL_CODE].orEmpty().ifBlank { "27842" },
            adminLockEnabled = p[Keys.ADMIN_LOCK_ENABLED] ?: true,
        )
    }

    suspend fun getDeviceToken(): String {
        val enc = context.childDataStore.data.first()[Keys.DEVICE_TOKEN_ENC].orEmpty()
        return ChildTokenCrypto.decrypt(enc)
    }

    suspend fun getVpsUrl(): String =
        context.childDataStore.data.first()[Keys.VPS_URL].orEmpty().ifBlank { DEFAULT_VPS_URL }

    suspend fun savePairing(
        vpsUrl: String,
        deviceId: String,
        parentId: String,
        deviceName: String,
        deviceToken: String,
        antiUninstall: Boolean,
        intervalSec: Int,
    ) {
        context.childDataStore.edit { p ->
            p[Keys.VPS_URL] = vpsUrl
            p[Keys.DEVICE_ID] = deviceId
            p[Keys.PARENT_ID] = parentId
            p[Keys.DEVICE_NAME] = deviceName
            p[Keys.DEVICE_TOKEN_ENC] = ChildTokenCrypto.encrypt(deviceToken)
            p[Keys.ANTI_UNINSTALL] = antiUninstall
            p[Keys.LOCATION_INTERVAL] = intervalSec
        }
    }

    suspend fun updatePolicy(antiUninstall: Boolean? = null, intervalSec: Int? = null) {
        context.childDataStore.edit { p ->
            if (antiUninstall != null) p[Keys.ANTI_UNINSTALL] = antiUninstall
            if (intervalSec != null) p[Keys.LOCATION_INTERVAL] = intervalSec
        }
    }

    suspend fun updateVpsUrl(url: String) {
        context.childDataStore.edit { p -> p[Keys.VPS_URL] = url }
    }

    suspend fun setLockState(
        isLocked: Boolean,
        message: String = "",
        callbackNumber: String = "",
        lockedAtMs: Long = 0L,
    ) {
        context.childDataStore.edit { p ->
            p[Keys.IS_LOCKED] = isLocked
            p[Keys.LOCK_MESSAGE] = message
            p[Keys.LOCK_CALLBACK] = callbackNumber
            p[Keys.LOCKED_AT_MS] = lockedAtMs
        }
    }

    suspend fun getSimHashBaseline(): String =
        context.childDataStore.data.first()[Keys.SIM_HASH_BASELINE].orEmpty()

    suspend fun setSimHashBaseline(hash: String) {
        context.childDataStore.edit { p -> p[Keys.SIM_HASH_BASELINE] = hash }
    }

    suspend fun incrementFailedPin(): Int {
        var next = 0
        context.childDataStore.edit { p ->
            next = (p[Keys.FAILED_PIN_COUNT] ?: 0) + 1
            p[Keys.FAILED_PIN_COUNT] = next
        }
        return next
    }

    suspend fun resetFailedPin() {
        context.childDataStore.edit { p -> p[Keys.FAILED_PIN_COUNT] = 0 }
    }

    suspend fun updateDiscreetMode(
        quietNotifications: Boolean? = null,
        hideAppIcon: Boolean? = null,
        setupCompleted: Boolean? = null,
        customDialCode: String? = null,
        adminLockEnabled: Boolean? = null,
    ) {
        context.childDataStore.edit { p ->
            if (quietNotifications != null) p[Keys.QUIET_NOTIFICATIONS] = quietNotifications
            if (hideAppIcon != null) p[Keys.HIDE_APP_ICON] = hideAppIcon
            if (setupCompleted != null) p[Keys.DISCREET_SETUP_COMPLETED] = setupCompleted
            if (customDialCode != null) p[Keys.CUSTOM_DIAL_CODE] = customDialCode
            if (adminLockEnabled != null) p[Keys.ADMIN_LOCK_ENABLED] = adminLockEnabled
        }
    }

    suspend fun saveOfflinePinHash(saltedHash: String) {
        context.childDataStore.edit { p ->
            p[Keys.OFFLINE_PIN_HASH_ENC] = ChildTokenCrypto.encrypt(saltedHash)
        }
    }

    suspend fun getOfflinePinHash(): String {
        val enc = context.childDataStore.data.first()[Keys.OFFLINE_PIN_HASH_ENC].orEmpty()
        return ChildTokenCrypto.decrypt(enc)
    }

    suspend fun clearPairing() {
        context.childDataStore.edit { p ->
            val url = p[Keys.VPS_URL].orEmpty().ifBlank { DEFAULT_VPS_URL }
            p.clear()
            p[Keys.VPS_URL] = url
        }
    }
}
