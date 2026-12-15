package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.border
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.cloud.SyncStatusKind
import com.example.data.entity.InventoryStockItem
import com.example.data.entity.Vehicle
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.PartStatusBadge
import com.example.ui.components.PriorityBadge
import com.example.ui.components.VehicleStatusBadge
import com.example.ui.theme.*
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import java.util.Calendar

@Composable
fun DashboardScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val stats by viewModel.dashboardStats.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val lowStockItems by viewModel.lowStockItems.collectAsStateWithLifecycle()
    val deletedVehicles by viewModel.deletedVehicles.collectAsStateWithLifecycle()
    val deletedParts by viewModel.deletedParts.collectAsStateWithLifecycle()
    val cloudSyncStatus by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val operatorProfile by viewModel.operatorProfile.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val trashCount = deletedVehicles.size + deletedParts.size
    val glass = LocalGlassTheme.current

    val pendingCountByVehicle = remember(requirements) {
        requirements.groupBy { it.vehicleId }.mapValues { (_, list) ->
            list.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(0) }
        }
    }
    val underRepairVehicles = remember(vehicles) {
        vehicles.filter { it.repairStatus != "Delivered" }.take(4)
    }
    val pendingList = remember(requirements) {
        requirements.filter { it.status == "PENDING" || it.status == "ORDERED" }.take(4)
    }

    val greeting = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when (hour) {
            in 5..11 -> "Good Morning"
            in 12..16 -> "Good Afternoon"
            else -> "Good Evening"
        }
    }

    AkmPullToRefreshBox(
        viewModel = viewModel,
        modifier = modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
        // 1. Welcome Banner Card
        item {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_welcome_card"),
                shape = RoundedCornerShape(20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(glass.headerGradient)
                        .padding(18.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "$greeting, ${operatorProfile?.name ?: "AK MOTORS"}",
                                    color = Color.White,
                                    fontSize = 17.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (operatorProfile != null) {
                                        "+91 ${operatorProfile!!.mobile} • AK Motors Amravati"
                                    } else {
                                        "Navsari Ring Road, Amravati • 8788552484"
                                    },
                                    color = Color(0xFFDDD6FE),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Image(
                                painter = painterResource(id = com.example.R.drawable.ic_ak_motors_logo),
                                contentDescription = "AK Motors Amravati Emblem",
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text("Vehicle Investment", fontSize = 11.sp, color = Color(0xFFDDD6FE))
                                Text(
                                    text = PdfGenerator.formatInr(stats.totalVehicleInvestment),
                                    fontFamily = AkMonoFamily,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Delivered / Active", fontSize = 11.sp, color = Color(0xFFDDD6FE))
                                Text(
                                    text = "${stats.deliveredVehicles} / ${stats.totalVehicles}",
                                    fontFamily = AkMonoFamily,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFDE047)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        val syncBadgeText = when {
                            currentUser == null -> "LOCAL MODE ACTIVE • TAP TO CONNECT 5-DEVICE SYNC"
                            cloudSyncStatus.status == SyncStatusKind.LIVE_SYNCED -> "LIVE 5-DEVICE CLOUD • ${cloudSyncStatus.activeDevicesCount.coerceAtLeast(1)}/${cloudSyncStatus.maxDevices} Phones Synced"
                            cloudSyncStatus.status == SyncStatusKind.SYNCING || cloudSyncStatus.status == SyncStatusKind.CONNECTING -> "SYNCING WORKSHOP DATA ACROSS PHONES..."
                            cloudSyncStatus.status == SyncStatusKind.PENDING_APPROVAL -> "PENDING ADMIN APPROVAL • TAP TO REVIEW"
                            cloudSyncStatus.status == SyncStatusKind.DEVICE_REVOKED -> "DEVICE ACCESS REVOKED BY ADMIN"
                            cloudSyncStatus.status == SyncStatusKind.ERROR -> "SYNC ATTENTION NEEDED • TAP FOR STATUS"
                            else -> "OFFLINE CACHE ACTIVE • AUTO-SYNC READY"
                        }
                        val syncChipTint = when {
                            currentUser == null -> Color(0xFFE9D5FF)
                            cloudSyncStatus.status == SyncStatusKind.LIVE_SYNCED -> Color(0xFF86EFAC)
                            cloudSyncStatus.status == SyncStatusKind.SYNCING || cloudSyncStatus.status == SyncStatusKind.CONNECTING -> Color(0xFFFDE047)
                            cloudSyncStatus.status == SyncStatusKind.DEVICE_REVOKED || cloudSyncStatus.status == SyncStatusKind.ERROR -> Color(0xFFFCA5A5)
                            else -> Color(0xFFE9D5FF)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(0.6.dp, syncChipTint.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .clickable { viewModel.navigateTo(Screen.Settings) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("dashboard_cloud_sync_banner"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (currentUser == null) Icons.Default.PhoneAndroid else Icons.Default.CloudDone,
                                    contentDescription = "Cloud Sync Status",
                                    tint = syncChipTint,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = syncBadgeText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = syncChipTint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Manage 5-Device Sync",
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Primary KPI Grid Cards (Live database numbers)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "LIVE GARAGE KPI METRICS",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )

                // Row 1: Vehicle Lifecycle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiStatCard(
                        title = "Total Vehicles",
                        value = "${stats.totalVehicles}",
                        sub = "${stats.underRepairVehicles} in repair",
                        icon = Icons.Default.Garage,
                        color = AkPurplePrimary,
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.navigateTo(Screen.VehicleList) }
                    )
                    KpiStatCard(
                        title = "Under Repair",
                        value = "${stats.underRepairVehicles}",
                        sub = "Active workshop",
                        icon = Icons.Default.Build,
                        color = Color(0xFF2563EB),
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.navigateTo(Screen.VehicleList) }
                    )
                }

                // Row 2: Parts Control Center KPIs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiStatCard(
                        title = "Pending Parts",
                        value = "${stats.pendingParts}",
                        sub = "Need order / receipt",
                        icon = Icons.Default.PendingActions,
                        color = StatusRedPending,
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.navigateTo(Screen.PendingParts) }
                    )
                    KpiStatCard(
                        title = "Received Parts",
                        value = "${stats.receivedParts}",
                        sub = "${stats.installedParts} installed",
                        icon = Icons.Default.CheckCircle,
                        color = StatusGreenInstalled,
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.navigateTo(Screen.PartsControl) }
                    )
                }

                // Row 3: Estimates & Expenses
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    KpiStatCard(
                        title = "Total Estimates",
                        value = "${stats.totalEstimatesCount}",
                        sub = "Vehicle wise",
                        icon = Icons.Default.Calculate,
                        color = Color(0xFF7C3AED),
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.navigateTo(Screen.EstimatesList) }
                    )
                    KpiStatCard(
                        title = "Total Expenses",
                        value = PdfGenerator.formatInr(stats.monthlyExpenses),
                        sub = "Towing & materials",
                        icon = Icons.Default.AccountBalanceWallet,
                        color = AkOrangeAccent,
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.navigateTo(Screen.Expenses) }
                    )
                }
            }
        }

        // 3. Quick Action Buttons Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "FREQUENT OPERATIONS",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    item {
                        ActionPill(
                            label = "Add Vehicle",
                            icon = Icons.Default.AddCircleOutline,
                            color = MaterialTheme.colorScheme.primary,
                            onClick = { viewModel.navigateTo(Screen.AddEditVehicle()) }
                        )
                    }
                    item {
                        ActionPill(
                            label = "Create Estimate",
                            icon = Icons.Default.Calculate,
                            color = Color(0xFF0284C7),
                            onClick = { viewModel.navigateTo(Screen.EstimateBuilder()) }
                        )
                    }
                    item {
                        ActionPill(
                            label = "Pending Parts",
                            icon = Icons.Default.PendingActions,
                            color = StatusRedPending,
                            onClick = { viewModel.navigateTo(Screen.PendingParts) }
                        )
                    }
                    item {
                        ActionPill(
                            label = "Multi-Car PDF",
                            icon = Icons.Default.DirectionsCar,
                            color = Color(0xFF991B1B),
                            onClick = { viewModel.navigateTo(Screen.MultiCarPendingParts) }
                        )
                    }
                    item {
                        ActionPill(
                            label = "OEM Catalogue",
                            icon = Icons.Default.AutoAwesomeMotion,
                            color = MaterialTheme.colorScheme.secondary,
                            onClick = { viewModel.navigateTo(Screen.OemCatalogue) }
                        )
                    }
                    item {
                        ActionPill(
                            label = "In-Store Stock",
                            icon = Icons.Default.Inventory2,
                            color = Color(0xFF047857),
                            onClick = { viewModel.navigateTo(Screen.Inventory) }
                        )
                    }
                    item {
                        ActionPill(
                            label = "Create PO",
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            color = Color(0xFFD97706),
                            onClick = { viewModel.navigateTo(Screen.PurchaseOrders) }
                        )
                    }
                    item(key = "op_add_expense") {
                        ActionPill(
                            label = "Add Expense",
                            icon = Icons.Default.Paid,
                            color = Color(0xFFDC2626),
                            onClick = { viewModel.navigateTo(Screen.Expenses) }
                        )
                    }
                    item(key = "op_team_sync") {
                        ActionPill(
                            label = "Team & 5-Device",
                            icon = Icons.Default.Devices,
                            color = Color(0xFF0284C7),
                            onClick = { viewModel.navigateTo(Screen.Settings) }
                        )
                    }
                    item(key = "op_deleted") {
                        ActionPill(
                            label = if (trashCount > 0) "Deleted ($trashCount)" else "Recently Deleted",
                            icon = Icons.Default.RestoreFromTrash,
                            color = Color(0xFF64748B),
                            onClick = { viewModel.navigateTo(Screen.RecentlyDeleted) }
                        )
                    }
                }
            }
        }

        // 3B. Low-Stock Store Inventory Alerts (Feature #8)
        if (lowStockItems.isNotEmpty()) {
            item(key = "low_stock_alerts_section") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_low_stock_alerts"),
                    backgroundColor = glass.dangerCardBg,
                    borderColor = StatusRedPending.copy(alpha = 0.45f),
                    elevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = "Low Stock Alert",
                                    tint = StatusRedPending,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "LOW STORE STOCK ALERTS (${lowStockItems.size})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = StatusRedPending
                                )
                            }
                            Text(
                                text = "View Low Stock →",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable {
                                        viewModel.inventoryShowLowStockOnly.value = true
                                        viewModel.navigateTo(Screen.Inventory)
                                    }
                                    .testTag("dashboard_view_low_stock_btn")
                            )
                        }

                        lowStockItems.take(4).forEach { stockItem ->
                            key(stockItem.id) {
                                LowStockAlertRow(
                                    item = stockItem,
                                    onQuickRestock = {
                                        viewModel.updateInventoryStockQty(stockItem.id, stockItem.stockQuantity + 5)
                                        Toast.makeText(context, "Restocked ${stockItem.partName} (+5)", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Vehicles Under Repair / Urgent Section
        item(key = "active_vehicles_section") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "WORKSHOP ACTIVE VEHICLES",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "View All (${vehicles.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AkOrangeAccent,
                        modifier = Modifier.clickable { viewModel.navigateTo(Screen.VehicleList) }
                    )
                }

                if (underRepairVehicles.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No vehicles currently in repair. Tap + to add vehicle.",
                            modifier = Modifier.padding(16.dp),
                            color = glass.subtleText,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    underRepairVehicles.forEach { vehicle ->
                        key(vehicle.id) {
                            VehicleSummaryRowCard(
                                vehicle = vehicle,
                                pendingPartsCount = pendingCountByVehicle[vehicle.id] ?: 0,
                                onClick = { viewModel.navigateTo(Screen.VehicleDetail(vehicle.id)) }
                            )
                        }
                    }
                }
            }
        }

        // 5. Urgent Pending Spare Parts Quick List
        item(key = "pending_parts_section") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CRITICAL PENDING SPARE PARTS",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = StatusRedPending,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Control Center →",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AkPurplePrimary,
                        modifier = Modifier.clickable { viewModel.navigateTo(Screen.PartsControl) }
                    )
                }

                if (pendingList.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "All required spare parts are received and up to date!",
                            modifier = Modifier.padding(16.dp),
                            color = StatusGreenInstalled,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    pendingList.forEach { req ->
                        key(req.id) {
                            PendingPartQuickItem(
                                req = req,
                                onReceive = {
                                    viewModel.navigateTo(Screen.VehicleDetail(req.vehicleId, initialTab = 3))
                                }
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun KpiStatCard(
    title: String,
    value: String,
    sub: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val glass = LocalGlassTheme.current
    GlassCard(
        modifier = modifier.clickable(onClick = onClick),
        elevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 11.5.sp,
                    color = glass.subtleText,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value,
                fontFamily = AkMonoFamily,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sub,
                fontSize = 10.5.sp,
                color = glass.subtleText
            )
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    GlassCard(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        elevation = 2.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = color,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun VehicleSummaryRowCard(
    vehicle: Vehicle,
    pendingPartsCount: Int,
    onClick: () -> Unit
) {
    val glass = LocalGlassTheme.current
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        elevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val context = LocalContext.current
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (vehicle.mainPhotoUri.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(vehicle.mainPhotoUri)
                            .size(160)
                            .crossfade(true)
                            .build(),
                        contentDescription = "${vehicle.registrationNumber} Photo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = vehicle.registrationNumber,
                        fontFamily = AkMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    VehicleStatusBadge(vehicle.repairStatus)
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = listOf("${vehicle.make} ${vehicle.model}".trim(), vehicle.variant.trim())
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    fontSize = 12.sp,
                    color = glass.subtleText
                )
                if (pendingPartsCount > 0) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "⚠️ $pendingPartsCount spare parts pending",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = StatusRedPending
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = glass.subtleText
            )
        }
    }
}

@Composable
private fun PendingPartQuickItem(
    req: VehiclePartRequirement,
    onReceive: () -> Unit
) {
    val glass = LocalGlassTheme.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = req.registrationNumber,
                        fontFamily = AkMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = AkPurplePrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    PriorityBadge(req.priority)
                    Spacer(modifier = Modifier.width(6.dp))
                    PartStatusBadge(req.status)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = req.partName,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Text(
                    text = "OEM: ${req.oemNumber} • Req: ${req.requiredQuantity} | Rec: ${req.receivedQuantity}",
                    fontSize = 11.sp,
                    color = glass.subtleText,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))

            Button(
                onClick = onReceive,
                colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Process", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LowStockAlertRow(
    item: InventoryStockItem,
    onQuickRestock: () -> Unit
) {
    val glass = LocalGlassTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${item.companyMake} ${item.vehicleModel} • ${item.partName}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "OEM: ${item.oemPartNumber} • Rack: ${item.location.ifBlank { "Main" }} • Qty: ${item.stockQuantity} (Min ${item.minStockAlert})",
                fontSize = 10.5.sp,
                color = if (item.stockQuantity == 0) StatusRedPending else glass.subtleText,
                fontWeight = if (item.stockQuantity == 0) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onQuickRestock,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier
                .height(32.dp)
                .testTag("restock_btn_${item.id}")
        ) {
            Text("+5 Stock", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}
