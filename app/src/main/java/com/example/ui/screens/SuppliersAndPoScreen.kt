package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.Supplier
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.SplitPurchaseOrderModal
import com.example.ui.theme.*
import com.example.util.WhatsAppHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuppliersAndPoScreen(
    viewModel: GarageViewModel,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBack() }

    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()
    val purchaseOrders by viewModel.purchaseOrders.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var showAddSupplierDialog by remember { mutableStateOf(false) }
    var editingSupplier by remember { mutableStateOf<Supplier?>(null) }
    var supplierToDelete by remember { mutableStateOf<Supplier?>(null) }
    var showCreatePoDialog by remember { mutableStateOf(false) }
    var showSplitPoDialog by remember { mutableStateOf(false) }
    var poToDelete by remember { mutableStateOf<PurchaseOrder?>(null) }

    val pendingForPoCount = remember(requirements) {
        requirements.count { it.receivedQuantity < it.requiredQuantity || it.status == "PENDING" }
    }

    val filteredSuppliers = remember(suppliers, searchQuery) {
        if (searchQuery.isBlank()) suppliers
        else suppliers.filter { s ->
            s.name.contains(searchQuery, ignoreCase = true) ||
                s.contactPerson.contains(searchQuery, ignoreCase = true) ||
                s.mobileNumber.contains(searchQuery, ignoreCase = true) ||
                s.address.contains(searchQuery, ignoreCase = true) ||
                s.partsSupplied.contains(searchQuery, ignoreCase = true) ||
                s.gstNumber.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredPos = remember(purchaseOrders, searchQuery) {
        if (searchQuery.isBlank()) purchaseOrders
        else purchaseOrders.filter { po ->
            po.poNumber.contains(searchQuery, ignoreCase = true) ||
                po.supplierName.contains(searchQuery, ignoreCase = true) ||
                po.status.contains(searchQuery, ignoreCase = true) ||
                po.notes.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (selectedTab == 0) "Suppliers & Rate Directory" else "Purchase Orders (PO)",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (selectedTab == 0) showAddSupplierDialog = true else showCreatePoDialog = true
                        },
                        modifier = Modifier.testTag("add_supplier_or_po_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add", tint = AkPurplePrimary)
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
                .padding(horizontal = 16.dp)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                divider = {}
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Suppliers (${suppliers.size})", fontWeight = FontWeight.Bold) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Purchase Orders (${purchaseOrders.size})", fontWeight = FontWeight.Bold) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        if (selectedTab == 0) "Search Supplier, Mobile, GST, Specialty..."
                        else "Search PO Number, Supplier, Status..."
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("suppliers_search_input"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedTab == 0) {
                if (filteredSuppliers.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No suppliers found. Tap '+' above to add a supplier.",
                            modifier = Modifier.padding(16.dp),
                            color = glass.subtleText,
                            fontSize = 12.5.sp
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 90.dp)
                    ) {
                        items(filteredSuppliers, key = { it.id }) { s ->
                            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = s.name,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.5.sp,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (glass.isDark) Color(0xFFF59E0B).copy(alpha = 0.22f) else Color(0xFFFEF3C7))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "★ ${String.format(Locale.US, "%.1f", s.rating)}",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (glass.isDark) Color(0xFFFCD34D) else Color(0xFFD97706),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    if (s.contactPerson.isNotBlank()) {
                                        Text("Contact Person: ${s.contactPerson}", fontSize = 12.sp, color = glass.subtleText)
                                    }
                                    Text(
                                        text = "Mobile: ${s.mobileNumber}${if (s.whatsAppNumber.isNotBlank() && s.whatsAppNumber != s.mobileNumber) " • WA: ${s.whatsAppNumber}" else ""}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AkPurplePrimary
                                    )
                                    if (s.address.isNotBlank()) {
                                        Text("Address: ${s.address}", fontSize = 11.5.sp, color = glass.subtleText)
                                    }
                                    if (s.gstNumber.isNotBlank()) {
                                        Text("GSTIN: ${s.gstNumber}", fontSize = 11.sp, color = glass.subtleText)
                                    }
                                    if (s.partsSupplied.isNotBlank()) {
                                        Text("Specialty: ${s.partsSupplied}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface)
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Button(
                                            onClick = { editingSupplier = s },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("edit_supplier_${s.id}"),
                                            colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Edit", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }

                                        Button(
                                            onClick = {
                                                val allPending = requirements.filter { it.receivedQuantity < it.requiredQuantity }
                                                val matchedPending = allPending.filter {
                                                    it.preferredSupplier.equals(s.name, ignoreCase = true)
                                                }.ifEmpty { allPending }
                                                val msg = WhatsAppHelper.buildSupplierPendingPartsMessage(s.name, matchedPending)
                                                WhatsAppHelper.openWhatsAppMessage(
                                                    context,
                                                    s.whatsAppNumber.ifBlank { s.mobileNumber },
                                                    msg
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1.1f)
                                                .testTag("whatsapp_supplier_${s.id}"),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp Supplier", modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("WhatsApp", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                val phone = s.mobileNumber.filter { it.isDigit() || it == '+' }
                                                if (phone.isNotBlank()) {
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                                                    }.onFailure {
                                                        Toast.makeText(context, "No phone dialer available", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(0.8f),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Default.Call, contentDescription = "Call Supplier", modifier = Modifier.size(13.dp), tint = StatusGreenInstalled)
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Call", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }

                                        IconButton(
                                            onClick = { supplierToDelete = s },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Supplier", tint = Color(0xFFDC2626))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Button(
                    onClick = { showSplitPoDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("po_split_from_pending_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Auto-Split POs from Pending Parts ($pendingForPoCount)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (filteredPos.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No purchase orders found. Tap 'Auto-Split POs' or '+' above to create a PO.",
                            modifier = Modifier.padding(16.dp),
                            color = glass.subtleText,
                            fontSize = 12.5.sp
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 90.dp)
                    ) {
                        items(filteredPos, key = { it.id }) { po ->
                            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = po.poNumber,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.sp,
                                            color = AkOrangeAccent,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    when (po.status) {
                                                        "Received" -> StatusGreenBg
                                                        "Partial" -> StatusYellowBg
                                                        else -> glass.pillActiveBg
                                                    }
                                                )
                                                .clickable {
                                                    val nextStatus = when (po.status) {
                                                        "Placed" -> "Partial"
                                                        "Partial" -> "Received"
                                                        else -> "Placed"
                                                    }
                                                    viewModel.updatePurchaseOrder(po.copy(status = nextStatus))
                                                    Toast.makeText(context, "${po.poNumber} status -> $nextStatus", Toast.LENGTH_SHORT).show()
                                                }
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "${po.status} ↻",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = when (po.status) {
                                                    "Received" -> StatusGreenInstalled
                                                    "Partial" -> StatusYellowOrdered
                                                    else -> AkPurplePrimary
                                                },
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        IconButton(
                                            onClick = { poToDelete = po },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete PO", tint = Color(0xFFDC2626), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Text("Supplier: ${po.supplierName} • Date: ${po.orderDate}", fontSize = 11.5.sp, color = glass.subtleText)
                                    Text("Total PO Amount: ${PdfGenerator.formatInr(po.totalAmount)}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    if (po.notes.isNotBlank()) {
                                        Text("Notes: ${po.notes}", fontSize = 11.sp, color = glass.subtleText)
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                viewModel.generatePurchaseOrderPdf(context, po) { file ->
                                                    viewModel.navigateTo(Screen.PdfPreview(file, "PO - ${po.poNumber}"))
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(vertical = 8.dp)
                                        ) {
                                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("PO PDF", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                        }

                                        Button(
                                            onClick = {
                                                val matchedPhone = suppliers.firstOrNull {
                                                    it.name.equals(po.supplierName, ignoreCase = true)
                                                }?.let { it.whatsAppNumber.ifBlank { it.mobileNumber } }
                                                viewModel.sharePoOnWhatsApp(context, po, matchedPhone)
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("whatsapp_po_${po.id}"),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(vertical = 8.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp PO", modifier = Modifier.size(15.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("WhatsApp PO", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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

    if (showAddSupplierDialog) {
        AddOrEditSupplierModal(
            supplierToEdit = null,
            viewModel = viewModel,
            onDismiss = { showAddSupplierDialog = false }
        )
    }

    editingSupplier?.let { sup ->
        AddOrEditSupplierModal(
            supplierToEdit = sup,
            viewModel = viewModel,
            onDismiss = { editingSupplier = null }
        )
    }

    supplierToDelete?.let { sup ->
        AlertDialog(
            onDismissRequest = { supplierToDelete = null },
            title = { Text("Delete Supplier?", fontWeight = FontWeight.Black) },
            text = { Text("Remove '${sup.name}' from the supplier directory?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSupplier(sup)
                        Toast.makeText(context, "Supplier removed", Toast.LENGTH_SHORT).show()
                        supplierToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { supplierToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCreatePoDialog) {
        CreatePoModal(
            viewModel = viewModel,
            suppliers = suppliers,
            existingPos = purchaseOrders,
            onDismiss = { showCreatePoDialog = false }
        )
    }

    if (showSplitPoDialog) {
        SplitPurchaseOrderModal(
            sourceRequirements = requirements,
            viewModel = viewModel,
            initialExcludeOrdered = true,
            subtitleLabel = "All Pending Workshop Parts grouped by Supplier",
            onDismiss = { showSplitPoDialog = false }
        )
    }

    poToDelete?.let { po ->
        AlertDialog(
            onDismissRequest = { poToDelete = null },
            title = { Text("Delete Purchase Order?", fontWeight = FontWeight.Black) },
            text = { Text("Delete ${po.poNumber} (${po.supplierName})?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deletePurchaseOrder(po)
                        Toast.makeText(context, "${po.poNumber} deleted", Toast.LENGTH_SHORT).show()
                        poToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { poToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun AddOrEditSupplierModal(
    supplierToEdit: Supplier?,
    viewModel: GarageViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEditing = supplierToEdit != null

    var name by remember { mutableStateOf(supplierToEdit?.name ?: "") }
    var contact by remember { mutableStateOf(supplierToEdit?.contactPerson ?: "") }
    var mobile by remember { mutableStateOf(supplierToEdit?.mobileNumber ?: "") }
    var whatsApp by remember { mutableStateOf(supplierToEdit?.whatsAppNumber ?: "") }
    var address by remember { mutableStateOf(supplierToEdit?.address ?: "Amravati") }
    var gst by remember { mutableStateOf(supplierToEdit?.gstNumber ?: "") }
    var email by remember { mutableStateOf(supplierToEdit?.email ?: "") }
    var parts by remember { mutableStateOf(supplierToEdit?.partsSupplied ?: "OEM Genuine Body & Mechanical") }
    var rating by remember { mutableStateOf(supplierToEdit?.rating?.toString() ?: "4.5") }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isEditing) "EDIT SUPPLIER DETAILS" else "ADD AUTO SUPPLIER",
                    fontWeight = FontWeight.Black,
                    fontSize = 14.5.sp,
                    color = AkPurplePrimary
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Supplier / Shop Name *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = contact,
                    onValueChange = { contact = it },
                    label = { Text("Contact Person") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it },
                        label = { Text("Mobile *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = whatsApp,
                        onValueChange = { whatsApp = it },
                        label = { Text("WhatsApp") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Shop Address") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = gst,
                        onValueChange = { gst = it },
                        label = { Text("GST Number") },
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = rating,
                        onValueChange = { rating = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Rating (1-5)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.9f),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = parts,
                    onValueChange = { parts = it },
                    label = { Text("Parts Supplied / Brands") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(0.8f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            if (name.isBlank() || mobile.isBlank()) {
                                Toast.makeText(context, "Supplier name and mobile required", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val parsedRating = (rating.toFloatOrNull() ?: 4.5f).coerceIn(1f, 5f)
                            val updatedSupplier = Supplier(
                                id = supplierToEdit?.id ?: 0,
                                name = name.trim(),
                                contactPerson = contact.trim(),
                                mobileNumber = mobile.trim(),
                                whatsAppNumber = whatsApp.trim().ifBlank { mobile.trim() },
                                address = address.trim(),
                                gstNumber = gst.trim(),
                                email = email.trim(),
                                partsSupplied = parts.trim(),
                                rating = parsedRating
                            )
                            if (isEditing) {
                                viewModel.updateSupplier(updatedSupplier)
                                Toast.makeText(context, "Supplier details updated!", Toast.LENGTH_SHORT).show()
                            } else {
                                viewModel.addSupplier(updatedSupplier)
                                Toast.makeText(context, "Supplier saved!", Toast.LENGTH_SHORT).show()
                            }
                            onDismiss()
                        },
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (isEditing) "Update Supplier" else "Save Supplier", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun CreatePoModal(
    viewModel: GarageViewModel,
    suppliers: List<Supplier>,
    existingPos: List<PurchaseOrder> = emptyList(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val nextPoDefault = remember(existingPos) {
        val yearStr = SimpleDateFormat("yyyy", Locale.US).format(Date())
        val prefix = "AKM/PO/$yearStr/"
        val existingIds = existingPos.map { it.poNumber.uppercase() }.toSet()
        var seq = (existingPos.mapNotNull {
            it.poNumber.substringAfterLast("/", "").toIntOrNull()
        }.maxOrNull() ?: 0) + 1
        while ((prefix + String.format(Locale.US, "%03d", seq)).uppercase() in existingIds) {
            seq++
        }
        prefix + String.format(Locale.US, "%03d", seq)
    }
    var poNumber by remember(nextPoDefault) { mutableStateOf(nextPoDefault) }
    var selectedSupplier by remember { mutableStateOf(suppliers.firstOrNull()?.name ?: "Amravati Auto Spares") }
    var amount by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("Urgent OEM order") }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("CREATE PURCHASE ORDER (PO)", fontWeight = FontWeight.Black, fontSize = 14.sp, color = AkOrangeAccent)

                OutlinedTextField(
                    value = poNumber,
                    onValueChange = { poNumber = it },
                    label = { Text("PO Number *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = selectedSupplier,
                    onValueChange = { selectedSupplier = it },
                    label = { Text("Supplier Name *") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Total Amount (₹)") },
                    placeholder = { Text("e.g. 8500") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Order Notes / Parts Summary") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp)
                )

                Button(
                    onClick = {
                        val cleanPo = poNumber.trim()
                        val cleanSupplier = selectedSupplier.trim()
                        if (cleanPo.isBlank()) {
                            Toast.makeText(context, "PO Number is required", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (cleanSupplier.isBlank()) {
                            Toast.makeText(context, "Supplier Name is required", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (existingPos.any { it.id.equals(cleanPo, ignoreCase = true) || it.poNumber.equals(cleanPo, ignoreCase = true) }) {
                            Toast.makeText(context, "PO Number $cleanPo already exists", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val po = PurchaseOrder(
                            id = cleanPo,
                            poNumber = cleanPo,
                            supplierName = cleanSupplier,
                            orderDate = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date()),
                            totalAmount = (amount.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            status = "Placed",
                            notes = notes.trim()
                        )
                        viewModel.createPurchaseOrder(po, emptyList()) {
                            Toast.makeText(context, "PO created successfully!", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Generate Purchase Order", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
