package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.entity.InventoryStockItem
import com.example.pdf.PdfGenerator
import com.example.ui.theme.*
import com.example.util.BarcodeScanMode
import com.example.util.BarcodeScannerHelper
import com.example.util.BarcodeWorkflowHelper
import com.example.viewmodel.GarageViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BarcodeWorkflowModal(
    mode: BarcodeScanMode,
    viewModel: GarageViewModel,
    initialCode: String = "",
    autoTriggerLiveScan: Boolean = true,
    onRequestAddStock: ((InventoryStockItem) -> Unit)? = null,
    onApplySearchFilter: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glass = LocalGlassTheme.current

    val inventory by viewModel.physicalInventory.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val oemParts by viewModel.oemParts.collectAsStateWithLifecycle()

    var codeInput by remember { mutableStateOf(initialCode) }
    var invoiceNumber by remember { mutableStateOf("") }
    var supplierOverride by remember { mutableStateOf("") }
    val todayStr = remember { SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date()) }

    val imageFallbackPicker = rememberImageSourcePicker(
        title = "Scan Part Box Barcode / QR"
    ) { uri ->
        scope.launch {
            val scanned = withContext(Dispatchers.IO) {
                try {
                    BarcodeScannerHelper.scanBarcodeFromImageUri(context, uri)
                } catch (_: Exception) {
                    null
                }
            }
            if (!scanned.isNullOrBlank()) {
                codeInput = scanned
                Toast.makeText(context, "Scanned: $scanned", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "No readable barcode/QR found in photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun launchLiveScanner() {
        BarcodeScannerHelper.scanPartBarcodeLive(
            context = context,
            onScanned = { scanned ->
                codeInput = scanned
                Toast.makeText(context, "Scanned: $scanned", Toast.LENGTH_SHORT).show()
            },
            onUnavailableOrFailed = {
                Toast.makeText(context, "Tap Camera / Gallery to scan part label photo or type OEM code", Toast.LENGTH_SHORT).show()
                imageFallbackPicker.launchChooser()
            }
        )
    }

    LaunchedEffect(autoTriggerLiveScan, initialCode) {
        if (autoTriggerLiveScan && initialCode.isBlank()) {
            launchLiveScanner()
        }
    }

    val resolution = remember(codeInput, inventory, requirements, oemParts) {
        BarcodeWorkflowHelper.resolveScannedCode(
            code = codeInput,
            inventory = inventory,
            requirements = requirements,
            oemParts = oemParts
        )
    }

    val pendingFirst = mode == BarcodeScanMode.RECEIVE

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 700.dp),
            shape = RoundedCornerShape(18.dp),
            elevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            tint = AkOrangeAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = if (mode == BarcodeScanMode.RECEIVE) "BARCODE SCAN TO RECEIVE" else "BARCODE SCAN STOCK & RECEIVE",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black,
                                color = AkPurplePrimary
                            )
                            Text(
                                text = "Scan OEM barcode/QR or enter part number",
                                fontSize = 10.5.sp,
                                color = glass.subtleText
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Barcode Input + Live & Photo Scan Triggers
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    placeholder = { Text("Scanned OEM / Barcode No...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.QrCode2, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (codeInput.isNotEmpty()) {
                            IconButton(onClick = { codeInput = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("barcode_workflow_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { launchLiveScanner() },
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("barcode_workflow_live_scan_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Live Camera Scan", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { imageFallbackPicker.launchChooser() },
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("barcode_workflow_photo_scan_btn"),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(15.dp), tint = AkPurplePrimary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Photo Scan", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary, maxLines = 1)
                    }
                }

                if (resolution.scannedCode.isBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Inventory2, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(34.dp))
                            Text("Ready to Scan Part Label", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            Text(
                                text = "Use Live Camera Scan, Photo Scan, or a USB/Bluetooth barcode gun to instantly update store stock or mark pending car parts as Received.",
                                fontSize = 10.5.sp,
                                color = glass.subtleText
                            )
                        }
                    }
                } else {
                    if (resolution.pendingRequirements.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = invoiceNumber,
                                onValueChange = { invoiceNumber = it },
                                label = { Text("Invoice No. (Opt)", fontSize = 10.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = supplierOverride,
                                onValueChange = { supplierOverride = it },
                                label = { Text("Supplier (Opt)", fontSize = 10.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp, max = 330.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val renderPendingSection: () -> Unit = {
                            if (resolution.pendingRequirements.isNotEmpty()) {
                                item(key = "header_pending_rec") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "PENDING CAR PARTS (${resolution.pendingRequirements.size})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Black,
                                            color = StatusBlueReceived
                                        )
                                        if (resolution.pendingRequirements.size > 1) {
                                            TextButton(
                                                onClick = {
                                                    val ids = resolution.pendingRequirements.map { it.id }
                                                    viewModel.receiveRequirementsBatch(
                                                        requirementIds = ids,
                                                        invoiceNumber = invoiceNumber,
                                                        supplierOverride = supplierOverride
                                                    ) { count ->
                                                        Toast.makeText(context, "$count car part(s) marked Received!", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier
                                                    .height(28.dp)
                                                    .testTag("barcode_receive_all_btn")
                                            ) {
                                                Text("Receive All (${resolution.pendingRequirements.size})", fontSize = 10.5.sp, fontWeight = FontWeight.Black, color = StatusBlueReceived)
                                            }
                                        }
                                    }
                                }
                                items(resolution.pendingRequirements, key = { "rec_${it.id}" }) { req ->
                                    val pendQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                                    val isVor = req.priority.equals("VOR", ignoreCase = true)
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = glass.cardBackground,
                                        border = BorderStroke(
                                            width = if (isVor) 1.3.dp else 0.8.dp,
                                            color = if (isVor) Color(0xFF991B1B) else StatusBlueReceived.copy(alpha = 0.45f)
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Text(
                                                        text = req.registrationNumber,
                                                        fontWeight = FontWeight.Black,
                                                        fontSize = 11.5.sp,
                                                        color = AkPurplePrimary
                                                    )
                                                    if (isVor) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(Color(0xFF991B1B))
                                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                                        ) {
                                                            Text("VOR", fontSize = 8.5.sp, fontWeight = FontWeight.Black, color = Color.White)
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = req.partName,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "OEM: ${req.oemNumber.ifBlank { "N/A" }} • Pend: $pendQty • ${req.preferredSupplier.ifBlank { "Store" }}",
                                                    fontSize = 10.sp,
                                                    color = glass.subtleText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Button(
                                                onClick = {
                                                    viewModel.receiveParts(
                                                        requirementId = req.id,
                                                        vehicleId = req.vehicleId,
                                                        registrationNumber = req.registrationNumber,
                                                        partName = req.partName,
                                                        oemNumber = req.oemNumber,
                                                        supplier = supplierOverride.trim().ifBlank { req.preferredSupplier.ifBlank { "Workshop Store" } },
                                                        invoiceNumber = invoiceNumber.trim(),
                                                        invoiceDate = todayStr,
                                                        actualReceivedDate = todayStr,
                                                        newReceivingQuantity = pendQty,
                                                        purchasePrice = req.purchasePrice,
                                                        partCondition = "Good",
                                                        receivedBy = "AK Motors Staff",
                                                        remarks = "Barcode Scan Receive"
                                                    ) {
                                                        Toast.makeText(context, "${req.partName} (${req.registrationNumber}) Received!", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                modifier = Modifier.testTag("barcode_receive_item_btn_${req.id}"),
                                                colors = ButtonDefaults.buttonColors(containerColor = StatusBlueReceived),
                                                shape = RoundedCornerShape(8.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                Text("Receive ($pendQty)", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val renderStockSection: () -> Unit = {
                            if (resolution.matchedStockItems.isNotEmpty()) {
                                item(key = "header_stock_matches") {
                                    Text(
                                        text = "IN-STORE STOCK MATCHES (${resolution.matchedStockItems.size})",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        color = StatusGreenInstalled
                                    )
                                }
                                items(resolution.matchedStockItems, key = { "stk_${it.id}" }) { item ->
                                    val isLow = item.stockQuantity <= item.minStockAlert
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = glass.cardBackground,
                                        border = BorderStroke(1.dp, if (isLow) Color(0xFFFCA5A5) else StatusGreenInstalled.copy(alpha = 0.45f))
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${item.companyMake} ${item.vehicleModel} • ${item.location.ifBlank { "Store" }}",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = AkPurplePrimary
                                                    )
                                                    Text(
                                                        text = item.partName,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "OEM: ${item.oemPartNumber} • ${PdfGenerator.formatInr(item.price)}",
                                                        fontSize = 10.sp,
                                                        color = glass.subtleText
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(7.dp))
                                                        .background(if (isLow) glass.dangerCardBg else glass.successCardBg)
                                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                                ) {
                                                    Text(
                                                        text = "Qty: ${item.stockQuantity}",
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Black,
                                                        color = if (isLow) StatusRedPending else StatusGreenInstalled
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val newQty = (item.stockQuantity - 1).coerceAtLeast(0)
                                                        viewModel.updateInventoryStockQty(item.id, newQty)
                                                        Toast.makeText(context, "Stock updated: ${item.partName} -> $newQty", Toast.LENGTH_SHORT).show()
                                                    },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("barcode_stock_minus1_${item.id}"),
                                                    shape = RoundedCornerShape(8.dp),
                                                    contentPadding = PaddingValues(vertical = 5.dp)
                                                ) {
                                                    Text("-1 Out", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = StatusRedPending)
                                                }
                                                Button(
                                                    onClick = {
                                                        val newQty = item.stockQuantity + 1
                                                        viewModel.updateInventoryStockQty(item.id, newQty)
                                                        Toast.makeText(context, "Stock +1: ${item.partName} -> $newQty", Toast.LENGTH_SHORT).show()
                                                    },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("barcode_stock_plus1_${item.id}"),
                                                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                                                    shape = RoundedCornerShape(8.dp),
                                                    contentPadding = PaddingValues(vertical = 5.dp)
                                                ) {
                                                    Text("+1 In", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                                Button(
                                                    onClick = {
                                                        val newQty = item.stockQuantity + 5
                                                        viewModel.updateInventoryStockQty(item.id, newQty)
                                                        Toast.makeText(context, "Stock +5: ${item.partName} -> $newQty", Toast.LENGTH_SHORT).show()
                                                    },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("barcode_stock_plus5_${item.id}"),
                                                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                                                    shape = RoundedCornerShape(8.dp),
                                                    contentPadding = PaddingValues(vertical = 5.dp)
                                                ) {
                                                    Text("+5 In", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (pendingFirst) {
                            renderPendingSection()
                            renderStockSection()
                        } else {
                            renderStockSection()
                            renderPendingSection()
                        }

                        if (resolution.matchedOemParts.isNotEmpty() && resolution.matchedStockItems.isEmpty()) {
                            item(key = "oem_catalogue_hint") {
                                val oem = resolution.matchedOemParts.first()
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = glass.highlightCardBg,
                                    border = BorderStroke(0.8.dp, AkPurplePrimary.copy(alpha = 0.4f))
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text("OEM CATALOGUE MATCH FOUND", fontSize = 10.sp, fontWeight = FontWeight.Black, color = AkPurplePrimary)
                                        Text("${oem.vehicleMake} ${oem.vehicleModel} • ${oem.partName}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text(
                                            text = "OEM: ${oem.oemPartNumber} • Rate: ${PdfGenerator.formatInr(oem.defaultSellingPrice.takeIf { it > 0 } ?: oem.defaultPurchasePrice)}",
                                            fontSize = 10.5.sp,
                                            color = glass.subtleText
                                        )
                                    }
                                }
                            }
                        }

                        if (resolution.matchedStockItems.isEmpty() && onRequestAddStock != null) {
                            item(key = "add_new_stock_card") {
                                val prefilled = BarcodeWorkflowHelper.buildPrefilledStockItem(resolution.scannedCode, resolution)
                                Button(
                                    onClick = {
                                        onDismiss()
                                        onRequestAddStock(prefilled)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("barcode_add_to_stock_btn"),
                                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.AddBox, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add '${resolution.scannedCode}' to Store Stock", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (!resolution.hasAnyMatch && onRequestAddStock == null) {
                            item(key = "no_barcode_match_msg") {
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                ) {
                                    Text(
                                        text = "No pending car parts or store stock matched '${resolution.scannedCode}'. Check OEM number or filter list below.",
                                        fontSize = 11.sp,
                                        color = glass.subtleText,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onApplySearchFilter != null && resolution.scannedCode.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                onApplySearchFilter(resolution.scannedCode)
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Filter List", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Close", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
