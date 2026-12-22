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

const val DEFAULT_VPS_URL = "https://ivps72.allserverdns.com"

data class ChildPairingState(
    val vpsUrl: String = DEFAULT_VPS_URL,
    val deviceId: String = "",
    val parentId: String = "",
    val deviceName: String = "",
    val isPaired: Boolean = false,
    val antiUninstallEnabled: Boolean = false,
    val locationIntervalSec: Int = 120,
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

    suspend fun clearPairing() {
        context.childDataStore.edit { p ->
            val url = p[Keys.VPS_URL].orEmpty().ifBlank { DEFAULT_VPS_URL }
            p.clear()
            p[Keys.VPS_URL] = url
        }
    }
}
