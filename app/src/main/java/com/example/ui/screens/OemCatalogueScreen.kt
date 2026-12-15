package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.example.data.entity.InventoryStockItem
import com.example.data.entity.OemPart
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.BarcodeScanIconButton
import com.example.ui.components.GlassCard
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.*
import com.example.util.ParsedPartItem
import com.example.util.PartsDocumentHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OemCatalogueScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBack() }

    val oemParts by viewModel.oemParts.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var searchQuery by remember { mutableStateOf("") }
    var selectedMake by remember { mutableStateOf("All") }
    var selectedCategory by remember { mutableStateOf("All") }
    var quickStatusFilter by remember { mutableStateOf("All") } // All, Photo, In Stock, Low Stock

    // Modals & Import states
    var showAddPartDialog by remember { mutableStateOf(false) }
    var partToEdit by remember { mutableStateOf<OemPart?>(null) }
    var partToDelete by remember { mutableStateOf<OemPart?>(null) }
    var zoomedPhotoPart by remember { mutableStateOf<OemPart?>(null) }

    var isParsingUpload by remember { mutableStateOf(false) }
    var pendingImportTitle by remember { mutableStateOf("") }
    var pendingImportFormat by remember { mutableStateOf("") }
    var pendingImportItems by remember { mutableStateOf<List<ParsedPartItem>>(emptyList()) }
    var showImportReviewModal by remember { mutableStateOf(false) }

    fun launchDocumentParse(uri: Uri) {
        isParsingUpload = true
        viewModel.parseOemPartsDocument(context, uri) { result ->
            isParsingUpload = false
            if (result.items.isNotEmpty()) {
                pendingImportTitle = result.fileName
                pendingImportFormat = result.fileFormat
                pendingImportItems = result.items
                showImportReviewModal = true
            } else {
                Toast.makeText(
                    context,
                    result.errorMessage ?: "No spare parts found in ${result.fileName}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val pdfUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) launchDocumentParse(uri) }

    val excelUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) launchDocumentParse(uri) }

    val imageOcrPicker = rememberImageSourcePicker(
        title = "Scan OEM Catalogue Photo"
    ) { uri -> launchDocumentParse(uri) }

    val makes = remember(oemParts) {
        val base = mutableListOf("All", "Tata", "Maruti Suzuki", "Hyundai", "Mahindra", "Honda", "Toyota", "Universal")
        oemParts.map { it.vehicleMake.trim() }
            .filter { it.isNotEmpty() && it !in base }
            .distinct()
            .sorted()
            .forEach { base.add(it) }
        base
    }
    val categories = listOf(
        "All", "Front Bumper", "Rear Bumper", "Bonnet", "Fender", "Headlight",
        "Tail Lamp", "Radiator", "Condenser", "Airbag Parts", "Suspension Parts",
        "Mirror / ORVM", "Engine Parts", "Door Parts", "AC Parts", "Other"
    )
    val statusFilters = listOf("All", "With Photo", "In Stock", "Low Stock")

    val totalSkus = oemParts.size
    val withPhotoCount = remember(oemParts) { oemParts.count { it.imageUri.isNotBlank() } }
    val totalStockUnits = remember(oemParts) { oemParts.sumOf { it.stockQuantity } }

    val filteredParts = remember(oemParts, selectedMake, selectedCategory, quickStatusFilter, searchQuery) {
        oemParts.filter { part ->
            val matchesMake = selectedMake == "All" || part.vehicleMake.equals(selectedMake, ignoreCase = true)
            val matchesCategory = selectedCategory == "All" || part.category.equals(selectedCategory, ignoreCase = true)
            val matchesStatus = when (quickStatusFilter) {
                "With Photo" -> part.imageUri.isNotBlank()
                "In Stock" -> part.stockQuantity > 0
                "Low Stock" -> part.stockQuantity in 0..2
                else -> true
            }
            val matchesSearch = searchQuery.isBlank() ||
                part.partName.contains(searchQuery, ignoreCase = true) ||
                part.oemPartNumber.contains(searchQuery, ignoreCase = true) ||
                part.vehicleModel.contains(searchQuery, ignoreCase = true) ||
                part.vehicleMake.contains(searchQuery, ignoreCase = true) ||
                part.rackLocation.contains(searchQuery, ignoreCase = true) ||
                part.preferredSupplier.contains(searchQuery, ignoreCase = true)

            matchesMake && matchesCategory && matchesStatus && matchesSearch
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("OEM Parts Manager", fontSize = 17.sp, fontWeight = FontWeight.Black)
                        Text("Photos, Bulk PDF/Image Upload & Stock", fontSize = 11.sp, color = AkOrangeAccent)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (filteredParts.isEmpty()) {
                                Toast.makeText(context, "No parts to export", Toast.LENGTH_SHORT).show()
                            } else {
                                val filterLabel = buildString {
                                    if (selectedMake != "All") append(selectedMake)
                                    if (selectedCategory != "All") {
                                        if (isNotEmpty()) append(" • ")
                                        append(selectedCategory)
                                    }
                                }.ifBlank { "All Companies" }
                                viewModel.generateOemCataloguePdf(context, filteredParts, filterLabel) { file ->
                                    viewModel.navigateTo(Screen.PdfPreview(file, "OEM Catalogue - $filterLabel"))
                                }
                            }
                        },
                        modifier = Modifier.testTag("export_oem_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Export OEM PDF", tint = Color(0xFFDC2626))
                    }
                    IconButton(
                        onClick = {
                            if (filteredParts.isEmpty()) {
                                Toast.makeText(context, "No parts to export", Toast.LENGTH_SHORT).show()
                            } else {
                                viewModel.exportOemCatalogueExcel(context, filteredParts) { file ->
                                    PartsDocumentHelper.downloadFileToPublicFolder(
                                        context,
                                        file,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                    )
                                    PartsDocumentHelper.shareFile(
                                        context,
                                        file,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "Share OEM Master Catalogue (.xlsx)"
                                    )
                                }
                            }
                        },
                        modifier = Modifier.testTag("export_oem_excel_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Export OEM Excel", tint = Color(0xFF047857))
                    }
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.RecentlyDeleted) },
                        modifier = Modifier.testTag("oem_recently_deleted_button")
                    ) {
                        Icon(Icons.Default.RestoreFromTrash, contentDescription = "Recently Deleted Parts", tint = AkPurplePrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddPartDialog = true },
                containerColor = AkOrangeAccent,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.testTag("add_oem_part_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add OEM Part")
            }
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
                .padding(horizontal = 14.dp)
        ) {
            // KPI Summary Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OemKpiBadge(
                    label = "Total SKUs",
                    value = "$totalSkus",
                    color = AkPurplePrimary,
                    modifier = Modifier.weight(1f)
                )
                OemKpiBadge(
                    label = "With Photo",
                    value = "$withPhotoCount",
                    color = Color(0xFF0284C7),
                    modifier = Modifier.weight(1f)
                )
                OemKpiBadge(
                    label = "Stock Units",
                    value = "$totalStockUnits",
                    color = Color(0xFF047857),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Bulk Upload Card (PDF, Excel & Photo OCR auto-update OEM Master)
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
                Column(
                    modifier = Modifier.padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "BULK UPLOAD OEM LIST (AUTO-UPDATE)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = AkPurplePrimary
                            )
                            Text(
                                text = "Upload PDF, Excel or Image photo of price list to add/update OEM Spares",
                                fontSize = 10.sp,
                                color = glass.subtleText
                            )
                        }
                        if (isParsingUpload) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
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
                            enabled = !isParsingUpload,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).testTag("oem_upload_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PDF List", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                excelUploadLauncher.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "application/vnd.ms-excel",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "application/octet-stream"
                                    )
                                )
                            },
                            enabled = !isParsingUpload,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).testTag("oem_upload_excel_button")
                        ) {
                            Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Excel/CSV", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                imageOcrPicker.launchChooser()
                            },
                            enabled = !isParsingUpload,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).testTag("oem_upload_image_button")
                        ) {
                            Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Image OCR", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Search Bar with Barcode / QR Scanner
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search Part Name, OEM No, Model, Rack...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BarcodeScanIconButton(
                            onCodeScanned = { code -> searchQuery = code },
                            modifier = Modifier.testTag("oem_search_barcode_btn")
                        )
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("oem_search_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Quick Stock / Photo Filter Row
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(statusFilters) { status ->
                    val isSel = quickStatusFilter == status
                    FilterChip(
                        selected = isSel,
                        onClick = { quickStatusFilter = status },
                        label = { Text(status, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF0284C7),
                            selectedLabelColor = Color.White
                        )
                    )
                }
                items(makes) { m ->
                    val isSel = selectedMake == m
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedMake = m },
                        label = { Text(m, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AkPurplePrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            // Category Filter Row
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(categories) { cat ->
                    val isSel = selectedCategory == cat
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, fontSize = 10.5.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AkOrangeAccent,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Parts List
            if (filteredParts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Build, contentDescription = null, tint = glass.subtleText, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No OEM parts found", fontWeight = FontWeight.Bold)
                        Text("Add manually or upload PDF / Excel / Image list above.", fontSize = 12.sp, color = glass.subtleText)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 90.dp)
                ) {
                    items(filteredParts, key = { it.id }) { part ->
                        OemPartManagerCard(
                            part = part,
                            onPhotoClick = {
                                if (part.imageUri.isNotBlank()) {
                                    zoomedPhotoPart = part
                                } else {
                                    partToEdit = part
                                }
                            },
                            onCopyOem = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("OEM Part No", part.oemPartNumber))
                                Toast.makeText(context, "Copied OEM: ${part.oemPartNumber}", Toast.LENGTH_SHORT).show()
                            },
                            onStockDelta = { delta ->
                                viewModel.updateOemPartStock(part.id, (part.stockQuantity + delta).coerceAtLeast(0))
                            },
                            onEdit = { partToEdit = part },
                            onDelete = { partToDelete = part },
                            onUseInEstimate = {
                                viewModel.navigateTo(Screen.EstimateBuilder())
                            },
                            onSendToStock = {
                                val stockItem = InventoryStockItem(
                                    companyMake = part.vehicleMake.ifBlank { "Universal" },
                                    vehicleModel = part.vehicleModel.ifBlank { "All Models" },
                                    partName = part.partName,
                                    oemPartNumber = part.oemPartNumber,
                                    price = if (part.defaultSellingPrice > 0) part.defaultSellingPrice else part.defaultPurchasePrice,
                                    stockQuantity = part.stockQuantity.coerceAtLeast(1),
                                    location = part.rackLocation.ifBlank { "Main Store" },
                                    photoUri = part.imageUri,
                                    notes = part.remarks
                                )
                                viewModel.bulkUpsertInventoryItems(listOf(stockItem)) { summary ->
                                    Toast.makeText(
                                        context,
                                        "Synced to In-Store Stock (${summary.addedCount} added, ${summary.updatedCount} updated)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onDuplicate = {
                                viewModel.addOemPart(
                                    part.copy(
                                        id = 0,
                                        partName = "${part.partName} (Copy)",
                                        oemPartNumber = "${part.oemPartNumber}-COPY"
                                    )
                                )
                                Toast.makeText(context, "Part duplicated in OEM Master", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }
        }
        }
    }

    // Add Manual OEM Part Modal
    if (showAddPartDialog) {
        AddOrEditOemPartModal(
            partToEdit = null,
            viewModel = viewModel,
            onDismiss = { showAddPartDialog = false }
        )
    }

    // Edit OEM Part Modal
    partToEdit?.let { part ->
        AddOrEditOemPartModal(
            partToEdit = part,
            viewModel = viewModel,
            onDismiss = { partToEdit = null }
        )
    }

    // Fullscreen Zoom Photo Dialog
    zoomedPhotoPart?.let { part ->
        Dialog(onDismissRequest = { zoomedPhotoPart = null }) {
            GlassCard(
                modifier = Modifier.fillMaxWidth().height(460.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(part.partName, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("OEM: ${part.oemPartNumber}", fontSize = 11.5.sp, color = AkPurplePrimary, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { zoomedPhotoPart = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close Photo")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    AsyncImage(
                        model = part.imageUri,
                        contentDescription = part.partName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Fit
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            val target = part
                            zoomedPhotoPart = null
                            partToEdit = target
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Change Photo / Edit Details", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Bulk Import Review Modal (PDF / Excel / Image OCR -> Upsert into OEM Catalogue)
    if (showImportReviewModal && pendingImportItems.isNotEmpty()) {
        OemBulkImportReviewModal(
            fileName = pendingImportTitle,
            fileFormat = pendingImportFormat,
            parsedItems = pendingImportItems,
            onDismiss = { showImportReviewModal = false },
            onConfirmImport = { partsToUpsert ->
                viewModel.bulkUpsertOemParts(partsToUpsert) { summary ->
                    showImportReviewModal = false
                    Toast.makeText(
                        context,
                        "OEM Master Updated: ${summary.addedCount} added, ${summary.updatedCount} updated!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    // Delete Confirmation Dialog
    partToDelete?.let { part ->
        AlertDialog(
            onDismissRequest = { partToDelete = null },
            title = { Text("Delete OEM Part?") },
            text = { Text("Remove '${part.partName}' (${part.oemPartNumber}) from the OEM Master catalogue?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteOemPart(part)
                        Toast.makeText(context, "Part deleted from OEM Master", Toast.LENGTH_SHORT).show()
                        partToDelete = null
                    }
                ) {
                    Text("Delete", color = Color.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { partToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun OemKpiBadge(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassTheme.current
    GlassCard(modifier = modifier, elevation = 1.dp) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.Black, color = color)
            Text(label, fontSize = 10.sp, color = glass.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OemPartManagerCard(
    part: OemPart,
    onPhotoClick: () -> Unit,
    onCopyOem: () -> Unit,
    onStockDelta: (Int) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onUseInEstimate: () -> Unit,
    onSendToStock: () -> Unit,
    onDuplicate: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val marginAmount = part.defaultSellingPrice - part.defaultPurchasePrice
    val marginPct = if (part.defaultPurchasePrice > 0) {
        ((marginAmount / part.defaultPurchasePrice) * 100).toInt()
    } else 0

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                // Part Photo Thumbnail (Tap to zoom or upload)
                Box(
                    modifier = Modifier
                        .size(74.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .border(1.dp, glass.cardBorder, RoundedCornerShape(10.dp))
                        .clickable(onClick = onPhotoClick),
                    contentAlignment = Alignment.Center
                ) {
                    if (part.imageUri.isNotBlank()) {
                        AsyncImage(
                            model = part.imageUri,
                            contentDescription = part.partName,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(3.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .padding(3.dp)
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Zoom Photo", tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = "Add Part Photo", tint = AkPurplePrimary, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.height(2.dp))
                            Text("Photo", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary)
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(part.category, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }

                        Text(
                            text = "${part.vehicleMake} ${part.vehicleModel}".trim(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = AkOrangeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(part.partName, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)

                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .clickable(onClick = onCopyOem)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "OEM: ${part.oemPartNumber}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy OEM Number", tint = glass.subtleText, modifier = Modifier.size(11.dp))
                    }

                    if (part.rackLocation.isNotBlank() || part.preferredSupplier.isNotBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        val meta = buildList {
                            if (part.rackLocation.isNotBlank()) add("Rack: ${part.rackLocation}")
                            if (part.preferredSupplier.isNotBlank()) add(part.preferredSupplier)
                        }.joinToString(" • ")
                        Text(meta, fontSize = 10.sp, color = glass.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(8.dp))

            // Pricing + Profit Margin + Live Stock Control Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Buy", fontSize = 9.5.sp, color = glass.subtleText)
                    Text(PdfGenerator.formatInr(part.defaultPurchasePrice), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                Column {
                    Text("Sell", fontSize = 9.5.sp, color = glass.subtleText)
                    Text(PdfGenerator.formatInr(part.defaultSellingPrice), fontSize = 12.5.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Margin", fontSize = 9.5.sp, color = glass.subtleText)
                    val marginColor = if (marginAmount >= 0) Color(0xFF047857) else Color(0xFFDC2626)
                    Text(
                        text = if (part.defaultPurchasePrice > 0) "+${marginPct}%" else "—",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Black,
                        color = marginColor
                    )
                }

                // Stock Control Stepper
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (part.stockQuantity <= 2) glass.dangerCardBg else glass.successCardBg
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    IconButton(
                        onClick = { onStockDelta(-1) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            Icons.Default.Remove,
                            contentDescription = "Decrease Stock",
                            modifier = Modifier.size(14.dp),
                            tint = if (glass.isDark) Color(0xFFCBD5E1) else Color(0xFF334155)
                        )
                    }
                    Text(
                        text = "Stk ${part.stockQuantity}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (part.stockQuantity <= 2) {
                            if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                        } else {
                            if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)
                        },
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    IconButton(
                        onClick = { onStockDelta(+1) },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Increase Stock",
                            modifier = Modifier.size(14.dp),
                            tint = if (glass.isDark) Color(0xFF34D399) else Color(0xFF047857)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Actions Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onEdit,
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Part", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Edit", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onSendToStock,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Inventory2, contentDescription = "Send to Stock", modifier = Modifier.size(14.dp), tint = Color(0xFF047857))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("To Stock", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                IconButton(
                    onClick = onUseInEstimate,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Calculate, contentDescription = "Use in Estimate", tint = AkOrangeAccent, modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = onDuplicate,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate Part", tint = AkPurplePrimary, modifier = Modifier.size(17.dp))
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Part", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun OemBulkImportReviewModal(
    fileName: String,
    fileFormat: String,
    parsedItems: List<ParsedPartItem>,
    onDismiss: () -> Unit,
    onConfirmImport: (List<OemPart>) -> Unit
) {
    val glass = LocalGlassTheme.current
    var defaultMake by remember { mutableStateOf("Universal") }
    var defaultModel by remember { mutableStateOf("All Models") }
    var defaultSupplier by remember { mutableStateOf("OEM Bulk Import") }
    val selectedFlags = remember(parsedItems) {
        mutableStateListOf<Boolean>().apply { repeat(parsedItems.size) { add(true) } }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp),
            shape = RoundedCornerShape(16.dp)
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "REVIEW $fileFormat IMPORT (${parsedItems.size} PARTS)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            color = AkPurplePrimary
                        )
                        Text(fileName, fontSize = 10.5.sp, color = glass.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = defaultMake,
                        onValueChange = { defaultMake = it },
                        label = { Text("Default Make") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    OutlinedTextField(
                        value = defaultModel,
                        onValueChange = { defaultModel = it },
                        label = { Text("Model") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                OutlinedTextField(
                    value = defaultSupplier,
                    onValueChange = { defaultSupplier = it },
                    label = { Text("Supplier / Source") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Text(
                    text = "Existing OEM Part Numbers will be updated; new ones will be added automatically.",
                    fontSize = 10.5.sp,
                    color = Color(0xFF047857),
                    fontWeight = FontWeight.SemiBold
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(parsedItems.size) { index ->
                        val item = parsedItems[index]
                        val checked = selectedFlags.getOrElse(index) { true }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .clickable { selectedFlags[index] = !checked }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { selectedFlags[index] = it }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.partName, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("OEM: ${item.oemNumber.ifBlank { "AUTO" }} • Qty: ${item.quantity}", fontSize = 10.5.sp, color = glass.subtleText)
                            }
                            Text(
                                text = PdfGenerator.formatInr(item.rate),
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                color = AkPurplePrimary
                            )
                        }
                    }
                }

                val selectedCount = selectedFlags.count { it }
                Button(
                    onClick = {
                        val oemPartsToUpsert = parsedItems.mapIndexedNotNull { idx, item ->
                            if (!selectedFlags.getOrElse(idx) { false }) return@mapIndexedNotNull null
                            val (inferredMake, inferredCat) = PartsDocumentHelper.inferOemMakeAndCategory(
                                item.partName,
                                fallbackMake = defaultMake.trim().ifEmpty { "Universal" }
                            )
                            OemPart(
                                vehicleMake = inferredMake,
                                vehicleModel = defaultModel.trim().ifEmpty { "All Models" },
                                partName = item.partName.trim(),
                                oemPartNumber = item.oemNumber.trim().ifEmpty { "OEM-IMP-${idx + 1}" },
                                category = inferredCat,
                                defaultPurchasePrice = item.rate,
                                defaultSellingPrice = item.rate,
                                stockQuantity = item.quantity.coerceAtLeast(0),
                                preferredSupplier = defaultSupplier.trim()
                            )
                        }
                        onConfirmImport(oemPartsToUpsert)
                    },
                    enabled = selectedCount > 0,
                    modifier = Modifier.fillMaxWidth().testTag("confirm_oem_bulk_import"),
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Import & Update ($selectedCount Parts)", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AddOrEditOemPartModal(
    partToEdit: OemPart?,
    viewModel: GarageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glass = LocalGlassTheme.current
    val isEdit = partToEdit != null

    var make by remember { mutableStateOf(partToEdit?.vehicleMake ?: "Tata") }
    var model by remember { mutableStateOf(partToEdit?.vehicleModel ?: "Nexon") }
    var variant by remember { mutableStateOf(partToEdit?.variant ?: "") }
    var partName by remember { mutableStateOf(partToEdit?.partName ?: "") }
    var oemNumber by remember { mutableStateOf(partToEdit?.oemPartNumber ?: "") }
    var altNumber by remember { mutableStateOf(partToEdit?.alternatePartNumber ?: "") }
    var category by remember { mutableStateOf(partToEdit?.category ?: "Front Bumper") }
    var purchasePrice by remember { mutableStateOf(partToEdit?.defaultPurchasePrice?.let { if (it > 0) formatCleanNum(it) else "" } ?: "") }
    var sellingPrice by remember { mutableStateOf(partToEdit?.defaultSellingPrice?.let { if (it > 0) formatCleanNum(it) else "" } ?: "") }
    var stockQty by remember { mutableStateOf((partToEdit?.stockQuantity ?: 1).toString()) }
    var rackLocation by remember { mutableStateOf(partToEdit?.rackLocation ?: "") }
    var supplier by remember { mutableStateOf(partToEdit?.preferredSupplier ?: "Amravati Auto Spares") }
    var remarks by remember { mutableStateOf(partToEdit?.remarks ?: "") }
    var imageUri by remember { mutableStateOf(partToEdit?.imageUri ?: "") }
    var isCopyingPhoto by remember { mutableStateOf(false) }

    val partPhotoSourcePicker = rememberImageSourcePicker(
        title = "Upload Spare Part Photo"
    ) { pickedUri ->
        isCopyingPhoto = true
        scope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, pickedUri, "oem_photos", "oem")
            }
            isCopyingPhoto = false
            if (savedPath != null) {
                imageUri = savedPath
                Toast.makeText(context, "Part photo attached!", Toast.LENGTH_SHORT).show()
            } else {
                imageUri = pickedUri.toString()
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEdit) "EDIT OEM SPARE PART" else "ADD OEM SPARE PART",
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp,
                        color = if (isEdit) AkPurplePrimary else AkOrangeAccent
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Part Photo Upload Box (Along with OEM Part Number)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFEDE9FE))
                            .clickable {
                                partPhotoSourcePicker.launchChooser()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isCopyingPhoto) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = AkPurplePrimary)
                        } else if (imageUri.isNotBlank()) {
                            AsyncImage(
                                model = imageUri,
                                contentDescription = "OEM Part Photo",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(Icons.Default.AddAPhoto, contentDescription = "Pick Part Photo", tint = AkPurplePrimary, modifier = Modifier.size(26.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Spare Part Photo", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Attach part photo alongside OEM Number", fontSize = 10.5.sp, color = glass.subtleText)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = {
                                    partPhotoSourcePicker.launchChooser()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.testTag("pick_oem_photo_button")
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (imageUri.isNotBlank()) "Change Photo" else "Upload Photo", fontSize = 11.sp)
                            }
                            if (imageUri.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { imageUri = "" },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Remove", fontSize = 11.sp, color = Color.Red)
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = partName,
                    onValueChange = { partName = it },
                    label = { Text("Part Name *") },
                    modifier = Modifier.fillMaxWidth().testTag("oem_part_name_input"),
                    shape = RoundedCornerShape(8.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = oemNumber,
                        onValueChange = { oemNumber = it },
                        label = { Text("OEM Part Number *") },
                        trailingIcon = {
                            BarcodeScanIconButton(
                                onCodeScanned = { code -> oemNumber = code },
                                modifier = Modifier.testTag("oem_modal_barcode_btn")
                            )
                        },
                        modifier = Modifier.weight(1.25f).testTag("oem_part_number_input"),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = altNumber,
                        onValueChange = { altNumber = it },
                        label = { Text("Alt / Sub No") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = make,
                        onValueChange = { make = it },
                        label = { Text("Make") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Model") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    OutlinedTextField(
                        value = variant,
                        onValueChange = { variant = it },
                        label = { Text("Variant") },
                        modifier = Modifier.weight(0.8f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = purchasePrice,
                        onValueChange = { v -> purchasePrice = v.filter { it.isDigit() || it == '.' } },
                        label = { Text("Buy Rate (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    OutlinedTextField(
                        value = sellingPrice,
                        onValueChange = { v -> sellingPrice = v.filter { it.isDigit() || it == '.' } },
                        label = { Text("Sell Rate (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = stockQty,
                        onValueChange = { v -> stockQty = v.filter { it.isDigit() } },
                        label = { Text("Stock Qty") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f).testTag("oem_stock_qty_input"),
                        shape = RoundedCornerShape(8.dp)
                    )
                    OutlinedTextField(
                        value = rackLocation,
                        onValueChange = { rackLocation = it },
                        label = { Text("Rack / Shelf Bin") },
                        placeholder = { Text("e.g. R2-B4") },
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                OutlinedTextField(
                    value = supplier,
                    onValueChange = { supplier = it },
                    label = { Text("Preferred Supplier") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks / Fitment Notes") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Button(
                    onClick = {
                        if (partName.isBlank() || oemNumber.isBlank()) {
                            Toast.makeText(context, "Part Name and OEM Part Number are required!", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val buyRate = purchasePrice.toDoubleOrNull() ?: 0.0
                        val sellRate = sellingPrice.toDoubleOrNull() ?: 0.0
                        val stockInt = stockQty.toIntOrNull() ?: 0

                        if (partToEdit != null) {
                            val updated = partToEdit.copy(
                                partName = partName.trim(),
                                oemPartNumber = oemNumber.trim(),
                                alternatePartNumber = altNumber.trim(),
                                vehicleMake = make.trim(),
                                vehicleModel = model.trim(),
                                variant = variant.trim(),
                                category = category.trim(),
                                defaultPurchasePrice = buyRate,
                                defaultSellingPrice = sellRate,
                                stockQuantity = stockInt,
                                rackLocation = rackLocation.trim(),
                                preferredSupplier = supplier.trim(),
                                remarks = remarks.trim(),
                                imageUri = imageUri.trim(),
                                updatedAt = System.currentTimeMillis()
                            )
                            viewModel.updateOemPart(updated)
                            Toast.makeText(context, "OEM Part updated!", Toast.LENGTH_SHORT).show()
                        } else {
                            val newPart = OemPart(
                                partName = partName.trim(),
                                oemPartNumber = oemNumber.trim(),
                                alternatePartNumber = altNumber.trim(),
                                vehicleMake = make.trim(),
                                vehicleModel = model.trim(),
                                variant = variant.trim(),
                                category = category.trim(),
                                defaultPurchasePrice = buyRate,
                                defaultSellingPrice = sellRate,
                                stockQuantity = stockInt,
                                rackLocation = rackLocation.trim(),
                                preferredSupplier = supplier.trim(),
                                remarks = remarks.trim(),
                                imageUri = imageUri.trim(),
                                updatedAt = System.currentTimeMillis()
                            )
                            viewModel.addOemPart(newPart)
                            Toast.makeText(context, "New OEM Part saved!", Toast.LENGTH_SHORT).show()
                        }
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_oem_part_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = if (isEdit) AkPurplePrimary else AkOrangeAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (isEdit) "Update OEM Part" else "Save to OEM Catalogue",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun formatCleanNum(value: Double): String {
    return if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
}
