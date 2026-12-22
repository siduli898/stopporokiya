package com.example.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** API 24+ safe date/time formatting helpers (avoids unguarded java.time calls). */
object Formatters {

    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "Never synced"
        val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 15 -> "Just now"
            diffSec < 60 -> "${diffSec}s ago"
            diffSec < 3600 -> "${diffSec / 60}m ago"
            diffSec < 86_400 -> "${diffSec / 3600}h ago"
            else -> {
                val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                fmt.format(Date(timestampMs))
            }
        }
    }

    fun formatDurationMmSs(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val m = safe / 60
        val s = safe % 60
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatCountdownDaysHours(expiresAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val remainingMs = (expiresAtMs - nowMs).coerceAtLeast(0L)
        if (remainingMs == 0L) return "Expired"
        val totalMinutes = remainingMs / 60_000L
        val days = totalMinutes / (60L * 24L)
        val hours = (totalMinutes % (60L * 24L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0 -> "${days}d ${hours}h left"
            hours > 0 -> "${hours}h ${minutes}m left"
            else -> "${minutes.coerceAtLeast(1)}m left"
        }
    }

    fun formatShortDate(timestampMs: Long): String {
        if (timestampMs <= 0L) return "—"
        val fmt = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault())
        return fmt.format(Date(timestampMs))
    }

    fun formatCoordinate(value: Double): String {
        return String.format(Locale.US, "%.5f", value)
    }

    fun normalizeVpsUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else if (trimmed.startsWith("http://", ignoreCase = true)) {
            // Require HTTPS for Play-compliant security (usesCleartextTraffic=false).
            return null
        } else {
            "https://$trimmed"
        }
        return if (withScheme.matches(Regex("^https://[a-zA-Z0-9.-]+(:\\d+)?(/.*)?$"))) {
            withScheme
        } else {
            null
        }
    }

    fun toWebSocketUrl(httpsBaseUrl: String): String {
        val clean = httpsBaseUrl.trimEnd('/')
        return clean.replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "wss://") + "/ws/signal"
    }
}
