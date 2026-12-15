package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.OfflineBolt
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.cloud.CloudSyncStatus
import com.example.cloud.SyncStatusKind
import com.example.ui.components.GlassCard
import com.example.ui.theme.AkMonoFamily
import com.example.ui.theme.LocalGlassTheme
import com.example.ui.theme.StatusGreenInstalled
import com.example.ui.theme.StatusRedPending
import com.example.ui.theme.StatusYellowOrdered
import com.example.viewmodel.GarageViewModel

@Composable
fun AuthScreen(
    initialName: String = "",
    initialMobile: String = "",
    onSubmitOperator: (name: String, mobile: String) -> Result<*>,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassTheme.current
    val focusManager = LocalFocusManager.current

    var fullName by remember(initialName) { mutableStateOf(initialName) }
    var mobileNumber by remember(initialMobile) {
        mutableStateOf(GarageViewModel.normalizeMobileDigits(initialMobile))
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    fun submit() {
        focusManager.clearFocus()
        val result = onSubmitOperator(fullName, mobileNumber)
        result.onFailure { err ->
            validationError = err.message ?: "Enter your name and 10-digit mobile number"
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(glass.backgroundBrush)
            .systemBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.widthIn(max = 520.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        shadowElevation = 10.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_ak_motors_logo),
                            contentDescription = stringResource(id = R.string.auth_title),
                            modifier = Modifier
                                .size(86.dp)
                                .clip(RoundedCornerShape(24.dp))
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = stringResource(id = R.string.auth_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Badge,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(id = R.string.auth_subtitle),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // Primary Staff Name + 10-Digit Mobile Form Card
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        elevation = 4.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "STAFF & OPERATOR LOGIN",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.primary,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "No Google Sign-In required. Enter your name & mobile number to start working immediately.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.subtleText
                                )
                            }

                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { input ->
                                    fullName = input
                                    validationError = null
                                },
                                label = { Text("Full Name *") },
                                placeholder = { Text("e.g. Arif Khan") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words,
                                    imeAction = ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("operator_name_input")
                            )

                            OutlinedTextField(
                                value = mobileNumber,
                                onValueChange = { input ->
                                    val digits = input.filter(Char::isDigit).take(10)
                                    mobileNumber = digits
                                    validationError = null
                                },
                                label = { Text("10-Digit Mobile Number *") },
                                placeholder = { Text("9876543210") },
                                prefix = {
                                    Text(
                                        text = "+91 ",
                                        fontFamily = AkMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Phone,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                supportingText = {
                                    Text(
                                        text = "${mobileNumber.length}/10 digits",
                                        fontFamily = AkMonoFamily,
                                        color = if (mobileNumber.length == 10) StatusGreenInstalled else glass.subtleText
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Phone,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { submit() }
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("operator_mobile_input")
                            )

                            if (!validationError.isNullOrBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = glass.dangerCardBg,
                                    border = BorderStroke(1.dp, StatusRedPending.copy(alpha = 0.45f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = StatusRedPending,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = validationError!!,
                                            color = StatusRedPending,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = { submit() },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("operator_login_button")
                            ) {
                                Text(
                                    text = stringResource(id = R.string.auth_operator_cta),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AuthHighlightRow(
                                icon = Icons.Default.OfflineBolt,
                                tint = MaterialTheme.colorScheme.primary,
                                title = "Instant Offline & Local Mode",
                                subtitle = stringResource(id = R.string.auth_feature_sync)
                            )
                            HorizontalDivider(color = glass.cardBorder)
                            AuthHighlightRow(
                                icon = Icons.Default.CloudDone,
                                tint = StatusGreenInstalled,
                                title = "Complete Workshop ERP",
                                subtitle = stringResource(id = R.string.auth_feature_shared)
                            )
                            HorizontalDivider(color = glass.cardBorder)
                            AuthHighlightRow(
                                icon = Icons.Default.Devices,
                                tint = MaterialTheme.colorScheme.secondary,
                                title = "Optional 5-Device Live Sync",
                                subtitle = "Connect Google Sync anytime from Settings → Team & 5-Device Sync."
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Navsari Ring Road, Amravati • Helpline: 8788552484",
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.subtleText,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun WorkspaceAccessGateScreen(
    syncStatus: CloudSyncStatus,
    onRetrySync: () -> Unit,
    onSignOut: () -> Unit,
    onContinueOffline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassTheme.current
    val isRevoked = syncStatus.status == SyncStatusKind.DEVICE_REVOKED

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(glass.backgroundBrush)
            .systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 500.dp)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    if (isRevoked) listOf(StatusRedPending.copy(alpha = 0.2f), StatusRedPending.copy(alpha = 0.1f))
                                    else listOf(StatusYellowOrdered.copy(alpha = 0.24f), StatusYellowOrdered.copy(alpha = 0.1f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isRevoked) Icons.Default.GppBad else Icons.Default.HourglassTop,
                            contentDescription = null,
                            tint = if (isRevoked) StatusRedPending else StatusYellowOrdered,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Text(
                        text = stringResource(
                            id = if (isRevoked) R.string.gate_revoked_title else R.string.gate_pending_title
                        ),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = syncStatus.pendingError
                            ?: "Please ask the AK MOTORS workshop administrator to approve this Google account or continue offline in Local Mode.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = glass.subtleText,
                        textAlign = TextAlign.Center
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Account: ${syncStatus.connectedEmail.ifBlank { "Unknown" }}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Device: ${syncStatus.deviceName} (${syncStatus.deviceId.takeLast(6)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = glass.subtleText
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = onRetrySync,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("retry_sync_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(id = R.string.gate_retry_sync), fontWeight = FontWeight.Bold)
                    }

                    FilledTonalButton(
                        onClick = onContinueOffline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("gate_continue_offline_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.WifiOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(id = R.string.gate_continue_offline), fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("gate_sign_out_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(id = R.string.gate_sign_out), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthHighlightRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String
) {
    val glass = LocalGlassTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = glass.subtleText
            )
        }
    }
}
