package com.example.child.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.child.ChildApplication
import com.example.child.MainActivity
import com.example.child.data.AlertUploadRequest
import com.example.child.ui.AdminLockActivity
import com.example.child.util.AdminUnlockSession
import com.example.child.util.DiscreetModeHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Provides two parent-controlled safeguards on Astha Bird:
 * 1) Admin PIN Lock: watches Settings / Package Installer windows so attempts
 *    to uninstall, force-stop, clear data, disable, or deactivate Device Admin /
 *    Accessibility for Astha Bird trigger the Parent PIN screen unless unlocked
 *    during a parent grace window.
 * 2) Custom Secret Dial Code: watches dialer input so dialing *#*#<customCode>#*#*
 *    (or #<customCode>#) immediately reopens Astha Bird when the icon is hidden.
 */
class AdminGuardAccessibilityService : AccessibilityService() {
    companion object {
        private const val TAG = "AsthaAdminGuard"
        private const val LOCK_COOLDOWN_MS = 1_400L
        private const val ALERT_COOLDOWN_MS = 120_000L
        private const val DIAL_COOLDOWN_MS = 3_000L

        private val SETTINGS_KEYWORDS = listOf(
            "settings",
            "packageinstaller",
            "permissioncontroller",
            "safecenter",
            "securitycenter",
            "systemmanager",
            "permissionmanager",
            "iqoo.secure",
            "oppo.safe",
            "coloros.oppoguardelf",
        )

        private val APP_IDENTITY_TOKENS = listOf(
            "astha bird",
            "com.aistudio.nirapodchild.mzvqkr",
            "astha anti-uninstall guard",
            "astha admin pin lock",
            "astha notification tracker",
        )

        private val DANGER_ACTION_TOKENS = listOf(
            "uninstall",
            "force stop",
            "clear storage",
            "clear data",
            "delete app",
            "deactivate",
            "disable",
            "storage & cache",
            "app info",
            "device admin",
            "turn off",
            "stop service",
        )

        @Volatile
        var isServiceConnected: Boolean = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedIsPaired = false

    @Volatile
    private var cachedAdminLockEnabled = true

    @Volatile
    private var cachedAntiUninstall = false

    @Volatile
    private var cachedCustomDialCode = DiscreetModeHelper.DEFAULT_DIAL_CODE_DIGITS

    @Volatile
    private var cachedVpsUrl = ""

    private var lastLockLaunchMs = 0L
    private var lastAlertSentMs = 0L
    private var lastDialLaunchMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceConnected = true
        val app = application as? ChildApplication ?: return
        scope.launch {
            app.prefs.pairingState.collect { state ->
                cachedIsPaired = state.isPaired
                cachedAdminLockEnabled = state.adminLockEnabled
                cachedAntiUninstall = state.antiUninstallEnabled
                cachedCustomDialCode = DiscreetModeHelper.sanitizeDialCode(state.customDialCode)
                    .ifBlank { DiscreetModeHelper.DEFAULT_DIAL_CODE_DIGITS }
                cachedVpsUrl = state.vpsUrl
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !cachedIsPaired) return
        val pkg = event.packageName?.toString()?.lowercase() ?: return
        if (pkg == packageName.lowercase()) return

        // 1) Custom secret dial code detection (works even when icon is hidden)
        if (isDialerPackage(pkg)) {
            checkDialerCode(event)
            return
        }

        // 2) Admin PIN Lock for Settings / Package Installer / Security Manager
        if (!cachedAdminLockEnabled && !cachedAntiUninstall) return
        if (AdminUnlockSession.isTemporarilyUnlocked()) return
        if (!isSettingsOrInstallerPackage(pkg)) return

        val now = System.currentTimeMillis()
        if (now - lastLockLaunchMs < LOCK_COOLDOWN_MS) return

        val visibleText = collectWindowTextLower()
        if (visibleText.isEmpty()) return

        val mentionsAstha = APP_IDENTITY_TOKENS.any { visibleText.contains(it) }
        if (!mentionsAstha) return

        val hasDangerAction = DANGER_ACTION_TOKENS.any { visibleText.contains(it) }
        if (!hasDangerAction) return

        lastLockLaunchMs = now
        val reason = when {
            visibleText.contains("deactivate") || visibleText.contains("device admin") ->
                "Deactivating Device Admin requires the Parent PIN."
            visibleText.contains("clear storage") || visibleText.contains("clear data") ->
                "Clearing Astha Bird data requires the Parent PIN."
            visibleText.contains("uninstall") || visibleText.contains("delete app") ->
                "Uninstalling Astha Bird requires the Parent PIN."
            visibleText.contains("force stop") || visibleText.contains("disable") ->
                "Disabling or stopping Astha Bird requires the Parent PIN."
            else ->
                "Changing Astha Bird protection settings requires the Parent PIN."
        }
        launchAdminLockOverlay(reason)
        maybeSendTamperAlert(reason)
    }

    private fun isDialerPackage(pkg: String): Boolean {
        return pkg.contains("dialer") ||
            pkg.contains("telecom") ||
            pkg.contains("contacts") ||
            pkg.contains("incallui") ||
            pkg.contains("phone")
    }

    private fun isSettingsOrInstallerPackage(pkg: String): Boolean {
        return SETTINGS_KEYWORDS.any { pkg.contains(it) }
    }

    private fun checkDialerCode(event: AccessibilityEvent) {
        val now = System.currentTimeMillis()
        if (now - lastDialLaunchMs < DIAL_COOLDOWN_MS) return

        val code = cachedCustomDialCode
        if (!DiscreetModeHelper.isValidDialCode(code)) return

        val patterns = listOf(
            "*#*#$code#*#*",
            "#$code#",
            "*#$code#",
            "**$code##",
        )

        val candidates = buildList {
            event.text?.forEach { cs -> add(cs.toString()) }
            event.source?.let { node ->
                node.text?.let { add(it.toString()) }
                node.recycle()
            }
        }

        val matched = candidates.any { raw ->
            val compact = raw.replace(" ", "")
            patterns.any { compact.contains(it) }
        }
        if (matched) {
            lastDialLaunchMs = now
            runCatching {
                val openIntent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                startActivity(openIntent)
            }.onFailure { err ->
                Log.w(TAG, "Unable to launch MainActivity from custom dial code", err)
            }
        }
    }

    private fun collectWindowTextLower(): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder(512)
        try {
            appendNodeText(root, sb, maxDepth = 10, depth = 0)
        } catch (_: Throwable) {
            // Safely ignore transient window recycling races
        } finally {
            runCatching { root.recycle() }
        }
        return sb.toString().lowercase()
    }

    private fun appendNodeText(
        node: AccessibilityNodeInfo?,
        out: StringBuilder,
        maxDepth: Int,
        depth: Int,
    ) {
        if (node == null || depth > maxDepth || out.length > 4096) return
        node.text?.let {
            if (it.isNotEmpty()) out.append(it).append(' ')
        }
        node.contentDescription?.let {
            if (it.isNotEmpty()) out.append(it).append(' ')
        }
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            try {
                appendNodeText(child, out, maxDepth, depth + 1)
            } finally {
                runCatching { child.recycle() }
            }
        }
    }

    private fun launchAdminLockOverlay(reason: String) {
        runCatching {
            val intent = Intent(this, AdminLockActivity::class.java).apply {
                putExtra(AdminLockActivity.EXTRA_REASON, reason)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                )
            }
            startActivity(intent)
        }.onFailure { err ->
            Log.w(TAG, "Unable to launch AdminLockActivity", err)
            // Always safely navigate away from tamper dialog if overlay launch fails
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private fun maybeSendTamperAlert(reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastAlertSentMs < ALERT_COOLDOWN_MS) return
        lastAlertSentMs = now
        val app = application as? ChildApplication ?: return
        val url = cachedVpsUrl
        if (url.isBlank()) return
        scope.launch {
            runCatching {
                app.apiFactory.service(url).postAlert(
                    AlertUploadRequest(
                        type = "ADMIN_DISABLED",
                        severity = "CRITICAL",
                        title = "Settings tamper attempt blocked",
                        message = reason,
                    ),
                )
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        isServiceConnected = false
        scope.cancel()
        super.onDestroy()
    }
}
