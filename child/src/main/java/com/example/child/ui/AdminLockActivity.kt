package com.example.child.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.child.ChildApplication
import com.example.child.data.AlertUploadRequest
import com.example.child.data.VerifyPinRequest
import com.example.child.data.VerifyUnlockRequest
import com.example.child.ui.theme.NirapodChildTheme
import com.example.child.ui.theme.TabularStyle
import com.example.child.ui.theme.ambientChildBackdrop
import com.example.child.util.AdminUnlockSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Full-screen Admin PIN Lock overlay shown whenever a child tries to
 * uninstall, disable, force-stop, clear data, or deactivate Device Admin
 * for Astha Bird inside Android Settings.
 *
 * Entering the correct Parent PIN (online or offline cached salted hash)
 * or an Emergency Unlock Code grants a 2-minute parent access window.
 * Pressing Back/Cancel sends the user safely to the Home screen.
 */
class AdminLockActivity : ComponentActivity() {
    companion object {
        const val EXTRA_REASON = "extra_reason"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val reason = intent?.getStringExtra(EXTRA_REASON)
            ?: "Changing Astha Bird protection settings requires the Parent PIN."

        setContent {
            NirapodChildTheme {
                AdminLockContent(
                    reason = reason,
                    onVerified = {
                        AdminUnlockSession.grantGracePeriod(2L * 60L * 1000L)
                        Toast.makeText(
                            this,
                            "Admin Lock unlocked for 2 minutes.",
                            Toast.LENGTH_SHORT,
                        ).show()
                        finish()
                    },
                    onCancelToHome = {
                        val home = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { startActivity(home) }
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun AdminLockContent(
    reason: String,
    onVerified: () -> Unit,
    onCancelToHome: () -> Unit,
) {
    BackHandler { onCancelToHome() }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as ChildApplication
    val haptics = rememberChildHaptics()
    val scope = rememberCoroutineScope()

    var useUnlockCode by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var unlockInput by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    val shakeOffset = remember { Animatable(0f) }
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            listOf(-18f, 18f, -12f, 12f, -6f, 6f, 0f).forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(40))
            }
        }
    }

    fun submitPin(pin: String) {
        if (!pin.matches(Regex("^\\d{4,6}$")) || isBusy) return
        scope.launch {
            isBusy = true
            errorMessage = null
            val state = app.prefs.pairingState.first()
            var valid = false
            var reachedServer = false

            runCatching {
                val resp = app.apiFactory.service(state.vpsUrl).verifyPin(VerifyPinRequest(pin))
                if (resp.isSuccessful) {
                    reachedServer = true
                    valid = resp.body()?.valid == true
                    if (valid) {
                        app.prefs.saveOfflinePinHash(AdminUnlockSession.hashPinForOfflineCache(pin))
                    }
                }
            }

            if (!reachedServer) {
                val offlineHash = app.prefs.getOfflinePinHash()
                if (offlineHash.isNotEmpty()) {
                    valid = AdminUnlockSession.verifyPinAgainstOfflineCache(pin, offlineHash)
                }
            }

            isBusy = false
            if (valid) {
                app.prefs.resetFailedPin()
                haptics.confirm()
                onVerified()
            } else {
                val fails = app.prefs.incrementFailedPin()
                if (fails >= 3 && reachedServer) {
                    runCatching {
                        app.apiFactory.service(state.vpsUrl).postAlert(
                            AlertUploadRequest(
                                type = "WRONG_PIN",
                                severity = "CRITICAL",
                                title = "Wrong Admin Lock PIN",
                                message = "$fails failed attempts to bypass Astha Bird Settings lock.",
                            ),
                        )
                    }
                }
                haptics.reject()
                pinInput = ""
                shakeTrigger++
                errorMessage = if (!reachedServer && app.prefs.getOfflinePinHash().isEmpty()) {
                    "Connect to the internet once to verify your Parent PIN."
                } else {
                    "Incorrect Parent PIN. Try again."
                }
            }
        }
    }

    fun submitUnlockCode(code: String) {
        val clean = code.trim().uppercase()
        if (clean.length < 4 || isBusy) return
        scope.launch {
            isBusy = true
            errorMessage = null
            val state = app.prefs.pairingState.first()
            val ok = runCatching {
                val resp = app.apiFactory.service(state.vpsUrl).verifyUnlock(VerifyUnlockRequest(clean))
                resp.isSuccessful && resp.body()?.valid == true
            }.getOrDefault(false)
            isBusy = false
            if (ok) {
                haptics.confirm()
                onVerified()
            } else {
                haptics.reject()
                shakeTrigger++
                errorMessage = "Invalid or expired emergency unlock code."
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientChildBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(68.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.AdminPanelSettings,
                        contentDescription = "Admin PIN Lock",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }

            Text(
                text = "Admin PIN Required",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                text = reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !useUnlockCode,
                    onClick = {
                        haptics.tick()
                        useUnlockCode = false
                        errorMessage = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Parent PIN", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                SegmentedButton(
                    selected = useUnlockCode,
                    onClick = {
                        haptics.tick()
                        useUnlockCode = true
                        errorMessage = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("Unlock Code", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }

            AnimatedContent(
                targetState = useUnlockCode,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "admin_lock_mode",
            ) { isUnlockMode ->
                if (!isUnlockMode) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ChildPinDots(
                            filledCount = pinInput.length,
                            maxCount = 6,
                            isError = errorMessage != null,
                            modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
                        )
                        Box(
                            modifier = Modifier.height(22.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else if (errorMessage != null) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        ChildAnimatedPinKeypad(
                            onDigit = { digit ->
                                if (pinInput.length < 6 && !isBusy) {
                                    haptics.tap()
                                    pinInput += digit
                                }
                            },
                            onBackspace = {
                                if (pinInput.isNotEmpty() && !isBusy) {
                                    haptics.tick()
                                    pinInput = pinInput.dropLast(1)
                                }
                            },
                            onConfirm = { submitPin(pinInput) },
                            canConfirm = pinInput.length in 4..6 && !isBusy,
                        )
                        Button(
                            onClick = { submitPin(pinInput) },
                            enabled = pinInput.length in 4..6 && !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("admin_lock_verify_pin_button"),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text("Unlock Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedTextField(
                                value = unlockInput,
                                onValueChange = { unlockInput = it.uppercase().take(10) },
                                label = { Text("Emergency Unlock Code") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.titleLarge.merge(TabularStyle).copy(letterSpacing = 3.sp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admin_lock_unlock_input"),
                                shape = MaterialTheme.shapes.medium,
                            )
                            if (errorMessage != null) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Button(
                                onClick = { submitUnlockCode(unlockInput) },
                                enabled = unlockInput.length >= 4 && !isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("admin_lock_verify_code_button"),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Unlock", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            TextButton(
                onClick = {
                    haptics.tick()
                    onCancelToHome()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("admin_lock_cancel_home_button"),
            ) {
                Text("Go Back to Home", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
