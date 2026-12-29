package com.example.child.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import java.security.MessageDigest

data class TamperSnapshot(
    val gpsEnabled: Boolean,
    val airplaneModeOn: Boolean,
    val simHash: String?,
    val simCount: Int,
)

object TamperMonitor {
    fun isLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            runCatching {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }.getOrDefault(false)
        }
    }

    fun isAirplaneModeOn(context: Context): Boolean {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    fun readSimFingerprint(context: Context): Pair<String?, Int> {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return null to -1

        return runCatching {
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                ?: return@runCatching null to -1
            val subs = sm.activeSubscriptionInfoList.orEmpty()
            if (subs.isEmpty()) {
                return@runCatching "NO_SIM" to 0
            }
            val canonical = subs
                .sortedBy { it.simSlotIndex }
                .joinToString("|") { info ->
                    val iccidPart = info.iccId?.takeIf { it.isNotBlank() } ?: "sub_${info.subscriptionId}"
                    "${info.simSlotIndex}:${info.mccString ?: ""}:${info.mncString ?: ""}:$iccidPart"
                }
            sha256Hex("astha-sim-salt-v1:$canonical") to subs.size
        }.getOrDefault(null to -1)
    }

    fun captureSnapshot(context: Context): TamperSnapshot {
        val (simHash, simCount) = readSimFingerprint(context)
        return TamperSnapshot(
            gpsEnabled = isLocationEnabled(context),
            airplaneModeOn = isAirplaneModeOn(context),
            simHash = simHash,
            simCount = simCount,
        )
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
