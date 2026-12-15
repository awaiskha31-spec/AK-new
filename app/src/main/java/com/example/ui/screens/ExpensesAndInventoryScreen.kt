package com.example.ui.screens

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
import coil.request.ImageRequest
import com.example.data.entity.Expense
import com.example.data.entity.InventoryStockItem
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.BarcodeScanIconButton
import com.example.ui.components.BarcodeWorkflowModal
import com.example.ui.components.GlassCard
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.*
import com.example.util.BarcodeScanMode
import com.example.util.ParsedPartItem
import com.example.util.PartsDocumentHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpensesAndInventoryScreen(
    viewModel: GarageViewModel,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBack() }

    val physicalInventory by viewModel.physicalInventory.collectAsStateWithLifecycle()
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val showLowStockOnly by viewModel.inventoryShowLowStockOnly.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }

    // Inventory tab filters & dialogs
    var stockSearchQuery by remember { mutableStateOf("") }
    var selectedCompany by remember { mutableStateOf("All") }
    var selectedModel by remember { mutableStateOf("All") }
    var showAddStockDialog by remember { mutableStateOf(false) }
    var prefilledNewStockItem by remember { mutableStateOf<InventoryStockItem?>(null) }
    var editingStockItem by remember { mutableStateOf<InventoryStockItem?>(null) }
    var deletingStockItem by remember { mutableStateOf<InventoryStockItem?>(null) }
    var zoomedStockPhoto by remember { mutableStateOf<InventoryStockItem?>(null) }
    var showBarcodeWorkflow by remember { mutableStateOf(false) }
    var barcodeInitialCode by remember { mutableStateOf("") }
    var barcodeAutoScan by remember { mutableStateOf(true) }

    // Bulk upload state for In-Store Stock (PDF / Excel / Photo OCR)
    var isParsingStockDoc by remember { mutableStateOf(false) }
    var pendingStockFileName by remember { mutableStateOf("") }
    var pendingStockFormat by remember { mutableStateOf("") }
    var pendingStockParsed by remember { mutableStateOf<List<ParsedPartItem>>(emptyList()) }
    var showStockImportReview by remember { mutableStateOf(false) }

    fun launchStockDocumentParse(uri: Uri) {
        isParsingStockDoc = true
        viewModel.parseOemPartsDocument(context, uri) { result ->
            isParsingStockDoc = false
            if (result.items.isNotEmpty()) {
                pendingStockFileName = result.fileName
                pendingStockFormat = result.fileFormat
                pendingStockParsed = result.items
                showStockImportReview = true
            } else {
                Toast.makeText(
                    context,
                    result.errorMessage ?: "No stock items found in ${result.fileName}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val stockPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) launchStockDocumentParse(uri) }

    val stockExcelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) launchStockDocumentParse(uri) }

    val stockPhotoOcrPicker = rememberImageSourcePicker(
        title = "Scan Stock List / Bill Photo"
    ) { uri -> launchStockDocumentParse(uri) }

    // Expense tab filters & dialogs
    var expenseSearchQuery by remember { mutableStateOf("") }
    var selectedExpenseCategory by remember { mutableStateOf("All") }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var isCreatingExpense by remember { mutableStateOf(false) }
    var zoomedReceiptExpense by remember { mutableStateOf<Expense?>(null) }

    // Dynamic companies & models for Physical Inventory
    val companies = remember(physicalInventory) {
        val base = mutableListOf("All", "Tata", "Maruti Suzuki", "Hyundai", "Mahindra", "Honda", "Toyota", "Kia")
        physicalInventory.map { it.companyMake.trim() }
            .filter { it.isNotEmpty() && it !in base }
            .distinct()
            .sorted()
            .forEach { base.add(it) }
        base
    }

    val modelsForCompany = remember(physicalInventory, selectedCompany) {
        val scoped = if (selectedCompany == "All") physicalInventory
        else physicalInventory.filter { it.companyMake.equals(selectedCompany, ignoreCase = true) }
        listOf("All") + scoped.map { it.vehicleModel.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    LaunchedEffect(selectedCompany) {
        if (selectedModel !in modelsForCompany) selectedModel = "All"
    }

    val filteredStock = remember(physicalInventory, selectedCompany, selectedModel, stockSearchQuery, showLowStockOnly) {
        physicalInventory.filter { item ->
            val matchesCompany = selectedCompany == "All" || item.companyMake.equals(selectedCompany, ignoreCase = true)
            val matchesModel = selectedModel == "All" || item.vehicleModel.equals(selectedModel, ignoreCase = true)
            val matchesLowStock = !showLowStockOnly || item.stockQuantity <= item.minStockAlert
            val matchesSearch = stockSearchQuery.isBlank() ||
                item.partName.contains(stockSearchQuery, ignoreCase = true) ||
                item.oemPartNumber.contains(stockSearchQuery, ignoreCase = true) ||
                item.companyMake.contains(stockSearchQuery, ignoreCase = true) ||
                item.vehicleModel.contains(stockSearchQuery, ignoreCase = true) ||
                item.location.contains(stockSearchQuery, ignoreCase = true)
            matchesCompany && matchesModel && matchesLowStock && matchesSearch
        }
    }

    val totalStockUnits = remember(filteredStock) { filteredStock.sumOf { it.stockQuantity } }
    val lowStockCount = remember(filteredStock) { filteredStock.count { it.stockQuantity <= it.minStockAlert } }
    val totalLowStockCount = remember(physicalInventory) { physicalInventory.count { it.stockQuantity <= it.minStockAlert } }
    val totalStockValue = remember(filteredStock) { filteredStock.sumOf { it.price * it.stockQuantity } }

    // Workshop vehicle-allocated received stock (secondary audit info)
    val receivedVehicleItems = remember(requirements) {
        requirements.filter { (it.receivedQuantity - it.installedQuantity) > 0 }
    }

    // Filtered expenses
    val expenseCategories = remember(expenses) {
        listOf("All") + expenses.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val filteredExpenses = remember(expenses, expenseSearchQuery, selectedExpenseCategory) {
        expenses.filter { exp ->
            val matchesCat = selectedExpenseCategory == "All" || exp.category.equals(selectedExpenseCategory, ignoreCase = true)
            val matchesSearch = expenseSearchQuery.isBlank() ||
                exp.title.contains(expenseSearchQuery, ignoreCase = true) ||
                exp.category.contains(expenseSearchQuery, ignoreCase = true) ||
                (exp.vehicleRegistration ?: "").contains(expenseSearchQuery, ignoreCase = true) ||
                exp.remarks.contains(expenseSearchQuery, ignoreCase = true)
            matchesCat && matchesSearch
        }
    }
    val totalExpenseAmount = remember(filteredExpenses) { filteredExpenses.sumOf { it.amount } }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (selectedTab == 0) "Central Physical Inventory" else "Expenses Ledger",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = if (selectedTab == 0) "Company-Wise In-Store Stock • PDF/Excel/Photo" else "Vouchers & Bill Receipt Photos",
                            fontSize = 10.5.sp,
                            color = AkOrangeAccent
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (selectedTab == 0) {
                        IconButton(
                            onClick = { viewModel.navigateTo(Screen.RecentlyDeleted) },
                            modifier = Modifier.testTag("inventory_trash_btn")
                        ) {
                            Icon(Icons.Default.RestoreFromTrash, contentDescription = "Recently Deleted", tint = AkPurplePrimary)
                        }
                        IconButton(
                            onClick = { showAddStockDialog = true },
                            modifier = Modifier.testTag("add_inventory_item_btn")
                        ) {
                            Icon(Icons.Default.AddCircle, contentDescription = "Add Stock Part", tint = AkOrangeAccent)
                        }
                    } else {
                        IconButton(
                            onClick = {
                                editingExpense = Expense(
                                    title = "",
                                    category = "Consumables",
                                    amount = 0.0,
                                    date = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date()),
                                    paymentMode = "Cash",
                                    remarks = "",
                                    receiptPhotoUri = ""
                                )
                                isCreatingExpense = true
                            },
                            modifier = Modifier.testTag("add_expense_btn")
                        ) {
                            Icon(Icons.Default.AddCircle, contentDescription = "Add Expense", tint = AkOrangeAccent)
                        }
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
                .padding(horizontal = 14.dp)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                divider = {}
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("In-Store Stock (${physicalInventory.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Expenses (${expenses.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedTab == 0) {
                // TAB 0: CENTRAL PHYSICAL INVENTORY (COMPANY-WISE IN-STORE STOCK)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 90.dp)
                ) {
                    // KPI Summary Strip
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StockKpiPill("SKUs", "${filteredStock.size}", AkPurplePrimary, Modifier.weight(0.8f))
                            StockKpiPill("Qty", "$totalStockUnits", StatusBlueReceived, Modifier.weight(0.8f))
                            StockKpiPill(
                                label = if (showLowStockOnly) "Low ✓" else "Low",
                                value = "$lowStockCount",
                                color = StatusRedPending,
                                modifier = Modifier.weight(0.75f),
                                isHighlighted = showLowStockOnly,
                                onClick = { viewModel.inventoryShowLowStockOnly.value = !showLowStockOnly }
                            )
                            StockKpiPill("Value", PdfGenerator.formatInr(totalStockValue), StatusGreenInstalled, Modifier.weight(1.35f))
                        }
                    }

                    // Bulk Upload & Export Card (PDF / Excel / Photo OCR + Stock PDF & Excel Export)
                    item {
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
                                            text = "UPLOAD / EXPORT IN-STORE STOCK LIST",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Black,
                                            color = AkPurplePrimary
                                        )
                                        Text(
                                            text = "Import stock from PDF, Excel or Photo • Export company-wise PDF/Excel",
                                            fontSize = 10.sp,
                                            color = glass.subtleText
                                        )
                                    }
                                    if (isParsingStockDoc) {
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
                                        onClick = { stockPdfLauncher.launch(arrayOf("application/pdf")) },
                                        enabled = !isParsingStockDoc,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 7.dp),
                                        modifier = Modifier.weight(1f).testTag("stock_upload_pdf_btn")
                                    ) {
                                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            stockExcelLauncher.launch(
                                                arrayOf(
                                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                    "application/vnd.ms-excel",
                                                    "text/csv",
                                                    "text/comma-separated-values",
                                                    "application/octet-stream"
                                                )
                                            )
                                        },
                                        enabled = !isParsingStockDoc,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 7.dp),
                                        modifier = Modifier.weight(1f).testTag("stock_upload_excel_btn")
                                    ) {
                                        Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Excel", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            stockPhotoOcrPicker.launchChooser()
                                        },
                                        enabled = !isParsingStockDoc,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 7.dp),
                                        modifier = Modifier.weight(1f).testTag("stock_upload_photo_btn")
                                    ) {
                                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Photo", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (filteredStock.isEmpty()) {
                                                Toast.makeText(context, "No stock items to export", Toast.LENGTH_SHORT).show()
                                            } else {
                                                val label = if (selectedCompany == "All") "All Companies" else "$selectedCompany${if (selectedModel != "All") " - $selectedModel" else ""}"
                                                viewModel.generatePhysicalInventoryPdf(context, filteredStock, label) { file ->
                                                    viewModel.navigateTo(Screen.PdfPreview(file, "In-Store Stock - $label"))
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f).testTag("stock_export_pdf_btn"),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(vertical = 7.dp)
                                    ) {
                                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color(0xFFDC2626))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Stock PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (filteredStock.isEmpty()) {
                                                Toast.makeText(context, "No stock items to export", Toast.LENGTH_SHORT).show()
                                            } else {
                                                val label = if (selectedCompany == "All") "All" else selectedCompany
                                                viewModel.exportPhysicalInventoryExcel(context, filteredStock, label) { file ->
                                                    PartsDocumentHelper.downloadFileToPublicFolder(
                                                        context,
                                                        file,
                                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                                    )
                                                    PartsDocumentHelper.shareFile(
                                                        context,
                                                        file,
                                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                        "Share Physical Inventory Excel"
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f).testTag("stock_export_excel_btn"),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(vertical = 7.dp)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color(0xFF047857))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Excel", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            barcodeInitialCode = ""
                                            barcodeAutoScan = true
                                            showBarcodeWorkflow = true
                                        },
                                        modifier = Modifier.weight(1.1f).testTag("inventory_scan_workflow_btn"),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AkOrangeAccent.copy(alpha = 0.7f))
                                    ) {
                                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(14.dp), tint = AkOrangeAccent)
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Scan Stock", fontSize = 10.5.sp, fontWeight = FontWeight.Black, color = AkOrangeAccent, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Search Bar with Barcode / QR Scanner
                    item {
                        OutlinedTextField(
                            value = stockSearchQuery,
                            onValueChange = { stockSearchQuery = it },
                            placeholder = { Text("Search Tata Punch, Part Name, OEM No, Rack...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BarcodeScanIconButton(
                                        onCodeScanned = { code ->
                                            barcodeInitialCode = code
                                            barcodeAutoScan = false
                                            showBarcodeWorkflow = true
                                        },
                                        modifier = Modifier.testTag("inventory_barcode_btn")
                                    )
                                    if (stockSearchQuery.isNotEmpty()) {
                                        IconButton(onClick = { stockSearchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("inventory_search_input"),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true
                        )
                    }

                    // Company / Make Filter Chips
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(
                                        selected = showLowStockOnly,
                                        onClick = { viewModel.inventoryShowLowStockOnly.value = !showLowStockOnly },
                                        label = {
                                            Text(
                                                "Low Stock ($totalLowStockCount)",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        },
                                        modifier = Modifier.testTag("inventory_low_stock_chip"),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = StatusRedPending,
                                            selectedLabelColor = Color.White
                                        )
                                    )
                                }
                                items(companies) { company ->
                                    FilterChip(
                                        selected = selectedCompany == company,
                                        onClick = { selectedCompany = company },
                                        label = { Text(company, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = AkPurplePrimary,
                                            selectedLabelColor = Color.White
                                        )
                                    )
                                }
                            }
                            if (modelsForCompany.size > 1) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(modelsForCompany) { model ->
                                        FilterChip(
                                            selected = selectedModel == model,
                                            onClick = { selectedModel = model },
                                            label = { Text(if (model == "All") "All Models" else model, fontSize = 10.5.sp) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AkOrangeAccent,
                                                selectedLabelColor = Color.White
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Editable In-Store Stock List
                    if (filteredStock.isEmpty()) {
                        item {
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(20.dp).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = glass.subtleText, modifier = Modifier.size(40.dp))
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text("No in-store stock items found", fontWeight = FontWeight.Bold)
                                    Text("Tap '+' to add manually or upload PDF / Excel / Photo list above.", fontSize = 11.5.sp, color = glass.subtleText)
                                }
                            }
                        }
                    } else {
                        items(filteredStock, key = { it.id }) { item ->
                            InventoryStockCard(
                                item = item,
                                onPhotoClick = {
                                    if (item.photoUri.isNotBlank()) zoomedStockPhoto = item else editingStockItem = item
                                },
                                onStockDelta = { delta ->
                                    viewModel.updateInventoryStockQty(item.id, (item.stockQuantity + delta).coerceAtLeast(0))
                                },
                                onEdit = { editingStockItem = item },
                                onDelete = { deletingStockItem = item }
                            )
                        }
                    }

                    // Secondary Section: Vehicle-Allocated Received Parts In-Hand
                    if (receivedVehicleItems.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "VEHICLE-ALLOCATED RECEIVED PARTS IN HAND (${receivedVehicleItems.size})",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                color = StatusBlueReceived
                            )
                        }
                        items(receivedVehicleItems, key = { "veh_${it.id}" }) { req ->
                            val inHand = (req.receivedQuantity - req.installedQuantity).coerceAtLeast(0)
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(req.partName, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text("OEM: ${req.oemNumber} • ${req.registrationNumber}", fontSize = 11.sp, color = glass.subtleText)
                                        Text("Rec: ${req.receivedQuantity} | Inst: ${req.installedQuantity}", fontSize = 10.5.sp, color = glass.subtleText)
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFFDBEAFE))
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("$inHand In Hand", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, color = Color(0xFF1D4ED8))
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // TAB 1: EXPENSES LEDGER WITH BILL PHOTO ATTACHMENT
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 90.dp)
                ) {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("TOTAL EXPENSES RECORDED", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color(0xFFDC2626))
                                    Text(PdfGenerator.formatInr(totalExpenseAmount), fontSize = 18.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFFFEE2E2))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("${filteredExpenses.size} Vouchers", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDC2626))
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = expenseSearchQuery,
                            onValueChange = { expenseSearchQuery = it },
                            placeholder = { Text("Search Expense, Vehicle Reg, Category...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                            trailingIcon = {
                                if (expenseSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { expenseSearchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("expense_search_input"),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true
                        )
                    }

                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(expenseCategories) { cat ->
                                FilterChip(
                                    selected = selectedExpenseCategory == cat,
                                    onClick = { selectedExpenseCategory = cat },
                                    label = { Text(cat, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFFDC2626),
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }
                    }

                    if (filteredExpenses.isEmpty()) {
                        item {
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "No expense vouchers recorded. Tap '+' above to add with bill photo.",
                                    modifier = Modifier.padding(16.dp),
                                    color = glass.subtleText,
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    } else {
                        items(filteredExpenses, key = { it.id }) { exp ->
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (exp.receiptPhotoUri.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .size(54.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(1.dp, glass.cardBorder, RoundedCornerShape(8.dp))
                                                .clickable { zoomedReceiptExpense = exp }
                                        ) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(exp.receiptPhotoUri)
                                                    .size(200)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = "Bill Receipt Photo",
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(exp.title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${exp.category} • ${exp.date} (${exp.paymentMode})${exp.vehicleRegistration?.let { " • $it" } ?: ""}",
                                            fontSize = 11.sp,
                                            color = glass.subtleText
                                        )
                                        if (exp.remarks.isNotEmpty()) {
                                            Text(exp.remarks, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (exp.receiptPhotoUri.isNotBlank()) {
                                            Text("Bill photo attached • Tap to zoom", fontSize = 10.sp, color = AkPurplePrimary, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = PdfGenerator.formatInr(exp.amount),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = Color(0xFFDC2626)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        IconButton(
                                            onClick = {
                                                editingExpense = exp
                                                isCreatingExpense = false
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = "Edit Expense",
                                                tint = AkPurplePrimary,
                                                modifier = Modifier.size(18.dp)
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

    // Add Stock Modal (supports prefilled scanned barcode / OEM match)
    if (showAddStockDialog || prefilledNewStockItem != null) {
        AddOrEditInventoryStockModal(
            itemToEdit = null,
            prefilledTemplate = prefilledNewStockItem,
            defaultCompany = if (selectedCompany == "All") "Tata" else selectedCompany,
            defaultModel = if (selectedModel == "All") "" else selectedModel,
            onDismiss = {
                showAddStockDialog = false
                prefilledNewStockItem = null
            },
            onSave = { newItem ->
                viewModel.addInventoryItem(newItem)
                Toast.makeText(context, "Stock item added!", Toast.LENGTH_SHORT).show()
                showAddStockDialog = false
                prefilledNewStockItem = null
            }
        )
    }

    if (showBarcodeWorkflow) {
        BarcodeWorkflowModal(
            mode = BarcodeScanMode.STOCK,
            viewModel = viewModel,
            initialCode = barcodeInitialCode,
            autoTriggerLiveScan = barcodeAutoScan,
            onRequestAddStock = { template ->
                prefilledNewStockItem = template
            },
            onApplySearchFilter = { scanned ->
                stockSearchQuery = scanned
            },
            onDismiss = { showBarcodeWorkflow = false }
        )
    }

    // Edit Stock Modal
    editingStockItem?.let { item ->
        AddOrEditInventoryStockModal(
            itemToEdit = item,
            defaultCompany = item.companyMake,
            defaultModel = item.vehicleModel,
            onDismiss = { editingStockItem = null },
            onSave = { updated ->
                viewModel.updateInventoryItem(updated)
                Toast.makeText(context, "Stock item updated!", Toast.LENGTH_SHORT).show()
                editingStockItem = null
            }
        )
    }

    // Delete Stock Confirmation
    deletingStockItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingStockItem = null },
            title = { Text("Delete Stock Item?", fontWeight = FontWeight.Black) },
            text = { Text("Move '${item.partName}' (${item.companyMake} ${item.vehicleModel}) to Recently Deleted?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteInventoryItem(item)
                        Toast.makeText(context, "Moved to Recently Deleted", Toast.LENGTH_SHORT).show()
                        deletingStockItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingStockItem = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Zoomed Stock Photo Dialog
    zoomedStockPhoto?.let { item ->
        Dialog(onDismissRequest = { zoomedStockPhoto = null }) {
            GlassCard(modifier = Modifier.fillMaxWidth().height(440.dp), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.partName, fontWeight = FontWeight.Black, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.companyMake} ${item.vehicleModel} • OEM: ${item.oemPartNumber}", fontSize = 11.sp, color = AkPurplePrimary)
                        }
                        IconButton(onClick = { zoomedStockPhoto = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AsyncImage(
                        model = item.photoUri,
                        contentDescription = item.partName,
                        modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }

    // Bulk Stock Import Review Modal
    if (showStockImportReview && pendingStockParsed.isNotEmpty()) {
        InventoryBulkImportReviewModal(
            fileName = pendingStockFileName,
            fileFormat = pendingStockFormat,
            defaultCompany = if (selectedCompany == "All") "Tata" else selectedCompany,
            defaultModel = if (selectedModel == "All") "Punch" else selectedModel,
            parsedItems = pendingStockParsed,
            onDismiss = { showStockImportReview = false },
            onConfirm = { stockItems ->
                viewModel.bulkUpsertInventoryItems(stockItems) { summary ->
                    showStockImportReview = false
                    Toast.makeText(
                        context,
                        "In-Store Stock Updated: ${summary.addedCount} added, ${summary.updatedCount} updated!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    // Zoomed Expense Receipt Dialog
    zoomedReceiptExpense?.let { exp ->
        Dialog(onDismissRequest = { zoomedReceiptExpense = null }) {
            GlassCard(modifier = Modifier.fillMaxWidth().height(460.dp), shape = RoundedCornerShape(16.dp)) {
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
                        IconButton(onClick = { zoomedReceiptExpense = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AsyncImage(
                        model = exp.receiptPhotoUri,
                        contentDescription = "Bill Receipt Photo",
                        modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }

    // Create / Edit Expense Dialog (with Receipt Photo upload)
    editingExpense?.let { exp ->
        EditExpenseDialog(
            expense = exp,
            isNew = isCreatingExpense,
            onDismiss = { editingExpense = null },
            onSave = { updated ->
                if (isCreatingExpense) {
                    viewModel.addExpense(updated)
                } else {
                    viewModel.updateExpense(updated)
                }
                editingExpense = null
            },
            onDelete = {
                viewModel.deleteExpense(it)
                editingExpense = null
            }
        )
    }
}

@Composable
private fun StockKpiPill(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val glass = LocalGlassTheme.current
    GlassCard(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        elevation = if (isHighlighted) 3.dp else 1.dp,
        borderColor = if (isHighlighted) color else null
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.Black, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, fontSize = 9.5.sp, color = if (isHighlighted) color else glass.subtleText, maxLines = 1)
        }
    }
}

@Composable
private fun InventoryStockCard(
    item: InventoryStockItem,
    onPhotoClick: () -> Unit,
    onStockDelta: (Int) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val glass = LocalGlassTheme.current
    val isLowStock = item.stockQuantity <= item.minStockAlert

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevation = 2.dp,
        borderColor = if (isLowStock) Color(0xFFFCA5A5) else null
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF3E8FF))
                        .border(1.dp, glass.cardBorder, RoundedCornerShape(10.dp))
                        .clickable(onClick = onPhotoClick),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.photoUri.isNotBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(item.photoUri)
                                .size(200)
                                .crossfade(true)
                                .build(),
                            contentDescription = item.partName,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = "Add Photo", tint = AkPurplePrimary, modifier = Modifier.size(20.dp))
                            Text("Photo", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary)
                        }
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFFEDE9FE))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${item.companyMake} • ${item.vehicleModel.ifBlank { "Universal" }}",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                color = AkPurplePrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.location.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFFFFEDD5))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = item.location,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC2410C),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Text(
                        text = item.partName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Part No: ${item.oemPartNumber.ifBlank { "N/A" }}",
                        fontSize = 11.sp,
                        color = glass.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Unit Price", fontSize = 9.5.sp, color = glass.subtleText)
                    Text(PdfGenerator.formatInr(item.price), fontSize = 13.5.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                }

                // Live Stock Stepper
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isLowStock) glass.dangerCardBg else glass.successCardBg)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    IconButton(onClick = { onStockDelta(-1) }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Remove,
                            contentDescription = "Decrease Stock",
                            tint = if (isLowStock) StatusRedPending else StatusGreenInstalled,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = "Qty: ${item.stockQuantity}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Black,
                        color = if (isLowStock) {
                            if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                        } else {
                            if (glass.isDark) Color(0xFFA7F3D0) else Color(0xFF065F46)
                        },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    IconButton(onClick = { onStockDelta(+1) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Add, contentDescription = "Increase Stock", modifier = Modifier.size(15.dp), tint = StatusGreenInstalled)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Stock Item", tint = AkPurplePrimary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Stock Item", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AddOrEditInventoryStockModal(
    itemToEdit: InventoryStockItem?,
    prefilledTemplate: InventoryStockItem? = null,
    defaultCompany: String,
    defaultModel: String,
    onDismiss: () -> Unit,
    onSave: (InventoryStockItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEditing = itemToEdit != null
    val seed = itemToEdit ?: prefilledTemplate

    var companyMake by remember { mutableStateOf(seed?.companyMake?.ifBlank { defaultCompany } ?: defaultCompany) }
    var vehicleModel by remember { mutableStateOf(seed?.vehicleModel?.ifBlank { defaultModel } ?: defaultModel) }
    var partName by remember { mutableStateOf(seed?.partName ?: "") }
    var oemPartNumber by remember { mutableStateOf(seed?.oemPartNumber ?: "") }
    var price by remember {
        mutableStateOf(
            seed?.price?.takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: ""
        )
    }
    var stockQty by remember { mutableStateOf((seed?.stockQuantity ?: 1).toString()) }
    var location by remember { mutableStateOf(seed?.location?.ifBlank { "Rack A1" } ?: "Rack A1") }
    var minAlert by remember { mutableStateOf((seed?.minStockAlert ?: 2).toString()) }
    var notes by remember { mutableStateOf(seed?.notes ?: "") }
    var photoUri by remember { mutableStateOf(seed?.photoUri ?: "") }

    val photoSourcePicker = rememberImageSourcePicker(
        title = "Upload Stock Part Photo"
    ) { uri ->
        scope.launch {
            val persisted = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, uri, "inventory_photos", "inv")
            } ?: uri.toString()
            photoUri = persisted
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isEditing) "EDIT IN-STORE STOCK ITEM" else "ADD IN-STORE STOCK PART",
                    fontWeight = FontWeight.Black,
                    fontSize = 14.5.sp,
                    color = AkPurplePrimary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = companyMake,
                        onValueChange = { companyMake = it },
                        label = { Text("Company (e.g. Tata) *") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = vehicleModel,
                        onValueChange = { vehicleModel = it },
                        label = { Text("Model (e.g. Punch)") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = partName,
                    onValueChange = { partName = it },
                    label = { Text("Part Name *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                OutlinedTextField(
                    value = oemPartNumber,
                    onValueChange = { oemPartNumber = it },
                    label = { Text("Part Number / OEM No.") },
                    trailingIcon = {
                        BarcodeScanIconButton(
                            onCodeScanned = { code -> oemPartNumber = code },
                            modifier = Modifier.testTag("inventory_modal_barcode_btn")
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = price,
                        onValueChange = { price = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Price (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = stockQty,
                        onValueChange = { stockQty = it.filter(Char::isDigit) },
                        label = { Text("Stock Qty") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        label = { Text("Location / Rack") },
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = minAlert,
                        onValueChange = { minAlert = it.filter(Char::isDigit) },
                        label = { Text("Low Alert") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes / Shelf Remarks") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (photoUri.isNotBlank()) {
                        AsyncImage(
                            model = photoUri,
                            contentDescription = "Part Photo",
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            photoSourcePicker.launchChooser()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp), tint = AkPurplePrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (photoUri.isBlank()) "Attach Part Photo" else "Change Photo", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    if (photoUri.isNotBlank()) {
                        IconButton(onClick = { photoUri = "" }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Photo", tint = Color(0xFFDC2626))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(0.8f), shape = RoundedCornerShape(10.dp)) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            if (companyMake.isBlank() || partName.isBlank()) {
                                Toast.makeText(context, "Company and Part Name are required", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            onSave(
                                InventoryStockItem(
                                    id = itemToEdit?.id ?: 0,
                                    companyMake = companyMake.trim(),
                                    vehicleModel = vehicleModel.trim(),
                                    partName = partName.trim(),
                                    oemPartNumber = oemPartNumber.trim().ifBlank { "N/A" },
                                    price = price.toDoubleOrNull() ?: 0.0,
                                    stockQuantity = (stockQty.toIntOrNull() ?: 0).coerceAtLeast(0),
                                    minStockAlert = (minAlert.toIntOrNull() ?: 2).coerceAtLeast(0),
                                    location = location.trim().ifBlank { "Main Store" },
                                    photoUri = photoUri,
                                    notes = notes.trim(),
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        },
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (isEditing) "Update Stock" else "Save Stock", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun InventoryBulkImportReviewModal(
    fileName: String,
    fileFormat: String,
    defaultCompany: String,
    defaultModel: String,
    parsedItems: List<ParsedPartItem>,
    onDismiss: () -> Unit,
    onConfirm: (List<InventoryStockItem>) -> Unit
) {
    val glass = LocalGlassTheme.current
    var companyInput by remember { mutableStateOf(defaultCompany) }
    var modelInput by remember { mutableStateOf(defaultModel) }
    var defaultLocation by remember { mutableStateOf("Rack A1") }
    val selectedFlags = remember(parsedItems) {
        mutableStateListOf<Boolean>().apply { repeat(parsedItems.size) { add(true) } }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("REVIEW STOCK IMPORT ($fileFormat)", fontWeight = FontWeight.Black, fontSize = 14.sp, color = AkPurplePrimary)
                Text("$fileName • ${parsedItems.size} items detected", fontSize = 11.sp, color = glass.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = companyInput,
                        onValueChange = { companyInput = it },
                        label = { Text("Default Company") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Default Model") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = defaultLocation,
                    onValueChange = { defaultLocation = it },
                    label = { Text("Default Rack / Location") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )

                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(parsedItems.indices.toList()) { idx ->
                        val p = parsedItems[idx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = selectedFlags.getOrElse(idx) { true },
                                onCheckedChange = { checked -> if (idx < selectedFlags.size) selectedFlags[idx] = checked }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.partName, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${p.make.ifBlank { companyInput }} ${p.model.ifBlank { modelInput }} • OEM: ${p.oemNumber.ifBlank { "N/A" }} • Qty: ${p.quantity} • ₹${p.rate.toInt()}",
                                    fontSize = 10.sp,
                                    color = glass.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(0.8f), shape = RoundedCornerShape(8.dp)) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            val chosen = parsedItems.mapIndexedNotNull { idx, p ->
                                if (!selectedFlags.getOrElse(idx) { true }) return@mapIndexedNotNull null
                                InventoryStockItem(
                                    companyMake = p.make.ifBlank { companyInput.trim().ifBlank { "Universal" } },
                                    vehicleModel = p.model.ifBlank { modelInput.trim() },
                                    partName = p.partName.trim(),
                                    oemPartNumber = p.oemNumber.trim().ifBlank { "N/A" },
                                    price = p.rate,
                                    stockQuantity = p.quantity.coerceAtLeast(1),
                                    location = p.location.ifBlank { defaultLocation.trim().ifBlank { "Main Store" } }
                                )
                            }
                            onConfirm(chosen)
                        },
                        modifier = Modifier.weight(1.3f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Import (${selectedFlags.count { it }})", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditExpenseDialog(
    expense: Expense,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (Expense) -> Unit,
    onDelete: (Expense) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf(expense.title) }
    var category by remember { mutableStateOf(expense.category) }
    var amount by remember {
        mutableStateOf(
            if (expense.amount > 0) {
                if (expense.amount % 1.0 == 0.0) expense.amount.toInt().toString() else expense.amount.toString()
            } else ""
        )
    }
    var paymentMode by remember { mutableStateOf(expense.paymentMode) }
    var date by remember { mutableStateOf(expense.date) }
    var remarks by remember { mutableStateOf(expense.remarks) }
    var receiptPhotoUri by remember { mutableStateOf(expense.receiptPhotoUri) }
    var categoryExpanded by remember { mutableStateOf(false) }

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

    val categories = listOf("Towing", "RTO/Documents", "Paint & Materials", "Outside Labour", "Garage Rent/Bills", "Consumables", "Mechanical", "Electrical", "Other")
    val paymentModes = listOf("Cash", "UPI", "Bank", "Cheque")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isNew) "Add Expense Voucher" else "Edit Expense Voucher", fontWeight = FontWeight.Black, fontSize = 16.sp)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Expense Title / Voucher Name *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )

                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        shape = RoundedCornerShape(10.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    category = cat
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Amount (₹) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = date,
                        onValueChange = { date = it },
                        label = { Text("Date") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(paymentModes) { mode ->
                        FilterChip(
                            selected = paymentMode.startsWith(mode, ignoreCase = true),
                            onClick = { paymentMode = if (mode == "Bank") "Bank Transfer" else mode },
                            label = { Text(mode, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks / Bill Notes") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )

                // Bill / Receipt Photo Attachment
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (receiptPhotoUri.isNotBlank()) {
                        AsyncImage(
                            model = receiptPhotoUri,
                            contentDescription = "Bill Receipt Photo",
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            receiptSourcePicker.launchChooser()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp), tint = AkPurplePrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (receiptPhotoUri.isBlank()) "Attach Bill Photo" else "Change Bill Photo",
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
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amount.toDoubleOrNull() ?: 0.0
                    if (title.isNotBlank() && amt > 0) {
                        onSave(
                            expense.copy(
                                title = title.trim(),
                                category = category,
                                amount = amt,
                                paymentMode = paymentMode,
                                date = date.trim(),
                                remarks = remarks.trim(),
                                receiptPhotoUri = receiptPhotoUri
                            )
                        )
                    } else {
                        Toast.makeText(context, "Enter title and valid amount", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent)
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                if (!isNew) {
                    TextButton(
                        onClick = { onDelete(expense) },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFDC2626))
                    ) {
                        Text("Delete")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}
