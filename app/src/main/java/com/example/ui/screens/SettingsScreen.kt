package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.cloud.SyncStatusKind
import com.example.cloud.WorkspaceDeviceUi
import com.example.cloud.WorkspaceInviteUi
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.theme.*
import com.example.util.AppLockHelper
import com.example.util.BackupDatabaseCounts
import com.example.util.BackupPreview
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { viewModel.navigateBack() }

    val currentTheme by viewModel.themeMode.collectAsStateWithLifecycle()
    val themeConfig by viewModel.themeCustomConfig.collectAsStateWithLifecycle()
    val deletedVehicles by viewModel.deletedVehicles.collectAsStateWithLifecycle()
    val deletedParts by viewModel.deletedParts.collectAsStateWithLifecycle()
    val isAppLockEnabled by viewModel.isAppLockEnabled.collectAsStateWithLifecycle()
    val hasPinConfigured by viewModel.hasPinConfigured.collectAsStateWithLifecycle()
    val isBiometricEnabled by viewModel.isBiometricEnabled.collectAsStateWithLifecycle()
    val lockTimeoutMs by viewModel.lockTimeoutMs.collectAsStateWithLifecycle()
    val lastBackupTs by viewModel.lastBackupTimestamp.collectAsStateWithLifecycle()
    val lastBackupSummary by viewModel.lastBackupSummary.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val operatorProfile by viewModel.operatorProfile.collectAsStateWithLifecycle()
    val isSigningIn by viewModel.isSigningIn.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val cloudSyncStatus by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val workspaceDevices by viewModel.workspaceDevices.collectAsStateWithLifecycle()
    val workspaceInvites by viewModel.workspaceInvites.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    val biometricSupported = remember { AppLockHelper.isBiometricHardwareAvailable(context) }
    val displayDateFormat = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US) }
    val stampDateFormat = remember { SimpleDateFormat("yyyyMMdd_HHmm", Locale.US) }

    // Operator Profile Dialog State
    var showEditOperatorDialog by remember { mutableStateOf(false) }

    // Cloud Sync & Team Dialog State
    var isSyncBusy by remember { mutableStateOf(false) }
    var showInviteStaffDialog by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var pendingRemoveDevice by remember { mutableStateOf<WorkspaceDeviceUi?>(null) }

    // Security Dialog State
    var showPinSetupDialog by remember { mutableStateOf(false) }

    // Backup & Restore States
    var dbCounts by remember { mutableStateOf<BackupDatabaseCounts?>(null) }
    var isBackupBusy by remember { mutableStateOf(false) }
    var pendingRestoreStagedFile by remember { mutableStateOf<File?>(null) }
    var pendingRestorePreview by remember { mutableStateOf<BackupPreview?>(null) }

    fun refreshCounts() {
        viewModel.loadDatabaseCounts { dbCounts = it }
    }

    LaunchedEffect(Unit) {
        refreshCounts()
    }

    val createBackupDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            isBackupBusy = true
            viewModel.exportFullBackupToUri(context, uri) { result ->
                isBackupBusy = false
                if (result.isSuccess) {
                    val preview = result.getOrThrow()
                    Toast.makeText(
                        context,
                        "Full Backup (.zip) saved! ${preview.totalRecords} records + ${preview.mediaFilesCount} photos/documents bundled.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        result.exceptionOrNull()?.localizedMessage ?: "Backup export failed",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val createJsonBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            isBackupBusy = true
            viewModel.exportBackupJson { result ->
                if (result.isSuccess) {
                    val (jsonText, preview) = result.getOrThrow()
                    scope.launch {
                        val writeRes = withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openOutputStream(uri)?.use { out ->
                                    out.write(jsonText.toByteArray(Charsets.UTF_8))
                                    out.flush()
                                } ?: throw IllegalStateException("Unable to open destination JSON file")
                            }
                        }
                        isBackupBusy = false
                        if (writeRes.isSuccess) {
                            Toast.makeText(
                                context,
                                "JSON Backup saved! ${preview.totalRecords} database records across all 21 tables.",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                writeRes.exceptionOrNull()?.localizedMessage ?: "Failed writing JSON backup",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                } else {
                    isBackupBusy = false
                    Toast.makeText(
                        context,
                        result.exceptionOrNull()?.localizedMessage ?: "JSON export failed",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val openBackupDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isBackupBusy = true
            scope.launch {
                val stagingFile = File(context.cacheDir, "akm_restore_staging_${System.currentTimeMillis()}.bin")
                val parsed = withContext(Dispatchers.IO) {
                    runCatching {
                        viewModel.stageAndPreviewBackupFromUri(context, uri, stagingFile)
                    }
                }
                isBackupBusy = false
                if (parsed.isSuccess) {
                    pendingRestoreStagedFile?.let { old -> runCatching { old.delete() } }
                    pendingRestoreStagedFile = stagingFile
                    pendingRestorePreview = parsed.getOrThrow()
                } else {
                    runCatching { stagingFile.delete() }
                    Toast.makeText(
                        context,
                        parsed.exceptionOrNull()?.localizedMessage ?: "Invalid AK Motors backup file",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Settings & ERP Modules", fontSize = 18.sp, fontWeight = FontWeight.Black) },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { innerPadding ->
        AkmPullToRefreshBox(
            viewModel = viewModel,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 0A. Active Workshop Operator Card (Name + Mobile Number)
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_operator_profile_card"),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                elevation = 3.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Badge,
                                    contentDescription = "Operator Profile",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "WORKSHOP OPERATOR PROFILE",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.primary,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = operatorProfile?.name ?: "Staff Operator",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = operatorProfile?.mobile?.let { "+91 $it" } ?: "No mobile set",
                                    fontFamily = AkMonoFamily,
                                    fontSize = 11.5.sp,
                                    color = glass.subtleText
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showEditOperatorDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("edit_operator_profile_btn"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit Name / Mobile", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.signOutOperator()
                                Toast.makeText(context, "Signed out operator session", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .weight(0.9f)
                                .heightIn(min = 44.dp)
                                .testTag("switch_operator_btn"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp), tint = StatusRedPending)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Switch Staff", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = StatusRedPending)
                        }
                    }
                }
            }

            // 0B. Flagship Team & 5-Device Live Cloud Sync Card (Optional Google Sync)
            val syncColor = when (cloudSyncStatus.status) {
                SyncStatusKind.LIVE_SYNCED -> Color(0xFF047857)
                SyncStatusKind.SYNCING, SyncStatusKind.CONNECTING -> Color(0xFFD97706)
                SyncStatusKind.PENDING_APPROVAL -> Color(0xFFEA580C)
                SyncStatusKind.DEVICE_REVOKED, SyncStatusKind.ERROR -> Color(0xFFDC2626)
                SyncStatusKind.OFFLINE_OR_IDLE -> glass.subtleText
            }
            val syncTitle = when {
                currentUser == null -> "Local Mode (Cloud Sync Optional)"
                cloudSyncStatus.status == SyncStatusKind.LIVE_SYNCED -> "Live Real-Time Sync Active"
                cloudSyncStatus.status == SyncStatusKind.SYNCING -> "Synchronizing Cloud Data..."
                cloudSyncStatus.status == SyncStatusKind.CONNECTING -> "Connecting to AK Motors Cloud..."
                cloudSyncStatus.status == SyncStatusKind.PENDING_APPROVAL -> "Waiting for Admin Invite Approval"
                cloudSyncStatus.status == SyncStatusKind.DEVICE_REVOKED -> "This Device Access Was Revoked"
                cloudSyncStatus.status == SyncStatusKind.ERROR -> "Sync Needs Attention"
                else -> "Signed Out / Offline Cache"
            }

            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_team_sync_card"),
                borderColor = syncColor.copy(alpha = 0.4f),
                elevation = 4.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(syncColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudSync,
                                    contentDescription = "5-Device Cloud Sync",
                                    tint = syncColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "TEAM & 5-DEVICE LIVE CLOUD SYNC",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = syncColor,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = syncTitle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = currentUser?.email ?: "Optional — Connect Google account only when syncing across 5 workshop phones",
                                    fontSize = 11.sp,
                                    color = glass.subtleText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(syncColor.copy(alpha = 0.14f))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (currentUser == null) "Local" else "${cloudSyncStatus.activeDevicesCount}/${cloudSyncStatus.maxDevices} Phones",
                                fontFamily = AkMonoFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = syncColor
                            )
                        }
                    }

                    if (!authError.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = glass.dangerCardBg
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = authError!!,
                                    fontSize = 11.sp,
                                    color = StatusRedPending,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { viewModel.clearAuthError() }) {
                                    Text("OK", fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    if (currentUser == null) {
                        Button(
                            onClick = { viewModel.signInWithGoogle(context) },
                            enabled = !isSigningIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_connect_google_sync_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (isSigningIn) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Connecting Google Sync…", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Connect Google 5-Device Sync", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (cloudSyncStatus.isWorkspaceOwner) "Role: Workshop Admin (Owner)" else "Role: Authorized Staff Device",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val syncedText = if (cloudSyncStatus.lastSyncedAtMs > 0L) {
                                    "Last synced: ${displayDateFormat.format(Date(cloudSyncStatus.lastSyncedAtMs))}"
                                } else {
                                    "Real-time listeners push changes instantly to all 5 phones"
                                }
                                Text(
                                    text = cloudSyncStatus.pendingError?.takeIf { it.isNotBlank() } ?: syncedText,
                                    fontSize = 10.sp,
                                    color = if (!cloudSyncStatus.pendingError.isNullOrBlank()) Color(0xFFDC2626) else glass.subtleText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    isSyncBusy = true
                                    viewModel.syncNow {
                                        isSyncBusy = false
                                        refreshCounts()
                                        Toast.makeText(context, "Cloud sync completed!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = !isSyncBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("settings_sync_now_btn"),
                                colors = ButtonDefaults.buttonColors(containerColor = syncColor),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                if (isSyncBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                                } else {
                                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Now", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = { showSignOutConfirm = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("settings_sign_out_btn"),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.SwitchAccount, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Disconnect Sync", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (workspaceDevices.isNotEmpty()) {
                        HorizontalDivider(color = glass.cardBorder, thickness = 0.6.dp)
                        Text(
                            text = "CONNECTED WORKSHOP PHONES (${workspaceDevices.size})",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 0.6.sp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            workspaceDevices.forEach { device ->
                                key(device.deviceId) {
                                    WorkspaceDeviceRow(
                                        device = device,
                                        isOwner = cloudSyncStatus.isWorkspaceOwner,
                                        lastSeenText = if (device.lastSeenAtMs > 0L) {
                                            displayDateFormat.format(Date(device.lastSeenAtMs))
                                        } else "Active",
                                        onToggleAuthorize = {
                                            viewModel.setDeviceAuthorization(device.deviceId, !device.authorized) { res ->
                                                val msg = if (res.isSuccess) {
                                                    if (!device.authorized) "${device.deviceName} authorized" else "${device.deviceName} revoked"
                                                } else {
                                                    res.exceptionOrNull()?.localizedMessage ?: "Failed updating device"
                                                }
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onRemove = { pendingRemoveDevice = device }
                                    )
                                }
                            }
                        }
                    }

                    if (cloudSyncStatus.isWorkspaceOwner) {
                        HorizontalDivider(color = glass.cardBorder, thickness = 0.6.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "AUTHORIZED STAFF GMAILS (${workspaceInvites.size})",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                letterSpacing = 0.6.sp
                            )
                            FilledTonalButton(
                                onClick = { showInviteStaffDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(34.dp)
                                    .testTag("settings_invite_staff_btn")
                            ) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Invite Gmail", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (workspaceInvites.isEmpty()) {
                            Text(
                                text = "No extra staff emails added yet. Tap 'Invite Gmail' so phones 2-5 can sign in with their own Google account.",
                                fontSize = 11.sp,
                                color = glass.subtleText
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                workspaceInvites.forEach { invite ->
                                    key(invite.emailKey) {
                                        WorkspaceInviteRow(
                                            invite = invite,
                                            onRemove = {
                                                viewModel.removeTeamInvite(invite.emailKey) { res ->
                                                    val msg = if (res.isSuccess) {
                                                        "Removed ${invite.email}"
                                                    } else {
                                                        res.exceptionOrNull()?.localizedMessage ?: "Failed removing invite"
                                                    }
                                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1. Professional Themes & Appearance Studio Card (Routes to ui.theme.ThemesScreen)
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.navigateTo(Screen.Themes) }
                    .testTag("open_themes_screen_card"),
                elevation = 3.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(glass.headerGradient),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Palette,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "THEMES & APPEARANCE STUDIO",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.primary,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "Active: ${currentTheme.displayLabel()}${if (themeConfig.followSystemDarkMode) " • Auto System" else ""}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "5 executive themes, Material You & custom UI colors",
                                    fontSize = 10.5.sp,
                                    color = glass.subtleText
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                                    .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.background)
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                            )
                        }
                    }

                    Button(
                        onClick = { viewModel.navigateTo(Screen.Themes) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("open_themes_screen_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.ColorLens, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Customize Theme & System Colors", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                }
            }

            // 2. Security & App Lock Card (Biometric + 4-Digit Workshop PIN)
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 3.dp) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "SECURITY & WORKSHOP APP LOCK",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (isAppLockEnabled) "Protected with 4-digit PIN${if (isBiometricEnabled && biometricSupported) " & Biometrics" else ""}"
                                    else "Protect estimates, customer numbers & profit ledger",
                                    fontSize = 11.sp,
                                    color = glass.subtleText
                                )
                            }
                        }
                        Switch(
                            checked = isAppLockEnabled,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (!hasPinConfigured) {
                                        showPinSetupDialog = true
                                    } else {
                                        viewModel.setAppLockEnabled(true)
                                        Toast.makeText(context, "App Lock enabled", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    viewModel.setAppLockEnabled(false)
                                    Toast.makeText(context, "App Lock paused", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("settings_app_lock_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showPinSetupDialog = true },
                            modifier = Modifier.weight(1f).testTag("settings_set_pin_btn"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(if (hasPinConfigured) "Change 4-Digit PIN" else "Set 4-Digit PIN", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        if (hasPinConfigured) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.disableAndClearAppLock()
                                    Toast.makeText(context, "Workshop PIN removed", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(0.65f),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Text("Clear PIN", fontSize = 11.5.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (biometricSupported && hasPinConfigured) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Fingerprint / Face Unlock", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                Text("Instant biometric unlock when opening app", fontSize = 10.5.sp, color = glass.subtleText)
                            }
                            Switch(
                                checked = isBiometricEnabled,
                                onCheckedChange = { viewModel.setBiometricLockEnabled(it) },
                                modifier = Modifier.testTag("settings_biometric_switch")
                            )
                        }
                    }

                    if (isAppLockEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Auto-Lock Timeout After Leaving App", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = glass.subtleText)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val timeouts = listOf(
                                    0L to "Immediate",
                                    60_000L to "1 Min",
                                    300_000L to "5 Min"
                                )
                                timeouts.forEach { (ms, label) ->
                                    FilterChip(
                                        selected = lockTimeoutMs == ms,
                                        onClick = { viewModel.setAppLockTimeout(ms) },
                                        label = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Professional App Backup & Restore Card (All 18 Tables JSON)
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 3.dp) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF047857).copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Backup, contentDescription = null, tint = Color(0xFF047857), modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "PROFESSIONAL APP BACKUP & RESTORE",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color(0xFF047857)
                                )
                                Text(
                                    text = "All 21 tables + Photos, KYC Docs (PDF/Img) & Theme Settings (.zip / .json)",
                                    fontSize = 11.sp,
                                    color = glass.subtleText
                                )
                            }
                        }
                        if (isBackupBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AkPurplePrimary)
                        }
                    }

                    dbCounts?.let { counts ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "${counts.vehicles} Vehicles • ${counts.vehiclePhotos} Photos • ${counts.vehicleDocs} KYC Docs • ${counts.usedCarParts} Used Parts • ${counts.estimates} Estimates • ${counts.requirements} Parts • ${counts.inventory} Stock",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (lastBackupTs > 0L) {
                        val dateText = remember(lastBackupTs) { displayDateFormat.format(Date(lastBackupTs)) }
                        Text(
                            text = "Last Backup: $dateText ($lastBackupSummary)",
                            fontSize = 10.5.sp,
                            color = Color(0xFF047857),
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val stamp = stampDateFormat.format(Date())
                                createBackupDocLauncher.launch("AK_Motors_Full_Backup_$stamp.zip")
                            },
                            enabled = !isBackupBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 9.dp),
                            modifier = Modifier.weight(1.1f).testTag("settings_save_backup_btn")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save Full (.zip)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                val stamp = stampDateFormat.format(Date())
                                createJsonBackupLauncher.launch("AK_Motors_Data_Backup_$stamp.json")
                            },
                            enabled = !isBackupBusy,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 9.dp),
                            modifier = Modifier.weight(0.9f).testTag("settings_save_json_backup_btn")
                        ) {
                            Icon(Icons.Default.DataObject, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color(0xFF047857))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save .json", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                isBackupBusy = true
                                val stamp = stampDateFormat.format(Date())
                                val targetFile = File(context.cacheDir, "AK_Motors_Full_Backup_$stamp.zip")
                                viewModel.exportFullBackupToFile(context, targetFile) { result ->
                                    isBackupBusy = false
                                    if (result.isSuccess) {
                                        val preview = result.getOrThrow()
                                        Toast.makeText(
                                            context,
                                            "Packed ${preview.totalRecords} records + ${preview.mediaFilesCount} photos/docs",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        runCatching {
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                targetFile
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/zip"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Share AK Motors Full Backup (.zip)"))
                                        }.onFailure {
                                            Toast.makeText(context, "No share app available on device", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            result.exceptionOrNull()?.localizedMessage ?: "Could not prepare full backup share",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            },
                            enabled = !isBackupBusy,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 9.dp),
                            modifier = Modifier.weight(0.9f).testTag("settings_share_backup_btn")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp), tint = AkPurplePrimary)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Share .zip", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                openBackupDocLauncher.launch(
                                    arrayOf(
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "application/json",
                                        "text/plain",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            },
                            enabled = !isBackupBusy,
                            modifier = Modifier.weight(1.1f).testTag("settings_restore_backup_btn"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 9.dp)
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(15.dp), tint = AkOrangeAccent)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Restore (.zip/.json)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AkOrangeAccent)
                        }
                    }
                }
            }

            // 4. ERP Modules Navigation Hub
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("MORE GARAGE ERP MODULES", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkOrangeAccent)

                    ModuleNavRow(
                        title = "OEM Spare Parts Catalogue",
                        sub = "Cross-vehicle genuine OEM parts & net pricing",
                        icon = Icons.Default.AutoAwesomeMotion,
                        onClick = { viewModel.navigateTo(Screen.OemCatalogue) }
                    )
                    ModuleNavRow(
                        title = "Parts Control Center",
                        sub = "4-stage Pending, Ordered, Received, Installed management",
                        icon = Icons.Default.Tune,
                        onClick = { viewModel.navigateTo(Screen.PartsControl) }
                    )
                    ModuleNavRow(
                        title = "Pending Parts Hub",
                        sub = "Priority tracking & overdue part requirements",
                        icon = Icons.Default.PendingActions,
                        onClick = { viewModel.navigateTo(Screen.PendingParts) }
                    )
                    ModuleNavRow(
                        title = "Multi-Car Pending Parts PDF",
                        sub = "Select cars, VOR priority rush, supplier filter, Split PO & WA",
                        icon = Icons.Default.DirectionsCar,
                        onClick = { viewModel.navigateTo(Screen.MultiCarPendingParts) }
                    )
                    ModuleNavRow(
                        title = "Suppliers & Rate Comparison",
                        sub = "Vendor directory & multi-supplier quoting",
                        icon = Icons.Default.Storefront,
                        onClick = { viewModel.navigateTo(Screen.Suppliers) }
                    )
                    ModuleNavRow(
                        title = "Purchase Orders (PO)",
                        sub = "Multi-vehicle purchase orders & PDF downloads",
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        onClick = { viewModel.navigateTo(Screen.PurchaseOrders) }
                    )
                    ModuleNavRow(
                        title = "Central Physical Inventory",
                        sub = "Company-wise editable in-store stock, PDF/Excel/Photo upload",
                        icon = Icons.Default.Inventory2,
                        onClick = { viewModel.navigateTo(Screen.Inventory) }
                    )
                    ModuleNavRow(
                        title = "Expenses & Towing Ledger",
                        sub = "Direct vehicle vouchers with bill receipt photo upload",
                        icon = Icons.Default.Paid,
                        onClick = { viewModel.navigateTo(Screen.Expenses) }
                    )
                    ModuleNavRow(
                        title = "Themes & UI Color Studio",
                        sub = "5 executive themes, dynamic wallpaper colors & system bar tint",
                        icon = Icons.Default.Palette,
                        onClick = { viewModel.navigateTo(Screen.Themes) }
                    )
                    ModuleNavRow(
                        title = "Help Center & Workshop Guide",
                        sub = "AI RC auto-fill, Front+Back KYC PDF, Excel template & security FAQs",
                        icon = Icons.AutoMirrored.Filled.HelpOutline,
                        onClick = { viewModel.navigateTo(Screen.HelpCenter) }
                    )
                    ModuleNavRow(
                        title = "Recently Deleted (${deletedVehicles.size + deletedParts.size})",
                        sub = "${deletedVehicles.size} vehicles • ${deletedParts.size} parts recoverable",
                        icon = Icons.Default.RestoreFromTrash,
                        onClick = { viewModel.navigateTo(Screen.RecentlyDeleted) }
                    )
                }
            }

            // 5. Official Business Details Card (Theme & Dark-mode safe)
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                backgroundColor = glass.highlightCardBg,
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondary, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("AK MOTORS AMRAVATI", fontWeight = FontWeight.Black, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                            Text("Accident Repair & Advanced OEM Spare Parts ERP", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), thickness = 0.5.dp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Helpline Phone", fontSize = 10.5.sp, color = glass.subtleText)
                            Text("8788552484", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                        }
                        Button(
                            onClick = {
                                runCatching {
                                    val callIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:8788552484"))
                                    context.startActivity(callIntent)
                                }.onFailure {
                                    Toast.makeText(context, "No phone dialer app available", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Call Workshop", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Text("Workshop Address:", fontSize = 10.5.sp, color = glass.subtleText)
                    Text(
                        text = "Navsari Ring Road, In Front of Mannat Palace, Amravati, Maharashtra – 444601.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), thickness = 0.5.dp)
                    Text(
                        text = "AK Motors ERP v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Room DB v6 + Live 5-Device Cloud Sync",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(90.dp))
        }
        }
    }

    if (showPinSetupDialog) {
        SetupWorkshopPinDialog(
            hasExistingPin = hasPinConfigured,
            onDismiss = { showPinSetupDialog = false },
            onSavePin = { newPin ->
                viewModel.saveAppLockPin(newPin, enableLock = true)
                showPinSetupDialog = false
                Toast.makeText(context, "4-Digit Workshop PIN saved & App Lock enabled!", Toast.LENGTH_SHORT).show()
            }
        )
    }

    val restorePreview = pendingRestorePreview
    val restoreStagedFile = pendingRestoreStagedFile
    if (restorePreview != null && restoreStagedFile != null) {
        val backupDate = remember(restorePreview.createdAt) {
            displayDateFormat.format(Date(restorePreview.createdAt))
        }
        AlertDialog(
            onDismissRequest = {
                pendingRestorePreview = null
                pendingRestoreStagedFile = null
                runCatching { restoreStagedFile.delete() }
            },
            title = { Text("Confirm Complete Restore?", fontWeight = FontWeight.Black) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Backup: $backupDate • ${restorePreview.backupFormatType} (v${restorePreview.appVersion})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "• Vehicles: ${restorePreview.vehiclesCount} | Photos: ${restorePreview.vehiclePhotosCount}\n" +
                            "• KYC Docs (RC/Aadhaar/PAN/Ins): ${restorePreview.vehicleDocsCount}\n" +
                            "• Used Car Parts: ${restorePreview.usedCarPartsCount}\n" +
                            "• Estimates: ${restorePreview.estimatesCount} | Parts Req: ${restorePreview.requirementsCount}\n" +
                            "• OEM: ${restorePreview.oemPartsCount} | Stock: ${restorePreview.stockItemsCount} | POs: ${restorePreview.purchaseOrdersCount}\n" +
                            "• Total DB Records: ${restorePreview.totalRecords}\n" +
                            "• Bundled Media Files (Photos/PDFs): ${restorePreview.mediaFilesCount}",
                        fontSize = 12.sp
                    )
                    Text(
                        text = "This atomically restores all workshop records and embedded photos/documents onto this device.",
                        fontSize = 11.5.sp,
                        color = Color(0xFFDC2626),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestorePreview = null
                        pendingRestoreStagedFile = null
                        isBackupBusy = true
                        viewModel.restoreBackupFromFile(context, restoreStagedFile, deleteAfter = true) { res ->
                            isBackupBusy = false
                            if (res.isSuccess) {
                                val done = res.getOrThrow()
                                refreshCounts()
                                Toast.makeText(
                                    context,
                                    "Restored ${done.totalRecords} records + ${done.mediaFilesCount} photos/documents!",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    res.exceptionOrNull()?.localizedMessage ?: "Restore failed",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857))
                ) {
                    Text("Restore Now", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingRestorePreview = null
                        pendingRestoreStagedFile = null
                        runCatching { restoreStagedFile.delete() }
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showInviteStaffDialog) {
        InviteStaffMemberDialog(
            onDismiss = { showInviteStaffDialog = false },
            onInvite = { email, displayName, role ->
                showInviteStaffDialog = false
                viewModel.inviteTeamMember(email, displayName, role) { res ->
                    val msg = if (res.isSuccess) {
                        "Invited $email to AK Motors workspace!"
                    } else {
                        res.exceptionOrNull()?.localizedMessage ?: "Failed inviting team member"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("Disconnect Google Cloud Sync?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    text = "Real-time 5-device cloud sync will pause on this phone, while all local workshop records remain available in Local Mode.",
                    fontSize = 12.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        viewModel.signOut {
                            Toast.makeText(context, "Google Cloud Sync disconnected", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Disconnect", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showEditOperatorDialog) {
        EditOperatorProfileDialog(
            initialName = operatorProfile?.name.orEmpty(),
            initialMobile = operatorProfile?.mobile.orEmpty(),
            onDismiss = { showEditOperatorDialog = false },
            onSave = { newName, newMobile ->
                viewModel.saveOperatorProfile(newName, newMobile)
                    .onSuccess {
                        showEditOperatorDialog = false
                        Toast.makeText(context, "Operator profile updated!", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err ->
                        Toast.makeText(context, err.message ?: "Invalid profile details", Toast.LENGTH_SHORT).show()
                    }
            }
        )
    }

    pendingRemoveDevice?.let { device ->
        AlertDialog(
            onDismissRequest = { pendingRemoveDevice = null },
            title = { Text("Remove Phone from Sync?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    text = "Remove ${device.deviceName} (${device.email}) from AK Motors Cloud Sync?",
                    fontSize = 12.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRemoveDevice = null
                        viewModel.removeDevice(device.deviceId) { res ->
                            val msg = if (res.isSuccess) {
                                "Removed ${device.deviceName}"
                            } else {
                                res.exceptionOrNull()?.localizedMessage ?: "Failed removing device"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Remove", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveDevice = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun EditOperatorProfileDialog(
    initialName: String,
    initialMobile: String,
    onDismiss: () -> Unit,
    onSave: (name: String, mobile: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var mobile by remember(initialMobile) { mutableStateOf(GarageViewModel.normalizeMobileDigits(initialMobile)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Edit Operator Name & Mobile", fontWeight = FontWeight.Black, fontSize = 16.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Full Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_operator_name_input")
                )
                OutlinedTextField(
                    value = mobile,
                    onValueChange = { input ->
                        mobile = input.filter(Char::isDigit).take(10)
                        errorMsg = null
                    },
                    label = { Text("10-Digit Mobile Number *") },
                    prefix = { Text("+91 ", fontWeight = FontWeight.Bold) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_operator_mobile_input")
                )
                errorMsg?.let { msg ->
                    Text(msg, color = Color(0xFFDC2626), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val digits = GarageViewModel.normalizeMobileDigits(mobile)
                    when {
                        name.trim().length < 2 -> errorMsg = "Enter at least 2 characters for name"
                        !GarageViewModel.isValidMobileDigits(digits) -> errorMsg = "Enter a valid 10-digit mobile number"
                        else -> onSave(name.trim(), digits)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary)
            ) {
                Text("Save Profile", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SetupWorkshopPinDialog(
    hasExistingPin: Boolean,
    onDismiss: () -> Unit,
    onSavePin: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (hasExistingPin) "Change 4-Digit Workshop PIN" else "Set 4-Digit Workshop PIN",
                fontWeight = FontWeight.Black,
                fontSize = 16.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter a 4-digit numeric PIN to lock your AK Motors ERP.",
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        pin = input.filter(Char::isDigit).take(4)
                        errorMsg = null
                    },
                    label = { Text("Enter 4-Digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("setup_pin_input")
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { input ->
                        confirmPin = input.filter(Char::isDigit).take(4)
                        errorMsg = null
                    },
                    label = { Text("Confirm 4-Digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("setup_confirm_pin_input")
                )
                errorMsg?.let { msg ->
                    Text(msg, color = Color(0xFFDC2626), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        pin.length != 4 -> errorMsg = "PIN must be exactly 4 digits"
                        pin != confirmPin -> errorMsg = "PINs do not match"
                        else -> onSavePin(pin)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary)
            ) {
                Text("Save PIN", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ModuleNavRow(
    title: String,
    sub: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val glass = LocalGlassTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(glass.pillActiveBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(sub, fontSize = 11.sp, color = glass.subtleText)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = glass.subtleText, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun WorkspaceDeviceRow(
    device: WorkspaceDeviceUi,
    isOwner: Boolean,
    lastSeenText: String,
    onToggleAuthorize: () -> Unit,
    onRemove: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val statusColor = if (device.authorized) Color(0xFF047857) else Color(0xFFDC2626)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(0.6.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.PhoneAndroid,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = device.deviceName,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (device.isCurrentDevice) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "THIS PHONE",
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                    Text(
                        text = "${device.email} • v${device.appVersion.ifBlank { "7.0" }}",
                        fontSize = 10.5.sp,
                        color = glass.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (device.authorized) "Authorized • $lastSeenText" else "Access Revoked • $lastSeenText",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                }
            }
        }

        if (isOwner && !device.isCurrentDevice) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleAuthorize,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(34.dp)
                ) {
                    Text(
                        text = if (device.authorized) "Revoke Access" else "Authorize Phone",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (device.authorized) Color(0xFFDC2626) else Color(0xFF047857)
                    )
                }
                OutlinedButton(
                    onClick = onRemove,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text("Remove", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = glass.subtleText)
                }
            }
        }
    }
}

@Composable
private fun WorkspaceInviteRow(
    invite: WorkspaceInviteUi,
    onRemove: () -> Unit
) {
    val glass = LocalGlassTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = invite.displayName.ifBlank { invite.email },
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${invite.email} • ${invite.role}",
                fontSize = 10.5.sp,
                color = glass.subtleText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = Icons.Default.DeleteOutline,
                contentDescription = "Remove Invite",
                tint = Color(0xFFDC2626),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun InviteStaffMemberDialog(
    onDismiss: () -> Unit,
    onInvite: (email: String, displayName: String, role: String) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("STAFF") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Authorize Team Google Account", fontWeight = FontWeight.Black, fontSize = 16.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter the Gmail address signed into the staff mobile phone so it syncs live with AK Motors.",
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it; errorText = null },
                    label = { Text("Staff Gmail Address *") },
                    placeholder = { Text("mechanic@gmail.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("invite_staff_email_input")
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Staff / Phone Label") },
                    placeholder = { Text("e.g. Spare Parts Desk Phone 2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("invite_staff_name_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("STAFF", "ADMIN").forEach { option ->
                        FilterChip(
                            selected = role == option,
                            onClick = { role = option },
                            label = { Text(option, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                }
                errorText?.let { msg ->
                    Text(msg, color = Color(0xFFDC2626), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedEmail = email.trim().lowercase()
                    if (!trimmedEmail.contains("@") || !trimmedEmail.contains(".")) {
                        errorText = "Enter a valid Gmail address"
                    } else {
                        onInvite(trimmedEmail, displayName.trim().ifBlank { trimmedEmail }, role)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Authorize Gmail", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
