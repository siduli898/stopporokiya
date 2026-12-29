package com.example.child.util

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import com.example.child.data.AppUsageEntryDto
import com.example.child.data.UsageUploadRequest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AppUsageReporter {
    fun hasUsageAccess(context: Context): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName,
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    fun collectTodayReport(context: Context): UsageUploadRequest {
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (!hasUsageAccess(context)) {
            return UsageUploadRequest(
                reportDate = dateStr,
                totalScreenTimeMs = 0L,
                usageAccessGranted = false,
                entries = emptyList(),
            )
        }

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return UsageUploadRequest(
                reportDate = dateStr,
                totalScreenTimeMs = 0L,
                usageAccessGranted = false,
                entries = emptyList(),
            )

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        val endMs = System.currentTimeMillis()

        val pm = context.packageManager
        val homePackage = runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pm.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
        }.getOrNull()

        val excluded = setOfNotNull(
            context.packageName,
            homePackage,
            "com.android.systemui",
            "android",
        )

        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs).orEmpty()
        }.getOrDefault(emptyList())

        val aggregated = mutableMapOf<String, Pair<Long, Long>>()
        for (stat in stats) {
            val pkg = stat.packageName ?: continue
            if (pkg in excluded) continue
            val fgMs = stat.totalTimeInForeground
            if (fgMs < 1_000L) continue
            val prev = aggregated[pkg]
            val nextFg = (prev?.first ?: 0L) + fgMs
            val nextLast = maxOf(prev?.second ?: 0L, stat.lastTimeUsed)
            aggregated[pkg] = nextFg to nextLast
        }

        val entries = aggregated.entries
            .sortedByDescending { it.value.first }
            .take(20)
            .map { (pkg, pair) ->
                val label = runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString().take(60)
                }.getOrDefault(pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() })
                AppUsageEntryDto(
                    packageName = pkg,
                    appLabel = label,
                    foregroundMs = pair.first.coerceAtMost(86_400_000L),
                    lastUsedAtMs = pair.second,
                )
            }

        val totalMs = entries.sumOf { it.foregroundMs }.coerceAtMost(86_400_000L)
        return UsageUploadRequest(
            reportDate = dateStr,
            totalScreenTimeMs = totalMs,
            usageAccessGranted = true,
            entries = entries,
        )
    }
}
