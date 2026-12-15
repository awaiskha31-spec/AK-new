package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.cloud.CloudSyncStatus
import com.example.cloud.SyncStatusKind
import com.example.data.entity.VehiclePartRequirement

enum class AppNavTab(val label: String, val activeIcon: ImageVector, val inactiveIcon: ImageVector) {
    HOME("Home", Icons.Filled.Home, Icons.Outlined.Home),
    VEHICLES("Vehicles", Icons.Filled.DirectionsCar, Icons.Outlined.DirectionsCar),
    PENDING_PARTS("Pending", Icons.Filled.PendingActions, Icons.Outlined.PendingActions),
    ESTIMATES("Estimates", Icons.Filled.Calculate, Icons.Outlined.Calculate),
    MORE("More", Icons.Filled.GridView, Icons.Outlined.GridView)
}

@Composable
fun AkmTopAppBar(
    currentTheme: AppThemeMode,
    cloudSyncStatus: CloudSyncStatus = CloudSyncStatus(),
    onThemeChange: (AppThemeMode) -> Unit,
    onSearchClick: () -> Unit,
    onHelpClick: () -> Unit = {},
    onSyncBadgeClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showThemeMenu by remember { mutableStateOf(false) }
    val glass = LocalGlassTheme.current

    val (syncDotColor, syncBgColor, syncLabel) = when (cloudSyncStatus.status) {
        SyncStatusKind.LIVE_SYNCED -> Triple(
            Color(0xFF16A34A),
            Color(0xFF16A34A).copy(alpha = 0.13f),
            "Live (${cloudSyncStatus.activeDevicesCount.coerceAtLeast(1)})"
        )
        SyncStatusKind.SYNCING, SyncStatusKind.CONNECTING -> Triple(
            Color(0xFFD97706),
            Color(0xFFD97706).copy(alpha = 0.13f),
            "Syncing"
        )
        SyncStatusKind.PENDING_APPROVAL -> Triple(
            Color(0xFFEA580C),
            Color(0xFFEA580C).copy(alpha = 0.14f),
            "Pending"
        )
        SyncStatusKind.DEVICE_REVOKED, SyncStatusKind.ERROR -> Triple(
            Color(0xFFDC2626),
            Color(0xFFDC2626).copy(alpha = 0.13f),
            if (cloudSyncStatus.status == SyncStatusKind.DEVICE_REVOKED) "Revoked" else "Sync Err"
        )
        SyncStatusKind.OFFLINE_OR_IDLE -> Triple(
            glass.subtleText,
            glass.pillActiveBg,
            "Offline"
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Color.Transparent
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_ak_motors_logo),
                        contentDescription = "AK Motors Amravati Emblem",
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "AK MOTORS",
                                fontFamily = AkSansFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.5.sp,
                                color = MaterialTheme.colorScheme.onBackground,
                                letterSpacing = 0.2.sp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.secondary)
                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                            ) {
                                Text(
                                    text = "AMRAVATI",
                                    color = MaterialTheme.colorScheme.onSecondary,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.4.sp
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(syncBgColor)
                                    .border(0.6.dp, syncDotColor.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                                    .clickable(onClick = onSyncBadgeClick)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                    .testTag("top_bar_sync_badge"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(syncDotColor)
                                )
                                Text(
                                    text = syncLabel,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = syncDotColor
                                )
                            }
                            Text(
                                text = "5-Device ERP",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = glass.subtleText
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onHelpClick,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(glass.pillActiveBg)
                            .testTag("global_help_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "Help Center",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onSearchClick,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(glass.pillActiveBg)
                            .testTag("global_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showThemeMenu = true },
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(glass.pillActiveBg)
                                .testTag("theme_selector_button")
                        ) {
                            Icon(
                                imageVector = when (currentTheme) {
                                    AppThemeMode.LIGHT_GLASS -> Icons.Default.AutoAwesome
                                    AppThemeMode.DARK_GLASS -> Icons.Default.DarkMode
                                    AppThemeMode.CLEAN_WHITE -> Icons.Default.LightMode
                                    AppThemeMode.EMERALD_EXECUTIVE -> Icons.Default.Eco
                                    AppThemeMode.MIDNIGHT_CARBON -> Icons.Default.WorkspacePremium
                                },
                                contentDescription = "Change Theme",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showThemeMenu,
                            onDismissRequest = { showThemeMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Premium Light Glass (Default)") },
                                onClick = {
                                    onThemeChange(AppThemeMode.LIGHT_GLASS)
                                    showThemeMenu = false
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = AkPurplePrimary)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Dark Glass Theme") },
                                onClick = {
                                    onThemeChange(AppThemeMode.DARK_GLASS)
                                    showThemeMenu = false
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.DarkMode, contentDescription = null, tint = Color(0xFFA78BFA))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Clean White Theme") },
                                onClick = {
                                    onThemeChange(AppThemeMode.CLEAN_WHITE)
                                    showThemeMenu = false
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.LightMode, contentDescription = null, tint = AkOrangeAccent)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Emerald Workshop Theme") },
                                onClick = {
                                    onThemeChange(AppThemeMode.EMERALD_EXECUTIVE)
                                    showThemeMenu = false
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Eco, contentDescription = null, tint = Color(0xFF047857))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Midnight Carbon Gold") },
                                onClick = {
                                    onThemeChange(AppThemeMode.MIDNIGHT_CARBON)
                                    showThemeMenu = false
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = Color(0xFFF59E0B))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AkmBottomNavBar(
    selectedTab: AppNavTab,
    onTabSelected: (AppNavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassTheme.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        color = glass.cardBackground,
        shadowElevation = 10.dp,
        border = androidx.compose.foundation.BorderStroke(0.6.dp, glass.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppNavTab.values().forEach { tab ->
                val isSelected = selectedTab == tab
                Column(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onTabSelected(tab) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("nav_${tab.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) glass.pillActiveBg else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) tab.activeIcon else tab.inactiveIcon,
                            contentDescription = tab.label,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else glass.subtleText,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontFamily = AkSansFamily,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else glass.subtleText
                    )
                }
            }
        }
    }
}

@Composable
fun QuickActionsFab(
    onAddVehicle: () -> Unit,
    onCreateEstimate: () -> Unit,
    onReceiveParts: () -> Unit,
    onAddOemPart: () -> Unit,
    onAddExpense: () -> Unit,
    onCreatePo: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                QuickActionItem(
                    label = "Add Vehicle",
                    icon = Icons.Default.DirectionsCar,
                    bgColor = MaterialTheme.colorScheme.primary,
                    onClick = { expanded = false; onAddVehicle() }
                )
                QuickActionItem(
                    label = "Create Estimate",
                    icon = Icons.Default.Calculate,
                    bgColor = Color(0xFF0284C7),
                    onClick = { expanded = false; onCreateEstimate() }
                )
                QuickActionItem(
                    label = "Receive Parts",
                    icon = Icons.Default.Inventory,
                    bgColor = StatusGreenInstalled,
                    onClick = { expanded = false; onReceiveParts() }
                )
                QuickActionItem(
                    label = "Add OEM Part",
                    icon = Icons.Default.Build,
                    bgColor = MaterialTheme.colorScheme.secondary,
                    onClick = { expanded = false; onAddOemPart() }
                )
                QuickActionItem(
                    label = "Create PO",
                    icon = Icons.AutoMirrored.Filled.ReceiptLong,
                    bgColor = Color(0xFFD97706),
                    onClick = { expanded = false; onCreatePo() }
                )
                QuickActionItem(
                    label = "Add Expense",
                    icon = Icons.Default.Paid,
                    bgColor = Color(0xFFDC2626),
                    onClick = { expanded = false; onAddExpense() }
                )
            }
        }

        FloatingActionButton(
            onClick = { expanded = !expanded },
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
            shape = CircleShape,
            modifier = Modifier
                .size(56.dp)
                .testTag("floating_quick_action_fab")
        ) {
            Icon(
                imageVector = if (expanded) Icons.Default.Close else Icons.Default.Add,
                contentDescription = "Quick Actions",
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun QuickActionItem(
    label: String,
    icon: ImageVector,
    bgColor: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 3.dp,
            modifier = Modifier.padding(end = 8.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// Automatic RTO Indian Vehicle Registration Lookup Helper (Requirement 4)
object RtoLookupHelper {
    data class LookupResult(
        val state: String,
        val rtoDivision: String,
        val isRecognized: Boolean
    )

    fun lookup(regNo: String): LookupResult {
        val clean = regNo.uppercase().replace(" ", "").replace("-", "")
        if (clean.length < 4) {
            return LookupResult("Maharashtra", "Amravati MH-27", false)
        }
        val prefix = clean.take(4)
        return when (prefix) {
            "MH27" -> LookupResult("Maharashtra", "Amravati RTO (MH-27)", true)
            "MH29" -> LookupResult("Maharashtra", "Yavatmal RTO (MH-29)", true)
            "MH30" -> LookupResult("Maharashtra", "Akola RTO (MH-30)", true)
            "MH31" -> LookupResult("Maharashtra", "Nagpur RTO (MH-31)", true)
            "MH12" -> LookupResult("Maharashtra", "Pune RTO (MH-12)", true)
            "MH14" -> LookupResult("Maharashtra", "Pimpri-Chinchwad RTO (MH-14)", true)
            "MH01", "MH02", "MH03", "MH47" -> LookupResult("Maharashtra", "Mumbai RTO", true)
            "MH04" -> LookupResult("Maharashtra", "Thane RTO", true)
            "MH20" -> LookupResult("Maharashtra", "Chhatrapati Sambhajinagar (MH-20)", true)
            "MH15" -> LookupResult("Maharashtra", "Nashik RTO (MH-15)", true)
            "MP09" -> LookupResult("Madhya Pradesh", "Indore RTO (MP-09)", true)
            "MP04" -> LookupResult("Madhya Pradesh", "Bhopal RTO (MP-04)", true)
            "GJ01" -> LookupResult("Gujarat", "Ahmedabad RTO (GJ-01)", true)
            "DL01" -> LookupResult("Delhi", "Delhi RTO (DL-01)", true)
            else -> {
                val statePrefix = clean.take(2)
                val stateName = when (statePrefix) {
                    "MH" -> "Maharashtra"
                    "MP" -> "Madhya Pradesh"
                    "GJ" -> "Gujarat"
                    "KA" -> "Karnataka"
                    "DL" -> "Delhi"
                    "HR" -> "Haryana"
                    "RJ" -> "Rajasthan"
                    "UP" -> "Uttar Pradesh"
                    else -> "India"
                }
                LookupResult(stateName, "State Series ($prefix)", true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRequirementDialog(
    requirement: VehiclePartRequirement,
    onDismiss: () -> Unit,
    onSave: (VehiclePartRequirement) -> Unit,
    onDelete: (VehiclePartRequirement) -> Unit
) {
    var partName by remember { mutableStateOf(requirement.partName) }
    var oemNumber by remember { mutableStateOf(requirement.oemNumber) }
    var requiredQty by remember { mutableStateOf(requirement.requiredQuantity.toString()) }
    var priority by remember { mutableStateOf(requirement.priority) }
    var status by remember { mutableStateOf(requirement.status) }
    var supplier by remember { mutableStateOf(requirement.preferredSupplier) }
    var notes by remember { mutableStateOf(requirement.notes) }

    val priorities = listOf("VOR", "Urgent", "High", "Normal")
    val statuses = listOf("PENDING", "ORDERED", "RECEIVED", "INSTALLED", "RETURNED")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Edit Part Requirement", fontWeight = FontWeight.Black, fontSize = 16.sp)
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = partName,
                    onValueChange = { partName = it },
                    label = { Text("Part Name *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )

                OutlinedTextField(
                    value = oemNumber,
                    onValueChange = { oemNumber = it },
                    label = { Text("OEM Part Number") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = requiredQty,
                        onValueChange = { requiredQty = it },
                        label = { Text("Required Qty *") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    OutlinedTextField(
                        value = supplier,
                        onValueChange = { supplier = it },
                        label = { Text("Supplier") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                }

                Text("Priority:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    priorities.forEach { prio ->
                        FilterChip(
                            selected = priority == prio,
                            onClick = { priority = prio },
                            label = {
                                Text(
                                    text = prio,
                                    fontSize = 11.sp,
                                    fontWeight = if (prio == "VOR") FontWeight.Black else FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            },
                            colors = if (prio == "VOR") {
                                FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF991B1B),
                                    selectedLabelColor = Color.White
                                )
                            } else {
                                FilterChipDefaults.filterChipColors()
                            }
                        )
                    }
                }

                Text("Lifecycle Status:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    statuses.take(3).forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st, fontSize = 10.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    statuses.drop(3).forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st, fontSize = 10.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes / Fitting Remarks") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = requiredQty.toIntOrNull() ?: 1
                    if (partName.isNotBlank() && qty > 0) {
                        onSave(
                            requirement.copy(
                                partName = partName.trim(),
                                oemNumber = oemNumber.trim(),
                                requiredQuantity = qty,
                                priority = priority,
                                status = status,
                                preferredSupplier = supplier.trim(),
                                notes = notes.trim()
                            )
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = { onDelete(requirement) },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFDC2626))
                ) {
                    Text("Delete")
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

