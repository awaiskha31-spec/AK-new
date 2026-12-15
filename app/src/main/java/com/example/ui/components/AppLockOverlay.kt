package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.example.ui.theme.AkOrangeAccent
import com.example.ui.theme.AkPurplePrimary
import com.example.util.AppLockHelper
import kotlinx.coroutines.delay

@Composable
fun AppLockOverlay(
    biometricEnabled: Boolean,
    onVerifyPin: (String) -> Boolean,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val activity = context as? FragmentActivity
    val biometricReady = remember(context, biometricEnabled) {
        biometricEnabled && activity != null && AppLockHelper.isBiometricHardwareAvailable(context)
    }

    var enteredPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var failedAttempts by remember { mutableStateOf(0) }
    var cooldownSeconds by remember { mutableStateOf(0) }

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            delay(1000L)
            cooldownSeconds--
            if (cooldownSeconds == 0) {
                errorMessage = null
            }
        }
    }

    LaunchedEffect(biometricReady) {
        if (biometricReady && activity != null) {
            AppLockHelper.showBiometricPrompt(
                activity = activity,
                onSuccess = { onUnlocked() },
                onError = { msg -> errorMessage = msg }
            )
        }
    }

    fun handleDigit(digit: String) {
        if (cooldownSeconds > 0 || enteredPin.length >= 4) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        errorMessage = null
        val updated = enteredPin + digit
        enteredPin = updated
        if (updated.length == 4) {
            if (onVerifyPin(updated)) {
                enteredPin = ""
                failedAttempts = 0
                onUnlocked()
            } else {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                failedAttempts++
                enteredPin = ""
                if (failedAttempts >= 5) {
                    cooldownSeconds = 30
                    errorMessage = "Too many wrong attempts. Wait 30s."
                    failedAttempts = 0
                } else {
                    errorMessage = "Incorrect Workshop PIN (${5 - failedAttempts} tries left)"
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1E1B4B), Color(0xFF312E81), Color(0xFF0F172A))
                )
            )
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp)
            .testTag("app_lock_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(AkOrangeAccent.copy(alpha = 0.2f))
                    .border(2.dp, AkOrangeAccent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Workshop App Locked",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "AK MOTORS AMRAVATI",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Enter 4-Digit Workshop Security PIN",
                    fontSize = 12.5.sp,
                    color = Color(0xFFCBD5E1)
                )
            }

            // 4-Dot PIN Indicator
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(4) { idx ->
                    val filled = idx < enteredPin.length
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (filled) AkOrangeAccent else Color.White.copy(alpha = 0.16f))
                            .border(
                                1.5.dp,
                                if (filled) AkOrangeAccent else Color.White.copy(alpha = 0.45f),
                                CircleShape
                            )
                    )
                }
            }

            AnimatedVisibility(visible = errorMessage != null || cooldownSeconds > 0) {
                Text(
                    text = if (cooldownSeconds > 0) "Locked for ${cooldownSeconds}s due to wrong attempts" else errorMessage.orEmpty(),
                    fontSize = 12.sp,
                    color = Color(0xFFFCA5A5),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }

            // Numeric Keypad Grid
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf(if (biometricReady) "BIO" else "", "0", "DEL")
            )

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        row.forEach { key ->
                            when (key) {
                                "" -> Spacer(modifier = Modifier.size(72.dp))
                                "BIO" -> {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(AkPurplePrimary.copy(alpha = 0.45f))
                                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                            .clickable {
                                                if (activity != null) {
                                                    AppLockHelper.showBiometricPrompt(
                                                        activity = activity,
                                                        onSuccess = { onUnlocked() },
                                                        onError = { msg -> errorMessage = msg }
                                                    )
                                                }
                                            }
                                            .testTag("app_lock_biometric_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Fingerprint,
                                            contentDescription = "Unlock with Fingerprint",
                                            tint = Color.White,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                }
                                "DEL" -> {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.1f))
                                            .clickable {
                                                if (enteredPin.isNotEmpty()) {
                                                    enteredPin = enteredPin.dropLast(1)
                                                }
                                            }
                                            .testTag("app_lock_backspace_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                                            contentDescription = "Backspace",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                                else -> {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                                            .clickable(enabled = cooldownSeconds == 0) {
                                                handleDigit(key)
                                            }
                                            .testTag("app_lock_key_$key"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = key,
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (biometricReady) {
                TextButton(
                    onClick = {
                        if (activity != null) {
                            AppLockHelper.showBiometricPrompt(
                                activity = activity,
                                onSuccess = { onUnlocked() },
                                onError = { msg -> errorMessage = msg }
                            )
                        }
                    }
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, tint = AkOrangeAccent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Tap to Use Fingerprint / Face Unlock", color = AkOrangeAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
