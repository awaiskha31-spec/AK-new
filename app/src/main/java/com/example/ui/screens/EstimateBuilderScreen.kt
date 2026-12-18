package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.entity.Estimate
import com.example.data.entity.EstimateItem
import com.example.data.entity.OemPart
import com.example.data.entity.UploadedPartsBatch
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.*
import com.example.util.EstimateAuditResult
import com.example.util.EstimateDraftHelper
import com.example.util.EstimateDraftSnapshot
import com.example.util.EstimateIssueSeverity
import com.example.util.EstimateIssueType
import com.example.util.EstimateRowIssue
import com.example.util.PartsDocumentHelper
import com.example.util.SinglePriceEstimateRow
import com.example.util.WhatsAppHelper
import com.example.util.nextEstimateRowKey
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateBuilderScreen(
    viewModel: GarageViewModel,
    vehicleId: String? = null,
    estimateId: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBack() }

    val isEditingExisting = estimateId != null

    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val existingEstimates by viewModel.estimates.collectAsStateWithLifecycle()
    val oemParts by viewModel.oemParts.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    fun computeUniqueEstimateNumber(regNo: String): String {
        val safeReg = regNo.replace(" ", "").uppercase().ifBlank { "MH27" }
        val prefix = "AKM_EST_${safeReg}_"
        val usedNumbers = existingEstimates.map { it.estimateNumber.uppercase() }.toSet() +
            existingEstimates.map { it.id.uppercase() }.toSet()
        val maxSeq = usedNumbers.mapNotNull { num ->
            if (num.startsWith(prefix)) num.removePrefix(prefix).toIntOrNull() else null
        }.maxOrNull() ?: 0
        var seq = maxSeq + 1
        while ("$prefix${seq.toString().padStart(3, '0')}" in usedNumbers) {
            seq++
        }
        return "$prefix${seq.toString().padStart(3, '0')}"
    }

    // Vehicle Selection
    var selectedVehicleId by remember {
        mutableStateOf(vehicleId ?: vehicles.firstOrNull()?.id ?: "")
    }
    val currentVehicle = vehicles.find { it.id == selectedVehicleId }

    // Estimate Meta Fields
    var estimateNumber by remember {
        mutableStateOf(
            estimateId ?: computeUniqueEstimateNumber(currentVehicle?.registrationNumber ?: "MH27")
        )
    }
    var estimateDate by remember {
        mutableStateOf(SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date()))
    }
    var customerName by remember { mutableStateOf(currentVehicle?.sellerName ?: "") }
    var customerMobile by remember { mutableStateOf(currentVehicle?.sellerMobile ?: "") }
    var estimateStatus by remember { mutableStateOf("Finalized") }
    var remarks by remember { mutableStateOf("") }

    // Workshop Charges (clean 0 start for new estimates)
    var labourCharges by remember { mutableStateOf("0") }
    var dentingCharges by remember { mutableStateOf("0") }
    var paintingCharges by remember { mutableStateOf("0") }
    var mechanicalCharges by remember { mutableStateOf("0") }
    var otherCharges by remember { mutableStateOf("0") }
    var discount by remember { mutableStateOf("0") }

    // Items list (Single Rate only) & Undo/Redo history stacks
    val items = remember { mutableStateListOf<SinglePriceEstimateRow>() }
    val undoStack = remember { mutableStateListOf<EstimateDraftSnapshot>() }
    val redoStack = remember { mutableStateListOf<EstimateDraftSnapshot>() }
    var lastTextUndoFieldKey by remember { mutableStateOf<String?>(null) }
    var lastTextUndoTimeMs by remember { mutableLongStateOf(0L) }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    fun captureDraftSnapshot(): EstimateDraftSnapshot = EstimateDraftSnapshot(
        items = items.toList(),
        estimateNumber = estimateNumber,
        estimateDate = estimateDate,
        customerName = customerName,
        customerMobile = customerMobile,
        estimateStatus = estimateStatus,
        remarks = remarks,
        labourCharges = labourCharges,
        dentingCharges = dentingCharges,
        paintingCharges = paintingCharges,
        mechanicalCharges = mechanicalCharges,
        otherCharges = otherCharges,
        discount = discount
    )

    fun restoreDraftSnapshot(snap: EstimateDraftSnapshot) {
        items.clear()
        items.addAll(snap.items)
        estimateNumber = snap.estimateNumber
        estimateDate = snap.estimateDate
        customerName = snap.customerName
        customerMobile = snap.customerMobile
        estimateStatus = snap.estimateStatus
        remarks = snap.remarks
        labourCharges = snap.labourCharges
        dentingCharges = snap.dentingCharges
        paintingCharges = snap.paintingCharges
        mechanicalCharges = snap.mechanicalCharges
        otherCharges = snap.otherCharges
        discount = snap.discount
        lastTextUndoFieldKey = null
        lastTextUndoTimeMs = 0L
    }

    fun recordUndo(textFieldKey: String? = null) {
        val now = System.currentTimeMillis()
        if (textFieldKey != null) {
            val sameFieldBurst = lastTextUndoFieldKey == textFieldKey && (now - lastTextUndoTimeMs) < 900L
            lastTextUndoFieldKey = textFieldKey
            lastTextUndoTimeMs = now
            if (sameFieldBurst && undoStack.isNotEmpty()) {
                redoStack.clear()
                return
            }
        } else {
            lastTextUndoFieldKey = null
            lastTextUndoTimeMs = 0L
        }
        EstimateDraftHelper.pushUndoSnapshot(undoStack, redoStack, captureDraftSnapshot())
    }

    fun performUndo() {
        val target = EstimateDraftHelper.undoSnapshot(captureDraftSnapshot(), undoStack, redoStack)
        if (target != null) {
            restoreDraftSnapshot(target)
            Toast.makeText(context, "Undone (${undoStack.size} left)", Toast.LENGTH_SHORT).show()
        }
    }

    fun performRedo() {
        val target = EstimateDraftHelper.redoSnapshot(captureDraftSnapshot(), undoStack, redoStack)
        if (target != null) {
            restoreDraftSnapshot(target)
            Toast.makeText(context, "Redone (${redoStack.size} left)", Toast.LENGTH_SHORT).show()
        }
    }

    fun addOrMergeParts(incoming: List<SinglePriceEstimateRow>): com.example.util.EstimateMergeAddStats {
        recordUndo()
        val (updated, stats) = EstimateDraftHelper.addOrMergeRows(items.toList(), incoming)
        items.clear()
        items.addAll(updated)
        return stats
    }

    // Ensure initial vehicle & unique estimate number sync once Room loads
    LaunchedEffect(vehicles, existingEstimates, vehicleId) {
        if (selectedVehicleId.isEmpty() && vehicles.isNotEmpty()) {
            val chosen = vehicleId?.let { vid -> vehicles.find { it.id == vid } } ?: vehicles.first()
            selectedVehicleId = chosen.id
            if (!isEditingExisting) {
                estimateNumber = computeUniqueEstimateNumber(chosen.registrationNumber)
                if (customerName.isEmpty()) customerName = chosen.sellerName
                if (customerMobile.isEmpty()) customerMobile = chosen.sellerMobile
            }
        } else if (!isEditingExisting && currentVehicle != null && estimateNumber.isBlank()) {
            estimateNumber = computeUniqueEstimateNumber(currentVehicle.registrationNumber)
        }
    }

    val activeEstimateKey = estimateNumber.trim().ifEmpty { "DRAFT_ESTIMATE" }
    val uploadedBatches by viewModel.getUploadedBatchesForEstimate(activeEstimateKey)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val uploadedEntries by viewModel.getUploadedEntriesForEstimate(activeEstimateKey)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val vehicleRequirements by remember(selectedVehicleId) {
        viewModel.getRequirementsForVehicle(selectedVehicleId)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val requirementVorKeys = remember(vehicleRequirements) {
        PdfGenerator.buildVorPartKeys(vehicleRequirements)
    }

    // Modals & Import State
    var showOemPicker by remember { mutableStateOf(false) }
    var showManualPartModal by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    var showMissingRateOnly by remember { mutableStateOf(false) }
    var showIssuesOnly by remember { mutableStateOf(false) }
    var oemSearchQuery by remember { mutableStateOf("") }
    var partSearchQuery by remember { mutableStateOf("") }
    var savedEstimate by remember { mutableStateOf<Estimate?>(null) }
    var isImportingDoc by remember { mutableStateOf(false) }
    var batchToDelete by remember { mutableStateOf<UploadedPartsBatch?>(null) }

    fun buildCurrentEstimateSnapshot(): Estimate {
        val estId = if (isEditingExisting && !estimateId.isNullOrBlank()) {
            estimateId
        } else {
            estimateNumber.trim().ifEmpty { "AKM_EST_DRAFT" }
        }
        val displayNumber = estimateNumber.trim().ifEmpty { estId }
        return Estimate(
            id = estId,
            estimateNumber = displayNumber,
            vehicleId = currentVehicle?.id ?: selectedVehicleId,
            registrationNumber = currentVehicle?.registrationNumber ?: "MH27",
            makeAndModel = currentVehicle?.let { "${it.make} ${it.model}" } ?: "Workshop Vehicle",
            variant = currentVehicle?.variant ?: "",
            customerName = customerName.trim(),
            customerMobile = customerMobile.trim(),
            estimateDate = estimateDate.trim(),
            estimateStatus = estimateStatus,
            labourCharges = (labourCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            dentingCharges = (dentingCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            paintingCharges = (paintingCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            mechanicalCharges = (mechanicalCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            otherCharges = (otherCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            discount = (discount.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            internalRemarks = remarks.trim()
        )
    }

    fun buildEstimateItemsSnapshot(estId: String, vId: String): List<EstimateItem> {
        return items.map {
            val rateVal = it.rate.toDoubleOrNull() ?: 0.0
            val baseName = it.partName.ifEmpty { "Spare Part" }.trim()
            val persistedName = if (it.quality.isNotBlank() && !baseName.contains(it.quality, ignoreCase = true)) {
                "$baseName (${it.quality.trim()})"
            } else {
                baseName
            }
            EstimateItem(
                estimateId = estId,
                vehicleId = vId,
                partName = persistedName,
                oemNumber = it.oemNumber.ifEmpty { "OEM Genuine" }.trim(),
                quantity = it.quantity,
                purchasePrice = rateVal,
                sellingPrice = rateVal
            )
        }
    }

    fun buildVorKeysForSave(): Set<String> =
        PdfGenerator.buildVorPartKeysFromItems(items.filter { it.isVor }.map { it.partName to it.oemNumber })

    fun buildClearedVorKeysForSave(): Set<String> =
        PdfGenerator.buildVorPartKeysFromItems(items.filter { !it.isVor }.map { it.partName to it.oemNumber })

    fun buildAllActiveVorKeys(): Set<String> {
        val cleared = buildClearedVorKeysForSave()
        val remaining = PdfGenerator.buildVorPartKeys(
            vehicleRequirements.filter {
                !PdfGenerator.isItemVor(it.partName, it.oemNumber, cleared)
            }
        )
        return remaining + buildVorKeysForSave()
    }

    fun handleImportedDocumentUri(uri: android.net.Uri) {
        val targetVehicleId = currentVehicle?.id ?: selectedVehicleId
        isImportingDoc = true
        viewModel.importPartsDocument(
            context = context,
            uri = uri,
            estimateId = activeEstimateKey,
            vehicleId = targetVehicleId
        ) { success, message, batch, savedEntries ->
            isImportingDoc = false
            if (success && batch != null && savedEntries.isNotEmpty()) {
                val addedRows = savedEntries.map { entry ->
                    val (cleanPartName, extractedQuality) = EstimateDraftHelper.extractQualityAndCleanName(entry.partName)
                    SinglePriceEstimateRow(
                        partName = cleanPartName,
                        oemNumber = entry.oemNumber,
                        quality = extractedQuality,
                        quantity = entry.quantity.coerceAtLeast(1),
                        rate = formatCleanNumber(entry.rate),
                        uploadedBatchId = batch.id,
                        uploadedEntryId = entry.id,
                        isVor = PdfGenerator.isItemVor(cleanPartName, entry.oemNumber, requirementVorKeys)
                    )
                }
                val stats = addOrMergeParts(addedRows)
                if (isEditingExisting && currentVehicle != null) {
                    val estSnapshot = buildCurrentEstimateSnapshot()
                    val itemSnapshots = buildEstimateItemsSnapshot(estSnapshot.id, currentVehicle.id)
                    viewModel.saveEstimate(
                        estimate = estSnapshot,
                        items = itemSnapshots,
                        syncRequirements = true,
                        vorPartKeys = buildVorKeysForSave(),
                        clearedVorPartKeys = buildClearedVorKeysForSave()
                    ) { est ->
                        savedEstimate = est
                    }
                }
                val importFeedback = if (stats.mergedIntoExistingCount > 0) {
                    "$message • ${stats.addedNewCount} new, ${stats.mergedIntoExistingCount} duplicate(s) merged"
                } else {
                    message
                }
                Toast.makeText(context, importFeedback, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    val pdfUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) handleImportedDocumentUri(uri)
    }

    val excelUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) handleImportedDocumentUri(uri)
    }

    val imageUploadSourcePicker = rememberImageSourcePicker(
        title = "Scan Parts List Photo"
    ) { uri -> handleImportedDocumentUri(uri) }

    // Preset Common Accident Parts for 1-Tap Quick Add
    val commonAccidentPresets = remember {
        listOf(
            Pair("Front Bumper Assembly", "71711M74L00"),
            Pair("Engine Hood / Bonnet", "5424531002"),
            Pair("Headlight Assembly LH", "5424544015"),
            Pair("Headlight Assembly RH", "5424544016"),
            Pair("Front Fender Panel LH", "5424531050"),
            Pair("Cooling Radiator Assembly", "5424501020"),
            Pair("AC Condenser with Receiver", "97606-M1000"),
            Pair("Airbag Module Kit", "5424599088"),
            Pair("ORVM Mirror Assembly LH", "87610-M1000")
        )
    }

    // Load Existing Estimate Data when editing an estimate!
    LaunchedEffect(estimateId) {
        if (estimateId != null) {
            val existingEst = viewModel.getEstimateByIdImmediate(estimateId)
            if (existingEst != null) {
                selectedVehicleId = existingEst.vehicleId
                estimateNumber = existingEst.estimateNumber
                estimateDate = existingEst.estimateDate
                customerName = existingEst.customerName
                customerMobile = existingEst.customerMobile
                estimateStatus = existingEst.estimateStatus
                labourCharges = formatCleanNumber(existingEst.labourCharges)
                dentingCharges = formatCleanNumber(existingEst.dentingCharges)
                paintingCharges = formatCleanNumber(existingEst.paintingCharges)
                mechanicalCharges = formatCleanNumber(existingEst.mechanicalCharges)
                otherCharges = formatCleanNumber(existingEst.otherCharges)
                discount = formatCleanNumber(existingEst.discount)
                remarks = existingEst.internalRemarks
                savedEstimate = existingEst
            }

            val fetchedItems = viewModel.getEstimateItemsImmediate(estimateId)
            val targetVid = existingEst?.vehicleId ?: selectedVehicleId
            val existingVorKeys = if (targetVid.isNotBlank()) {
                PdfGenerator.buildVorPartKeys(viewModel.getRequirementsForVehicleImmediate(targetVid))
            } else {
                emptySet()
            }
            items.clear()
            if (fetchedItems.isNotEmpty()) {
                fetchedItems.forEach { itm ->
                    val priceVal = if (itm.sellingPrice > 0) itm.sellingPrice else itm.purchasePrice
                    val (cleanName, itemQuality) = EstimateDraftHelper.extractQualityAndCleanName(itm.partName)
                    val matchingEntry = uploadedEntries.find { e ->
                        val (eBase, _) = EstimateDraftHelper.extractQualityAndCleanName(e.partName)
                        (e.partName.equals(itm.partName, ignoreCase = true) ||
                            eBase.equals(cleanName, ignoreCase = true)) &&
                            e.oemNumber.equals(itm.oemNumber, ignoreCase = true)
                    }
                    val entryQuality = matchingEntry?.let { EstimateDraftHelper.extractQualityAndCleanName(it.partName).second }.orEmpty()
                    val itemIsVor = PdfGenerator.isItemVor(cleanName, itm.oemNumber, existingVorKeys)
                    items.add(
                        SinglePriceEstimateRow(
                            id = itm.id,
                            partName = cleanName,
                            oemNumber = itm.oemNumber,
                            quality = itemQuality.ifBlank { entryQuality },
                            quantity = itm.quantity.coerceAtLeast(1),
                            rate = formatCleanNumber(priceVal),
                            uploadedBatchId = matchingEntry?.batchId,
                            uploadedEntryId = matchingEntry?.id,
                            isVor = itemIsVor
                        )
                    )
                }
            }
        }
    }

    // Reconcile uploadedBatchId/uploadedEntryId & quality links once Room Flow emits uploadedEntries
    LaunchedEffect(uploadedEntries) {
        if (uploadedEntries.isNotEmpty() && items.isNotEmpty()) {
            for (i in items.indices) {
                val row = items[i]
                if (row.uploadedBatchId == null || (row.quality.isBlank() && row.uploadedEntryId != null)) {
                    val match = uploadedEntries.find { e ->
                        val (eBase, _) = EstimateDraftHelper.extractQualityAndCleanName(e.partName)
                        e.id == row.uploadedEntryId ||
                            ((e.partName.equals(row.partName, ignoreCase = true) ||
                                eBase.equals(row.partName, ignoreCase = true)) &&
                                e.oemNumber.equals(row.oemNumber, ignoreCase = true))
                    }
                    if (match != null) {
                        val (_, matchQuality) = EstimateDraftHelper.extractQualityAndCleanName(match.partName)
                        items[i] = row.copy(
                            uploadedBatchId = match.batchId,
                            uploadedEntryId = match.id,
                            quality = row.quality.ifBlank { matchQuality }
                        )
                    }
                }
            }
        }
    }

    // Keep unedited rows synced with VOR flags from Parts Checklist / Parts Control Center
    LaunchedEffect(requirementVorKeys) {
        if (items.isNotEmpty()) {
            for (i in items.indices) {
                val row = items[i]
                if (!row.vorManuallyEdited) {
                    val syncedVor = PdfGenerator.isItemVor(row.partName, row.oemNumber, requirementVorKeys)
                    if (row.isVor != syncedVor) {
                        items[i] = row.copy(isVor = syncedVor)
                    }
                }
            }
        }
    }

    // Single Price Calculations (Qty × Rate) cached with derivedStateOf for smooth typing
    val partsTotalAmount by remember {
        derivedStateOf {
            items.sumOf { it.quantity * (it.rate.toDoubleOrNull() ?: 0.0) }
        }
    }

    val totalPartsQty by remember {
        derivedStateOf { items.sumOf { it.quantity } }
    }
    val zeroRateCount by remember {
        derivedStateOf { items.count { (it.rate.toDoubleOrNull() ?: 0.0) <= 0.0 } }
    }
    val mergeableDuplicateCount by remember {
        derivedStateOf { EstimateDraftHelper.countMergeableDuplicateRows(items.toList()) }
    }
    val estimateAudit by remember(currentVehicle?.make, currentVehicle?.model, oemParts) {
        derivedStateOf {
            EstimateDraftHelper.auditEstimateRows(
                rows = items.toList(),
                vehicleMake = currentVehicle?.make.orEmpty(),
                vehicleModel = currentVehicle?.model.orEmpty(),
                oemParts = oemParts
            )
        }
    }

    val labourNum = (labourCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val dentingNum = (dentingCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val paintingNum = (paintingCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val mechanicalNum = (mechanicalCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val otherNum = (otherCharges.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val discountNum = (discount.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)

    val workshopChargesTotal = labourNum + dentingNum + paintingNum + mechanicalNum + otherNum
    val rawSubtotal = partsTotalAmount + workshopChargesTotal
    val discountExceedsSubtotal = discountNum > rawSubtotal && rawSubtotal > 0.0
    val grandEstimateTotal = (rawSubtotal - discountNum).coerceAtLeast(0.0)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (isEditingExisting) "Edit Distribution Estimate" else "Distribution Estimate Builder",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentVehicle?.let { "${it.registrationNumber} • ${it.make} ${it.model}" } ?: "Select Vehicle",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.secondary,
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
                        onClick = { performUndo() },
                        enabled = undoStack.isNotEmpty(),
                        modifier = Modifier.testTag("estimate_undo_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            tint = if (undoStack.isNotEmpty()) MaterialTheme.colorScheme.primary else glass.subtleText.copy(alpha = 0.35f)
                        )
                    }
                    IconButton(
                        onClick = { performRedo() },
                        enabled = redoStack.isNotEmpty(),
                        modifier = Modifier.testTag("estimate_redo_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "Redo",
                            tint = if (redoStack.isNotEmpty()) MaterialTheme.colorScheme.primary else glass.subtleText.copy(alpha = 0.35f)
                        )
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
            modifier = Modifier.fillMaxSize()
        ) {
            // Sticky Live Estimate Totals Strip (Always visible while scrolling long parts lists)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("estimate_sticky_summary_bar"),
                shape = RoundedCornerShape(12.dp),
                color = glass.highlightCardBg,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${items.size} Parts ($totalPartsQty qty) • Parts ${PdfGenerator.formatInr(partsTotalAmount)}",
                            fontSize = 10.5.sp,
                            color = glass.subtleText,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Grand Total: ${PdfGenerator.formatInr(grandEstimateTotal)}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val dupCnt = estimateAudit.duplicateRowKeys.size
                            val misCnt = estimateAudit.mismatchRowKeys.size
                            if (dupCnt > 0 || misCnt > 0) {
                                val badgeSummary = buildList {
                                    if (dupCnt > 0) add("$dupCnt Dup")
                                    if (misCnt > 0) add("$misCnt Mismatch")
                                }.joinToString(" • ")
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (misCnt > 0) Color(0xFFDC2626) else AkOrangeAccent)
                                        .clickable {
                                            showIssuesOnly = true
                                            showMissingRateOnly = false
                                            coroutineScope.launch {
                                                listState.animateScrollToItem(4.coerceAtMost((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)))
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("estimate_sticky_issues_pill")
                                ) {
                                    Text(
                                        text = "⚠ $badgeSummary",
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            coroutineScope.launch {
                                val targetIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                listState.animateScrollToItem(targetIdx)
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                    ) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Summary", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            // Header Info & Vehicle Selector Card
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.foundation.Image(
                                painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.ic_ak_motors_logo),
                                contentDescription = "AK Motors Emblem",
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("AK MOTORS", fontWeight = FontWeight.Black, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(MaterialTheme.colorScheme.secondary)
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    ) {
                                        Text("AMRAVATI", color = MaterialTheme.colorScheme.onSecondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text("Official Distribution & Supplier Estimate • 8788552484", fontSize = 10.sp, color = glass.subtleText)
                            }
                        }

                        HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("VEHICLE & DISTRIBUTION TARGET", fontSize = 11.5.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Single Price Mode (₹)", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }

                        var vehicleExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(
                            expanded = vehicleExpanded,
                            onExpandedChange = { vehicleExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = currentVehicle?.let { "${it.registrationNumber} - ${it.make} ${it.model}" } ?: "Select Vehicle",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Vehicle") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vehicleExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                shape = RoundedCornerShape(10.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = vehicleExpanded,
                                onDismissRequest = { vehicleExpanded = false }
                            ) {
                                vehicles.forEach { v ->
                                    DropdownMenuItem(
                                        text = { Text("${v.registrationNumber} (${v.make} ${v.model})") },
                                        onClick = {
                                            selectedVehicleId = v.id
                                            if (!isEditingExisting) {
                                                estimateNumber = computeUniqueEstimateNumber(v.registrationNumber)
                                                customerName = v.sellerName
                                                customerMobile = v.sellerMobile
                                                savedEstimate = null
                                            }
                                            vehicleExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = estimateNumber,
                                onValueChange = { estimateNumber = it },
                                label = { Text("Estimate No.") },
                                modifier = Modifier.weight(1.25f),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = estimateDate,
                                onValueChange = { estimateDate = it },
                                label = { Text("Date") },
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            estimateDate = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Today,
                                            contentDescription = "Set Today's Date",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customerName,
                                onValueChange = { customerName = it },
                                label = { Text("Recipient / Customer / Insurance") },
                                modifier = Modifier.weight(1.2f),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = customerMobile,
                                onValueChange = { raw ->
                                    customerMobile = raw.filter { it.isDigit() || it == '+' || it == ' ' }.take(15)
                                },
                                label = { Text("Mobile Number") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Estimate Status:", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = glass.subtleText)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("Draft", "Pending Approval", "Finalized", "Approved")) { st ->
                                    FilterChip(
                                        selected = estimateStatus == st,
                                        onClick = {
                                            if (estimateStatus != st) {
                                                recordUndo()
                                                estimateStatus = st
                                            }
                                        },
                                        label = { Text(st, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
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

            // Quick Presets Bar (Advanced Feature: 1-Tap Accident Parts)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "⚡ QUICK ACCIDENT PRESETS (1-TAP ADD)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AkOrangeAccent,
                        letterSpacing = 0.5.sp
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        items(commonAccidentPresets) { preset ->
                            SuggestionChip(
                                onClick = {
                                    val stats = addOrMergeParts(
                                        listOf(
                                            SinglePriceEstimateRow(
                                                partName = preset.first,
                                                oemNumber = preset.second,
                                                quantity = 1,
                                                rate = "4500"
                                            )
                                        )
                                    )
                                    val msg = if (stats.mergedIntoExistingCount > 0) {
                                        "Merged qty into ${preset.first}"
                                    } else {
                                        "Added ${preset.first}"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("+ ${preset.first}", fontSize = 11.sp) },
                                colors = SuggestionChipDefaults.suggestionChipColors(containerColor = glass.cardBackground)
                            )
                        }
                    }
                }
            }

            // Upload & Export Parts List Card (PDF & Excel Formats)
            item(key = "parts_import_export_card") {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "PARTS LIST IMPORT & EXPORT (PDF / EXCEL / IMAGE)",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = AkPurplePrimary
                                )
                                Text(
                                    text = "Auto-fills Part Name, Part Number, Quality, Qty & Rate from Excel (.xlsx/.csv), PDF or Photo",
                                    fontSize = 10.sp,
                                    color = glass.subtleText
                                )
                            }
                            if (isImportingDoc) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = AkOrangeAccent
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = { pdfUploadLauncher.launch(arrayOf("application/pdf")) },
                                enabled = !isImportingDoc,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upload_pdf_parts_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = "Upload PDF", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = {
                                    excelUploadLauncher.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "application/vnd.ms-excel",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "text/tab-separated-values",
                                            "application/octet-stream"
                                        )
                                    )
                                },
                                enabled = !isImportingDoc,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upload_excel_parts_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Default.TableChart, contentDescription = "Upload Excel", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Excel", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = {
                                    imageUploadSourcePicker.launchChooser()
                                },
                                enabled = !isImportingDoc,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upload_image_parts_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Default.DocumentScanner, contentDescription = "Upload Image OCR", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Image", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // Uploaded Files List with Manual Delete & Auto-Sync
                        if (uploadedBatches.isNotEmpty()) {
                            HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)
                            Text(
                                text = "UPLOADED PARTS LISTS (${uploadedBatches.size})",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AkOrangeAccent
                            )

                            uploadedBatches.forEach { batch ->
                                key(batch.id) {
                                    val liveCount = items.count { it.uploadedBatchId == batch.id }
                                        .let { if (it > 0) it else batch.itemCount }
                                    val isPdfFormat = batch.fileFormat.equals("PDF", ignoreCase = true)
                                    val isImageFormat = batch.fileFormat.equals("IMAGE", ignoreCase = true)
                                    val badgeBg = when {
                                        isPdfFormat -> if (glass.isDark) Color(0xFFEF4444).copy(alpha = 0.22f) else Color(0xFFFEE2E2)
                                        isImageFormat -> if (glass.isDark) Color(0xFF0284C7).copy(alpha = 0.22f) else Color(0xFFE0F2FE)
                                        else -> if (glass.isDark) Color(0xFF10B981).copy(alpha = 0.22f) else Color(0xFFD1FAE5)
                                    }
                                    val badgeFg = when {
                                        isPdfFormat -> if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                                        isImageFormat -> if (glass.isDark) Color(0xFF7DD3FC) else Color(0xFF0369A1)
                                        else -> if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(badgeBg)
                                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = batch.fileFormat,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Black,
                                                    color = badgeFg
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = batch.fileName,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$liveCount parts synced to estimate",
                                                    fontSize = 10.sp,
                                                    color = glass.subtleText
                                                )
                                            }
                                        }

                                        IconButton(
                                            onClick = { batchToDelete = batch },
                                            modifier = Modifier
                                                .size(40.dp)
                                                .testTag("delete_uploaded_batch_${batch.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteForever,
                                                contentDescription = "Delete Uploaded List",
                                                tint = Color(0xFFDC2626)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)

                        // Quick Export Both Formats (PDF & Excel .xlsx)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (items.isEmpty()) {
                                        Toast.makeText(context, "Add parts before exporting PDF", Toast.LENGTH_SHORT).show()
                                        return@OutlinedButton
                                    }
                                    val snapEst = buildCurrentEstimateSnapshot()
                                    val snapItems = buildEstimateItemsSnapshot(snapEst.id, snapEst.vehicleId)
                                    val pdfFile = PdfGenerator.generateCustomerEstimatePdf(
                                        context,
                                        snapEst,
                                        snapItems,
                                        buildAllActiveVorKeys()
                                    )
                                    viewModel.navigateTo(Screen.PdfPreview(pdfFile, "Distribution Estimate - ${snapEst.estimateNumber}"))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_pdf_parts_button"),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp), tint = AkPurplePrimary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Export PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = {
                                    if (items.isEmpty()) {
                                        Toast.makeText(context, "Add parts before exporting Excel", Toast.LENGTH_SHORT).show()
                                        return@OutlinedButton
                                    }
                                    val snapEst = buildCurrentEstimateSnapshot()
                                    val snapItems = buildEstimateItemsSnapshot(snapEst.id, snapEst.vehicleId)
                                    viewModel.exportEstimateExcel(context, snapEst, snapItems) { excelFile ->
                                        PartsDocumentHelper.downloadFileToPublicFolder(
                                            context,
                                            excelFile,
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                        )
                                        PartsDocumentHelper.shareFile(
                                            context,
                                            excelFile,
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "Share Estimate Excel Sheet"
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_excel_parts_button"),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color(0xFF047857))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Export Excel (.xlsx)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // Separate Pending Parts PDF & Received Parts PDF for this Vehicle / Estimate
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val snapEst = buildCurrentEstimateSnapshot()
                                    val snapItems = buildEstimateItemsSnapshot(snapEst.id, snapEst.vehicleId)
                                    viewModel.generateVehiclePartsStatusPdf(
                                        context = context,
                                        vehicleId = currentVehicle?.id,
                                        registrationNumber = snapEst.registrationNumber,
                                        makeAndModel = snapEst.makeAndModel,
                                        mode = PdfGenerator.PartsPdfMode.PENDING,
                                        estimateNumber = snapEst.estimateNumber,
                                        customerName = snapEst.customerName,
                                        fallbackEstimateItems = snapItems
                                    ) { pdfFile ->
                                        viewModel.navigateTo(Screen.PdfPreview(pdfFile, "Pending Parts - ${snapEst.registrationNumber}"))
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_pending_parts_pdf_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                            ) {
                                Icon(Icons.Default.PendingActions, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Pending Parts PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }

                            Button(
                                onClick = {
                                    val snapEst = buildCurrentEstimateSnapshot()
                                    val snapItems = buildEstimateItemsSnapshot(snapEst.id, snapEst.vehicleId)
                                    viewModel.generateVehiclePartsStatusPdf(
                                        context = context,
                                        vehicleId = currentVehicle?.id,
                                        registrationNumber = snapEst.registrationNumber,
                                        makeAndModel = snapEst.makeAndModel,
                                        mode = PdfGenerator.PartsPdfMode.RECEIVED,
                                        estimateNumber = snapEst.estimateNumber,
                                        customerName = snapEst.customerName,
                                        fallbackEstimateItems = snapItems
                                    ) { pdfFile ->
                                        viewModel.navigateTo(Screen.PdfPreview(pdfFile, "Received Parts - ${snapEst.registrationNumber}"))
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_received_parts_pdf_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Received Parts PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Parts Section Header + Live Search Filter + Zero-Rate Filter & Clear All
            item(key = "parts_section_header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SPARE PARTS TABLE (${items.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { showManualPartModal = true },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("add_manual_part_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Manual Add", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = { showOemPicker = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("OEM Catalogue", fontSize = 11.sp)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            item(key = "filter_all") {
                                FilterChip(
                                    selected = !showMissingRateOnly && !showIssuesOnly,
                                    onClick = {
                                        showMissingRateOnly = false
                                        showIssuesOnly = false
                                    },
                                    label = { Text("All (${items.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                            if (estimateAudit.totalIssueRowCount > 0 || showIssuesOnly) {
                                item(key = "filter_issues") {
                                    FilterChip(
                                        selected = showIssuesOnly,
                                        onClick = {
                                            showIssuesOnly = !showIssuesOnly
                                            if (showIssuesOnly) showMissingRateOnly = false
                                        },
                                        label = {
                                            Text(
                                                "Issues (${estimateAudit.totalIssueRowCount})",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.WarningAmber,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(0xFFDC2626),
                                            selectedLabelColor = Color.White,
                                            selectedLeadingIconColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("estimate_filter_issues_chip")
                                    )
                                }
                            }
                            if (zeroRateCount > 0 || showMissingRateOnly) {
                                item(key = "filter_missing") {
                                    FilterChip(
                                        selected = showMissingRateOnly,
                                        onClick = {
                                            showMissingRateOnly = !showMissingRateOnly
                                            if (showMissingRateOnly) showIssuesOnly = false
                                        },
                                        label = { Text("Missing ($zeroRateCount)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = StatusRedPending,
                                            selectedLabelColor = Color.White
                                        )
                                    )
                                }
                            }
                            if (mergeableDuplicateCount > 0) {
                                item(key = "merge_btn") {
                                    FilledTonalButton(
                                        onClick = {
                                            recordUndo()
                                            val (merged, collapsed) = EstimateDraftHelper.mergeExistingDuplicates(items.toList())
                                            items.clear()
                                            items.addAll(merged)
                                            Toast.makeText(
                                                context,
                                                "Merged $collapsed duplicate row(s)",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = AkOrangeAccent.copy(alpha = 0.18f),
                                            contentColor = AkOrangeAccent
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .height(34.dp)
                                            .testTag("estimate_merge_duplicates_btn")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Merge ($mergeableDuplicateCount)", fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                        }
                        if (items.isNotEmpty()) {
                            TextButton(
                                onClick = { showClearAllDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color(0xFFDC2626))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Clear All", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDC2626))
                            }
                        }
                    }

                    // Prominent Duplicate & Mismatch Alert Banner
                    val dupRowCount = estimateAudit.duplicateRowKeys.size
                    val mismatchRowCount = estimateAudit.mismatchRowKeys.size
                    if (dupRowCount > 0 || mismatchRowCount > 0) {
                        val isErrorSeverity = estimateAudit.hasBlockingOrCriticalMismatch
                        val bannerBorder = if (isErrorSeverity) Color(0xFFDC2626) else AkOrangeAccent
                        val bannerBg = if (isErrorSeverity) {
                            if (glass.isDark) Color(0xFFDC2626).copy(alpha = 0.16f) else Color(0xFFFEF2F2)
                        } else {
                            if (glass.isDark) AkOrangeAccent.copy(alpha = 0.16f) else Color(0xFFFFF7ED)
                        }
                        val bannerTextColor = if (isErrorSeverity) {
                            if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B)
                        } else {
                            if (glass.isDark) Color(0xFFFDBA74) else Color(0xFF9A3412)
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("estimate_audit_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = bannerBg,
                            border = androidx.compose.foundation.BorderStroke(1.dp, bannerBorder.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isErrorSeverity) Icons.Default.ErrorOutline else Icons.Default.WarningAmber,
                                        contentDescription = "Duplicate or Mismatch Warning",
                                        tint = bannerBorder,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        val headline = buildList {
                                            if (dupRowCount > 0) add("$dupRowCount Duplicate Row(s)")
                                            if (mismatchRowCount > 0) add("$mismatchRowCount Mismatch / Conflict(s)")
                                        }.joinToString(" • ")
                                        Text(
                                            text = headline,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black,
                                            color = bannerTextColor
                                        )
                                        Text(
                                            text = "Duplicate parts, vehicle/OEM mismatches, or conflicting rates are highlighted on the cards below.",
                                            fontSize = 10.5.sp,
                                            color = glass.subtleText
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (mergeableDuplicateCount > 0) {
                                        Button(
                                            onClick = {
                                                recordUndo()
                                                val (merged, collapsed) = EstimateDraftHelper.mergeExistingDuplicates(items.toList())
                                                items.clear()
                                                items.addAll(merged)
                                                Toast.makeText(
                                                    context,
                                                    "Merged $collapsed duplicate row(s)",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Merge Duplicates", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            showIssuesOnly = !showIssuesOnly
                                            if (showIssuesOnly) showMissingRateOnly = false
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, bannerBorder.copy(alpha = 0.65f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text(
                                            text = if (showIssuesOnly) "Show All Parts" else "Filter Issues Only",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = bannerTextColor
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = partSearchQuery,
                        onValueChange = { partSearchQuery = it },
                        placeholder = { Text("Search added parts by Name, OEM No, Quality...", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (partSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { partSearchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear Search", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("estimate_parts_search_input"),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                }
            }

            // Clean Single-Price Parts Table Rows (filtered while keeping real list indices)
            val indexedVisibleItems = items.mapIndexedNotNull { idx, row ->
                val matchesSearch = partSearchQuery.isBlank() ||
                    row.partName.contains(partSearchQuery, ignoreCase = true) ||
                    row.oemNumber.contains(partSearchQuery, ignoreCase = true) ||
                    row.quality.contains(partSearchQuery, ignoreCase = true)
                val matchesRate = !showMissingRateOnly || (row.rate.toDoubleOrNull() ?: 0.0) <= 0.0
                val matchesIssues = !showIssuesOnly || row.rowKey in estimateAudit.issueRowKeys
                if (matchesSearch && matchesRate && matchesIssues) idx to row else null
            }

            items(indexedVisibleItems, key = { (_, item) -> item.rowKey }) { (index, row) ->
                val qty = row.quantity
                val rateVal = row.rate.toDoubleOrNull() ?: 0.0
                val lineTotal = qty * rateVal
                val rowIssues = estimateAudit.issuesByRowKey[row.rowKey].orEmpty()
                val hasRowError = rowIssues.any { it.severity == EstimateIssueSeverity.ERROR }
                val hasRowWarning = rowIssues.isNotEmpty() && !hasRowError
                val rowCardBorder = when {
                    hasRowError -> Color(0xFFDC2626).copy(alpha = 0.65f)
                    hasRowWarning -> AkOrangeAccent.copy(alpha = 0.65f)
                    else -> glass.cardBorder
                }
                val rowCardBg = when {
                    hasRowError -> if (glass.isDark) Color(0xFFDC2626).copy(alpha = 0.08f) else Color(0xFFFEF2F2)
                    hasRowWarning -> if (glass.isDark) AkOrangeAccent.copy(alpha = 0.08f) else Color(0xFFFFFBEB)
                    else -> glass.cardBackground
                }

                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = 2.dp,
                    backgroundColor = rowCardBg,
                    borderColor = rowCardBorder
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "#${index + 1} Item",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val qualityLabel = row.quality.ifBlank { "OEM Genuine" }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .clickable {
                                            recordUndo()
                                            val cycle = listOf("OEM Genuine", "OES", "Aftermarket", "Used / Tested")
                                            val nextIdx = (cycle.indexOfFirst { it.equals(qualityLabel, ignoreCase = true) } + 1) % cycle.size
                                            items[index] = row.copy(quality = cycle[nextIdx])
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = qualityLabel,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (row.isVor) Color(0xFF991B1B) else Color.Transparent)
                                        .border(
                                            width = if (row.isVor) 1.2.dp else 1.dp,
                                            color = if (row.isVor) Color(0xFFFCA5A5) else glass.cardBorder,
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .clickable {
                                            recordUndo()
                                            items[index] = row.copy(
                                                isVor = !row.isVor,
                                                vorManuallyEdited = true
                                            )
                                        }
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                        .testTag("estimate_item_vor_toggle_$index")
                                ) {
                                    Text(
                                        text = "VOR",
                                        fontSize = 9.5.sp,
                                        fontWeight = if (row.isVor) FontWeight.Black else FontWeight.Bold,
                                        letterSpacing = 0.5.sp,
                                        color = if (row.isVor) Color.White else glass.subtleText
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        if (row.quantity > 1) {
                                            recordUndo()
                                            items[index] = row.copy(quantity = row.quantity - 1)
                                        }
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize().size(28.dp)
                                ) {
                                    Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Decrease", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }

                                Text(
                                    text = "Qty: ${row.quantity}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )

                                IconButton(
                                    onClick = {
                                        recordUndo()
                                        items[index] = row.copy(quantity = row.quantity + 1)
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize().size(28.dp)
                                ) {
                                    Icon(Icons.Default.AddCircleOutline, contentDescription = "Increase", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                IconButton(
                                    onClick = {
                                        recordUndo()
                                        items.add(
                                            row.copy(
                                                rowKey = nextEstimateRowKey(),
                                                id = 0
                                            )
                                        )
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize().size(28.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                                }

                                IconButton(
                                    onClick = {
                                        recordUndo()
                                        val removed = items.removeAt(index)
                                        val entryId = removed.uploadedEntryId
                                        if (entryId != null) {
                                            viewModel.deleteUploadedEntry(entryId)
                                        }
                                        if (isEditingExisting && currentVehicle != null) {
                                            val estSnapshot = buildCurrentEstimateSnapshot()
                                            val itemSnapshots = buildEstimateItemsSnapshot(estSnapshot.id, currentVehicle.id)
                                            viewModel.saveEstimate(
                                                estimate = estSnapshot,
                                                items = itemSnapshots,
                                                syncRequirements = true,
                                                vorPartKeys = buildVorKeysForSave(),
                                                clearedVorPartKeys = buildClearedVorKeysForSave()
                                            ) { est ->
                                                savedEstimate = est
                                            }
                                        }
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize().size(32.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        if (rowIssues.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (hasRowError) {
                                            Color(0xFFDC2626).copy(alpha = if (glass.isDark) 0.18f else 0.08f)
                                        } else {
                                            AkOrangeAccent.copy(alpha = if (glass.isDark) 0.18f else 0.10f)
                                        }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("estimate_row_issues_$index"),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    items(rowIssues) { issue ->
                                        val pillColor = when {
                                            issue.severity == EstimateIssueSeverity.ERROR -> Color(0xFFDC2626)
                                            issue.isDuplicateIssue -> AkOrangeAccent
                                            else -> Color(0xFFD97706)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(pillColor)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = issue.badgeLabel,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                color = Color.White,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                rowIssues.forEach { issue ->
                                    Text(
                                        text = "• ${issue.detail}",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (issue.severity == EstimateIssueSeverity.ERROR) {
                                            if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B)
                                        } else {
                                            if (glass.isDark) Color(0xFFFDBA74) else Color(0xFF9A3412)
                                        }
                                    )
                                }
                                val quickFixes = rowIssues.filter {
                                    it.suggestedName != null || it.suggestedOem != null || it.suggestedRate != null
                                }
                                if (quickFixes.isNotEmpty() || (rowIssues.any { it.isDuplicateIssue } && mergeableDuplicateCount > 0)) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        quickFixes.forEach { fixIssue ->
                                            fixIssue.suggestedName?.let { sName ->
                                                item(key = "fix_name_${row.rowKey}_$sName") {
                                                    FilledTonalButton(
                                                        onClick = {
                                                            recordUndo()
                                                            items[index] = row.copy(partName = sName)
                                                        },
                                                        shape = RoundedCornerShape(6.dp),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                        modifier = Modifier.minimumInteractiveComponentSize().height(30.dp)
                                                    ) {
                                                        Text("Use \"$sName\"", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                            fixIssue.suggestedOem?.let { sOem ->
                                                item(key = "fix_oem_${row.rowKey}_$sOem") {
                                                    FilledTonalButton(
                                                        onClick = {
                                                            recordUndo()
                                                            items[index] = row.copy(oemNumber = sOem)
                                                        },
                                                        shape = RoundedCornerShape(6.dp),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                        modifier = Modifier.minimumInteractiveComponentSize().height(30.dp)
                                                    ) {
                                                        Text("Use OEM $sOem", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                            fixIssue.suggestedRate?.let { sRate ->
                                                item(key = "fix_rate_${row.rowKey}_$sRate") {
                                                    FilledTonalButton(
                                                        onClick = {
                                                            recordUndo()
                                                            items[index] = row.copy(rate = sRate)
                                                        },
                                                        shape = RoundedCornerShape(6.dp),
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                        modifier = Modifier.minimumInteractiveComponentSize().height(30.dp)
                                                    ) {
                                                        Text("Use ₹$sRate", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                        if (rowIssues.any { it.isDuplicateIssue } && mergeableDuplicateCount > 0) {
                                            item(key = "fix_merge_${row.rowKey}") {
                                                FilledTonalButton(
                                                    onClick = {
                                                        recordUndo()
                                                        val (merged, collapsed) = EstimateDraftHelper.mergeExistingDuplicates(items.toList())
                                                        items.clear()
                                                        items.addAll(merged)
                                                        Toast.makeText(context, "Merged $collapsed duplicate row(s)", Toast.LENGTH_SHORT).show()
                                                    },
                                                    shape = RoundedCornerShape(6.dp),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.minimumInteractiveComponentSize().height(30.dp)
                                                ) {
                                                    Text("Merge Duplicate", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Part Name & OEM Number
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = row.partName,
                                onValueChange = { newVal ->
                                    recordUndo("row_${row.rowKey}_name")
                                    items[index] = row.copy(partName = newVal)
                                },
                                label = { Text("Part Name") },
                                placeholder = { Text("e.g. Front Bumper") },
                                textStyle = if (row.isVor) LocalTextStyle.current.copy(fontWeight = FontWeight.Bold) else LocalTextStyle.current,
                                modifier = Modifier.weight(1.4f),
                                shape = RoundedCornerShape(8.dp),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = row.oemNumber,
                                onValueChange = { newVal ->
                                    recordUndo("row_${row.rowKey}_oem")
                                    items[index] = row.copy(oemNumber = newVal)
                                },
                                label = { Text("OEM Part No.") },
                                placeholder = { Text("e.g. 5424541001") },
                                modifier = Modifier.weight(1.1f),
                                shape = RoundedCornerShape(8.dp),
                                singleLine = true
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Single Rate (₹) and Auto Calculated Amount
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = row.rate,
                                onValueChange = { newVal ->
                                    recordUndo("row_${row.rowKey}_rate")
                                    items[index] = row.copy(rate = sanitizeDecimalInput(row.rate, newVal))
                                },
                                label = { Text("Rate / Price (₹)") },
                                placeholder = { Text("0") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                trailingIcon = if (row.rate.isNotEmpty() && row.rate != "0") {
                                    {
                                        IconButton(
                                            onClick = {
                                                recordUndo()
                                                items[index] = row.copy(rate = "")
                                            },
                                            modifier = Modifier.minimumInteractiveComponentSize().size(24.dp)
                                        ) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear Rate", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                } else null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                singleLine = true
                            )

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(horizontalAlignment = Alignment.End) {
                                Text("Amount", fontSize = 10.5.sp, color = glass.subtleText)
                                Text(
                                    text = PdfGenerator.formatInr(lineTotal),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black,
                                    color = if (rateVal <= 0.0) StatusRedPending else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Quick Add Manual Part Buttons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showManualPartModal = true },
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.AddCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Manual Part", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            recordUndo()
                            items.add(SinglePriceEstimateRow(partName = "", oemNumber = "", quantity = 1, rate = ""))
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Blank Line", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Workshop Charges (Labour, Denting, Painting, Mechanical, Consumables, Discount)
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "LABOUR & WORKSHOP CHARGES (₹)",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.secondary
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = labourCharges,
                                onValueChange = {
                                    recordUndo("labourCharges")
                                    labourCharges = sanitizeDecimalInput(labourCharges, it)
                                },
                                label = { Text("Labour Charges (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = dentingCharges,
                                onValueChange = {
                                    recordUndo("dentingCharges")
                                    dentingCharges = sanitizeDecimalInput(dentingCharges, it)
                                },
                                label = { Text("Denting Charges (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = paintingCharges,
                                onValueChange = {
                                    recordUndo("paintingCharges")
                                    paintingCharges = sanitizeDecimalInput(paintingCharges, it)
                                },
                                label = { Text("Painting Charges (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = mechanicalCharges,
                                onValueChange = {
                                    recordUndo("mechanicalCharges")
                                    mechanicalCharges = sanitizeDecimalInput(mechanicalCharges, it)
                                },
                                label = { Text("Mechanical & Electrical (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = otherCharges,
                                onValueChange = {
                                    recordUndo("otherCharges")
                                    otherCharges = sanitizeDecimalInput(otherCharges, it)
                                },
                                label = { Text("Consumables / Other (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = discount,
                                onValueChange = {
                                    recordUndo("discount")
                                    discount = sanitizeDecimalInput(discount, it)
                                },
                                label = { Text("Discount (-) (₹)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp)
                            )
                        }

                        if (discountExceedsSubtotal) {
                            Text(
                                text = "Discount exceeds subtotal — Grand Total is floored to ₹0.",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StatusRedPending
                            )
                        }

                        OutlinedTextField(
                            value = remarks,
                            onValueChange = {
                                recordUndo("remarks")
                                remarks = it
                            },
                            label = { Text("Distribution Notes / Terms") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        )
                    }
                }
            }

            // Clean Grand Total Card (Dark & Light theme contrast safe)
            item {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    backgroundColor = glass.highlightCardBg,
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ESTIMATE TOTAL SUMMARY",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Total Spare Parts Cost (${items.size} parts / $totalPartsQty qty):", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                            Text(PdfGenerator.formatInr(partsTotalAmount), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Labour & Workshop Charges:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                            Text(PdfGenerator.formatInr(workshopChargesTotal), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        }

                        if (discountNum > 0) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Discount:", fontSize = 12.sp, color = StatusRedPending)
                                Text("- ${PdfGenerator.formatInr(discountNum)}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = StatusRedPending)
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f), thickness = 1.dp)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("GRAND ESTIMATE TOTAL", fontSize = 13.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                                Text("All Inclusive for Distribution • $estimateStatus", fontSize = 10.5.sp, color = glass.subtleText)
                            }
                            Text(
                                text = PdfGenerator.formatInr(grandEstimateTotal),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val snapEst = buildCurrentEstimateSnapshot()
                                val snapItems = buildEstimateItemsSnapshot(snapEst.id, snapEst.vehicleId)
                                val msg = WhatsAppHelper.buildCustomerEstimateMessage(
                                    snapEst,
                                    snapItems,
                                    buildAllActiveVorKeys()
                                )
                                WhatsAppHelper.openWhatsAppMessage(context, snapEst.customerMobile, msg)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("estimate_whatsapp_summary_btn"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF15803D))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF15803D))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send Quote on WhatsApp", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Save / Update Action Button
            item {
                Button(
                    onClick = {
                        if (currentVehicle == null) {
                            Toast.makeText(context, "Please select a vehicle", Toast.LENGTH_SHORT).show()
                            return@Button
                        }

                        if (items.isEmpty()) {
                            Toast.makeText(context, "Please add at least one spare part", Toast.LENGTH_SHORT).show()
                            return@Button
                        }

                        val finalEstId = if (isEditingExisting && !estimateId.isNullOrBlank()) {
                            estimateId
                        } else {
                            val typed = estimateNumber.trim()
                            val duplicateExists = existingEstimates.any { it.id.equals(typed, ignoreCase = true) }
                            if (typed.isBlank() || duplicateExists) {
                                computeUniqueEstimateNumber(currentVehicle.registrationNumber).also {
                                    estimateNumber = it
                                }
                            } else {
                                typed
                            }
                        }
                        val displayEstNumber = estimateNumber.trim().ifEmpty { finalEstId }

                        val estimate = Estimate(
                            id = finalEstId,
                            estimateNumber = displayEstNumber,
                            vehicleId = currentVehicle.id,
                            registrationNumber = currentVehicle.registrationNumber,
                            makeAndModel = "${currentVehicle.make} ${currentVehicle.model}",
                            variant = currentVehicle.variant,
                            customerName = customerName.trim(),
                            customerMobile = customerMobile.trim(),
                            estimateDate = estimateDate.trim(),
                            estimateStatus = estimateStatus,
                            labourCharges = labourNum,
                            dentingCharges = dentingNum,
                            paintingCharges = paintingNum,
                            mechanicalCharges = mechanicalNum,
                            otherCharges = otherNum,
                            discount = discountNum,
                            internalRemarks = remarks.trim()
                        )

                        val estimateItems = buildEstimateItemsSnapshot(estimate.id, currentVehicle.id)

                        viewModel.saveEstimate(
                            estimate = estimate,
                            items = estimateItems,
                            syncRequirements = true,
                            vorPartKeys = buildVorKeysForSave(),
                            clearedVorPartKeys = buildClearedVorKeysForSave()
                        ) { est ->
                            savedEstimate = est
                            Toast.makeText(context, if (isEditingExisting) "Estimate updated & requirements synced!" else "Estimate created & ready for distribution!", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("save_estimate_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isEditingExisting) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isEditingExisting) "Update Estimate & Refresh PDF" else "Save Estimate & Generate PDF",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Direct Instant PDF & Excel Actions Bar (Dark & Light theme safe)
            savedEstimate?.let { est ->
                item(key = "saved_estimate_share_bar") {
                    val shareAccentColor = if (glass.isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        backgroundColor = glass.warningCardBg,
                        borderColor = Color(0xFFF59E0B)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = shareAccentColor)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "ESTIMATE READY TO SEND (PDF & EXCEL)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    color = shareAccentColor
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.generateCustomerEstimatePdf(
                                            context,
                                            est,
                                            extraVorKeys = buildVorKeysForSave()
                                        ) { file ->
                                            viewModel.navigateTo(Screen.PdfPreview(file, "Distribution Estimate - ${est.estimateNumber}"))
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Preview PDF", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }

                                Button(
                                    onClick = {
                                        viewModel.generateCustomerEstimatePdf(
                                            context,
                                            est,
                                            extraVorKeys = buildVorKeysForSave()
                                        ) { file ->
                                            PdfGenerator.sharePdf(context, file)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Share PDF", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val snapItems = buildEstimateItemsSnapshot(est.id, est.vehicleId)
                                        viewModel.exportEstimateExcel(context, est, snapItems) { excelFile ->
                                            PartsDocumentHelper.downloadFileToPublicFolder(
                                                context,
                                                excelFile,
                                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                            )
                                            PartsDocumentHelper.shareFile(
                                                context,
                                                excelFile,
                                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                "Share Excel Estimate"
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(15.dp), tint = StatusGreenInstalled)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Excel (.xlsx)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StatusGreenInstalled)
                                }
                                Button(
                                    onClick = {
                                        val snapItems = buildEstimateItemsSnapshot(est.id, est.vehicleId)
                                        viewModel.shareEstimateOnWhatsApp(
                                            context,
                                            est,
                                            snapItems,
                                            extraVorKeys = buildVorKeysForSave()
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("saved_estimate_whatsapp_btn"),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("WhatsApp", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val snapItems = buildEstimateItemsSnapshot(est.id, est.vehicleId)
                                        viewModel.generateVehiclePartsStatusPdf(
                                            context = context,
                                            vehicleId = est.vehicleId,
                                            registrationNumber = est.registrationNumber,
                                            makeAndModel = est.makeAndModel,
                                            mode = PdfGenerator.PartsPdfMode.PENDING,
                                            estimateNumber = est.estimateNumber,
                                            customerName = est.customerName,
                                            fallbackEstimateItems = snapItems
                                        ) { file ->
                                            viewModel.navigateTo(Screen.PdfPreview(file, "Pending Parts - ${est.registrationNumber}"))
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Pending PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = {
                                        val snapItems = buildEstimateItemsSnapshot(est.id, est.vehicleId)
                                        viewModel.generateVehiclePartsStatusPdf(
                                            context = context,
                                            vehicleId = est.vehicleId,
                                            registrationNumber = est.registrationNumber,
                                            makeAndModel = est.makeAndModel,
                                            mode = PdfGenerator.PartsPdfMode.RECEIVED,
                                            estimateNumber = est.estimateNumber,
                                            customerName = est.customerName,
                                            fallbackEstimateItems = snapItems
                                        ) { file ->
                                            viewModel.navigateTo(Screen.PdfPreview(file, "Received Parts - ${est.registrationNumber}"))
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Received PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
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

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Clear All Parts?", fontWeight = FontWeight.Black, color = Color(0xFFDC2626)) },
            text = { Text("Remove all ${items.size} spare part line(s) from this estimate draft?") },
            confirmButton = {
                Button(
                    onClick = {
                        recordUndo()
                        items.clear()
                        showMissingRateOnly = false
                        showIssuesOnly = false
                        showClearAllDialog = false
                        Toast.makeText(context, "Cleared parts list (tap Undo to restore)", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Clear All", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Confirm Manual Delete of Uploaded Parts Batch (Auto-updates Estimate Builder)
    batchToDelete?.let { batch ->
        AlertDialog(
            onDismissRequest = { batchToDelete = null },
            title = {
                Text("Delete Uploaded List?", fontWeight = FontWeight.Black, color = Color(0xFFDC2626))
            },
            text = {
                Text(
                    "Deleting '${batch.fileName}' (${batch.fileFormat}) will automatically remove its imported parts from this Estimate Builder and recalculate totals."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        recordUndo()
                        val batchIdToRemove = batch.id
                        val linkedEntries = uploadedEntries.filter { it.batchId == batchIdToRemove }
                        val entryIdsSet = linkedEntries.map { it.id }.toSet()

                        items.removeAll { row ->
                            row.uploadedBatchId == batchIdToRemove ||
                                (row.uploadedEntryId != null && row.uploadedEntryId in entryIdsSet) ||
                                (row.uploadedBatchId == null && linkedEntries.any { e ->
                                    val (eBase, _) = EstimateDraftHelper.extractQualityAndCleanName(e.partName)
                                    (e.partName.equals(row.partName, ignoreCase = true) ||
                                        eBase.equals(row.partName, ignoreCase = true)) &&
                                        e.oemNumber.equals(row.oemNumber, ignoreCase = true)
                                })
                        }

                        viewModel.deleteUploadedBatch(batchIdToRemove) {
                            if (isEditingExisting && currentVehicle != null) {
                                val estSnapshot = buildCurrentEstimateSnapshot()
                                val itemSnapshots = buildEstimateItemsSnapshot(estSnapshot.id, currentVehicle.id)
                                viewModel.saveEstimate(
                                    estimate = estSnapshot,
                                    items = itemSnapshots,
                                    syncRequirements = true,
                                    vorPartKeys = buildVorKeysForSave(),
                                    clearedVorPartKeys = buildClearedVorKeysForSave()
                                ) { est ->
                                    savedEstimate = est
                                }
                            }
                            Toast.makeText(
                                context,
                                "Removed '${batch.fileName}' — Estimate Builder updated!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        batchToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete & Update", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { batchToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // OEM Parts Picker Modal
    if (showOemPicker) {
        val filteredOem = remember(oemParts, oemSearchQuery) {
            oemParts.filter {
                oemSearchQuery.isEmpty() ||
                        it.partName.contains(oemSearchQuery, ignoreCase = true) ||
                        it.oemPartNumber.contains(oemSearchQuery, ignoreCase = true) ||
                        it.vehicleMake.contains(oemSearchQuery, ignoreCase = true) ||
                        it.vehicleModel.contains(oemSearchQuery, ignoreCase = true)
            }
        }

        Dialog(onDismissRequest = { showOemPicker = false }) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(520.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SELECT OEM MASTER PART", fontSize = 13.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                        IconButton(onClick = { showOemPicker = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = oemSearchQuery,
                            onValueChange = { oemSearchQuery = it },
                            placeholder = { Text("Search Part Name, OEM No, Model...") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp)
                        )
                        Button(
                            onClick = {
                                showOemPicker = false
                                showManualPartModal = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Manual", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (filteredOem.isEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("No matching OEM parts found.", color = glass.subtleText, fontSize = 12.5.sp)
                                    Button(
                                        onClick = {
                                            showOemPicker = false
                                            showManualPartModal = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent)
                                    ) {
                                        Text("+ Add \"${oemSearchQuery.ifBlank { "Part" }}\" Manually")
                                    }
                                }
                            }
                        } else {
                            items(filteredOem, key = { it.id }) { part ->
                                GlassCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val chosenRate = if (part.defaultSellingPrice > 0) part.defaultSellingPrice else part.defaultPurchasePrice
                                            val stats = addOrMergeParts(
                                                listOf(
                                                    SinglePriceEstimateRow(
                                                        partName = part.partName,
                                                        oemNumber = part.oemPartNumber,
                                                        quantity = 1,
                                                        rate = formatCleanNumber(chosenRate)
                                                    )
                                                )
                                            )
                                            showOemPicker = false
                                            val feedback = if (stats.mergedIntoExistingCount > 0) {
                                                "Merged qty into existing ${part.partName}"
                                            } else {
                                                "Added ${part.partName}"
                                            }
                                            Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                                        },
                                    elevation = 1.dp
                                ) {
                                    val chosenRate = if (part.defaultSellingPrice > 0) part.defaultSellingPrice else part.defaultPurchasePrice
                                    val pickerIssues = EstimateDraftHelper.previewDraftPartIssues(
                                        partName = part.partName,
                                        oemNumber = part.oemPartNumber,
                                        rateStr = formatCleanNumber(chosenRate),
                                        existingRows = items.toList(),
                                        vehicleMake = currentVehicle?.make.orEmpty(),
                                        vehicleModel = currentVehicle?.model.orEmpty(),
                                        oemParts = oemParts
                                    )
                                    val isInEstimate = pickerIssues.any { it.isDuplicateIssue }
                                    val isVehicleMismatch = currentVehicle != null &&
                                        !EstimateDraftHelper.isCatalogPartMatchingVehicle(part, currentVehicle.make, currentVehicle.model)
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (part.imageUri.isNotBlank()) {
                                                AsyncImage(
                                                    model = part.imageUri,
                                                    contentDescription = part.partName,
                                                    modifier = Modifier
                                                        .size(42.dp)
                                                        .clip(RoundedCornerShape(8.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(part.partName, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                Text("OEM: ${part.oemPartNumber} • ${part.vehicleMake} ${part.vehicleModel}", fontSize = 11.sp, color = glass.subtleText)
                                            }
                                            Text(
                                                text = PdfGenerator.formatInr(chosenRate),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Black,
                                                color = AkPurplePrimary
                                            )
                                        }
                                        if (isInEstimate || isVehicleMismatch) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (isInEstimate) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(AkOrangeAccent)
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text("ALREADY IN ESTIMATE (MERGES QTY)", fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color.White)
                                                    }
                                                }
                                                if (isVehicleMismatch) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(Color(0xFFDC2626))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text("OTHER CAR: ${part.vehicleMake} ${part.vehicleModel}".trim(), fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color.White)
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
        }
    }

    // Manual Part Add Modal Dialog
    if (showManualPartModal) {
        var manualName by remember { mutableStateOf(oemSearchQuery) }
        var manualOem by remember { mutableStateOf("") }
        var manualQuality by remember { mutableStateOf("OEM Genuine") }
        var manualQty by remember { mutableStateOf(1) }
        var manualRate by remember { mutableStateOf("") }
        var manualIsVor by remember { mutableStateOf(false) }
        var saveToCatalogue by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showManualPartModal = false },
            title = {
                Text("Add Manual Spare Part", fontWeight = FontWeight.Black, fontSize = 16.sp, color = MaterialTheme.colorScheme.primary)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = manualName,
                        onValueChange = { manualName = it },
                        label = { Text("Part Name *") },
                        placeholder = { Text("e.g. Front Bumper / Left Fender") },
                        modifier = Modifier.fillMaxWidth().testTag("manual_part_name_input"),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = manualOem,
                        onValueChange = { manualOem = it },
                        label = { Text("Part / OEM Number") },
                        placeholder = { Text("Optional e.g. 5424541001") },
                        modifier = Modifier.fillMaxWidth().testTag("manual_part_oem_input"),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )

                    val draftIssues = remember(manualName, manualOem, manualRate, items.toList(), currentVehicle, oemParts) {
                        EstimateDraftHelper.previewDraftPartIssues(
                            partName = manualName,
                            oemNumber = manualOem,
                            rateStr = manualRate,
                            existingRows = items.toList(),
                            vehicleMake = currentVehicle?.make.orEmpty(),
                            vehicleModel = currentVehicle?.model.orEmpty(),
                            oemParts = oemParts
                        )
                    }
                    if (draftIssues.isNotEmpty()) {
                        val hasCritical = draftIssues.any { it.severity == EstimateIssueSeverity.ERROR }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_part_audit_warning"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (hasCritical) Color(0xFFDC2626).copy(alpha = 0.12f) else AkOrangeAccent.copy(alpha = 0.14f),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (hasCritical) Color(0xFFDC2626).copy(alpha = 0.6f) else AkOrangeAccent.copy(alpha = 0.6f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                draftIssues.forEach { issue ->
                                    Text(
                                        text = "${issue.badgeLabel}: ${issue.detail}",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (issue.severity == EstimateIssueSeverity.ERROR) Color(0xFFDC2626) else Color(0xFFB45309)
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Part Quality:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("OEM Genuine", "OES", "Aftermarket", "Used / Tested")) { q ->
                                FilterChip(
                                    selected = manualQuality == q,
                                    onClick = { manualQuality = q },
                                    label = { Text(q, fontSize = 10.5.sp) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(
                                onClick = { if (manualQty > 1) manualQty-- },
                                modifier = Modifier.minimumInteractiveComponentSize().size(34.dp)
                            ) {
                                Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Decrease Qty", tint = MaterialTheme.colorScheme.primary)
                            }
                            Text(
                                text = "Qty: $manualQty",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            IconButton(
                                onClick = { manualQty++ },
                                modifier = Modifier.minimumInteractiveComponentSize().size(34.dp)
                            ) {
                                Icon(Icons.Default.AddCircleOutline, contentDescription = "Increase Qty", tint = MaterialTheme.colorScheme.primary)
                            }
                        }

                        OutlinedTextField(
                            value = manualRate,
                            onValueChange = { v -> manualRate = sanitizeDecimalInput(manualRate, v) },
                            label = { Text("Rate (₹) *") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("manual_part_rate_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = manualIsVor,
                            onClick = { manualIsVor = !manualIsVor },
                            label = {
                                Text(
                                    text = if (manualIsVor) "VOR (Very Urgent)" else "Mark VOR Priority",
                                    fontSize = 11.sp,
                                    fontWeight = if (manualIsVor) FontWeight.Black else FontWeight.SemiBold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF991B1B),
                                selectedLabelColor = Color.White
                            ),
                            modifier = Modifier.testTag("manual_part_vor_chip")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { saveToCatalogue = !saveToCatalogue }
                    ) {
                        Checkbox(
                            checked = saveToCatalogue,
                            onCheckedChange = { saveToCatalogue = it }
                        )
                        Text("Also save to OEM Parts Catalogue", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (manualName.isBlank()) {
                            Toast.makeText(context, "Please enter Part Name", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val cleanName = manualName.trim()
                        val cleanOem = manualOem.trim().ifEmpty { "MANUAL" }
                        val rateNum = manualRate.toDoubleOrNull() ?: 0.0

                        val stats = addOrMergeParts(
                            listOf(
                                SinglePriceEstimateRow(
                                    partName = cleanName,
                                    oemNumber = cleanOem,
                                    quality = manualQuality,
                                    quantity = manualQty,
                                    rate = if (manualRate.isBlank()) "0" else manualRate.trim(),
                                    isVor = manualIsVor,
                                    vorManuallyEdited = manualIsVor
                                )
                            )
                        )

                        if (saveToCatalogue) {
                            viewModel.addOemPart(
                                OemPart(
                                    vehicleMake = currentVehicle?.make ?: "Universal",
                                    vehicleModel = currentVehicle?.model ?: "All Models",
                                    variant = currentVehicle?.variant ?: "",
                                    partName = cleanName,
                                    oemPartNumber = cleanOem,
                                    category = "Other",
                                    defaultPurchasePrice = rateNum,
                                    defaultSellingPrice = rateNum,
                                    preferredSupplier = "Manual Entry"
                                )
                            )
                        }

                        oemSearchQuery = ""
                        showManualPartModal = false
                        val feedback = if (stats.mergedIntoExistingCount > 0) {
                            "Merged qty (+$manualQty) into existing \"$cleanName\"!"
                        } else {
                            "Added \"$cleanName\" to estimate!"
                        }
                        Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                        coroutineScope.launch {
                            listState.animateScrollToItem((2 + items.size).coerceAtLeast(0))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.testTag("confirm_manual_part_button")
                ) {
                    Text("Add Part", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualPartModal = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

internal fun sanitizeDecimalInput(previous: String, raw: String): String {
    val cleaned = buildString {
        var dotSeen = false
        for (ch in raw) {
            if (ch.isDigit()) append(ch)
            else if (ch == '.' && !dotSeen) {
                dotSeen = true
                append(ch)
            }
        }
    }
    return when {
        previous == "0" && cleaned.length > 1 && !cleaned.startsWith("0.") -> cleaned.removePrefix("0").ifEmpty { "0" }
        else -> cleaned
    }
}

private fun formatCleanNumber(value: Double): String {
    return if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
}
