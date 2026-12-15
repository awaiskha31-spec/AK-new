package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.entity.Supplier
import com.example.data.entity.Vehicle
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.BarcodeScanIconButton
import com.example.ui.components.BarcodeWorkflowModal
import com.example.ui.components.BulkPartsActionBar
import com.example.ui.components.GlassCard
import com.example.ui.components.PartStatusBadge
import com.example.ui.components.PriorityBadge
import com.example.ui.components.SplitPurchaseOrderModal
import com.example.ui.components.formatBulkPartsUpdateToast
import com.example.ui.components.formatPartInstallToast
import com.example.ui.theme.*
import com.example.util.BarcodeScanMode
import com.example.util.WhatsAppHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PartsControlScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var selectedTab by remember { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedVehicleId by remember { mutableStateOf("ALL") }
    var vorOnlyFilter by remember { mutableStateOf(false) }
    var urgentOnlyFilter by remember { mutableStateOf(false) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    var showReceiveModal by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var orderPartModal by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var editingRequirement by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var deletingRequirement by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var showQuickAddPartDialog by remember { mutableStateOf(false) }
    var splitPoRequirements by remember { mutableStateOf<List<VehiclePartRequirement>?>(null) }
    var splitPoExcludeOrdered by remember { mutableStateOf(false) }
    var splitPoSubtitle by remember { mutableStateOf("Auto-grouped by Supplier • VOR items first") }
    var showBarcodeReceiveModal by remember { mutableStateOf(false) }
    var barcodeInitialCode by remember { mutableStateOf("") }
    var barcodeAutoScan by remember { mutableStateOf(true) }

    val todayStr = remember {
        SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
    }

    val selectedVehicle = remember(vehicles, selectedVehicleId) {
        vehicles.find { it.id == selectedVehicleId }
    }

    val vehicleScopedRequirements = remember(requirements, selectedVehicleId) {
        if (selectedVehicleId == "ALL") requirements
        else requirements.filter { it.vehicleId == selectedVehicleId }
    }

    val totalRequirements = vehicleScopedRequirements.size
    val totalRequiredQty = remember(vehicleScopedRequirements) { vehicleScopedRequirements.sumOf { it.requiredQuantity } }
    val totalOrderedQty = remember(vehicleScopedRequirements) { vehicleScopedRequirements.sumOf { it.orderedQuantity } }
    val totalReceivedQty = remember(vehicleScopedRequirements) { vehicleScopedRequirements.sumOf { it.receivedQuantity } }
    val totalInstalledQty = remember(vehicleScopedRequirements) { vehicleScopedRequirements.sumOf { it.installedQuantity } }
    val totalPendingQty = remember(vehicleScopedRequirements) {
        vehicleScopedRequirements.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(0) }
    }
    val affectedVehiclesCount = remember(vehicleScopedRequirements) {
        vehicleScopedRequirements.map { it.vehicleId }.distinct().size
    }

    val tabCounts = remember(vehicleScopedRequirements) {
        listOf(
            vehicleScopedRequirements.size,
            vehicleScopedRequirements.count { it.status == "PENDING" || it.receivedQuantity < it.requiredQuantity },
            vehicleScopedRequirements.count { it.status == "ORDERED" },
            vehicleScopedRequirements.count { it.status == "RECEIVED" || (it.receivedQuantity > it.installedQuantity && it.receivedQuantity > 0) },
            vehicleScopedRequirements.count { it.status == "INSTALLED" },
            vehicleScopedRequirements.count { it.status == "RETURNED" || it.returnedQuantity > 0 }
        )
    }

    val tabTitles = remember(tabCounts) {
        listOf(
            "All (${tabCounts[0]})",
            "Pending (${tabCounts[1]})",
            "Ordered (${tabCounts[2]})",
            "Received (${tabCounts[3]})",
            "Installed (${tabCounts[4]})",
            "Returned (${tabCounts[5]})"
        )
    }

    val filteredRequirements = remember(vehicleScopedRequirements, selectedTab, searchQuery, vorOnlyFilter, urgentOnlyFilter) {
        vehicleScopedRequirements.filter { req ->
            val matchesSearch = searchQuery.isBlank() ||
                req.partName.contains(searchQuery, ignoreCase = true) ||
                req.oemNumber.contains(searchQuery, ignoreCase = true) ||
                req.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                req.makeAndModel.contains(searchQuery, ignoreCase = true) ||
                req.preferredSupplier.contains(searchQuery, ignoreCase = true)

            val matchesUrgent = when {
                vorOnlyFilter && urgentOnlyFilter ->
                    req.priority.equals("VOR", ignoreCase = true) || req.priority.equals("Urgent", ignoreCase = true)
                vorOnlyFilter -> req.priority.equals("VOR", ignoreCase = true)
                urgentOnlyFilter -> req.priority.equals("Urgent", ignoreCase = true)
                else -> true
            }

            val matchesTab = when (selectedTab) {
                0 -> true
                1 -> req.status == "PENDING" || req.receivedQuantity < req.requiredQuantity
                2 -> req.status == "ORDERED"
                3 -> req.status == "RECEIVED" || (req.receivedQuantity > req.installedQuantity && req.receivedQuantity > 0)
                4 -> req.status == "INSTALLED"
                5 -> req.status == "RETURNED" || req.returnedQuantity > 0
                else -> true
            }

            matchesSearch && matchesUrgent && matchesTab
        }
    }

    fun exportControlPdf(mode: PdfGenerator.PartsPdfMode) {
        val label = when (mode) {
            PdfGenerator.PartsPdfMode.PENDING -> "Pending Parts"
            PdfGenerator.PartsPdfMode.RECEIVED -> "Received Parts"
            PdfGenerator.PartsPdfMode.ALL -> "Parts Control"
        }
        val regLabel = selectedVehicle?.registrationNumber ?: "ALL VEHICLES"
        val modelLabel = selectedVehicle?.let { "${it.make} ${it.model}" } ?: "Workshop Control Center"
        viewModel.generateVehiclePartsStatusPdf(
            context = context,
            vehicleId = selectedVehicle?.id,
            registrationNumber = regLabel,
            makeAndModel = modelLabel,
            mode = mode,
            customerName = selectedVehicle?.sellerName.orEmpty()
        ) { file ->
            viewModel.navigateTo(Screen.PdfPreview(file, "$label - $regLabel"))
        }
    }

    val pendingVehiclesCount = remember(requirements) {
        requirements.filter { it.receivedQuantity < it.requiredQuantity || it.status == "PENDING" || it.status == "ORDERED" }
            .map { it.vehicleId }
            .distinct()
            .size
    }
    val pendingVorVehiclesCount = remember(requirements) {
        requirements.filter {
            (it.receivedQuantity < it.requiredQuantity || it.status == "PENDING" || it.status == "ORDERED") &&
                it.priority.equals("VOR", ignoreCase = true)
        }.map { it.vehicleId }.distinct().size
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        AkmPullToRefreshBox(
            viewModel = viewModel,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PARTS CONTROL CENTER",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1
                        )
                        Text(
                            text = "$totalRequirements parts • $totalRequiredQty qty • $affectedVehiclesCount cars",
                            fontSize = 11.sp,
                            color = glass.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { viewModel.navigateTo(Screen.RecentlyDeleted) },
                            modifier = Modifier.size(34.dp).testTag("parts_control_trash_btn")
                        ) {
                            Icon(Icons.Default.RestoreFromTrash, contentDescription = "Recently Deleted", tint = AkPurplePrimary, modifier = Modifier.size(20.dp))
                        }
                        Button(
                            onClick = { showQuickAddPartDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp).testTag("parts_control_add_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Add Part", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Direct Pending / Received / Full PDF Export Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { exportControlPdf(PdfGenerator.PartsPdfMode.PENDING) },
                        modifier = Modifier.weight(1f).testTag("control_pdf_pending"),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, StatusRedPending.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.PendingActions, contentDescription = null, tint = StatusRedPending, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Pending PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusRedPending, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { exportControlPdf(PdfGenerator.PartsPdfMode.RECEIVED) },
                        modifier = Modifier.weight(1f).testTag("control_pdf_received"),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, StatusBlueReceived.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, tint = StatusBlueReceived, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Received PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusBlueReceived, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { exportControlPdf(PdfGenerator.PartsPdfMode.ALL) },
                        modifier = Modifier.weight(1f).testTag("control_pdf_all"),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Full PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary, maxLines = 1)
                    }
                }
            }

            // Dedicated Multi-Car Pending Parts Screen Launcher
            item {
                Button(
                    onClick = { viewModel.navigateTo(Screen.MultiCarPendingParts) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("control_multi_car_pending_pdf_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = buildString {
                            append("Multi-Car Pending Parts ($pendingVehiclesCount Cars)")
                            if (pendingVorVehiclesCount > 0) append(" • $pendingVorVehiclesCount VOR")
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }

            // 4 Color-Coded KPI Cards (Tap any card to jump to stage tab)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ControlKpiCard(
                            title = "PENDING PARTS",
                            qty = totalPendingQty,
                            color = StatusRedPending,
                            bgColor = StatusRedBg,
                            isActive = selectedTab == 1,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 1 }
                        )
                        ControlKpiCard(
                            title = "ORDERED PARTS",
                            qty = totalOrderedQty,
                            color = StatusYellowOrdered,
                            bgColor = StatusYellowBg,
                            isActive = selectedTab == 2,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 2 }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ControlKpiCard(
                            title = "RECEIVED PARTS",
                            qty = totalReceivedQty,
                            color = StatusBlueReceived,
                            bgColor = StatusBlueBg,
                            isActive = selectedTab == 3,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 3 }
                        )
                        ControlKpiCard(
                            title = "INSTALLED PARTS",
                            qty = totalInstalledQty,
                            color = StatusGreenInstalled,
                            bgColor = StatusGreenBg,
                            isActive = selectedTab == 4,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedTab = 4 }
                        )
                    }
                }
            }

            // VOR + Urgent + Multi-Select + WhatsApp Strip
            item {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilterChip(
                            selected = vorOnlyFilter,
                            onClick = { vorOnlyFilter = !vorOnlyFilter },
                            label = { Text("VOR", fontSize = 11.sp, fontWeight = FontWeight.Black) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF991B1B),
                                selectedLabelColor = Color.White
                            ),
                            modifier = Modifier.testTag("parts_control_vor_filter")
                        )
                    }

                    item {
                        FilterChip(
                            selected = urgentOnlyFilter,
                            onClick = { urgentOnlyFilter = !urgentOnlyFilter },
                            leadingIcon = { Icon(Icons.Default.PriorityHigh, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = { Text("Urgent", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StatusRedPending,
                                selectedLabelColor = Color.White
                            ),
                            modifier = Modifier.testTag("parts_control_urgent_filter")
                        )
                    }

                    item {
                        FilterChip(
                            selected = isSelectionMode,
                            onClick = {
                                isSelectionMode = !isSelectionMode
                                if (!isSelectionMode) selectedIds = emptySet()
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isSelectionMode) Icons.Default.CheckBox else Icons.Default.Checklist,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = if (isSelectionMode) "Done (${selectedIds.size})" else "Select",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AkPurplePrimary,
                                selectedLabelColor = Color.White
                            ),
                            modifier = Modifier.testTag("parts_control_select_toggle")
                        )
                    }

                    item {
                        Button(
                            onClick = {
                                barcodeInitialCode = ""
                                barcodeAutoScan = true
                                showBarcodeReceiveModal = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp).testTag("parts_control_scan_receive_btn")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Scan Receive", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                val sourceList = if (isSelectionMode && selectedIds.isNotEmpty()) {
                                    filteredRequirements.filter { it.id in selectedIds }
                                } else {
                                    filteredRequirements
                                }
                                if (sourceList.isEmpty()) {
                                    Toast.makeText(context, "No parts in current list to share", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                val supplierName = sourceList.firstNotNullOfOrNull { it.preferredSupplier.ifBlank { null } }
                                val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(supplierName, sourceList)
                                WhatsAppHelper.openWhatsAppMessage(context, null, msg)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)),
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp).testTag("parts_control_whatsapp_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("WhatsApp", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (isSelectionMode) {
                item(key = "parts_control_bulk_bar") {
                    BulkPartsActionBar(
                        selectedCount = selectedIds.size,
                        totalVisibleCount = filteredRequirements.size,
                        onSelectAll = { selectedIds = filteredRequirements.map { it.id }.toSet() },
                        onClearSelection = { selectedIds = emptySet() },
                        onBulkStatusUpdate = { status, supplier ->
                            viewModel.bulkUpdateRequirementsStatus(selectedIds.toList(), status, supplier) { outcome ->
                                Toast.makeText(context, formatBulkPartsUpdateToast(outcome), Toast.LENGTH_LONG).show()
                                selectedIds = emptySet()
                                isSelectionMode = false
                            }
                        },
                        onBulkDelete = {
                            viewModel.bulkDeleteRequirements(selectedIds.toList()) { deletedCount ->
                                Toast.makeText(context, "$deletedCount part(s) moved to Recently Deleted", Toast.LENGTH_SHORT).show()
                                selectedIds = emptySet()
                                isSelectionMode = false
                            }
                        },
                        onSplitPos = {
                            val selectedReqs = filteredRequirements.filter { it.id in selectedIds }
                            if (selectedReqs.isEmpty()) {
                                Toast.makeText(context, "Select parts first", Toast.LENGTH_SHORT).show()
                            } else {
                                splitPoExcludeOrdered = false
                                splitPoSubtitle = "${selectedReqs.size} Selected Part(s) grouped by Supplier"
                                splitPoRequirements = selectedReqs
                                selectedIds = emptySet()
                                isSelectionMode = false
                            }
                        }
                    )
                }
            }

            // Vehicle Filter Chips
            if (vehicles.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedVehicleId == "ALL",
                                onClick = { selectedVehicleId = "ALL" },
                                label = { Text("All Cars (${vehicles.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AkPurplePrimary,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                        items(vehicles, key = { it.id }) { v ->
                            FilterChip(
                                selected = selectedVehicleId == v.id,
                                onClick = { selectedVehicleId = v.id },
                                label = { Text(v.registrationNumber, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AkOrangeAccent,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }
                }
            }

            // Search Bar with Barcode Scanner
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search Part, OEM No, Reg No, Supplier...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BarcodeScanIconButton(
                                onCodeScanned = { scanned ->
                                    barcodeInitialCode = scanned
                                    barcodeAutoScan = false
                                    showBarcodeReceiveModal = true
                                },
                                modifier = Modifier.testTag("parts_control_barcode_btn")
                            )
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("parts_control_search"),
                    shape = RoundedCornerShape(11.dp),
                    singleLine = true
                )
            }

            // Status Tabs
            item {
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    edgePadding = 0.dp,
                    divider = {}
                ) {
                    tabTitles.forEachIndexed { i, title ->
                        Tab(
                            selected = selectedTab == i,
                            onClick = { selectedTab = i },
                            text = {
                                Text(
                                    text = title,
                                    fontSize = 12.sp,
                                    fontWeight = if (selectedTab == i) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selectedTab == i) MaterialTheme.colorScheme.primary else glass.subtleText
                                )
                            }
                        )
                    }
                }
            }

            // Simple Classic Requirement Cards
            if (filteredRequirements.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("No parts found in this category", color = glass.subtleText)
                        }
                    }
                }
            } else {
                items(filteredRequirements, key = { it.id }) { req ->
                    val isChecked = req.id in selectedIds
                    val pendQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(0)
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (isSelectionMode) {
                                        selectedIds = if (isChecked) selectedIds - req.id else selectedIds + req.id
                                    } else {
                                        viewModel.navigateTo(Screen.VehicleDetail(req.vehicleId, initialTab = 3))
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    isSelectionMode = true
                                    selectedIds = selectedIds + req.id
                                }
                            )
                            .testTag("control_part_card_${req.id}"),
                        borderColor = when {
                            isChecked -> AkPurplePrimary
                            pendQty > 0 -> StatusRedPending.copy(alpha = 0.35f)
                            else -> null
                        },
                        backgroundColor = if (isChecked) glass.highlightCardBg else glass.cardBackground
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    if (isSelectionMode) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = {
                                                selectedIds = if (isChecked) selectedIds - req.id else selectedIds + req.id
                                            },
                                            modifier = Modifier.size(24.dp).padding(end = 6.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "${req.registrationNumber} • ${req.makeAndModel}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Black,
                                            color = AkPurplePrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = req.partName,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "OEM: ${req.oemNumber.ifBlank { "N/A" }} • ${req.preferredSupplier.ifBlank { "Supplier TBD" }}",
                                            fontSize = 11.sp,
                                            color = glass.subtleText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    PartStatusBadge(req.status)
                                    PriorityBadge(req.priority)
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    .padding(vertical = 6.dp, horizontal = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ControlCardQtyMetric("Required", req.requiredQuantity.toString(), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                                ControlCardQtyMetric("Ordered", req.orderedQuantity.toString(), StatusYellowOrdered, Modifier.weight(1f))
                                ControlCardQtyMetric("Received", req.receivedQuantity.toString(), StatusBlueReceived, Modifier.weight(1f))
                                if (pendQty > 0) {
                                    ControlCardQtyMetric("Pending", pendQty.toString(), StatusRedPending, Modifier.weight(1f))
                                } else {
                                    ControlCardQtyMetric("Installed", req.installedQuantity.toString(), StatusGreenInstalled, Modifier.weight(1f))
                                }
                            }

                            // Simple Direct Action Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (req.receivedQuantity < req.requiredQuantity) {
                                    if (req.status == "PENDING") {
                                        OutlinedButton(
                                            onClick = { orderPartModal = req },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, StatusYellowOrdered)
                                        ) {
                                            Text("Mark Ordered", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusYellowOrdered, maxLines = 1)
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            viewModel.receiveParts(
                                                requirementId = req.id,
                                                vehicleId = req.vehicleId,
                                                registrationNumber = req.registrationNumber,
                                                partName = req.partName,
                                                oemNumber = req.oemNumber,
                                                supplier = req.preferredSupplier.ifBlank { "Workshop Store" },
                                                invoiceNumber = "",
                                                invoiceDate = todayStr,
                                                actualReceivedDate = todayStr,
                                                newReceivingQuantity = pendQty.coerceAtLeast(1),
                                                purchasePrice = req.purchasePrice,
                                                partCondition = "Good",
                                                receivedBy = "AK Motors Staff",
                                                remarks = "Quick Receive"
                                            ) {
                                                Toast.makeText(context, "${req.partName} marked Received!", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                                    ) {
                                        Text("Mark Received", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    IconButton(
                                        onClick = { showReceiveModal = req },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = "Receive with Invoice", tint = AkOrangeAccent, modifier = Modifier.size(18.dp))
                                    }
                                } else if (req.receivedQuantity > req.installedQuantity) {
                                    val installQty = (req.requiredQuantity - req.installedQuantity).coerceAtLeast(1)
                                    Button(
                                        onClick = {
                                            viewModel.markPartInstalled(req.id, installQty) { outcome ->
                                                Toast.makeText(context, formatPartInstallToast(outcome), Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Text("Mark Installed ($installQty)", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.bulkUpdateRequirementsStatus(listOf(req.id), "PENDING") {
                                                Toast.makeText(context, "${req.partName} reopened to Pending", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Text("Reopen Pending", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusRedPending, maxLines = 1)
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(
                                            req.preferredSupplier.ifBlank { null },
                                            listOf(req)
                                        )
                                        WhatsAppHelper.openWhatsAppMessage(context, null, msg)
                                    },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp Part", tint = Color(0xFF16A34A), modifier = Modifier.size(18.dp))
                                }

                                IconButton(
                                    onClick = { editingRequirement = req },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Part", tint = AkPurplePrimary, modifier = Modifier.size(18.dp))
                                }

                                IconButton(
                                    onClick = { deletingRequirement = req },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Part", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    showReceiveModal?.let { req ->
        ReceivePartsModal(
            requirement = req,
            viewModel = viewModel,
            onDismiss = { showReceiveModal = null }
        )
    }

    orderPartModal?.let { req ->
        var supplierName by remember { mutableStateOf(req.preferredSupplier.ifEmpty { "Amravati Auto Spares" }) }
        var orderQty by remember { mutableStateOf(req.requiredQuantity.toString()) }

        Dialog(onDismissRequest = { orderPartModal = null }) {
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("MARK PART AS ORDERED", fontWeight = FontWeight.Black, fontSize = 14.sp, color = StatusYellowOrdered)
                    Text("${req.partName} (${req.oemNumber})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)

                    OutlinedTextField(
                        value = orderQty,
                        onValueChange = { orderQty = it.filter(Char::isDigit) },
                        label = { Text("Ordered Quantity") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = supplierName,
                        onValueChange = { supplierName = it },
                        label = { Text("Supplier Name") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val q = (orderQty.toIntOrNull() ?: req.requiredQuantity).coerceAtLeast(1)
                            viewModel.markPartOrdered(req.id, q, supplierName.trim())
                            Toast.makeText(context, "Part marked as Ordered!", Toast.LENGTH_SHORT).show()
                            orderPartModal = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusYellowOrdered),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Confirm Ordered", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        }
    }

    if (showQuickAddPartDialog) {
        val targetVehicle = selectedVehicle ?: vehicles.firstOrNull()
        if (targetVehicle != null) {
            AddVehiclePartRequirementModal(
                vehicle = targetVehicle,
                estimateNumber = "CONTROL",
                viewModel = viewModel,
                onDismiss = { showQuickAddPartDialog = false }
            )
        } else {
            showQuickAddPartDialog = false
            Toast.makeText(context, "Please add a vehicle first", Toast.LENGTH_SHORT).show()
        }
    }

    editingRequirement?.let { req ->
        com.example.ui.components.EditRequirementDialog(
            requirement = req,
            onDismiss = { editingRequirement = null },
            onSave = { updated ->
                viewModel.updateRequirement(updated) { outcome ->
                    if (outcome != null) {
                        Toast.makeText(context, formatPartInstallToast(outcome), Toast.LENGTH_LONG).show()
                    }
                }
                editingRequirement = null
            },
            onDelete = {
                viewModel.deleteRequirement(it)
                editingRequirement = null
            }
        )
    }

    deletingRequirement?.let { req ->
        AlertDialog(
            onDismissRequest = { deletingRequirement = null },
            title = { Text("Delete Part Requirement?", fontWeight = FontWeight.Black) },
            text = { Text("Remove ${req.partName} (${req.registrationNumber}) from Parts Control?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteRequirement(req)
                        Toast.makeText(context, "${req.partName} deleted", Toast.LENGTH_SHORT).show()
                        deletingRequirement = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingRequirement = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    splitPoRequirements?.let { sourceReqs ->
        SplitPurchaseOrderModal(
            sourceRequirements = sourceReqs,
            viewModel = viewModel,
            initialExcludeOrdered = splitPoExcludeOrdered,
            subtitleLabel = splitPoSubtitle,
            onDismiss = { splitPoRequirements = null }
        )
    }

    if (showBarcodeReceiveModal) {
        BarcodeWorkflowModal(
            mode = BarcodeScanMode.RECEIVE,
            viewModel = viewModel,
            initialCode = barcodeInitialCode,
            autoTriggerLiveScan = barcodeAutoScan,
            onApplySearchFilter = { scanned -> searchQuery = scanned },
            onDismiss = { showBarcodeReceiveModal = false }
        )
    }
}

@Composable
private fun ControlKpiCard(
    title: String,
    qty: Int,
    color: Color,
    bgColor: Color,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = modifier.clickable(onClick = onClick),
        backgroundColor = if (isActive) bgColor else bgColor.copy(alpha = 0.55f),
        borderColor = if (isActive) color else color.copy(alpha = 0.25f),
        elevation = if (isActive) 4.dp else 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = qty.toString(),
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                color = color
            )
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ControlCardQtyMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Black, fontSize = 13.5.sp, color = color)
        Text(label, fontSize = 9.5.sp, color = LocalGlassTheme.current.subtleText)
    }
}
