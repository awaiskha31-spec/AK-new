package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
fun PendingPartsScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var searchQuery by remember { mutableStateOf("") }
    var selectedPriorityFilter by remember { mutableStateOf("All") }
    var selectedVehicleId by remember { mutableStateOf("ALL") }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showReceiveModal by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var orderPartModal by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var editingRequirement by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var deletingRequirement by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var splitPoRequirements by remember { mutableStateOf<List<VehiclePartRequirement>?>(null) }
    var showBarcodeReceiveModal by remember { mutableStateOf(false) }
    var barcodeInitialCode by remember { mutableStateOf("") }
    var barcodeAutoScan by remember { mutableStateOf(true) }

    val todayStr = remember {
        SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
    }

    val selectedVehicle = remember(vehicles, selectedVehicleId) {
        vehicles.find { it.id == selectedVehicleId }
    }

    val pendingRequirements = remember(requirements, selectedPriorityFilter, selectedVehicleId, searchQuery) {
        requirements.filter { req ->
            val isPending = req.receivedQuantity < req.requiredQuantity
            val matchesVehicle = selectedVehicleId == "ALL" || req.vehicleId == selectedVehicleId
            val matchesPriority = selectedPriorityFilter == "All" || req.priority.equals(selectedPriorityFilter, ignoreCase = true)
            val matchesSearch = searchQuery.isBlank() ||
                req.partName.contains(searchQuery, ignoreCase = true) ||
                req.oemNumber.contains(searchQuery, ignoreCase = true) ||
                req.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                req.makeAndModel.contains(searchQuery, ignoreCase = true) ||
                req.preferredSupplier.contains(searchQuery, ignoreCase = true)

            isPending && matchesVehicle && matchesPriority && matchesSearch
        }
    }

    val totalPendingUnits = remember(pendingRequirements) {
        pendingRequirements.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(0) }
    }

    fun exportPdf(mode: PdfGenerator.PartsPdfMode) {
        val label = when (mode) {
            PdfGenerator.PartsPdfMode.PENDING -> "Pending Parts"
            PdfGenerator.PartsPdfMode.RECEIVED -> "Received Parts"
            PdfGenerator.PartsPdfMode.ALL -> "Parts Checklist"
        }
        val regLabel = selectedVehicle?.registrationNumber ?: "ALL VEHICLES"
        val modelLabel = selectedVehicle?.let { "${it.make} ${it.model}" } ?: "Workshop Pending Hub"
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Pending Spare Parts",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "$totalPendingUnits units pending across ${pendingRequirements.size} items",
                        fontSize = 11.5.sp,
                        color = StatusRedPending,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(onClick = { viewModel.navigateTo(Screen.PartsControl) }) {
                    Icon(Icons.Default.Tune, contentDescription = "Open Control Center", tint = AkPurplePrimary)
                }
            }

            // Direct Pending & Received PDF Export Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { exportPdf(PdfGenerator.PartsPdfMode.PENDING) },
                    modifier = Modifier.weight(1f).testTag("pending_screen_pdf_pending"),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusRedPending.copy(alpha = 0.55f))
                ) {
                    Icon(Icons.Default.PendingActions, contentDescription = null, tint = StatusRedPending, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pending Parts PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = StatusRedPending, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { exportPdf(PdfGenerator.PartsPdfMode.RECEIVED) },
                    modifier = Modifier.weight(1f).testTag("pending_screen_pdf_received"),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusBlueReceived.copy(alpha = 0.55f))
                ) {
                    Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, tint = StatusBlueReceived, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Received Parts PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = StatusBlueReceived, maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = { viewModel.navigateTo(Screen.MultiCarPendingParts) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag("pending_screen_multi_car_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Multi-Car Pending Parts PDF & Split PO",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Multi-Select Toggle & 1-Tap WhatsApp Supplier Order Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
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
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (isSelectionMode) "Done (${selectedIds.size})" else "Select Multiple",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AkPurplePrimary,
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.testTag("pending_parts_select_toggle")
                )

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = {
                        barcodeInitialCode = ""
                        barcodeAutoScan = true
                        showBarcodeReceiveModal = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                    modifier = Modifier.height(34.dp).testTag("pending_parts_scan_receive_btn")
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Scan Receive", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        val sourceList = if (isSelectionMode && selectedIds.isNotEmpty()) {
                            pendingRequirements.filter { it.id in selectedIds }
                        } else {
                            pendingRequirements
                        }
                        if (sourceList.isEmpty()) {
                            Toast.makeText(context, "No pending parts to share", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val supplierName = sourceList.firstNotNullOfOrNull { it.preferredSupplier.ifBlank { null } }
                        val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(supplierName, sourceList)
                        WhatsAppHelper.openWhatsAppMessage(context, null, msg)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    modifier = Modifier.height(34.dp).testTag("pending_parts_whatsapp_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("WhatsApp Supplier", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (isSelectionMode) {
                Spacer(modifier = Modifier.height(6.dp))
                BulkPartsActionBar(
                    selectedCount = selectedIds.size,
                    totalVisibleCount = pendingRequirements.size,
                    onSelectAll = { selectedIds = pendingRequirements.map { it.id }.toSet() },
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
                        val selectedReqs = pendingRequirements.filter { it.id in selectedIds }
                        if (selectedReqs.isNotEmpty()) {
                            splitPoRequirements = selectedReqs
                            selectedIds = emptySet()
                            isSelectionMode = false
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Search with Barcode / QR Scanner
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search Part, OEM No, Vehicle Reg No...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BarcodeScanIconButton(
                            onCodeScanned = { scanned ->
                                barcodeInitialCode = scanned
                                barcodeAutoScan = false
                                showBarcodeReceiveModal = true
                            },
                            modifier = Modifier.testTag("pending_parts_barcode_btn")
                        )
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("pending_parts_search"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(4.dp))

            if (vehicles.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedVehicleId == "ALL",
                            onClick = { selectedVehicleId = "ALL" },
                            label = { Text("All Cars", fontSize = 11.sp) },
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
                            label = { Text(v.registrationNumber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AkOrangeAccent,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                listOf("All", "VOR", "Urgent", "High", "Normal").forEach { priority ->
                    val isSelected = selectedPriorityFilter == priority
                    item(key = "priority_$priority") {
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedPriorityFilter = priority },
                            label = { Text(priority, fontSize = 11.sp, fontWeight = if (priority == "VOR") FontWeight.Black else FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = when (priority) {
                                    "VOR" -> Color(0xFF991B1B)
                                    "Urgent" -> StatusRedPending
                                    else -> AkPurplePrimary
                                },
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (pendingRequirements.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusGreenInstalled, modifier = Modifier.size(56.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No Pending Parts!", fontWeight = FontWeight.Bold)
                        Text("All required parts have been physically received.", fontSize = 12.sp, color = glass.subtleText)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 90.dp)
                ) {
                    items(pendingRequirements, key = { it.id }) { req ->
                        val isChecked = req.id in selectedIds
                        val rem = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(0)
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
                                .testTag("pending_part_card_${req.id}"),
                            borderColor = when {
                                isChecked -> AkPurplePrimary
                                req.priority.equals("VOR", ignoreCase = true) -> Color(0xFF991B1B).copy(alpha = 0.7f)
                                req.priority.equals("Urgent", ignoreCase = true) -> StatusRedPending.copy(alpha = 0.55f)
                                else -> StatusRedPending.copy(alpha = 0.28f)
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
                                                modifier = Modifier.size(44.dp).padding(end = 4.dp)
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
                                        PriorityBadge(req.priority)
                                        PartStatusBadge(req.status)
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(StatusRedBg.copy(alpha = 0.65f))
                                        .padding(vertical = 6.dp, horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    PendingQtyMetric("Required", req.requiredQuantity.toString(), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                                    PendingQtyMetric("Ordered", req.orderedQuantity.toString(), StatusYellowOrdered, Modifier.weight(1f))
                                    PendingQtyMetric("Received", req.receivedQuantity.toString(), StatusBlueReceived, Modifier.weight(1f))
                                    PendingQtyMetric("PENDING", rem.toString(), StatusRedPending, Modifier.weight(1f))
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (req.status == "PENDING") {
                                        OutlinedButton(
                                            onClick = { orderPartModal = req },
                                            modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                                            shape = RoundedCornerShape(9.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, StatusYellowOrdered)
                                        ) {
                                            Text("Mark Ordered", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StatusYellowOrdered, maxLines = 1)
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
                                                newReceivingQuantity = rem.coerceAtLeast(1),
                                                purchasePrice = req.purchasePrice,
                                                partCondition = "Good",
                                                receivedBy = "AK Motors Staff",
                                                remarks = "Quick Receive"
                                            ) {
                                                Toast.makeText(context, "${req.partName} marked Received!", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                                        shape = RoundedCornerShape(9.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text("Mark Received", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { showReceiveModal = req },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(38.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, tint = AkOrangeAccent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Invoice Entry", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(
                                                    req.preferredSupplier.ifBlank { null },
                                                    listOf(req)
                                                )
                                                WhatsAppHelper.openWhatsAppMessage(context, null, msg)
                                            },
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp Part", tint = Color(0xFF16A34A), modifier = Modifier.size(19.dp))
                                        }

                                        IconButton(
                                            onClick = { editingRequirement = req },
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit Part", tint = AkPurplePrimary, modifier = Modifier.size(19.dp))
                                        }

                                        IconButton(
                                            onClick = { deletingRequirement = req },
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete Part", tint = Color(0xFFDC2626), modifier = Modifier.size(19.dp))
                                        }
                                    }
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

    orderPartModal?.let { req ->
        var supplierName by remember { mutableStateOf(req.preferredSupplier.ifEmpty { "Amravati Auto Spares" }) }
        var orderQty by remember { mutableStateOf(req.requiredQuantity.toString()) }

        Dialog(onDismissRequest = { orderPartModal = null }) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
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
                        Text("Save Status (ORDERED)", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        }
    }

    deletingRequirement?.let { req ->
        AlertDialog(
            onDismissRequest = { deletingRequirement = null },
            title = { Text("Delete Pending Part?", fontWeight = FontWeight.Black) },
            text = { Text("Remove ${req.partName} (${req.registrationNumber}) from Pending Spare Parts?") },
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
            initialExcludeOrdered = false,
            subtitleLabel = "${sourceReqs.size} Selected Pending Part(s) grouped by Supplier",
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
private fun PendingQtyMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Black, fontSize = 13.5.sp, color = color)
        Text(label, fontSize = 9.5.sp, color = LocalGlassTheme.current.subtleText)
    }
}
