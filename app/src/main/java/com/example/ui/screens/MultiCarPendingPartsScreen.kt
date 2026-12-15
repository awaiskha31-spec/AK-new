package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.SplitPurchaseOrderModal
import com.example.ui.theme.*
import com.example.util.WhatsAppHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen

private data class MultiCarPendingVehicleRow(
    val vehicleId: String,
    val registrationNumber: String,
    val makeAndModel: String,
    val vorCount: Int,
    val urgentCount: Int,
    val pendingCount: Int,
    val pendingUnits: Int,
    val estimatedValue: Double,
    val previewParts: String,
    val requirements: List<VehiclePartRequirement>
)

private enum class MultiCarPresetMode {
    SUPPLIER_QUOTE,
    FULL_PROCUREMENT,
    VOR_RUSH
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiCarPendingPartsScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glass = LocalGlassTheme.current
    BackHandler { viewModel.navigateBack() }

    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()

    var excludeAlreadyOrdered by remember { mutableStateOf(false) }
    var groupByVehicle by remember { mutableStateOf(true) }
    var includeRates by remember { mutableStateOf(true) }
    var selectedSupplierFilter by remember { mutableStateOf("") }
    var searchCarQuery by remember { mutableStateOf("") }
    var reportNotes by remember { mutableStateOf("") }
    var showExportOptions by remember { mutableStateOf(true) }
    var expandedVehicleIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var splitPoRequirements by remember { mutableStateOf<List<VehiclePartRequirement>?>(null) }
    var splitPoExcludeOrdered by remember { mutableStateOf(false) }
    var splitPoSubtitle by remember { mutableStateOf("Auto-grouped by Supplier • VOR items first") }

