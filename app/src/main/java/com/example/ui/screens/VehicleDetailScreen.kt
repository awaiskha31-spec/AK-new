package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.entity.*
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.BarcodeScanIconButton
import com.example.ui.components.BulkPartsActionBar
import com.example.ui.components.GlassCard
import com.example.ui.components.PartStatusBadge
import com.example.ui.components.PriorityBadge
import com.example.ui.components.VehicleStatusBadge
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.components.formatBulkPartsUpdateToast
import com.example.ui.components.formatPartInstallToast
import com.example.ui.theme.*
import com.example.util.PartsDocumentHelper
import com.example.util.WhatsAppHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VehicleDetailScreen(
    viewModel: GarageViewModel,
    vehicleId: String,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    BackHandler { viewModel.navigateBack() }

    val vehicleFlow = remember(vehicleId) { viewModel.getVehicleById(vehicleId) }
    val vehicle by vehicleFlow.collectAsStateWithLifecycle(initialValue = null)

    val photosFlow = remember(vehicleId) { viewModel.getPhotosForVehicle(vehicleId) }
    val photos by photosFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val requirementsFlow = remember(vehicleId) { viewModel.getRequirementsForVehicle(vehicleId) }
    val requirements by requirementsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val estimatesFlow = remember(vehicleId) { viewModel.getEstimatesForVehicle(vehicleId) }
    val estimates by estimatesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val expensesFlow = remember(vehicleId) { viewModel.getExpensesForVehicle(vehicleId) }
    val expenses by expensesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val paymentsFlow = remember(vehicleId) { viewModel.getPaymentsForVehicle(vehicleId) }
    val payments by paymentsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val receivingLogsFlow = remember(vehicleId) { viewModel.getReceivingLogsForVehicle(vehicleId) }
    val receivingLogs by receivingLogsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val documentsFlow = remember(vehicleId) { viewModel.getDocumentsForVehicle(vehicleId) }
    val documents by documentsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val usedPartsFlow = remember(vehicleId) { viewModel.getUsedPartsForVehicle(vehicleId) }
    val usedParts by usedPartsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val estimateItemsFlow = remember(vehicleId) { viewModel.getEstimateItemsForVehicle(vehicleId) }
    val vehicleEstimateItems by estimateItemsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val glass = LocalGlassTheme.current
    var selectedTab by remember(vehicleId, initialTab) { mutableStateOf(initialTab) }

    // Dialog states
    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var showAddPaymentDialog by remember { mutableStateOf(false) }
    var showAddPartDialog by remember { mutableStateOf(false) }
    var showGatePassDialog by remember { mutableStateOf(false) }
    var showVehicleBillDialog by remember { mutableStateOf(false) }
    var showReceiveDialog by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var showDeleteVehicleConfirm by remember { mutableStateOf(false) }
    var editingRequirement by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var deletingRequirement by remember { mutableStateOf<VehiclePartRequirement?>(null) }
    var estimateToDelete by remember { mutableStateOf<Estimate?>(null) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var fullScreenPhoto by remember { mutableStateOf<VehiclePhoto?>(null) }
    var zoomedExpenseReceipt by remember { mutableStateOf<Expense?>(null) }

    // Vehicle Documents Vault states
    var selectedDocCategoryFilter by remember { mutableStateOf("All") }
    var showDocumentModal by remember { mutableStateOf(false) }
    var editingDocument by remember { mutableStateOf<VehicleDocument?>(null) }
    var initialDocModalCategory by remember { mutableStateOf<String?>(null) }
    var previewDocument by remember { mutableStateOf<VehicleDocument?>(null) }
    var confirmingDeleteDocument by remember { mutableStateOf<VehicleDocument?>(null) }

    // Used Car Parts Tracker states
    var selectedUsedPartStatusFilter by remember { mutableStateOf("All") }
    var showUsedPartModal by remember { mutableStateOf(false) }
    var editingUsedPart by remember { mutableStateOf<UsedCarPart?>(null) }
    var confirmingDeleteUsedPart by remember { mutableStateOf<UsedCarPart?>(null) }
    var zoomedUsedPartPhoto by remember { mutableStateOf<UsedCarPart?>(null) }

    // Photo repair stage state (Before / During / After comparison)
    var selectedPhotoStageFilter by remember { mutableStateOf("All") }
    var pendingUploadStageCategory by remember { mutableStateOf("Damage Photos") }

    // Hoisted Checklist & Control Center search/filter/selection state
    var checklistSearchQuery by remember { mutableStateOf("") }
    var checklistStatusFilter by remember { mutableStateOf("All") }
    var isChecklistSelectMode by remember { mutableStateOf(false) }
    var selectedChecklistIds by remember { mutableStateOf(setOf<Long>()) }
    var controlSearchQuery by remember { mutableStateOf("") }
    var isControlSelectMode by remember { mutableStateOf(false) }
    var selectedControlIds by remember { mutableStateOf(setOf<Long>()) }

    val scope = rememberCoroutineScope()

    // Photo picker (Camera via FileProvider + Gallery Photo Picker + durable internal copy)
    val photoSourcePicker = rememberImageSourcePicker(
        title = "Upload Vehicle Photo"
    ) { pickedUri ->
        val targetCategory = pendingUploadStageCategory
        scope.launch {
            val persistedUri = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, pickedUri, "vehicle_photos", "veh")
            } ?: pickedUri.toString()
            viewModel.addVehiclePhoto(
                vehicleId = vehicleId,
                uri = persistedUri,
                category = targetCategory,
                caption = "$targetCategory photo uploaded"
            )
            Toast.makeText(context, "$targetCategory photo saved!", Toast.LENGTH_SHORT).show()
        }
    }

    // Dedicated Vehicle DP picker (Camera + Gallery)
    val dpSourcePicker = rememberImageSourcePicker(
        title = "Set Vehicle Display Photo"
    ) { pickedUri ->
        scope.launch {
            val persistedUri = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, pickedUri, "vehicle_dps", "dp")
            } ?: pickedUri.toString()
            viewModel.setVehicleMainPhoto(vehicleId, persistedUri)
            Toast.makeText(context, "Vehicle DP updated!", Toast.LENGTH_SHORT).show()
        }
    }

    if (vehicle == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AkPurplePrimary)
        }
        return
    }

    val currentVehicle = vehicle!!

    // Calculate parts metrics
    val totalReq = requirements.sumOf { it.requiredQuantity }
    val totalOrdered = requirements.sumOf { it.orderedQuantity }
    val totalReceived = requirements.sumOf { it.receivedQuantity }
    val totalInstalled = requirements.sumOf { it.installedQuantity }
    val totalReturned = requirements.sumOf { it.returnedQuantity }
    val totalPending = (totalReq - totalReceived).coerceAtLeast(0)

    val totalExpensesAmount = expenses.sumOf { it.amount }
    val totalPaymentsAmount = payments.sumOf { it.amount }
    val totalUsedPartsAmount = usedParts.sumOf { it.agreedPrice }
    val totalInvestment = currentVehicle.purchaseAmount + totalExpensesAmount

    val estimateBundles = remember(estimates, vehicleEstimateItems) {
        val grouped = vehicleEstimateItems.groupBy { it.estimateId }
        estimates.map { est ->
            PdfGenerator.VehicleBillEstimateBundle(
                estimate = est,
                items = grouped[est.id].orEmpty()
            )
        }
    }
    val defaultBillEstimateIds = remember(estimates) {
        val nonDraft = estimates.filter { !it.estimateStatus.equals("Draft", ignoreCase = true) }.map { it.id }.toSet()
        if (nonDraft.isNotEmpty()) nonDraft
        else estimates.firstOrNull()?.id?.let { setOf(it) } ?: emptySet()
    }
    val defaultBillEstimateTotal = estimateBundles
        .filter { it.estimate.id in defaultBillEstimateIds }
        .sumOf { it.estimateTotal }
    val defaultCombinedBillTotal = defaultBillEstimateTotal + totalExpensesAmount + totalUsedPartsAmount

    val filteredChecklist = remember(requirements, checklistSearchQuery, checklistStatusFilter) {
        requirements.filter { req ->
            val matchesSearch = checklistSearchQuery.isBlank() ||
                req.partName.contains(checklistSearchQuery, ignoreCase = true) ||
                req.oemNumber.contains(checklistSearchQuery, ignoreCase = true) ||
                req.preferredSupplier.contains(checklistSearchQuery, ignoreCase = true)
            val matchesStatus = when (checklistStatusFilter) {
                "VOR" -> req.priority.equals("VOR", ignoreCase = true)
                "Pending" -> req.receivedQuantity < req.requiredQuantity
                "Ordered" -> req.status == "ORDERED"
                "Received" -> req.receivedQuantity > 0
                "Installed" -> req.status == "INSTALLED"
                else -> true
            }
            matchesSearch && matchesStatus
        }
    }

    val filteredControl = remember(requirements, controlSearchQuery) {
        requirements.filter { req ->
            controlSearchQuery.isBlank() ||
                req.partName.contains(controlSearchQuery, ignoreCase = true) ||
                req.oemNumber.contains(controlSearchQuery, ignoreCase = true) ||
                req.preferredSupplier.contains(controlSearchQuery, ignoreCase = true)
        }
    }

    val tabs = listOf(
        "Overview",
        "Photos (${photos.size})",
        "Estimates (${estimates.size})",
        "Parts Checklist (${requirements.size})",
        "Control Center",
        "Expenses (${expenses.size})",
        "Payments (${payments.size})",
        "Receiving Logs (${receivingLogs.size})",
        "Documents (${documents.size})",
        "Used Parts (${usedParts.size})"
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { viewModel.navigateBack() },
                    modifier = Modifier.clip(CircleShape).background(glass.pillActiveBg)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.primary)
                }

                Text(
                    text = currentVehicle.registrationNumber,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = { showGatePassDialog = true },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(glass.pillActiveBg)
                            .testTag("vehicle_detail_gate_pass_btn")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Delivery Gate Pass", tint = Color(0xFF047857))
                    }
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.AddEditVehicle(currentVehicle.id)) },
                        modifier = Modifier.clip(CircleShape).background(glass.pillActiveBg)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Vehicle", tint = AkPurplePrimary)
                    }
                    IconButton(
                        onClick = {
                            viewModel.generateVehicleReportPdf(context, currentVehicle) { file ->
                                viewModel.navigateTo(Screen.PdfPreview(file, "Vehicle Dossier - ${currentVehicle.registrationNumber}"))
                            }
                        },
                        modifier = Modifier.clip(CircleShape).background(glass.pillActiveBg)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF Dossier", tint = AkOrangeAccent)
                    }
                    IconButton(
                        onClick = { showDeleteVehicleConfirm = true },
                        modifier = Modifier.clip(CircleShape).background(glass.pillActiveBg)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Vehicle", tint = Color(0xFFDC2626))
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
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Profile Card
            item {
                GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 4.dp) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Main DP Photo or Fallback (Tappable to change DP)
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AkPurplePastel)
                                    .clickable {
                                        dpSourcePicker.launchChooser()
                                    }
                                    .testTag("vehicle_detail_dp_picker"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (currentVehicle.mainPhotoUri.isNotEmpty()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(currentVehicle.mainPhotoUri)
                                            .size(240)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = "Vehicle DP",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.DirectionsCar,
                                        contentDescription = null,
                                        tint = AkPurplePrimary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(3.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(AkPurplePrimary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.CameraAlt,
                                        contentDescription = "Change DP",
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = currentVehicle.registrationNumber,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    VehicleStatusBadge(currentVehicle.repairStatus)
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = listOf(currentVehicle.make, currentVehicle.model, currentVehicle.variant)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" "),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "ID: ${currentVehicle.id} • ${currentVehicle.fuelType} • ${currentVehicle.vehicleCondition}",
                                    fontSize = 11.sp,
                                    color = glass.subtleText
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)
                        Spacer(modifier = Modifier.height(10.dp))

                        // Commercials Summary
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Purchase Amount", fontSize = 10.5.sp, color = glass.subtleText)
                                Text(
                                    text = PdfGenerator.formatInr(currentVehicle.purchaseAmount),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Column {
                                Text("Total Investment", fontSize = 10.5.sp, color = glass.subtleText)
                                Text(
                                    text = PdfGenerator.formatInr(totalInvestment),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AkOrangeAccent
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Pending Parts", fontSize = 10.5.sp, color = glass.subtleText)
                                Text(
                                    text = "$totalPending / $totalReq",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (totalPending > 0) StatusRedPending else StatusGreenInstalled
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Visual Parts Progress Bar (Requirement 17)
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Parts Installation Progress", fontSize = 10.sp, color = glass.subtleText)
                                Text(
                                    text = if (totalReq > 0) "${(totalInstalled * 100) / totalReq}% Installed" else "0%",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusGreenInstalled
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val progress = if (totalReq > 0) (totalInstalled.toFloat() / totalReq).coerceIn(0f, 1f) else 0f
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = StatusGreenInstalled,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }
            }

            // Quick Actions Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { viewModel.navigateTo(Screen.EstimateBuilder(vehicleId = currentVehicle.id)) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Calculate, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Estimate", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }

                    Button(
                        onClick = {
                            photoSourcePicker.launchChooser()
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Photo", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }

                    Button(
                        onClick = { showAddExpenseDialog = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Paid, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Expense", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }

                    Button(
                        onClick = {
                            val isReady = currentVehicle.repairStatus.equals("Ready for Delivery", ignoreCase = true) ||
                                currentVehicle.repairStatus.equals("Repair Completed", ignoreCase = true)
                            val reqFallbackParts = requirements.sumOf {
                                val unit = if (it.sellingPrice > 0) it.sellingPrice else it.purchasePrice
                                unit * it.requiredQuantity
                            }
                            val fallbackWorkshop = estimates.firstOrNull()?.let {
                                it.labourCharges + it.dentingCharges + it.paintingCharges +
                                    it.mechanicalCharges + it.otherCharges - it.discount
                            } ?: 0.0
                            val effectiveBillTotal = when {
                                defaultCombinedBillTotal > 0.0 -> defaultCombinedBillTotal
                                estimates.isNotEmpty() || expenses.isNotEmpty() || usedParts.isNotEmpty() ->
                                    (reqFallbackParts + fallbackWorkshop + totalExpensesAmount + totalUsedPartsAmount).coerceAtLeast(0.0)
                                else -> 0.0
                            }
                            val pendingBal = (effectiveBillTotal - totalPaymentsAmount).coerceAtLeast(0.0)
                            val msg = WhatsAppHelper.buildVehicleDeliveryStatusMessage(
                                vehicle = currentVehicle,
                                isReadyForDelivery = isReady,
                                pendingPartsCount = totalPending,
                                receivedPartsCount = totalReceived,
                                pendingBalance = pendingBal
                            )
                            WhatsAppHelper.openWhatsAppMessage(context, currentVehicle.sellerMobile, msg)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vehicle_detail_whatsapp_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp Customer", modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("WhatsApp", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }

            // Delivery Gate Pass Strip
            item {
                OutlinedButton(
                    onClick = { showGatePassDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("vehicle_gate_pass_strip_btn"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF047857).copy(alpha = 0.45f))
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = Color(0xFF047857), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Delivery Gate Pass",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF047857),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Quick-Access Row for Vehicle KYC Documents Vault & Used Car Parts Tracker
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { selectedTab = 8 },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vehicle_quick_docs_btn"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AkPurplePrimary.copy(alpha = 0.45f))
                    ) {
                        Icon(Icons.Default.FolderShared, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "RC & KYC Docs (${documents.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = AkPurplePrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    OutlinedButton(
                        onClick = { selectedTab = 9 },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vehicle_quick_used_parts_btn"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AkOrangeAccent.copy(alpha = 0.55f))
                    ) {
                        Icon(Icons.Default.CarRepair, contentDescription = null, tint = AkOrangeAccent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Used Parts (${usedParts.size})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = AkOrangeAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Vehicle Final Bill Copy Action Strip (Estimate + Expenses + Used Parts)
            item {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showVehicleBillDialog = true }
                        .testTag("vehicle_bill_button"),
                    shape = RoundedCornerShape(12.dp),
                    backgroundColor = glass.highlightCardBg,
                    borderColor = AkPurplePrimary.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AkPurplePrimary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ReceiptLong,
                                    contentDescription = "Vehicle Bill",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "VEHICLE BILL COPY",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = AkPurplePrimary
                                )
                                Text(
                                    text = "Estimate + Expenses + Used Parts",
                                    fontSize = 10.5.sp,
                                    color = glass.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = PdfGenerator.formatInr(defaultCombinedBillTotal),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Tap for Bill PDF →",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AkPurplePrimary
                            )
                        }
                    }
                }
            }

            // Tabs Selector
            item {
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    edgePadding = 0.dp,
                    divider = {}
                ) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = {
                                Text(
                                    text = title,
                                    fontSize = 12.sp,
                                    fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selectedTab == index) AkPurplePrimary else glass.subtleText
                                )
                            }
                        )
                    }
                }
            }

            // Flattened Tab Content inside LazyColumn for smooth 60fps scrolling
            when (selectedTab) {
                0 -> item(key = "overview_${currentVehicle.id}") { VehicleOverviewTab(currentVehicle) }
                1 -> vehiclePhotosTabItems(
                    photos = photos,
                    selectedStageFilter = selectedPhotoStageFilter,
                    onStageFilterChange = { selectedPhotoStageFilter = it },
                    context = context,
                    onAddPhotoForStage = { stageCategory ->
                        pendingUploadStageCategory = stageCategory
                        photoSourcePicker.launchChooser()
                    },
                    onPhotoClick = { fullScreenPhoto = it },
                    onSetMain = {
                        viewModel.setVehicleMainPhoto(currentVehicle.id, it.photoUri)
                        Toast.makeText(context, "Vehicle DP updated!", Toast.LENGTH_SHORT).show()
                    },
                    onDelete = { viewModel.deleteVehiclePhoto(it) }
                )
                2 -> vehicleEstimatesTabItems(
                    estimates = estimates,
                    onCreateEstimate = { viewModel.navigateTo(Screen.EstimateBuilder(vehicleId = currentVehicle.id)) },
                    onOpenVehicleBill = { showVehicleBillDialog = true },
                    onEditEstimate = { est ->
                        viewModel.navigateTo(Screen.EstimateBuilder(vehicleId = est.vehicleId, estimateId = est.id))
                    },
                    onViewPdf = { est ->
                        viewModel.generateCustomerEstimatePdf(context, est) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "Customer Estimate - ${est.estimateNumber}"))
                        }
                    },
                    onInternalPdf = { est ->
                        viewModel.generateInternalEstimatePdf(context, est) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "Internal Audit - ${est.estimateNumber}"))
                        }
                    },
                    onWhatsAppShare = { est ->
                        viewModel.shareEstimateOnWhatsApp(context, est)
                    },
                    onDeleteEstimate = { est ->
                        estimateToDelete = est
                    },
                    onPendingPartsPdf = { est ->
                        viewModel.generateVehiclePartsStatusPdf(
                            context = context,
                            vehicleId = currentVehicle.id,
                            registrationNumber = currentVehicle.registrationNumber,
                            makeAndModel = "${currentVehicle.make} ${currentVehicle.model}",
                            mode = PdfGenerator.PartsPdfMode.PENDING,
                            estimateNumber = est?.estimateNumber.orEmpty(),
                            customerName = est?.customerName ?: currentVehicle.sellerName
                        ) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "Pending Parts - ${currentVehicle.registrationNumber}"))
                        }
                    },
                    onReceivedPartsPdf = { est ->
                        viewModel.generateVehiclePartsStatusPdf(
                            context = context,
                            vehicleId = currentVehicle.id,
                            registrationNumber = currentVehicle.registrationNumber,
                            makeAndModel = "${currentVehicle.make} ${currentVehicle.model}",
                            mode = PdfGenerator.PartsPdfMode.RECEIVED,
                            estimateNumber = est?.estimateNumber.orEmpty(),
                            customerName = est?.customerName ?: currentVehicle.sellerName
                        ) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "Received Parts - ${currentVehicle.registrationNumber}"))
                        }
                    }
                )
                3 -> vehiclePartsChecklistTabItems(
                    requirements = requirements,
                    filteredRequirements = filteredChecklist,
                    searchQuery = checklistSearchQuery,
                    onSearchQueryChange = { checklistSearchQuery = it },
                    statusFilter = checklistStatusFilter,
                    onStatusFilterChange = { checklistStatusFilter = it },
                    isSelectMode = isChecklistSelectMode,
                    selectedIds = selectedChecklistIds,
                    onToggleSelectMode = {
                        isChecklistSelectMode = !isChecklistSelectMode
                        if (!isChecklistSelectMode) selectedChecklistIds = emptySet()
                    },
                    onToggleItemSelection = { reqId ->
                        selectedChecklistIds = if (reqId in selectedChecklistIds) {
                            selectedChecklistIds - reqId
                        } else {
                            selectedChecklistIds + reqId
                        }
                    },
                    onLongPressItem = { reqId ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isChecklistSelectMode = true
                        selectedChecklistIds = selectedChecklistIds + reqId
                    },
                    onSelectAllVisible = {
                        selectedChecklistIds = filteredChecklist.map { it.id }.toSet()
                    },
                    onClearSelection = { selectedChecklistIds = emptySet() },
                    onBulkStatusUpdate = { targetStatus, supplier ->
                        viewModel.bulkUpdateRequirementsStatus(
                            requirementIds = selectedChecklistIds.toList(),
                            targetStatus = targetStatus,
                            supplier = supplier
                        ) { outcome ->
                            Toast.makeText(context, formatBulkPartsUpdateToast(outcome), Toast.LENGTH_LONG).show()
                            selectedChecklistIds = emptySet()
                            isChecklistSelectMode = false
                        }
                    },
                    onBulkDeleteSelected = {
                        val ids = selectedChecklistIds.toList()
                        viewModel.bulkDeleteRequirements(ids) { deletedCount ->
                            Toast.makeText(
                                context,
                                "$deletedCount part(s) moved to Recently Deleted",
                                Toast.LENGTH_LONG
                            ).show()
                            selectedChecklistIds = emptySet()
                            isChecklistSelectMode = false
                        }
                    },
                    onWhatsAppSupplier = {
                        val pendingToShare = filteredChecklist.filter { it.receivedQuantity < it.requiredQuantity }
                            .ifEmpty { requirements.filter { it.receivedQuantity < it.requiredQuantity } }
                            .ifEmpty { requirements }
                        val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(null, pendingToShare)
                        WhatsAppHelper.openWhatsAppMessage(context, null, msg)
                    },
                    onAddPart = { showAddPartDialog = true },
                    onMarkOrdered = { req ->
                        val supplier = req.preferredSupplier.ifBlank { "Amravati Auto Spares" }
                        viewModel.markPartOrdered(req.id, req.requiredQuantity.coerceAtLeast(1), supplier)
                        Toast.makeText(context, "${req.partName} marked Ordered", Toast.LENGTH_SHORT).show()
                    },
                    onMarkReceivedQuick = { req ->
                        val rem = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                        val todayStr = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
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
                            newReceivingQuantity = rem,
                            purchasePrice = req.purchasePrice,
                            partCondition = "Good",
                            receivedBy = "AK Motors Staff",
                            remarks = "Quick Receive"
                        ) {
                            Toast.makeText(context, "${req.partName} marked Received!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onMarkInstalled = { req, installQty ->
                        viewModel.markPartInstalled(req.id, installQty) { outcome ->
                            Toast.makeText(context, formatPartInstallToast(outcome), Toast.LENGTH_LONG).show()
                        }
                    },
                    onReopenPending = { req ->
                        viewModel.bulkUpdateRequirementsStatus(listOf(req.id), "PENDING") {
                            Toast.makeText(context, "${req.partName} reopened to Pending", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onWhatsAppPart = { req ->
                        val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(
                            req.preferredSupplier.ifBlank { null },
                            listOf(req)
                        )
                        WhatsAppHelper.openWhatsAppMessage(context, null, msg)
                    },
                    onReceive = { req -> showReceiveDialog = req },
                    onEditRequirement = { req -> editingRequirement = req },
                    onDeleteRequirement = { req -> deletingRequirement = req },
                    onExportPartsPdf = { mode ->
                        val label = when (mode) {
                            PdfGenerator.PartsPdfMode.PENDING -> "Pending Parts"
                            PdfGenerator.PartsPdfMode.RECEIVED -> "Received Parts"
                            PdfGenerator.PartsPdfMode.ALL -> "Full Parts Checklist"
                        }
                        viewModel.generateVehiclePartsStatusPdf(
                            context = context,
                            vehicleId = currentVehicle.id,
                            registrationNumber = currentVehicle.registrationNumber,
                            makeAndModel = "${currentVehicle.make} ${currentVehicle.model}",
                            mode = mode,
                            estimateNumber = estimates.firstOrNull()?.estimateNumber.orEmpty(),
                            customerName = currentVehicle.sellerName
                        ) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "$label - ${currentVehicle.registrationNumber}"))
                        }
                    }
                )
                4 -> vehicleControlCenterTabItems(
                    requirements = requirements,
                    filteredRequirements = filteredControl,
                    searchQuery = controlSearchQuery,
                    onSearchQueryChange = { controlSearchQuery = it },
                    isSelectMode = isControlSelectMode,
                    selectedIds = selectedControlIds,
                    onToggleSelectMode = {
                        isControlSelectMode = !isControlSelectMode
                        if (!isControlSelectMode) selectedControlIds = emptySet()
                    },
                    onToggleItemSelection = { reqId ->
                        selectedControlIds = if (reqId in selectedControlIds) {
                            selectedControlIds - reqId
                        } else {
                            selectedControlIds + reqId
                        }
                    },
                    onLongPressItem = { reqId ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isControlSelectMode = true
                        selectedControlIds = selectedControlIds + reqId
                    },
                    onSelectAllVisible = {
                        selectedControlIds = filteredControl.map { it.id }.toSet()
                    },
                    onClearSelection = { selectedControlIds = emptySet() },
                    onBulkStatusUpdate = { targetStatus, supplier ->
                        viewModel.bulkUpdateRequirementsStatus(
                            requirementIds = selectedControlIds.toList(),
                            targetStatus = targetStatus,
                            supplier = supplier
                        ) { outcome ->
                            Toast.makeText(context, formatBulkPartsUpdateToast(outcome), Toast.LENGTH_LONG).show()
                            selectedControlIds = emptySet()
                            isControlSelectMode = false
                        }
                    },
                    onBulkDeleteSelected = {
                        val ids = selectedControlIds.toList()
                        viewModel.bulkDeleteRequirements(ids) { deletedCount ->
                            Toast.makeText(
                                context,
                                "$deletedCount part(s) moved to Recently Deleted",
                                Toast.LENGTH_LONG
                            ).show()
                            selectedControlIds = emptySet()
                            isControlSelectMode = false
                        }
                    },
                    onReceive = { req -> showReceiveDialog = req },
                    onMarkOrdered = { req ->
                        val supplier = req.preferredSupplier.ifBlank { "Amravati Auto Spares" }
                        viewModel.markPartOrdered(req.id, req.requiredQuantity.coerceAtLeast(1), supplier)
                        Toast.makeText(context, "${req.partName} marked Ordered", Toast.LENGTH_SHORT).show()
                    },
                    onMarkReceivedQuick = { req ->
                        val rem = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                        val todayStr = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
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
                            newReceivingQuantity = rem,
                            purchasePrice = req.purchasePrice,
                            partCondition = "Good",
                            receivedBy = "AK Motors Staff",
                            remarks = "Control Center Quick Receive"
                        ) {
                            Toast.makeText(context, "${req.partName} marked Received!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onMarkInstalled = { req, installQty ->
                        viewModel.markPartInstalled(req.id, installQty) { outcome ->
                            Toast.makeText(context, formatPartInstallToast(outcome), Toast.LENGTH_LONG).show()
                        }
                    },
                    onReopenPending = { req ->
                        viewModel.bulkUpdateRequirementsStatus(listOf(req.id), "PENDING") {
                            Toast.makeText(context, "${req.partName} reopened to Pending", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onEditRequirement = { req -> editingRequirement = req }
                )
                5 -> vehicleExpensesTabItems(
                    expenses = expenses,
                    context = context,
                    onAddExpense = { showAddExpenseDialog = true },
                    onEditExpense = { exp -> editingExpense = exp },
                    onViewReceipt = { exp -> zoomedExpenseReceipt = exp }
                )
                6 -> vehiclePaymentsTabItems(
                    payments = payments,
                    onAddPayment = { showAddPaymentDialog = true }
                )
                7 -> vehicleReceivingLogsTabItems(logs = receivingLogs)
                8 -> vehicleDocumentsTabItems(
                    vehicle = currentVehicle,
                    documents = documents,
                    selectedCategoryFilter = selectedDocCategoryFilter,
                    onCategoryFilterChange = { selectedDocCategoryFilter = it },
                    context = context,
                    onOpenAddModal = { presetCategory ->
                        editingDocument = null
                        initialDocModalCategory = presetCategory
                        showDocumentModal = true
                    },
                    onEditDocument = { doc ->
                        editingDocument = doc
                        initialDocModalCategory = doc.category
                        showDocumentModal = true
                    },
                    onDeleteDocument = { doc -> confirmingDeleteDocument = doc },
                    onPreviewDocument = { doc -> previewDocument = doc },
                    onShareSinglePdf = { doc ->
                        viewModel.generateWatermarkedVehicleDocumentsPdf(
                            context = context,
                            vehicle = currentVehicle,
                            documents = listOf(doc)
                        ) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "${doc.category} - ${currentVehicle.registrationNumber}"))
                        }
                    },
                    onShareAllPdf = {
                        viewModel.generateWatermarkedVehicleDocumentsPdf(
                            context = context,
                            vehicle = currentVehicle,
                            documents = documents
                        ) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "KYC Docs - ${currentVehicle.registrationNumber}"))
                        }
                    }
                )
                9 -> vehicleUsedPartsTabItems(
                    vehicle = currentVehicle,
                    usedParts = usedParts,
                    selectedStatusFilter = selectedUsedPartStatusFilter,
                    onStatusFilterChange = { selectedUsedPartStatusFilter = it },
                    context = context,
                    onAddUsedPart = {
                        editingUsedPart = null
                        showUsedPartModal = true
                    },
                    onEditUsedPart = { part ->
                        editingUsedPart = part
                        showUsedPartModal = true
                    },
                    onDeleteUsedPart = { part -> confirmingDeleteUsedPart = part },
                    onQuickStatusChange = { part, nextStatus ->
                        viewModel.updateUsedCarPartStatus(part, nextStatus)
                        Toast.makeText(context, "${part.partName} marked $nextStatus", Toast.LENGTH_SHORT).show()
                    },
                    onZoomPhoto = { part -> zoomedUsedPartPhoto = part },
                    onShareUsedPartsPdf = {
                        viewModel.generateUsedCarPartsPdf(context, currentVehicle, usedParts) { file ->
                            viewModel.navigateTo(Screen.PdfPreview(file, "Used Car Parts - ${currentVehicle.registrationNumber}"))
                        }
                    }
                )
            }
        }
        }
    }

    // Receive Part Dialog
    showReceiveDialog?.let { req ->
        ReceivePartsModal(
            requirement = req,
            viewModel = viewModel,
            onDismiss = { showReceiveDialog = null }
        )
    }

    // Add Expense Dialog
    if (showAddExpenseDialog) {
        AddExpenseModal(
            vehicleId = currentVehicle.id,
            vehicleReg = currentVehicle.registrationNumber,
            viewModel = viewModel,
            onDismiss = { showAddExpenseDialog = false }
        )
    }

    // Add Payment Dialog
    if (showAddPaymentDialog) {
        AddCustomerPaymentModal(
            vehicleId = currentVehicle.id,
            vehicleReg = currentVehicle.registrationNumber,
            viewModel = viewModel,
            onDismiss = { showAddPaymentDialog = false }
        )
    }

    // Full Screen Photo Viewer
    fullScreenPhoto?.let { photo ->
        Dialog(onDismissRequest = { fullScreenPhoto = null }) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(450.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(photo.category, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        IconButton(onClick = { fullScreenPhoto = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                    AsyncImage(
                        model = photo.photoUri,
                        contentDescription = "Zoomed Photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }

    // Delete Vehicle Confirmation Dialog
    if (showDeleteVehicleConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteVehicleConfirm = false },
            title = { Text("Delete Vehicle Record?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    text = "Are you sure you want to permanently delete vehicle ${currentVehicle.registrationNumber} (${currentVehicle.make} ${currentVehicle.model})?\n\nThis will remove all associated photos, parts requirements, estimates, and expenses from the garage database."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteVehicleConfirm = false
                        viewModel.deleteVehicle(currentVehicle) {
                            Toast.makeText(context, "Vehicle ${currentVehicle.registrationNumber} deleted", Toast.LENGTH_SHORT).show()
                            viewModel.navigateBack()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete Permanently", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteVehicleConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Edit Part Requirement Dialog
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
            text = { Text("Remove ${req.partName} from this vehicle's parts checklist?") },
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

    estimateToDelete?.let { est ->
        AlertDialog(
            onDismissRequest = { estimateToDelete = null },
            title = { Text("Delete Estimate?", fontWeight = FontWeight.Black) },
            text = {
                Text("Delete ${est.estimateNumber} for ${est.registrationNumber}? It will be moved to Recently Deleted so you can restore it later.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteEstimate(est) {
                            Toast.makeText(context, "${est.estimateNumber} moved to Recently Deleted", Toast.LENGTH_SHORT).show()
                        }
                        estimateToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Move to Trash", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { estimateToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Add Part Requirement Dialog
    if (showAddPartDialog) {
        AddVehiclePartRequirementModal(
            vehicle = currentVehicle,
            estimateNumber = estimates.firstOrNull()?.estimateNumber.orEmpty(),
            viewModel = viewModel,
            onDismiss = { showAddPartDialog = false }
        )
    }

    // Zoomed Expense Receipt Photo Viewer
    zoomedExpenseReceipt?.let { exp ->
        Dialog(onDismissRequest = { zoomedExpenseReceipt = null }) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(460.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(exp.title, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${exp.category} • ${PdfGenerator.formatInr(exp.amount)} • ${exp.date}", fontSize = 11.sp, color = glass.subtleText)
                        }
                        IconButton(onClick = { zoomedExpenseReceipt = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close Receipt")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AsyncImage(
                        model = exp.receiptPhotoUri,
                        contentDescription = "Expense Bill Photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }

    // Edit Expense Dialog
    editingExpense?.let { exp ->
        EditExpenseDialog(
            expense = exp,
            isNew = false,
            onDismiss = { editingExpense = null },
            onSave = { updated ->
                viewModel.updateExpense(updated)
                editingExpense = null
            },
            onDelete = {
                viewModel.deleteExpense(it)
                editingExpense = null
            }
        )
    }

    if (showGatePassDialog) {
        DeliveryGatePassDialog(
            vehicle = currentVehicle,
            pendingPartsCount = totalPending,
            onDismiss = { showGatePassDialog = false },
            onGenerate = { notes, checklist ->
                showGatePassDialog = false
                viewModel.generateDeliveryGatePassPdf(
                    context = context,
                    vehicle = currentVehicle,
                    gatePassNotes = notes,
                    handoverChecklist = checklist
                ) { file ->
                    viewModel.navigateTo(Screen.PdfPreview(file, "Delivery Gate Pass - ${currentVehicle.registrationNumber}"))
                }
            }
        )
    }

    if (showVehicleBillDialog) {
        VehicleBillDialog(
            vehicle = currentVehicle,
            estimateBundles = estimateBundles,
            defaultSelectedEstimateIds = defaultBillEstimateIds,
            expenses = expenses,
            usedParts = usedParts,
            payments = payments,
            onDismiss = { showVehicleBillDialog = false },
            onGeneratePdf = { selectedEstIds, includeExpenses, includeUsedParts, billNotes ->
                showVehicleBillDialog = false
                viewModel.generateVehicleBillPdf(
                    context = context,
                    vehicle = currentVehicle,
                    includedEstimateIds = selectedEstIds,
                    includeExpenses = includeExpenses,
                    includeUsedParts = includeUsedParts,
                    billNotes = billNotes
                ) { file ->
                    viewModel.navigateTo(Screen.PdfPreview(file, "Vehicle Bill - ${currentVehicle.registrationNumber}"))
                }
            },
            onSendWhatsApp = { totals, estNums, expCount, usedCount ->
                val msg = WhatsAppHelper.buildVehicleBillMessage(
                    vehicle = currentVehicle,
                    totals = totals,
                    estimateNumbers = estNums,
                    expensesCount = expCount,
                    usedPartsCount = usedCount
                )
                WhatsAppHelper.openWhatsAppMessage(context, currentVehicle.sellerMobile, msg)
            }
        )
    }

    // Add / Edit Vehicle Document Modal
    if (showDocumentModal) {
        AddEditVehicleDocumentModal(
            vehicleId = currentVehicle.id,
            existingDoc = editingDocument,
            initialCategory = initialDocModalCategory,
            context = context,
            onDismiss = {
                showDocumentModal = false
                editingDocument = null
            },
            onSave = { doc ->
                if (editingDocument != null) {
                    viewModel.updateVehicleDocument(doc) {
                        Toast.makeText(context, "Document updated!", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    viewModel.addVehicleDocument(doc) {
                        Toast.makeText(context, "${doc.category} saved to KYC Vault!", Toast.LENGTH_SHORT).show()
                    }
                }
                showDocumentModal = false
                editingDocument = null
            }
        )
    }

    // KYC Document Preview Dialog
    previewDocument?.let { doc ->
        WatermarkedDocumentPreviewDialog(
            doc = doc,
            vehicleReg = currentVehicle.registrationNumber,
            context = context,
            onDismiss = { previewDocument = null },
            onShareAsPdf = {
                previewDocument = null
                viewModel.generateWatermarkedVehicleDocumentsPdf(
                    context = context,
                    vehicle = currentVehicle,
                    documents = listOf(doc)
                ) { file ->
                    viewModel.navigateTo(Screen.PdfPreview(file, "${doc.category} - ${currentVehicle.registrationNumber}"))
                }
            }
        )
    }

    // Delete Vehicle Document Confirmation
    confirmingDeleteDocument?.let { doc ->
        AlertDialog(
            onDismissRequest = { confirmingDeleteDocument = null },
            title = { Text("Delete Document?", fontWeight = FontWeight.Black) },
            text = { Text("Delete ${doc.title.ifBlank { doc.category }} (${doc.category}) from ${currentVehicle.registrationNumber}?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteVehicleDocument(doc) {
                            Toast.makeText(context, "Document deleted", Toast.LENGTH_SHORT).show()
                        }
                        confirmingDeleteDocument = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) { Text("Delete", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDeleteDocument = null }) { Text("Cancel") }
            }
        )
    }

    // Add / Edit Used Car Part Modal
    if (showUsedPartModal) {
        AddEditUsedCarPartModal(
            vehicle = currentVehicle,
            existingPart = editingUsedPart,
            context = context,
            onDismiss = {
                showUsedPartModal = false
                editingUsedPart = null
            },
            onSave = { part ->
                if (editingUsedPart != null) {
                    viewModel.updateUsedCarPart(part) {
                        Toast.makeText(context, "Used car part updated!", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    viewModel.addUsedCarPart(part) {
                        Toast.makeText(context, "${part.partName} added to Used Parts!", Toast.LENGTH_SHORT).show()
                    }
                }
                showUsedPartModal = false
                editingUsedPart = null
            }
        )
    }

    // Delete Used Car Part Confirmation
    confirmingDeleteUsedPart?.let { part ->
        AlertDialog(
            onDismissRequest = { confirmingDeleteUsedPart = null },
            title = { Text("Delete Used Car Part?", fontWeight = FontWeight.Black) },
            text = { Text("Remove ${part.partName} from ${currentVehicle.registrationNumber}? It will be archived in Recently Deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteUsedCarPart(part) {
                            Toast.makeText(context, "Used part moved to Recently Deleted", Toast.LENGTH_SHORT).show()
                        }
                        confirmingDeleteUsedPart = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) { Text("Delete", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDeleteUsedPart = null }) { Text("Cancel") }
            }
        )
    }

    // Zoomed Used Part Photo Dialog
    zoomedUsedPartPhoto?.let { part ->
        Dialog(onDismissRequest = { zoomedUsedPartPhoto = null }) {
            GlassCard(modifier = Modifier.fillMaxWidth().height(440.dp), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(part.partName, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${part.conditionGrade} • ${part.status}", fontSize = 11.sp, color = glass.subtleText)
                        }
                        IconButton(onClick = { zoomedUsedPartPhoto = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                    AsyncImage(
                        model = part.photoUri,
                        contentDescription = part.partName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }
}

@Composable
private fun VehicleOverviewTab(vehicle: Vehicle) {
    val glass = LocalGlassTheme.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("VEHICLE DOSSIER & SPECIFICATIONS", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)

            OverviewRow("Registration", vehicle.registrationNumber)
            OverviewRow(
                "Make & Model",
                listOf(vehicle.make, vehicle.model, vehicle.variant)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            )
            OverviewRow("Manufacturing / Reg Year", "${vehicle.manufacturingYear} / ${vehicle.registrationYear}")
            OverviewRow("Fuel & Transmission", "${vehicle.fuelType} • ${vehicle.transmission}")
            OverviewRow("Ownership", vehicle.ownership)
            OverviewRow("Engine Number", vehicle.engineNumber.ifEmpty { "Not specified" })
            OverviewRow("Chassis Number", vehicle.chassisNumber.ifEmpty { "Not specified" })
            OverviewRow("RC Available", if (vehicle.rcAvailable) "Yes (Verified)" else "No")
            OverviewRow("Purchase Date", vehicle.purchaseDate)
            OverviewRow(
                "Seller / Insurance",
                when {
                    vehicle.sellerName.isNotBlank() && vehicle.sellerMobile.isNotBlank() -> "${vehicle.sellerName} (${vehicle.sellerMobile})"
                    vehicle.sellerName.isNotBlank() -> vehicle.sellerName
                    vehicle.sellerMobile.isNotBlank() -> vehicle.sellerMobile
                    else -> "Not specified"
                }
            )
            OverviewRow("Workshop Location", vehicle.vehicleLocation)
            OverviewRow("Arrival Date", vehicle.arrivalDate)
            OverviewRow("Expected Delivery", vehicle.expectedDeliveryDate.ifEmpty { "TBD" })
            OverviewRow("Vehicle Condition", vehicle.vehicleCondition)

            if (vehicle.notes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Inspection & Damage Notes:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Text(vehicle.notes, fontSize = 12.sp, color = glass.subtleText)
            }
        }
    }
}

@Composable
private fun OverviewRow(label: String, value: String) {
    val glass = LocalGlassTheme.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.sp, color = glass.subtleText)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun LazyListScope.vehiclePhotosTabItems(
    photos: List<VehiclePhoto>,
    selectedStageFilter: String,
    onStageFilterChange: (String) -> Unit,
    context: android.content.Context,
    onAddPhotoForStage: (String) -> Unit,
    onPhotoClick: (VehiclePhoto) -> Unit,
    onSetMain: (VehiclePhoto) -> Unit,
    onDelete: (VehiclePhoto) -> Unit
) {
    val stages = listOf("All", "Before Repair", "During Repair", "After Repair", "Damage Photos", "RC & Documents")
    val beforePhoto = photos.firstOrNull { it.category.equals("Before Repair", ignoreCase = true) || it.category.equals("Damage Photos", ignoreCase = true) }
    val duringPhoto = photos.firstOrNull { it.category.equals("During Repair", ignoreCase = true) }
    val afterPhoto = photos.firstOrNull { it.category.equals("After Repair", ignoreCase = true) }
    val filteredPhotos = if (selectedStageFilter == "All") photos else {
        photos.filter { it.category.equals(selectedStageFilter, ignoreCase = true) }
    }

    item(key = "photos_header") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PHOTO GALLERY & REPAIR STAGES (${photos.size})", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                Button(
                    onClick = { onAddPhotoForStage(if (selectedStageFilter == "All") "Damage Photos" else selectedStageFilter) },
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Upload", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Before / During / After Repair Side-by-Side Comparison Card
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "BEFORE / DURING / AFTER COMPARISON",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        color = AkPurplePrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RepairStageSlot(
                            label = "Before Repair",
                            photo = beforePhoto,
                            accent = Color(0xFFDC2626),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (beforePhoto != null) onPhotoClick(beforePhoto)
                                else onAddPhotoForStage("Before Repair")
                            }
                        )
                        RepairStageSlot(
                            label = "During Repair",
                            photo = duringPhoto,
                            accent = Color(0xFFD97706),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (duringPhoto != null) onPhotoClick(duringPhoto)
                                else onAddPhotoForStage("During Repair")
                            }
                        )
                        RepairStageSlot(
                            label = "After Repair",
                            photo = afterPhoto,
                            accent = Color(0xFF047857),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (afterPhoto != null) onPhotoClick(afterPhoto)
                                else onAddPhotoForStage("After Repair")
                            }
                        )
                    }

                    // Quick Stage Upload Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAddPhotoForStage("Before Repair") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp)
                        ) { Text("+ Before", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = { onAddPhotoForStage("During Repair") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp)
                        ) { Text("+ During", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = { onAddPhotoForStage("After Repair") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp)
                        ) { Text("+ After", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }

            // Stage filter chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(stages) { stage ->
                    FilterChip(
                        selected = selectedStageFilter == stage,
                        onClick = { onStageFilterChange(stage) },
                        label = { Text(stage, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AkPurplePrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
        }
    }

    if (filteredPhotos.isEmpty()) {
        item(key = "photos_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(24.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, tint = glass.subtleText, modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("No photos in this stage yet", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text("Tap + Before, + During, or + After above to add repair photos", fontSize = 11.5.sp, color = glass.subtleText)
                }
            }
        }
    } else {
        items(filteredPhotos, key = { "photo_${it.id}" }) { photo ->
            val glass = LocalGlassTheme.current
            GlassCard(
                modifier = Modifier.fillMaxWidth().clickable { onPhotoClick(photo) },
                elevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(photo.photoUri)
                            .size(200)
                            .crossfade(true)
                            .build(),
                        contentDescription = photo.category,
                        modifier = Modifier.size(70.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(photo.category, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(photo.caption.ifEmpty { "Uploaded photo" }, fontSize = 11.sp, color = glass.subtleText)
                    }
                    IconButton(onClick = { onSetMain(photo) }) {
                        Icon(Icons.Default.StarOutline, contentDescription = "Set as Vehicle DP", tint = AkOrangeAccent)
                    }
                    IconButton(onClick = { onDelete(photo) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = Color.Red)
                    }
                }
            }
        }
    }
}

@Composable
private fun RepairStageSlot(
    label: String,
    photo: VehiclePhoto?,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (photo != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(photo.photoUri)
                        .size(220)
                        .crossfade(true)
                        .build(),
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(Icons.Default.AddAPhoto, contentDescription = "Add $label photo", tint = accent, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun LazyListScope.vehicleEstimatesTabItems(
    estimates: List<Estimate>,
    onCreateEstimate: () -> Unit,
    onOpenVehicleBill: () -> Unit,
    onEditEstimate: (Estimate) -> Unit,
    onViewPdf: (Estimate) -> Unit,
    onInternalPdf: (Estimate) -> Unit,
    onWhatsAppShare: (Estimate) -> Unit,
    onDeleteEstimate: (Estimate) -> Unit,
    onPendingPartsPdf: (Estimate?) -> Unit,
    onReceivedPartsPdf: (Estimate?) -> Unit
) {
    item(key = "est_header") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("ESTIMATES & BILLING", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onOpenVehicleBill,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AkPurplePrimary.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("estimates_tab_vehicle_bill_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(15.dp), tint = AkPurplePrimary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Vehicle Bill", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary)
                    }
                    Button(
                        onClick = onCreateEstimate,
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Estimate", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onPendingPartsPdf(estimates.firstOrNull()) },
                    modifier = Modifier.weight(1f).testTag("vehicle_est_pending_pdf"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.PendingActions, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pending Parts PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Button(
                    onClick = { onReceivedPartsPdf(estimates.firstOrNull()) },
                    modifier = Modifier.weight(1f).testTag("vehicle_est_received_pdf"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Received Parts PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }

    if (estimates.isEmpty()) {
        item(key = "est_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No estimates generated for this vehicle yet. Click 'New Estimate' above.",
                    modifier = Modifier.padding(16.dp),
                    color = glass.subtleText,
                    fontSize = 12.5.sp
                )
            }
        }
    } else {
        items(estimates, key = { "est_${it.id}" }) { est ->
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(est.estimateNumber, fontWeight = FontWeight.Black, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Date: ${est.estimateDate} • Status: ${est.estimateStatus}", fontSize = 11.sp, color = glass.subtleText)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFEDE9FE))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(est.estimateStatus, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary, maxLines = 1, softWrap = false)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = { onDeleteEstimate(est) },
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("vehicle_est_delete_${est.id}")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Estimate", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onEditEstimate(est) },
                            modifier = Modifier.weight(0.8f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Edit", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }

                        Button(
                            onClick = { onViewPdf(est) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Est PDF", fontSize = 10.5.sp, maxLines = 1)
                        }

                        Button(
                            onClick = { onInternalPdf(est) },
                            modifier = Modifier.weight(0.9f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Internal", fontSize = 10.5.sp, maxLines = 1)
                        }

                        Button(
                            onClick = { onWhatsAppShare(est) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vehicle_est_whatsapp_${est.id}"),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Share Estimate on WhatsApp", modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("WhatsApp", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.vehiclePartsChecklistTabItems(
    requirements: List<VehiclePartRequirement>,
    filteredRequirements: List<VehiclePartRequirement>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    statusFilter: String,
    onStatusFilterChange: (String) -> Unit,
    isSelectMode: Boolean,
    selectedIds: Set<Long>,
    onToggleSelectMode: () -> Unit,
    onToggleItemSelection: (Long) -> Unit,
    onLongPressItem: (Long) -> Unit,
    onSelectAllVisible: () -> Unit,
    onClearSelection: () -> Unit,
    onBulkStatusUpdate: (String, String) -> Unit,
    onBulkDeleteSelected: () -> Unit,
    onWhatsAppSupplier: () -> Unit,
    onAddPart: () -> Unit,
    onMarkOrdered: (VehiclePartRequirement) -> Unit,
    onMarkReceivedQuick: (VehiclePartRequirement) -> Unit,
    onMarkInstalled: (VehiclePartRequirement, Int) -> Unit,
    onReopenPending: (VehiclePartRequirement) -> Unit,
    onWhatsAppPart: (VehiclePartRequirement) -> Unit,
    onReceive: (VehiclePartRequirement) -> Unit,
    onEditRequirement: (VehiclePartRequirement) -> Unit,
    onDeleteRequirement: (VehiclePartRequirement) -> Unit,
    onExportPartsPdf: (PdfGenerator.PartsPdfMode) -> Unit
) {
    item(key = "chk_controls") {
        val glass = LocalGlassTheme.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PARTS CHECKLIST (${filteredRequirements.size}/${requirements.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    color = AkPurplePrimary
                )
                Button(
                    onClick = onAddPart,
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("add_vehicle_part_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Part", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Multi-Select + WhatsApp Supplier Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleSelectMode,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("checklist_select_multiple_btn"),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isSelectMode) AkPurplePrimary.copy(alpha = 0.12f) else Color.Transparent
                    )
                ) {
                    Icon(
                        if (isSelectMode) Icons.Default.Close else Icons.Default.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = AkPurplePrimary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isSelectMode) "Cancel (${selectedIds.size})" else "Select Multiple",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AkPurplePrimary
                    )
                }

                Button(
                    onClick = onWhatsAppSupplier,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("checklist_whatsapp_supplier_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("WhatsApp Supplier", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            if (!isSelectMode && requirements.isNotEmpty()) {
                Text(
                    text = "Tip: Long-press any part card to multi-select & bulk update",
                    fontSize = 10.sp,
                    color = glass.subtleText
                )
            }

            if (isSelectMode) {
                BulkPartsActionBar(
                    selectedCount = selectedIds.size,
                    totalVisibleCount = filteredRequirements.size,
                    onSelectAll = onSelectAllVisible,
                    onClearSelection = onClearSelection,
                    onBulkStatusUpdate = onBulkStatusUpdate,
                    onBulkDelete = onBulkDeleteSelected
                )
            }

            // Direct Pending / Received / Full Checklist PDF Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onExportPartsPdf(PdfGenerator.PartsPdfMode.PENDING) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vehicle_checklist_pending_pdf"),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusRedPending.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Default.PendingActions, contentDescription = null, tint = StatusRedPending, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Pending PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusRedPending, maxLines = 1)
                }

                OutlinedButton(
                    onClick = { onExportPartsPdf(PdfGenerator.PartsPdfMode.RECEIVED) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vehicle_checklist_received_pdf"),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusBlueReceived.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, tint = StatusBlueReceived, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Received PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusBlueReceived, maxLines = 1)
                }

                OutlinedButton(
                    onClick = { onExportPartsPdf(PdfGenerator.PartsPdfMode.ALL) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vehicle_checklist_all_pdf"),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Full PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary, maxLines = 1)
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search Part Name or OEM Number...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BarcodeScanIconButton(onCodeScanned = onSearchQueryChange)
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("vehicle_checklist_search"),
                shape = RoundedCornerShape(10.dp),
                singleLine = true
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("All", "VOR", "Pending", "Ordered", "Received", "Installed")) { filter ->
                    val isVorChip = filter == "VOR"
                    FilterChip(
                        selected = statusFilter == filter,
                        onClick = { onStatusFilterChange(filter) },
                        label = {
                            Text(
                                text = filter,
                                fontSize = 11.sp,
                                fontWeight = if (isVorChip) FontWeight.Black else FontWeight.SemiBold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (isVorChip) Color(0xFF991B1B) else AkPurplePrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
        }
    }

    if (filteredRequirements.isEmpty()) {
        item(key = "chk_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (requirements.isEmpty()) {
                        "No parts requirements recorded. Generate an estimate or tap 'Add Part' above."
                    } else {
                        "No parts match your search/filter."
                    },
                    modifier = Modifier.padding(16.dp),
                    color = glass.subtleText,
                    fontSize = 12.5.sp
                )
            }
        }
    } else {
        items(filteredRequirements, key = { "chk_${it.id}" }) { req ->
            val glass = LocalGlassTheme.current
            val pend = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(0)
            val isSelected = req.id in selectedIds
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (isSelectMode) onToggleItemSelection(req.id)
                            else onEditRequirement(req)
                        },
                        onLongClick = { onLongPressItem(req.id) }
                    )
                    .testTag("checklist_card_${req.id}"),
                borderColor = when {
                    isSelected -> AkPurplePrimary
                    pend > 0 -> StatusRedPending.copy(alpha = 0.35f)
                    else -> null
                },
                backgroundColor = if (isSelected) glass.highlightCardBg else glass.cardBackground
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSelectMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleItemSelection(req.id) },
                                modifier = Modifier.size(24.dp).padding(end = 6.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(req.partName, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "OEM No: ${req.oemNumber.ifEmpty { "N/A" }} • ${req.preferredSupplier.ifEmpty { "Supplier TBD" }}",
                                fontSize = 11.sp,
                                color = glass.subtleText
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!req.priority.equals("Normal", ignoreCase = true)) {
                                PriorityBadge(req.priority)
                            }
                            PartStatusBadge(req.status)
                        }
                        IconButton(
                            onClick = { onEditRequirement(req) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Part", tint = AkPurplePrimary, modifier = Modifier.size(16.dp))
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
                        ChecklistQtyMetric("Required", req.requiredQuantity.toString(), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        ChecklistQtyMetric("Ordered", req.orderedQuantity.toString(), StatusYellowOrdered, Modifier.weight(1f))
                        ChecklistQtyMetric("Received", req.receivedQuantity.toString(), StatusBlueReceived, Modifier.weight(1f))
                        if (pend > 0) {
                            ChecklistQtyMetric("Pending", pend.toString(), StatusRedPending, Modifier.weight(1f))
                        } else {
                            ChecklistQtyMetric("Installed", req.installedQuantity.toString(), StatusGreenInstalled, Modifier.weight(1f))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (req.receivedQuantity < req.requiredQuantity) {
                            if (req.status == "PENDING") {
                                OutlinedButton(
                                    onClick = { onMarkOrdered(req) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusYellowOrdered)
                                ) {
                                    Text("Mark Ordered", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusYellowOrdered, maxLines = 1)
                                }
                            }
                            Button(
                                onClick = { onMarkReceivedQuick(req) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text("Mark Received", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            IconButton(
                                onClick = { onReceive(req) },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = "Receive with Invoice", tint = AkOrangeAccent, modifier = Modifier.size(18.dp))
                            }
                        } else if (req.receivedQuantity > req.installedQuantity) {
                            val installQty = (req.requiredQuantity - req.installedQuantity).coerceAtLeast(1)
                            Button(
                                onClick = { onMarkInstalled(req, installQty) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Text("Mark Installed ($installQty)", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onReopenPending(req) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                            ) {
                                Text("Reopen Pending", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusRedPending, maxLines = 1)
                            }
                        }

                        IconButton(
                            onClick = { onWhatsAppPart(req) },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp Part", tint = Color(0xFF16A34A), modifier = Modifier.size(18.dp))
                        }

                        IconButton(
                            onClick = { onEditRequirement(req) },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Part", tint = AkPurplePrimary, modifier = Modifier.size(18.dp))
                        }

                        IconButton(
                            onClick = { onDeleteRequirement(req) },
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

@Composable
private fun ChecklistQtyMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Black, fontSize = 14.sp, color = color)
        Text(label, fontSize = 9.5.sp, color = LocalGlassTheme.current.subtleText)
    }
}

@Composable
private fun ControlSummaryBox(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    GlassCard(
        modifier = modifier,
        backgroundColor = color.copy(alpha = 0.09f),
        borderColor = color.copy(alpha = 0.25f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontWeight = FontWeight.Black, fontSize = 15.sp, color = color)
            Text(label, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = LocalGlassTheme.current.subtleText)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.vehicleControlCenterTabItems(
    requirements: List<VehiclePartRequirement>,
    filteredRequirements: List<VehiclePartRequirement>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isSelectMode: Boolean,
    selectedIds: Set<Long>,
    onToggleSelectMode: () -> Unit,
    onToggleItemSelection: (Long) -> Unit,
    onLongPressItem: (Long) -> Unit,
    onSelectAllVisible: () -> Unit,
    onClearSelection: () -> Unit,
    onBulkStatusUpdate: (String, String) -> Unit,
    onBulkDeleteSelected: () -> Unit,
    onReceive: (VehiclePartRequirement) -> Unit,
    onMarkOrdered: (VehiclePartRequirement) -> Unit,
    onMarkReceivedQuick: (VehiclePartRequirement) -> Unit,
    onMarkInstalled: (VehiclePartRequirement, Int) -> Unit,
    onReopenPending: (VehiclePartRequirement) -> Unit,
    onEditRequirement: (VehiclePartRequirement) -> Unit
) {
    val pending = filteredRequirements.filter { it.status == "PENDING" }
    val ordered = filteredRequirements.filter { it.status == "ORDERED" }
    val received = filteredRequirements.filter { it.status == "RECEIVED" }
    val installed = filteredRequirements.filter { it.status == "INSTALLED" }

    item(key = "ctrl_header") {
        val glass = LocalGlassTheme.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("VEHICLE PARTS CONTROL CENTER", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                    Text("Stage-wise progress & audit", fontSize = 10.5.sp, color = glass.subtleText)
                }
                OutlinedButton(
                    onClick = onToggleSelectMode,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isSelectMode) AkPurplePrimary.copy(alpha = 0.12f) else Color.Transparent
                    ),
                    modifier = Modifier.height(32.dp).testTag("control_center_select_btn")
                ) {
                    Icon(
                        imageVector = if (isSelectMode) Icons.Default.Close else Icons.Default.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = AkPurplePrimary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isSelectMode) "Done (${selectedIds.size})" else "Select",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AkPurplePrimary
                    )
                }
            }

            if (!isSelectMode && requirements.isNotEmpty()) {
                Text(
                    text = "Tip: Long-press any stage part card to multi-select & bulk update or delete",
                    fontSize = 10.sp,
                    color = glass.subtleText
                )
            }

            if (isSelectMode) {
                BulkPartsActionBar(
                    selectedCount = selectedIds.size,
                    totalVisibleCount = filteredRequirements.size,
                    onSelectAll = onSelectAllVisible,
                    onClearSelection = onClearSelection,
                    onBulkStatusUpdate = onBulkStatusUpdate,
                    onBulkDelete = onBulkDeleteSelected
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search part or supplier...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BarcodeScanIconButton(onCodeScanned = onSearchQueryChange)
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                singleLine = true
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ControlSummaryBox("Req", requirements.sumOf { it.requiredQuantity }.toString(), AkPurplePrimary, Modifier.weight(1f))
                ControlSummaryBox("Ord", requirements.sumOf { it.orderedQuantity }.toString(), StatusYellowOrdered, Modifier.weight(1f))
                ControlSummaryBox("Rec", requirements.sumOf { it.receivedQuantity }.toString(), StatusBlueReceived, Modifier.weight(1f))
                ControlSummaryBox("Inst", requirements.sumOf { it.installedQuantity }.toString(), StatusGreenInstalled, Modifier.weight(1f))
            }
        }
    }

    if (filteredRequirements.isEmpty()) {
        item(key = "ctrl_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("No parts in Control Center matching search.", modifier = Modifier.padding(16.dp), color = glass.subtleText, fontSize = 12.5.sp)
            }
        }
    } else {
        stageGroupItems("pend", "PENDING ORDER (${pending.size})", StatusRedPending, pending, isSelectMode, selectedIds, onToggleItemSelection, onLongPressItem, onReceive, onMarkOrdered, onMarkReceivedQuick, onMarkInstalled, onReopenPending, onEditRequirement)
        stageGroupItems("ord", "ORDERED & IN-TRANSIT (${ordered.size})", StatusYellowOrdered, ordered, isSelectMode, selectedIds, onToggleItemSelection, onLongPressItem, onReceive, onMarkOrdered, onMarkReceivedQuick, onMarkInstalled, onReopenPending, onEditRequirement)
        stageGroupItems("rec", "RECEIVED IN STORE (${received.size})", StatusBlueReceived, received, isSelectMode, selectedIds, onToggleItemSelection, onLongPressItem, onReceive, onMarkOrdered, onMarkReceivedQuick, onMarkInstalled, onReopenPending, onEditRequirement)
        stageGroupItems("inst", "INSTALLED ON VEHICLE (${installed.size})", StatusGreenInstalled, installed, isSelectMode, selectedIds, onToggleItemSelection, onLongPressItem, onReceive, onMarkOrdered, onMarkReceivedQuick, onMarkInstalled, onReopenPending, onEditRequirement)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.stageGroupItems(
    keyPrefix: String,
    title: String,
    accentColor: Color,
    itemsList: List<VehiclePartRequirement>,
    isSelectMode: Boolean,
    selectedIds: Set<Long>,
    onToggleItemSelection: (Long) -> Unit,
    onLongPressItem: (Long) -> Unit,
    onReceive: (VehiclePartRequirement) -> Unit,
    onMarkOrdered: (VehiclePartRequirement) -> Unit,
    onMarkReceivedQuick: (VehiclePartRequirement) -> Unit,
    onMarkInstalled: (VehiclePartRequirement, Int) -> Unit,
    onReopenPending: (VehiclePartRequirement) -> Unit,
    onEditRequirement: (VehiclePartRequirement) -> Unit
) {
    if (itemsList.isNotEmpty()) {
        item(key = "ctrl_hdr_$keyPrefix") {
            Text(title, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = accentColor)
        }
        items(itemsList, key = { "ctrl_${keyPrefix}_${it.id}" }) { req ->
            val glass = LocalGlassTheme.current
            val pend = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(0)
            val isSelected = req.id in selectedIds
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            if (isSelectMode) onToggleItemSelection(req.id)
                            else onEditRequirement(req)
                        },
                        onLongClick = { onLongPressItem(req.id) }
                    )
                    .testTag("ctrl_part_card_${req.id}"),
                borderColor = if (isSelected) AkPurplePrimary else accentColor.copy(alpha = 0.35f),
                backgroundColor = if (isSelected) glass.highlightCardBg else glass.cardBackground
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSelectMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleItemSelection(req.id) },
                                modifier = Modifier.size(24.dp).padding(end = 6.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(req.partName, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "Req ${req.requiredQuantity} • Ord ${req.orderedQuantity} • Rec ${req.receivedQuantity} • Inst ${req.installedQuantity}",
                                fontSize = 11.sp,
                                color = glass.subtleText
                            )
                            if (req.preferredSupplier.isNotBlank()) {
                                Text("Supplier: ${req.preferredSupplier}", fontSize = 10.sp, color = AkPurplePrimary)
                            }
                        }
                        if (!req.priority.equals("Normal", ignoreCase = true)) {
                            PriorityBadge(req.priority, modifier = Modifier.padding(end = 4.dp))
                        }
                        IconButton(onClick = { onEditRequirement(req) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Part", tint = AkPurplePrimary, modifier = Modifier.size(16.dp))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (pend > 0) {
                            if (req.status == "PENDING") {
                                OutlinedButton(
                                    onClick = { onMarkOrdered(req) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, StatusYellowOrdered)
                                ) {
                                    Text("Mark Ordered", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusYellowOrdered, maxLines = 1)
                                }
                            }
                            Button(
                                onClick = { onMarkReceivedQuick(req) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text("Mark Received", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            IconButton(onClick = { onReceive(req) }, modifier = Modifier.size(38.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = "Receive Invoice", tint = AkOrangeAccent, modifier = Modifier.size(18.dp))
                            }
                        } else if (req.receivedQuantity > req.installedQuantity) {
                            val installQty = (req.requiredQuantity - req.installedQuantity).coerceAtLeast(1)
                            Button(
                                onClick = { onMarkInstalled(req, installQty) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text("Mark Installed ($installQty)", fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onReopenPending(req) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                Text("Reopen Pending", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusRedPending, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.vehicleExpensesTabItems(
    expenses: List<Expense>,
    context: android.content.Context,
    onAddExpense: () -> Unit,
    onEditExpense: (Expense) -> Unit,
    onViewReceipt: (Expense) -> Unit
) {
    item(key = "exp_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("DIRECT VEHICLE EXPENSES", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkOrangeAccent)
            Button(
                onClick = onAddExpense,
                colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Expense", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (expenses.isEmpty()) {
        item(key = "exp_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("No expenses logged for this vehicle.", modifier = Modifier.padding(16.dp), color = glass.subtleText, fontSize = 12.sp)
            }
        }
    } else {
        items(expenses, key = { "exp_${it.id}" }) { exp ->
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (exp.receiptPhotoUri.isNotBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(exp.receiptPhotoUri)
                                .size(200)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Bill Receipt Photo",
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onViewReceipt(exp) },
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(exp.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${exp.category} • ${exp.date} (${exp.paymentMode})", fontSize = 11.sp, color = glass.subtleText)
                        if (exp.receiptPhotoUri.isNotBlank()) {
                            Text("Tap photo to view bill receipt", fontSize = 10.sp, color = AkPurplePrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(PdfGenerator.formatInr(exp.amount), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFFDC2626))
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = { onEditExpense(exp) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Expense", tint = AkPurplePrimary, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.vehiclePaymentsTabItems(
    payments: List<CustomerPayment>,
    onAddPayment: () -> Unit
) {
    item(key = "pay_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CUSTOMER RECOVERIES & ADVANCES", fontSize = 12.sp, fontWeight = FontWeight.Black, color = StatusGreenInstalled)
            Button(
                onClick = onAddPayment,
                colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Record Payment", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (payments.isEmpty()) {
        item(key = "pay_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("No customer payments received yet.", modifier = Modifier.padding(16.dp), color = glass.subtleText, fontSize = 12.sp)
            }
        }
    } else {
        items(payments, key = { "pay_${it.id}" }) { pay ->
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(pay.receiptNumber.ifEmpty { "Receipt" }, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("${pay.date} • ${pay.paymentMode}", fontSize = 11.sp, color = glass.subtleText)
                    }
                    Text(PdfGenerator.formatInr(pay.amount), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = StatusGreenInstalled)
                }
            }
        }
    }
}

private fun LazyListScope.vehicleReceivingLogsTabItems(logs: List<PartReceivingLog>) {
    item(key = "log_header") {
        Text("AUDIT RECEIVING TIMELINE", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
    }

    if (logs.isEmpty()) {
        item(key = "log_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("No parts receiving transactions recorded yet.", modifier = Modifier.padding(16.dp), color = glass.subtleText, fontSize = 12.sp)
            }
        }
    } else {
        items(logs, key = { "log_${it.id}" }) { log ->
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = log.partName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("+${log.receivedQuantity} Units", fontWeight = FontWeight.Bold, color = Color(0xFF2563EB))
                    }
                    Text("Supplier: ${log.supplier} • Invoice: ${log.invoiceNumber.ifEmpty { "N/A" }}", fontSize = 11.sp, color = glass.subtleText)
                    Text("Date: ${log.actualReceivedDate} • Condition: ${log.partCondition}", fontSize = 11.sp, color = glass.subtleText)
                    if (log.remarks.isNotEmpty()) {
                        Text("Note: ${log.remarks}", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

// Modal Dialogs for Receiving, Expenses, Payments
@Composable
fun ReceivePartsModal(
    requirement: VehiclePartRequirement,
    viewModel: GarageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val remaining = (requirement.requiredQuantity - requirement.receivedQuantity).coerceAtLeast(1)

    val todayFormatted = remember { SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date()) }
    var newQuantity by remember { mutableStateOf(remaining.toString()) }
    var supplier by remember { mutableStateOf(requirement.preferredSupplier.ifEmpty { "Amravati Auto Spares" }) }
    var invoiceNumber by remember { mutableStateOf("") }
    var invoiceDate by remember { mutableStateOf(todayFormatted) }
    var actualReceivedDate by remember { mutableStateOf(todayFormatted) }
    var purchasePrice by remember { mutableStateOf(requirement.purchasePrice.toString()) }
    var condition by remember { mutableStateOf("Good") }
    var remarks by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("RECEIVE SPARE PARTS", fontWeight = FontWeight.Black, fontSize = 15.sp, color = AkOrangeAccent)
                Text("${requirement.partName} (${requirement.oemNumber})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Text("Required: ${requirement.requiredQuantity} | Already Received: ${requirement.receivedQuantity} | Remaining: $remaining", fontSize = 11.sp)

                OutlinedTextField(
                    value = newQuantity,
                    onValueChange = { newQuantity = it.filter(Char::isDigit) },
                    label = { Text("New Receiving Qty") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                OutlinedTextField(
                    value = supplier,
                    onValueChange = { supplier = it },
                    label = { Text("Supplier Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = invoiceNumber,
                        onValueChange = { invoiceNumber = it },
                        label = { Text("Invoice No.") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    OutlinedTextField(
                        value = purchasePrice,
                        onValueChange = { purchasePrice = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Rate (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Condition / Remarks") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Button(
                    onClick = {
                        val qty = (newQuantity.toIntOrNull() ?: 0)
                        if (qty <= 0) {
                            Toast.makeText(context, "Enter a valid quantity (1 or more)", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val price = (purchasePrice.toDoubleOrNull() ?: requirement.purchasePrice).coerceAtLeast(0.0)
                        viewModel.receiveParts(
                            requirementId = requirement.id,
                            vehicleId = requirement.vehicleId,
                            registrationNumber = requirement.registrationNumber,
                            partName = requirement.partName,
                            oemNumber = requirement.oemNumber,
                            supplier = supplier,
                            invoiceNumber = invoiceNumber,
                            invoiceDate = invoiceDate,
                            actualReceivedDate = actualReceivedDate,
                            newReceivingQuantity = qty,
                            purchasePrice = price,
                            partCondition = condition,
                            receivedBy = "AK Motors Staff",
                            remarks = remarks
                        ) {
                            Toast.makeText(context, "Part receiving recorded!", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Confirm Receipt & Update Stock", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AddExpenseModal(
    vehicleId: String?,
    vehicleReg: String?,
    viewModel: GarageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Paint & Materials") }
    var amount by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Cash") }
    var remarks by remember { mutableStateOf("") }
    var receiptPhotoUri by remember { mutableStateOf("") }

    val receiptSourcePicker = rememberImageSourcePicker(
        title = "Attach Bill / Receipt Photo"
    ) { uri ->
        scope.launch {
            val persisted = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, uri, "expense_photos", "exp")
            } ?: uri.toString()
            receiptPhotoUri = persisted
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("LOG VEHICLE EXPENSE", fontWeight = FontWeight.Black, fontSize = 15.sp, color = Color(0xFFDC2626))

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Expense Title (e.g. Dupont Primer)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = mode,
                        onValueChange = { mode = it },
                        label = { Text("Mode (Cash/UPI)") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category (Towing, RTO, Paint, Labour)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks / Bill No.") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                // Bill / Receipt Photo Attachment
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (receiptPhotoUri.isNotBlank()) {
                        AsyncImage(
                            model = receiptPhotoUri,
                            contentDescription = "Receipt Preview",
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            receiptSourcePicker.launchChooser()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp), tint = AkPurplePrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (receiptPhotoUri.isBlank()) "Attach Bill / Receipt Photo" else "Change Bill Photo",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (receiptPhotoUri.isNotBlank()) {
                        IconButton(onClick = { receiptPhotoUri = "" }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Photo", tint = Color(0xFFDC2626))
                        }
                    }
                }

                Button(
                    onClick = {
                        val amt = amount.toDoubleOrNull() ?: 0.0
                        if (title.isBlank() || amt <= 0.0) {
                            Toast.makeText(context, "Enter expense title and amount", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        viewModel.addExpense(
                            Expense(
                                vehicleId = vehicleId,
                                vehicleRegistration = vehicleReg,
                                title = title.trim(),
                                category = category.trim(),
                                amount = amt,
                                date = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).format(java.util.Date()),
                                paymentMode = mode.trim(),
                                remarks = remarks.trim(),
                                receiptPhotoUri = receiptPhotoUri
                            )
                        )
                        Toast.makeText(context, "Expense saved with details!", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save Expense", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AddVehiclePartRequirementModal(
    vehicle: Vehicle,
    estimateNumber: String,
    viewModel: GarageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var partName by remember { mutableStateOf("") }
    var oemNumber by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var rate by remember { mutableStateOf("") }
    var supplier by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf("Normal") }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("ADD SPARE PART TO CHECKLIST", fontWeight = FontWeight.Black, fontSize = 14.sp, color = AkPurplePrimary)
                Text("${vehicle.registrationNumber} • ${vehicle.make} ${vehicle.model}", fontSize = 11.5.sp, color = AkOrangeAccent, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                    value = partName,
                    onValueChange = { partName = it },
                    label = { Text("Part Name *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = oemNumber,
                    onValueChange = { oemNumber = it },
                    label = { Text("OEM Part Number") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = it.filter(Char::isDigit) },
                        label = { Text("Required Qty") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = rate,
                        onValueChange = { rate = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Price (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = supplier,
                    onValueChange = { supplier = it },
                    label = { Text("Preferred Supplier") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("VOR", "Urgent", "High", "Normal").forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = {
                                Text(
                                    p,
                                    fontSize = 11.sp,
                                    fontWeight = if (p == "VOR") FontWeight.Black else FontWeight.SemiBold
                                )
                            },
                            colors = if (p == "VOR") {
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
                Button(
                    onClick = {
                        if (partName.isBlank()) {
                            Toast.makeText(context, "Part name is required", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val priceVal = rate.toDoubleOrNull() ?: 0.0
                        viewModel.addRequirement(
                            VehiclePartRequirement(
                                vehicleId = vehicle.id,
                                registrationNumber = vehicle.registrationNumber,
                                makeAndModel = "${vehicle.make} ${vehicle.model}",
                                estimateNumber = estimateNumber.ifBlank { "MANUAL" },
                                partName = partName.trim(),
                                oemNumber = oemNumber.trim().ifBlank { "N/A" },
                                requiredQuantity = (qty.toIntOrNull() ?: 1).coerceAtLeast(1),
                                purchasePrice = priceVal,
                                sellingPrice = priceVal,
                                status = "PENDING",
                                preferredSupplier = supplier.trim(),
                                priority = priority
                            )
                        )
                        Toast.makeText(context, "Part added to checklist!", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Add to Vehicle Checklist", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AddCustomerPaymentModal(
    vehicleId: String,
    vehicleReg: String,
    viewModel: GarageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var amount by remember { mutableStateOf("") }
    var receiptNumber by remember { mutableStateOf("RCP-${System.currentTimeMillis().toString().takeLast(4)}") }
    var mode by remember { mutableStateOf("UPI") }
    var notes by remember { mutableStateOf("Estimate payment") }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("RECORD CUSTOMER PAYMENT", fontWeight = FontWeight.Black, fontSize = 15.sp, color = StatusGreenInstalled)

                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Amount Received (₹) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                OutlinedTextField(
                    value = receiptNumber,
                    onValueChange = { receiptNumber = it },
                    label = { Text("Receipt / Ref Number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                OutlinedTextField(
                    value = mode,
                    onValueChange = { mode = it },
                    label = { Text("Payment Mode (UPI, Cash, Bank Transfer)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Button(
                    onClick = {
                        val amt = amount.toDoubleOrNull() ?: 0.0
                        if (amt <= 0.0) {
                            Toast.makeText(context, "Enter a valid payment amount above ₹0", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val todayStr = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
                        viewModel.addCustomerPayment(
                            CustomerPayment(
                                vehicleId = vehicleId,
                                vehicleRegistration = vehicleReg,
                                amount = amt,
                                date = todayStr,
                                paymentMode = mode.trim().ifBlank { "Cash" },
                                receiptNumber = receiptNumber.trim(),
                                notes = notes.trim()
                            )
                        )
                        Toast.makeText(context, "Payment recorded", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save Payment", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DeliveryGatePassDialog(
    vehicle: Vehicle,
    pendingPartsCount: Int,
    onDismiss: () -> Unit,
    onGenerate: (String, List<Pair<String, Boolean>>) -> Unit
) {
    val defaultChecks = remember {
        mutableStateListOf(
            "All replaced OEM parts & fitment inspected" to (pendingPartsCount == 0),
            "Road test, wheel alignment & braking verified" to true,
            "Paint finish, body gap & washing completed" to true,
            "Original RC / Insurance docs & spare key handed over" to vehicle.rcAvailable,
            "Final estimate payment & settlement confirmed" to true
        )
    }
    var notes by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DELIVERY GATE PASS",
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            color = Color(0xFF047857)
                        )
                        Text(
                            text = "${vehicle.registrationNumber} • ${vehicle.make} ${vehicle.model}",
                            fontSize = 11.5.sp,
                            color = AkPurplePrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                if (pendingPartsCount > 0) {
                    val gateGlass = LocalGlassTheme.current
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (gateGlass.isDark) Color(0xFFD97706).copy(alpha = 0.16f) else Color(0xFFFEF3C7))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "Note: $pendingPartsCount part requirement(s) are still marked pending.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (gateGlass.isDark) Color(0xFFFCD34D) else Color(0xFF92400E)
                        )
                    }
                }

                Text("Handover Verification Checklist", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                defaultChecks.forEachIndexed { idx, (label, checked) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { defaultChecks[idx] = label to !checked }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { defaultChecks[idx] = label to it }
                        )
                        Text(label, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Handover Notes / Odometer / Remarks") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    maxLines = 3
                )

                Button(
                    onClick = { onGenerate(notes.trim(), defaultChecks.toList()) },
                    modifier = Modifier.fillMaxWidth().testTag("confirm_generate_gate_pass_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Generate Gate Pass PDF", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun VehicleBillDialog(
    vehicle: Vehicle,
    estimateBundles: List<PdfGenerator.VehicleBillEstimateBundle>,
    defaultSelectedEstimateIds: Set<String>,
    expenses: List<Expense>,
    usedParts: List<UsedCarPart>,
    payments: List<CustomerPayment>,
    onDismiss: () -> Unit,
    onGeneratePdf: (
        selectedEstimateIds: Set<String>,
        includeExpenses: Boolean,
        includeUsedParts: Boolean,
        billNotes: String
    ) -> Unit,
    onSendWhatsApp: (
        totals: PdfGenerator.VehicleBillTotals,
        estimateNumbers: List<String>,
        expensesCount: Int,
        usedPartsCount: Int
    ) -> Unit
) {
    val glass = LocalGlassTheme.current
    var selectedEstIds by remember(defaultSelectedEstimateIds) {
        mutableStateOf(defaultSelectedEstimateIds)
    }
    var includeExpenses by remember { mutableStateOf(true) }
    var includeUsedParts by remember { mutableStateOf(true) }
    var billNotes by remember { mutableStateOf("") }

    val selectedBundles = estimateBundles.filter { it.estimate.id in selectedEstIds }
    val activeExpenses = if (includeExpenses) expenses else emptyList()
    val activeUsedParts = if (includeUsedParts) usedParts else emptyList()
    val totals = PdfGenerator.computeVehicleBillTotals(
        estimateBundles = selectedBundles,
        expenses = activeExpenses,
        usedParts = activeUsedParts,
        payments = payments
    )

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VEHICLE BILL COPY",
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            color = AkPurplePrimary
                        )
                        Text(
                            text = "${vehicle.registrationNumber} • ${vehicle.make} ${vehicle.model}",
                            fontSize = 11.5.sp,
                            color = glass.subtleText,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Section 1: Estimates selection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "1. ESTIMATE AMOUNT (${selectedBundles.size}/${estimateBundles.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        color = AkPurplePrimary
                    )
                    if (estimateBundles.size > 1) {
                        TextButton(
                            onClick = {
                                selectedEstIds = if (selectedEstIds.size == estimateBundles.size) {
                                    emptySet()
                                } else {
                                    estimateBundles.map { it.estimate.id }.toSet()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = if (selectedEstIds.size == estimateBundles.size) "Clear" else "Select All",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (estimateBundles.isEmpty()) {
                    Text(
                        text = "No saved estimates for this vehicle (₹0).",
                        fontSize = 11.sp,
                        color = glass.subtleText
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        estimateBundles.forEach { bundle ->
                            val isChecked = bundle.estimate.id in selectedEstIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isChecked) glass.highlightCardBg else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    .clickable {
                                        selectedEstIds = if (isChecked) {
                                            selectedEstIds - bundle.estimate.id
                                        } else {
                                            selectedEstIds + bundle.estimate.id
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selectedEstIds = if (checked) {
                                            selectedEstIds + bundle.estimate.id
                                        } else {
                                            selectedEstIds - bundle.estimate.id
                                        }
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bundle.estimate.estimateNumber,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${bundle.estimate.estimateDate} • ${bundle.estimate.estimateStatus} • ${bundle.items.size} parts",
                                        fontSize = 10.sp,
                                        color = glass.subtleText
                                    )
                                }
                                Text(
                                    text = PdfGenerator.formatInr(bundle.estimateTotal),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = AkPurplePrimary
                                )
                            }
                        }
                    }
                }

                // Section 2: Direct Expenses toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .clickable { includeExpenses = !includeExpenses }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "2. Direct Expenses (${expenses.size})",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = PdfGenerator.formatInr(expenses.sumOf { it.amount }),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = AkOrangeAccent
                        )
                    }
                    Switch(
                        checked = includeExpenses,
                        onCheckedChange = { includeExpenses = it }
                    )
                }

                // Section 3: Used Car Parts toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .clickable { includeUsedParts = !includeUsedParts }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "3. Used Car Parts (${usedParts.size})",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = PdfGenerator.formatInr(usedParts.sumOf { it.agreedPrice }),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF047857)
                        )
                    }
                    Switch(
                        checked = includeUsedParts,
                        onCheckedChange = { includeUsedParts = it }
                    )
                }

                // Summary Box (1 + 2 + 3)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(glass.highlightCardBg)
                        .border(1.dp, AkPurplePrimary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("1. Estimate Amount:", fontSize = 11.sp, color = glass.subtleText)
                            Text(PdfGenerator.formatInr(totals.estimateAmount), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("2. Direct Expenses:", fontSize = 11.sp, color = glass.subtleText)
                            Text(PdfGenerator.formatInr(totals.expensesAmount), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("3. Used Car Parts:", fontSize = 11.sp, color = glass.subtleText)
                            Text(PdfGenerator.formatInr(totals.usedPartsAmount), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider(color = AkPurplePrimary.copy(alpha = 0.25f), thickness = 1.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("TOTAL VEHICLE BILL", fontSize = 12.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                            Text(PdfGenerator.formatInr(totals.grandBillTotal), fontSize = 15.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                        }
                        if (totals.paymentsReceived > 0) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Payments Received:", fontSize = 10.5.sp, color = Color(0xFF047857))
                                Text("- ${PdfGenerator.formatInr(totals.paymentsReceived)}", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF047857))
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Net Balance Due:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StatusRedPending)
                                Text(PdfGenerator.formatInr(totals.balanceDue), fontSize = 11.sp, fontWeight = FontWeight.Black, color = StatusRedPending)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = billNotes,
                    onValueChange = { billNotes = it },
                    label = { Text("Bill Remarks / Delivery Notes (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    maxLines = 2
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onSendWhatsApp(
                                totals,
                                selectedBundles.map { it.estimate.estimateNumber },
                                activeExpenses.size,
                                activeUsedParts.size
                            )
                        },
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("vehicle_bill_whatsapp_btn"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF15803D))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF15803D))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("WhatsApp", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            onGeneratePdf(
                                selectedEstIds,
                                includeExpenses,
                                includeUsedParts,
                                billNotes.trim()
                            )
                        },
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("confirm_generate_vehicle_bill_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Bill Copy PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}


