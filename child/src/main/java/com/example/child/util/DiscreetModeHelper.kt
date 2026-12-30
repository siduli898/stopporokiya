package com.example.child.util

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import androidx.core.app.NotificationManagerCompat
import com.example.child.service.AdminGuardAccessibilityService

/**
 * Manages Astha Bird's optional Discreet Mode:
 * 1) Toggling the home-screen launcher <activity-alias> while keeping MainActivity
 *    enabled for explicit launches, LockScreenActivity, and the dialer code.
 * 2) Opening exact Android notification channel settings so parents can quiet
 *    or mute foreground-service notifications where supported by the OS.
 * 3) Custom secret dialer code formatting & Admin PIN Lock accessibility checks.
 */
object DiscreetModeHelper {
    const val LAUNCHER_ALIAS_NAME = "com.example.child.LauncherAlias"
    const val DEFAULT_DIAL_CODE_DIGITS = "27842" // T9 for ASTHA
    const val SECRET_CODE_DIGITS = DEFAULT_DIAL_CODE_DIGITS
    const val SECRET_CODE_DISPLAY = "*#*#$DEFAULT_DIAL_CODE_DIGITS#*#*"

    fun sanitizeDialCode(raw: String): String =
        raw.filter(Char::isDigit).take(8)

    fun isValidDialCode(digits: String): Boolean =
        digits.length in 4..8 && digits.all(Char::isDigit)

    fun formatDialCode(digits: String): String {
        val clean = sanitizeDialCode(digits).ifBlank { DEFAULT_DIAL_CODE_DIGITS }
        return "*#*#$clean#*#*"
    }

    private fun launcherAliasComponent(context: Context): ComponentName =
        ComponentName(context.packageName, LAUNCHER_ALIAS_NAME)

    fun isAppIconHidden(context: Context): Boolean {
        return runCatching {
            val state = context.packageManager.getComponentEnabledSetting(launcherAliasComponent(context))
            state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }.getOrDefault(false)
    }

    fun setAppIconHidden(context: Context, hidden: Boolean): Boolean {
        return runCatching {
            val targetState = if (hidden) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            context.packageManager.setComponentEnabledSetting(
                launcherAliasComponent(context),
                targetState,
                PackageManager.DONT_KILL_APP,
            )
            true
        }.getOrDefault(false)
    }

    fun isAdminGuardAccessibilityEnabled(context: Context): Boolean {
        return runCatching {
            val expected = ComponentName(context, AdminGuardAccessibilityService::class.java).flattenToString()
            val expectedShort = ComponentName(context, AdminGuardAccessibilityService::class.java).flattenToShortString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val entry = splitter.next()
                if (entry.equals(expected, ignoreCase = true) ||
                    entry.equals(expectedShort, ignoreCase = true)
                ) {
                    return true
                }
            }
            false
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings(context: Context) {
        val launched = runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!launched) {
            runCatching {
                val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }

    fun areStatusNotificationsEnabled(context: Context, channelId: String): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return true
            val channel = nm.getNotificationChannel(channelId) ?: return true
            return channel.importance != NotificationManager.IMPORTANCE_NONE
        }
        return true
    }

    fun openNotificationChannelSettings(context: Context, channelId: String) {
        val launched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (!launched) {
            openAppNotificationSettings(context)
        }
    }

    fun openAppNotificationSettings(context: Context) {
        val launched = runCatching {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launched) {
            runCatching {
                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }
}
