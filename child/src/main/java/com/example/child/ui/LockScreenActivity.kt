package com.example.child.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.child.ChildApplication
import com.example.child.data.AlertUploadRequest
import com.example.child.data.LockAckRequest
import com.example.child.data.VerifyPinRequest
import com.example.child.ui.theme.NirapodChildTheme
import com.example.child.ui.theme.TabularStyle
import com.example.child.ui.theme.ambientChildBackdrop
import com.example.child.util.DeviceOwnerManager
import kotlinx.coroutines.launch

class LockScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            )
        }
        enableEdgeToEdge()
        setContent {
            NirapodChildTheme {
                LockScreenContent(
                    onUnlocked = {
                        DeviceOwnerManager.stopLockTaskSafely(this)
                        finish()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DeviceOwnerManager.startLockTaskSafely(this)
    }
}

@Composable
private fun LockScreenContent(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ChildApplication
    val scope = rememberCoroutineScope()
    val pairing by app.prefs.pairingState.collectAsStateWithLifecycle(initialValue = null)

    var showPinBox by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Swallow back press while locked
    BackHandler(enabled = true) {}

    // Automatically dismiss if parent unlocks remotely
    LaunchedEffect(pairing?.isLocked) {
        if (pairing != null && pairing?.isLocked == false) {
            onUnlocked()
        }
    }

    val pulse by rememberInfiniteTransition(label = "lock_pulse").animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lock_scale",
    )

    val message = pairing?.lockMessage?.takeIf { it.isNotBlank() }
        ?: "Phone locked by parent. Please return home or call immediately."
    val callbackNumber = pairing?.lockCallbackNumber?.takeIf { it.isNotBlank() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .ambientChildBackdrop()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                modifier = Modifier
                    .size(92.dp)
                    .scale(pulse),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "Phone locked",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(42.dp),
                    )
                }
            }

            Spacer(Modifier.height(22.dp))
            Text(
                text = "Phone Locked",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 3.dp,
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(20.dp),
                )
            }

            if (callbackNumber != null) {
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        runCatching {
                            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$callbackNumber"))
                            dialIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(dialIntent)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("lock_call_parent_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Call Parent ($callbackNumber)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            if (!showPinBox) {
                OutlinedButton(
                    onClick = {
                        showPinBox = true
                        errorMsg = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("lock_show_pin_button"),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Unlock with Parent PIN", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                            label = { Text("Parent PIN (4–6 digits)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            textStyle = MaterialTheme.typography.titleMedium.merge(TabularStyle).copy(letterSpacing = 4.sp),
                            modifier = Modifier.fillMaxWidth().testTag("lock_pin_input"),
                        )
                        if (errorMsg != null) {
                            Text(
                                text = errorMsg!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    showPinBox = false
                                    pin = ""
                                    errorMsg = null
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = {
                                    val url = pairing?.vpsUrl ?: return@Button
                                    scope.launch {
                                        busy = true
                                        errorMsg = null
                                        runCatching {
                                            val resp = app.apiFactory.service(url).verifyPin(VerifyPinRequest(pin))
                                            if (resp.isSuccessful && resp.body()?.valid == true) {
                                                app.prefs.resetFailedPin()
                                                app.prefs.setLockState(false, "", "", 0L)
                                                runCatching {
                                                    app.apiFactory.service(url).sendLockAck(LockAckRequest(isLocked = false))
                                                }
                                                app.signaling.sendLockState(false)
                                                onUnlocked()
                                            } else {
                                                val fails = app.prefs.incrementFailedPin()
                                                if (fails >= 3) {
                                                    runCatching {
                                                        app.apiFactory.service(url).postAlert(
                                                            AlertUploadRequest(
                                                                type = "WRONG_PIN",
                                                                severity = "CRITICAL",
                                                                title = "Repeated wrong lock PIN",
                                                                message = "$fails incorrect PIN attempts on the locked phone.",
                                                            ),
                                                        )
                                                    }
                                                }
                                                errorMsg = "Incorrect PIN. ($fails attempt(s))"
                                            }
                                        }.onFailure {
                                            errorMsg = "Connect to internet or ask your parent to unlock remotely."
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy && pin.length >= 4,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("lock_pin_submit_button"),
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text("Unlock")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
