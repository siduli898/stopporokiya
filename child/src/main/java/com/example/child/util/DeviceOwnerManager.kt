package com.example.child.util

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.UserManager
import android.util.Log
import com.example.child.receiver.NirapodDeviceAdminReceiver

object DeviceOwnerManager {
    private const val TAG = "AsthaDeviceOwner"

    const val ADB_SET_OWNER_COMMAND =
        "adb shell dpm set-device-owner com.aistudio.nirapodchild.mzvqkr/com.example.child.receiver.NirapodDeviceAdminReceiver"

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, NirapodDeviceAdminReceiver::class.java)

    fun isDeviceOwner(context: Context): Boolean {
        return runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.isDeviceOwnerApp(context.packageName)
        }.getOrDefault(false)
    }

    fun isAdminActive(context: Context): Boolean {
        return runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.isAdminActive(adminComponent(context))
        }.getOrDefault(false)
    }

    fun lockScreenNow(context: Context) {
        runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (dpm.isAdminActive(adminComponent(context))) {
                dpm.lockNow()
            }
        }.onFailure {
            Log.w(TAG, "Unable to lock screen immediately", it)
        }
    }

    fun applyStrictPolicies(context: Context) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = adminComponent(context)
        if (!dpm.isDeviceOwnerApp(context.packageName)) return

        runCatching {
            dpm.setUninstallBlocked(admin, context.packageName, true)
        }.onFailure { Log.w(TAG, "setUninstallBlocked failed", it) }

        val restrictions = listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_APPS_CONTROL,
        )
        restrictions.forEach { restriction ->
            runCatching {
                dpm.addUserRestriction(admin, restriction)
            }.onFailure { Log.w(TAG, "addUserRestriction($restriction) failed", it) }
        }

        val allowlist = buildSet {
            add(context.packageName)
            resolveDialerPackage(context)?.let { add(it) }
            add("com.android.dialer")
            add("com.google.android.dialer")
            add("com.samsung.android.dialer")
            add("com.android.incallui")
            add("com.android.server.telecom")
        }.toTypedArray()

        runCatching {
            dpm.setLockTaskPackages(admin, allowlist)
        }.onFailure { Log.w(TAG, "setLockTaskPackages failed", it) }

        autoGrantPermissions(context, dpm, admin)
    }

    private fun resolveDialerPackage(context: Context): String? {
        return runCatching {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:123"))
            context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        }.getOrNull()
    }

    private fun autoGrantPermissions(
        context: Context,
        dpm: DevicePolicyManager,
        admin: ComponentName,
    ) {
        val permissions = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissions.forEach { perm ->
            runCatching {
                dpm.setPermissionGrantState(
                    admin,
                    context.packageName,
                    perm,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                )
            }
        }
    }

    fun startLockTaskSafely(activity: Activity) {
        if (!isDeviceOwner(activity)) return
        runCatching {
            val dpm = activity.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            if (dpm.isLockTaskPermitted(activity.packageName)) {
                activity.startLockTask()
            }
        }.onFailure { Log.w(TAG, "startLockTask failed", it) }
    }

    fun stopLockTaskSafely(activity: Activity) {
        runCatching {
            activity.stopLockTask()
        }
    }
}
