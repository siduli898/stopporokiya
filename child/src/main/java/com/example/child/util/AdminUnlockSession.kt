package com.example.child.util

import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64

/**
 * Tracks a temporary parent-authorized window (e.g., 2 minutes after entering
 * the correct Parent PIN) so the parent can freely open Settings -> Apps,
 * adjust permissions, disable Device Admin, or uninstall Astha Bird.
 */
object AdminUnlockSession {
    private const val DEFAULT_GRACE_MS = 2L * 60L * 1000L

    @Volatile
    private var unlockedUntilMs: Long = 0L

    fun grantGracePeriod(durationMs: Long = DEFAULT_GRACE_MS) {
        unlockedUntilMs = System.currentTimeMillis() + durationMs.coerceAtLeast(15_000L)
    }

    fun lockNow() {
        unlockedUntilMs = 0L
    }

    fun isTemporarilyUnlocked(): Boolean = System.currentTimeMillis() < unlockedUntilMs

    /** Generates a salted SHA-256 hash ("saltB64:hashB64") for offline PIN lock verification. */
    fun hashPinForOfflineCache(pin: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        val hash = digest.digest(pin.toByteArray(Charsets.UTF_8))
        return "${Base64.encodeToString(salt, Base64.NO_WRAP)}:${Base64.encodeToString(hash, Base64.NO_WRAP)}"
    }

    fun verifyPinAgainstOfflineCache(pin: String, stored: String): Boolean {
        val parts = stored.split(":")
        if (parts.size != 2) return false
        return runCatching {
            val salt = Base64.decode(parts[0], Base64.NO_WRAP)
            val expected = Base64.decode(parts[1], Base64.NO_WRAP)
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(salt)
            val actual = digest.digest(pin.toByteArray(Charsets.UTF_8))
            MessageDigest.isEqual(expected, actual)
        }.getOrDefault(false)
    }
}