    val supplierChoices = remember(requirements, excludeAlreadyOrdered) {
        val pendingBase = requirements.filter { req ->
            val unreceived = req.receivedQuantity < req.requiredQuantity
            val isPendingStatus = unreceived || req.status == "PENDING" || req.status == "ORDERED"
            if (!isPendingStatus) return@filter false
            !excludeAlreadyOrdered || (req.orderedQuantity == 0 && !req.status.equals("ORDERED", ignoreCase = true))
        }
        val counts = linkedMapOf<String, Int>()
        pendingBase.forEach { req ->
            val key = req.preferredSupplier.trim().ifBlank { "Unassigned" }
            counts[key] = (counts[key] ?: 0) + 1
        }
        counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.key != "Unassigned" }
                    .thenByDescending { it.value }
            )
            .map { it.key to it.value }
    }

    val vehicleRows = remember(vehicles, requirements, excludeAlreadyOrdered, selectedSupplierFilter) {
        val vehicleMap = vehicles.associateBy { it.id }
        val normalizedSupplier = selectedSupplierFilter.trim()
        val filteredReqs = requirements.filter { req ->
            val unreceived = req.receivedQuantity < req.requiredQuantity
            val isPendingStatus = unreceived || req.status == "PENDING" || req.status == "ORDERED"
            if (!isPendingStatus) return@filter false
            if (excludeAlreadyOrdered && (req.orderedQuantity > 0 || req.status.equals("ORDERED", ignoreCase = true))) {
                return@filter false
            }
            if (normalizedSupplier.isNotBlank()) {
                if (normalizedSupplier.equals("Unassigned", ignoreCase = true)) {
                    req.preferredSupplier.isBlank()
                } else {
                    req.preferredSupplier.trim().equals(normalizedSupplier, ignoreCase = true)
                }
            } else {
                true
            }
        }
        filteredReqs.groupBy { it.vehicleId }.map { (vId, reqs) ->
            val sortedReqs = PdfGenerator.sortRequirementsVorFirst(reqs)
            val v = vehicleMap[vId]
            val first = sortedReqs.first()
            MultiCarPendingVehicleRow(
                vehicleId = vId,
                registrationNumber = v?.registrationNumber ?: first.registrationNumber,
                makeAndModel = v?.let { "${it.make} ${it.model}".trim() } ?: first.makeAndModel,
                vorCount = sortedReqs.count { it.priority.equals("VOR", ignoreCase = true) },
                urgentCount = sortedReqs.count { it.priority.equals("Urgent", ignoreCase = true) },
                pendingCount = sortedReqs.size,
                pendingUnits = sortedReqs.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(1) },
                estimatedValue = sortedReqs.sumOf {
                    val qty = (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(1)
                    val rate = if (it.sellingPrice > 0) it.sellingPrice else it.purchasePrice
                    qty * rate
                },
                previewParts = sortedReqs.take(3).joinToString(", ") {
                    if (it.priority.equals("VOR", ignoreCase = true)) "[VOR] ${it.partName}" else it.partName
                },
                requirements = sortedReqs
            )
        }.sortedWith(
            compareByDescending<MultiCarPendingVehicleRow> { it.vorCount }
                .thenByDescending { it.urgentCount }
                .thenByDescending { it.pendingUnits }
                .thenBy { it.registrationNumber }
        )
    }

    var selectedVehicleIds by remember(vehicleRows) {
        mutableStateOf(
            vehicleRows.filter { it.vorCount > 0 }.map { it.vehicleId }.toSet()
                .ifEmpty { vehicleRows.map { it.vehicleId }.toSet() }
        )
    }

    val vorVehicleIds = remember(vehicleRows) {
        vehicleRows.filter { it.vorCount > 0 }.map { it.vehicleId }.toSet()
    }

    val activePreset = remember(groupByVehicle, includeRates, excludeAlreadyOrdered, selectedVehicleIds, vorVehicleIds) {
        when {
            !groupByVehicle && !includeRates && excludeAlreadyOrdered && vorVehicleIds.isNotEmpty() && selectedVehicleIds == vorVehicleIds ->
                MultiCarPresetMode.VOR_RUSH
            !groupByVehicle && !includeRates && excludeAlreadyOrdered ->
                MultiCarPresetMode.SUPPLIER_QUOTE
            groupByVehicle && includeRates && !excludeAlreadyOrdered ->
                MultiCarPresetMode.FULL_PROCUREMENT
            else -> null
        }
    }

    val visibleRows = remember(vehicleRows, searchCarQuery) {
        if (searchCarQuery.isBlank()) vehicleRows
        else vehicleRows.filter { row ->
            row.registrationNumber.contains(searchCarQuery, ignoreCase = true) ||
                row.makeAndModel.contains(searchCarQuery, ignoreCase = true) ||
                row.requirements.any {
                    it.partName.contains(searchCarQuery, ignoreCase = true) ||
                        it.oemNumber.contains(searchCarQuery, ignoreCase = true) ||
                        it.preferredSupplier.contains(searchCarQuery, ignoreCase = true)
                }
        }
    }

    val selectedRows = remember(vehicleRows, selectedVehicleIds) {
        vehicleRows.filter { it.vehicleId in selectedVehicleIds }
    }
    val selectedPartsTotal = selectedRows.sumOf { it.pendingCount }
    val selectedUnitsTotal = selectedRows.sumOf { it.pendingUnits }
    val selectedVorTotal = selectedRows.sumOf { it.vorCount }
    val selectedValueTotal = selectedRows.sumOf { it.estimatedValue }
    val matchedSupplierPhone = remember(selectedSupplierFilter, suppliers) {
        if (selectedSupplierFilter.isBlank() || selectedSupplierFilter.equals("Unassigned", ignoreCase = true)) null
        else suppliers.firstOrNull { it.name.trim().equals(selectedSupplierFilter.trim(), ignoreCase = true) }
            ?.let { it.whatsAppNumber.ifBlank { it.mobileNumber } }
            ?.takeIf { it.isNotBlank() }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Multi-Car Pending Parts",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${vehicleRows.size} cars pending • ${vorVehicleIds.size} with VOR • VOR items stay on top",
                            fontSize = 11.sp,
                            color = glass.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.PartsControl) },
                        modifier = Modifier.testTag("multi_car_open_parts_control_btn")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Parts Control Center", tint = AkPurplePrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = glass.highlightCardBg
                    ) {
                        Text(
                            text = buildString {
                                append("Selected: ${selectedRows.size} Cars • $selectedPartsTotal Parts ($selectedUnitsTotal qty)")
                                if (selectedVorTotal > 0) append(" • $selectedVorTotal VOR")
                                if (selectedSupplierFilter.isNotBlank()) append(" • $selectedSupplierFilter")
                                if (includeRates) append(" • ${PdfGenerator.formatInr(selectedValueTotal)}")
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = AkPurplePrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (selectedVehicleIds.isEmpty() || selectedPartsTotal == 0) {
                                    Toast.makeText(context, "Select at least 1 vehicle with pending parts", Toast.LENGTH_SHORT).show()
                                } else {
                                    val groups = PdfGenerator.buildMultiVehiclePendingGroups(
                                        vehicles = vehicles,
                                        allRequirements = requirements,
                                        selectedVehicleIds = selectedVehicleIds,
                                        excludeAlreadyOrdered = excludeAlreadyOrdered,
                                        supplierFilter = selectedSupplierFilter
                                    )
                                    if (groups.isEmpty()) {
                                        Toast.makeText(context, "No matching pending parts in selected cars", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val msg = WhatsAppHelper.buildMultiVehiclePendingPartsMessage(
                                            groups = groups,
                                            includeRates = includeRates,
                                            groupByVehicle = groupByVehicle,
                                            supplierFilter = selectedSupplierFilter,
                                            reportNotes = reportNotes.trim()
                                        )
                                        WhatsAppHelper.openWhatsAppMessage(context, matchedSupplierPhone, msg)
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("multi_car_pending_whatsapp_btn"),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF15803D))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (matchedSupplierPhone != null) "WA Direct" else "WhatsApp",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        Button(
                            onClick = {
                                if (selectedVehicleIds.isEmpty() || selectedPartsTotal == 0) {
                                    Toast.makeText(context, "Select at least 1 vehicle with pending parts", Toast.LENGTH_SHORT).show()
                                } else {
                                    val scopedReqs = requirements.filter { req ->
                                        req.vehicleId in selectedVehicleIds && (
                                            selectedSupplierFilter.isBlank() ||
                                                (selectedSupplierFilter.equals("Unassigned", ignoreCase = true) && req.preferredSupplier.isBlank()) ||
                                                req.preferredSupplier.trim().equals(selectedSupplierFilter.trim(), ignoreCase = true)
                                            )
                                    }
                                    splitPoExcludeOrdered = excludeAlreadyOrdered
                                    splitPoSubtitle = if (selectedSupplierFilter.isNotBlank()) {
                                        "${selectedVehicleIds.size} Car(s) • Filtered: $selectedSupplierFilter"
                                    } else {
                                        "${selectedVehicleIds.size} Selected Car(s) grouped by Supplier"
                                    }
                                    splitPoRequirements = scopedReqs
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("multi_car_split_po_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Split POs", fontSize = 11.5.sp, fontWeight = FontWeight.Black, maxLines = 1)
                        }

                        Button(
                            onClick = {
                                if (selectedVehicleIds.isEmpty() || selectedPartsTotal == 0) {
                                    Toast.makeText(context, "Select at least 1 vehicle with pending parts", Toast.LENGTH_SHORT).show()
                                } else {
                                    val snapshotIds = selectedVehicleIds.toSet()
                                    val supSnap = selectedSupplierFilter
                                    viewModel.generateMultiVehiclePendingPartsPdf(
                                        context = context,
                                        selectedVehicleIds = snapshotIds,
                                        groupByVehicle = groupByVehicle,
                                        includeRates = includeRates,
                                        excludeAlreadyOrdered = excludeAlreadyOrdered,
                                        reportNotes = reportNotes.trim(),
                                        supplierFilter = supSnap
                                    ) { file ->
                                        val titleSuffix = if (supSnap.isNotBlank()) " • $supSnap" else ""
                                        viewModel.navigateTo(
                                            Screen.PdfPreview(
                                                file = file,
                                                title = "Multi-Car Pending Parts (${snapshotIds.size} Cars)$titleSuffix"
                                            )
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("confirm_multi_car_pending_pdf_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PDF", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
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
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. 1-Tap Professional Mode Presets
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "1-TAP REPORT PRESETS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    color = AkPurplePrimary,
                                    letterSpacing = 0.6.sp
                                )
                                TextButton(
                                    onClick = { showExportOptions = !showExportOptions },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text(
                                        text = if (showExportOptions) "Hide Options" else "PDF Options",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Icon(
                                        imageVector = if (showExportOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "preset_full") {
                                    FilterChip(
                                        selected = activePreset == MultiCarPresetMode.FULL_PROCUREMENT,
                                        onClick = {
                                            groupByVehicle = true
                                            includeRates = true
                                            excludeAlreadyOrdered = false
                                        },
                                        label = { Text("Workshop Sheet", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                        leadingIcon = { Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                        modifier = Modifier.testTag("multi_pdf_preset_full_chip")
                                    )
                                }
                                item(key = "preset_quote") {
                                    FilterChip(
                                        selected = activePreset == MultiCarPresetMode.SUPPLIER_QUOTE,
                                        onClick = {
                                            groupByVehicle = false
                                            includeRates = false
                                            excludeAlreadyOrdered = true
                                        },
                                        label = { Text("Supplier Quote", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                        leadingIcon = { Icon(Icons.Default.RequestQuote, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                        modifier = Modifier.testTag("multi_pdf_preset_quote_chip")
                                    )
                                }
                                item(key = "preset_vor") {
                                    FilterChip(
                                        selected = activePreset == MultiCarPresetMode.VOR_RUSH,
                                        onClick = {
                                            groupByVehicle = false
                                            includeRates = false
                                            excludeAlreadyOrdered = true
                                            if (vorVehicleIds.isNotEmpty()) {
                                                selectedVehicleIds = vorVehicleIds
                                            } else {
                                                Toast.makeText(context, "No VOR vehicles in pending list", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        label = { Text("VOR Rush", fontSize = 11.sp, fontWeight = FontWeight.Black) },
                                        leadingIcon = { Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = Color(0xFFFEE2E2),
                                            labelColor = Color(0xFF991B1B),
                                            selectedContainerColor = Color(0xFF991B1B),
                                            selectedLabelColor = Color.White,
                                            selectedLeadingIconColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("multi_pdf_preset_vor_chip")
                                    )
                                }
                            }

                            if (showExportOptions) {
                                HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)

                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item(key = "opt_group_mode") {
                                        FilterChip(
                                            selected = !groupByVehicle,
                                            onClick = { groupByVehicle = !groupByVehicle },
                                            label = {
                                                Text(
                                                    text = if (groupByVehicle) "Group: By Car" else "List: VOR First",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (groupByVehicle) Icons.Default.DirectionsCar else Icons.Default.FormatListNumbered,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        )
                                    }
                                    item(key = "opt_include_rates") {
                                        FilterChip(
                                            selected = includeRates,
                                            onClick = { includeRates = !includeRates },
                                            label = {
                                                Text(
                                                    text = if (includeRates) "Rates: ON" else "Quote (No Rates)",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (includeRates) Icons.Default.CurrencyRupee else Icons.Default.MoneyOff,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        )
                                    }
                                    item(key = "opt_exclude_ordered") {
                                        FilterChip(
                                            selected = excludeAlreadyOrdered,
                                            onClick = { excludeAlreadyOrdered = !excludeAlreadyOrdered },
                                            label = {
                                                Text(
                                                    text = if (excludeAlreadyOrdered) "Unordered Only" else "All Pending",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = reportNotes,
                                    onValueChange = { reportNotes = it },
                                    placeholder = { Text("Note for Supplier / Store (e.g. Same day dispatch)...", fontSize = 11.5.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // 2. Quick Vehicle Select, Supplier Filter & Search
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedVehicleIds.size == vehicleRows.size && vehicleRows.isNotEmpty(),
                                onClick = { selectedVehicleIds = vehicleRows.map { it.vehicleId }.toSet() },
                                label = { Text("All (${vehicleRows.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.testTag("multi_pdf_select_all_chip")
                            )
                            val vorCountCars = vorVehicleIds.size
                            FilterChip(
                                selected = vorCountCars > 0 && selectedVehicleIds == vorVehicleIds,
                                onClick = {
                                    if (vorVehicleIds.isEmpty()) {
                                        Toast.makeText(context, "No VOR vehicles in pending list", Toast.LENGTH_SHORT).show()
                                    } else {
                                        selectedVehicleIds = vorVehicleIds
                                    }
                                },
                                label = { Text("VOR Only ($vorCountCars)", fontSize = 11.sp, fontWeight = FontWeight.Black) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color(0xFFFEE2E2),
                                    labelColor = Color(0xFF991B1B),
                                    selectedContainerColor = Color(0xFF991B1B),
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("multi_pdf_vor_only_chip")
                            )
                            FilterChip(
                                selected = false,
                                onClick = { selectedVehicleIds = emptySet() },
                                label = { Text("Clear", fontSize = 11.sp) }
                            )
                        }

                        if (supplierChoices.size > 1 || (supplierChoices.size == 1 && supplierChoices.first().first != "Unassigned")) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item {
                                    FilterChip(
                                        selected = selectedSupplierFilter.isBlank(),
                                        onClick = { selectedSupplierFilter = "" },
                                        label = { Text("All Suppliers", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                                    )
                                }
                                items(supplierChoices, key = { it.first }) { (supName, cnt) ->
                                    FilterChip(
                                        selected = selectedSupplierFilter.equals(supName, ignoreCase = true),
                                        onClick = {
                                            selectedSupplierFilter = if (selectedSupplierFilter.equals(supName, ignoreCase = true)) "" else supName
                                        },
                                        label = { Text("$supName ($cnt)", fontSize = 10.5.sp, maxLines = 1) }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = searchCarQuery,
                            onValueChange = { searchCarQuery = it },
                            placeholder = { Text("Search Reg No, Model, Part, OEM or Supplier...", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(18.dp)) },
                            trailingIcon = if (searchCarQuery.isNotBlank()) {
                                {
                                    IconButton(onClick = { searchCarQuery = "" }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 3. Vehicle Checklist Cards (Spacious & Expandable)
                if (visibleRows.isEmpty()) {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.DirectionsCar,
                                    contentDescription = null,
                                    tint = glass.subtleText,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = "No vehicles with matching pending parts",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Try clearing filters or pull down to refresh.",
                                    fontSize = 11.5.sp,
                                    color = glass.subtleText
                                )
                            }
                        }
                    }
                } else {
                    items(visibleRows, key = { it.vehicleId }) { row ->
                        val isSel = row.vehicleId in selectedVehicleIds
                        val isExpanded = row.vehicleId in expandedVehicleIds
                        GlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedVehicleIds = if (isSel) selectedVehicleIds - row.vehicleId else selectedVehicleIds + row.vehicleId
                                }
                                .testTag("multi_pdf_car_row_${row.vehicleId}"),
                            shape = RoundedCornerShape(12.dp),
                            backgroundColor = if (isSel) glass.highlightCardBg else glass.cardBackground,
                            borderColor = if (isSel) AkPurplePrimary else glass.cardBorder,
                            elevation = if (isSel) 3.dp else 1.dp
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSel,
                                        onCheckedChange = { checked ->
                                            selectedVehicleIds = if (checked) selectedVehicleIds + row.vehicleId else selectedVehicleIds - row.vehicleId
                                        },
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = row.registrationNumber,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 13.5.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (row.vorCount > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(Color(0xFF991B1B))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "${row.vorCount} VOR",
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                            if (row.urgentCount > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(Color(0xFFFEF3C7))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text(
                                                        text = "${row.urgentCount} URG",
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFFB45309)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = "${row.makeAndModel} • ${row.pendingCount} parts (${row.pendingUnits} qty)",
                                            fontSize = 11.5.sp,
                                            color = glass.subtleText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!isExpanded) {
                                            Text(
                                                text = row.previewParts,
                                                fontSize = 11.sp,
                                                color = AkPurplePrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        if (includeRates) {
                                            Text(
                                                text = PdfGenerator.formatInr(row.estimatedValue),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Black,
                                                color = StatusRedPending
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                expandedVehicleIds = if (isExpanded) {
                                                    expandedVehicleIds - row.vehicleId
                                                } else {
                                                    expandedVehicleIds + row.vehicleId
                                                }
                                            },
                                            modifier = Modifier.size(44.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = if (isExpanded) "Hide parts" else "Preview parts",
                                                modifier = Modifier.size(20.dp),
                                                tint = AkPurplePrimary
                                            )
                                        }
                                    }
                                }

                                if (isExpanded) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        color = glass.cardBorder
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        row.requirements.forEach { req ->
                                            val pendQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                                            val isVor = req.priority.equals("VOR", ignoreCase = true)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(
                                                        if (isVor) Color(0xFFFEE2E2).copy(alpha = 0.55f)
                                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (isVor) "[VOR] ${req.partName}" else req.partName,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (isVor) FontWeight.Black else FontWeight.SemiBold,
                                                        color = if (isVor) Color(0xFF991B1B) else MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = buildString {
                                                            append("OEM: ${req.oemNumber.ifBlank { "N/A" }}")
                                                            if (req.preferredSupplier.isNotBlank()) append(" • ${req.preferredSupplier}")
                                                        },
                                                        fontSize = 10.sp,
                                                        color = glass.subtleText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "x$pendQty • ${req.status.take(4)}",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isVor) Color(0xFF991B1B) else glass.subtleText
                                                )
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

    splitPoRequirements?.let { sourceReqs ->
        SplitPurchaseOrderModal(
            sourceRequirements = sourceReqs,
            viewModel = viewModel,
            initialExcludeOrdered = splitPoExcludeOrdered,
            subtitleLabel = splitPoSubtitle,
            onDismiss = { splitPoRequirements = null }
        )
    }
}
