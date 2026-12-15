package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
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
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.Supplier
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator
import com.example.ui.theme.*
import com.example.util.SplitPoSupplierGroup
import com.example.util.SplitPurchaseOrderHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen

@Composable
fun SplitPurchaseOrderModal(
    sourceRequirements: List<VehiclePartRequirement>,
    viewModel: GarageViewModel,
    initialExcludeOrdered: Boolean = true,
    subtitleLabel: String = "Auto-grouped by Supplier • VOR items first",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val glass = LocalGlassTheme.current
    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()
    val oemParts by viewModel.oemParts.collectAsStateWithLifecycle()

    var excludeAlreadyOrdered by remember { mutableStateOf(initialExcludeOrdered) }
    var markPartsOrdered by remember { mutableStateOf(true) }
    var expectedDelivery by remember { mutableStateOf("Next Day") }
    var customNotes by remember { mutableStateOf("") }
    var expandedGroupKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reassigningGroup by remember { mutableStateOf<SplitPoSupplierGroup?>(null) }
    var createdPos by remember { mutableStateOf<List<PurchaseOrder>?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    var groups by remember(sourceRequirements, suppliers, oemParts, excludeAlreadyOrdered) {
        mutableStateOf(
            SplitPurchaseOrderHelper.buildSupplierGroups(
                requirements = sourceRequirements,
                suppliers = suppliers,
                oemParts = oemParts,
                excludeAlreadyOrdered = excludeAlreadyOrdered
            )
        )
    }

    var selectedGroupKeys by remember(groups) {
        mutableStateOf(groups.map { it.groupKey }.toSet())
    }

    val selectedGroups = remember(groups, selectedGroupKeys) {
        groups.filter { it.groupKey in selectedGroupKeys }
    }
    val totalPosToCreate = selectedGroups.size
    val totalSelectedParts = selectedGroups.sumOf { it.lines.size }
    val totalSelectedUnits = selectedGroups.sumOf { it.totalUnits }
    val totalSelectedValue = selectedGroups.sumOf { it.totalAmount }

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
            if (createdPos != null) {
                val generatedPos = createdPos.orEmpty()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusGreenInstalled, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "${generatedPos.size} SPLIT PO(s) CREATED",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Black,
                                    color = StatusGreenInstalled
                                )
                                Text(
                                    text = "Share PO PDF or WhatsApp directly per supplier",
                                    fontSize = 10.5.sp,
                                    color = glass.subtleText
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp, max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(generatedPos, key = { it.id }) { po ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                border = BorderStroke(1.dp, glass.cardBorder)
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
                                        Text(
                                            text = po.poNumber,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.5.sp,
                                            color = AkOrangeAccent
                                        )
                                        Text(
                                            text = PdfGenerator.formatInr(po.totalAmount),
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.5.sp,
                                            color = AkPurplePrimary
                                        )
                                    }
                                    Text(
                                        text = po.supplierName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                    if (po.notes.isNotBlank()) {
                                        Text(
                                            text = po.notes,
                                            fontSize = 10.5.sp,
                                            color = glass.subtleText,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                viewModel.generatePurchaseOrderPdf(context, po) { file ->
                                                    onDismiss()
                                                    viewModel.navigateTo(Screen.PdfPreview(file, "PO - ${po.poNumber}"))
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("PO PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Button(
                                            onClick = {
                                                val phone = suppliers.firstOrNull {
                                                    it.name.equals(po.supplierName, ignoreCase = true)
                                                }?.let { it.whatsAppNumber.ifBlank { it.mobileNumber } }
                                                viewModel.sharePoOnWhatsApp(context, po, phone)
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(vertical = 6.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("WhatsApp", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Done", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                viewModel.navigateTo(Screen.PurchaseOrders)
                            },
                            modifier = Modifier.weight(1.2f),
                            colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("View All POs", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SUPPLIER-WISE SPLIT POs",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                color = AkOrangeAccent
                            )
                            Text(
                                text = subtitleLabel,
                                fontSize = 10.5.sp,
                                color = glass.subtleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }

                    // Options card
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Exclude Already Ordered Parts", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Switch(checked = excludeAlreadyOrdered, onCheckedChange = { excludeAlreadyOrdered = it })
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Mark Included Parts as ORDERED", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Switch(checked = markPartsOrdered, onCheckedChange = { markPartsOrdered = it })
                            }
                        }
                    }

                    if (groups.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = StatusGreenInstalled, modifier = Modifier.size(40.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (excludeAlreadyOrdered) "No unordered pending parts found." else "No pending parts found.",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                                if (excludeAlreadyOrdered) {
                                    TextButton(onClick = { excludeAlreadyOrdered = false }) {
                                        Text("Include Already Ordered Parts", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(min = 130.dp, max = 280.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(groups, key = { it.groupKey }) { grp ->
                                val isSelected = grp.groupKey in selectedGroupKeys
                                val isExpanded = grp.groupKey in expandedGroupKeys

                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("split_po_group_${grp.groupKey}"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) glass.highlightCardBg else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                    border = BorderStroke(
                                        width = if (isSelected) 1.2.dp else 0.7.dp,
                                        color = when {
                                            grp.isUnassigned && isSelected -> StatusRedPending
                                            isSelected -> AkOrangeAccent
                                            else -> glass.cardBorder
                                        }
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = { checked ->
                                                    selectedGroupKeys = if (checked) {
                                                        selectedGroupKeys + grp.groupKey
                                                    } else {
                                                        selectedGroupKeys - grp.groupKey
                                                    }
                                                },
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = grp.supplierName,
                                                        fontWeight = FontWeight.Black,
                                                        fontSize = 12.5.sp,
                                                        color = if (grp.isUnassigned) StatusRedPending else MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (grp.vorCount > 0) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(Color(0xFF991B1B))
                                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                                        ) {
                                                            Text(
                                                                text = "${grp.vorCount} VOR",
                                                                fontSize = 9.sp,
                                                                fontWeight = FontWeight.Black,
                                                                color = Color.White
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = "${grp.vehicleCount} car(s) • ${grp.lines.size} parts (${grp.totalUnits} qty) • ${PdfGenerator.formatInr(grp.totalAmount)}",
                                                    fontSize = 10.5.sp,
                                                    color = glass.subtleText
                                                )
                                            }
                                            TextButton(
                                                onClick = { reassigningGroup = grp },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                modifier = Modifier
                                                    .height(28.dp)
                                                    .testTag("split_po_assign_${grp.groupKey}")
                                            ) {
                                                Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(14.dp), tint = AkPurplePrimary)
                                                Spacer(modifier = Modifier.width(2.dp))
                                                Text(
                                                    text = if (grp.isUnassigned) "Assign" else "Change",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AkPurplePrimary
                                                )
                                            }
                                        }

                                        // Preview line + Expand toggle
                                        val previewSummary = grp.lines.take(2).joinToString(", ") {
                                            val tag = if (it.priority.equals("VOR", ignoreCase = true)) "[VOR] " else ""
                                            "$tag${it.partName} (${it.vehicleNumber}) x${it.pendingQuantity}"
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    expandedGroupKeys = if (isExpanded) {
                                                        expandedGroupKeys - grp.groupKey
                                                    } else {
                                                        expandedGroupKeys + grp.groupKey
                                                    }
                                                },
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = previewSummary,
                                                fontSize = 10.sp,
                                                color = AkPurplePrimary,
                                                maxLines = if (isExpanded) 3 else 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = "Toggle details",
                                                modifier = Modifier.size(16.dp),
                                                tint = glass.subtleText
                                            )
                                        }

                                        if (isExpanded) {
                                            HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                grp.lines.forEach { line ->
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = "${if (line.priority.equals("VOR", ignoreCase = true)) "[VOR] " else ""}${line.partName}",
                                                                fontSize = 10.5.sp,
                                                                fontWeight = if (line.priority.equals("VOR", ignoreCase = true)) FontWeight.Black else FontWeight.SemiBold,
                                                                color = if (line.priority.equals("VOR", ignoreCase = true)) Color(0xFF991B1B) else MaterialTheme.colorScheme.onSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                text = "${line.vehicleNumber} • OEM: ${line.oemNumber.ifBlank { "N/A" }} • Qty ${line.pendingQuantity}",
                                                                fontSize = 9.5.sp,
                                                                color = glass.subtleText
                                                            )
                                                        }
                                                        Text(
                                                            text = PdfGenerator.formatInr(line.lineTotal),
                                                            fontSize = 10.5.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = expectedDelivery,
                                onValueChange = { expectedDelivery = it },
                                label = { Text("Expected Delivery", fontSize = 10.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier.weight(0.9f)
                            )
                            OutlinedTextField(
                                value = customNotes,
                                onValueChange = { customNotes = it },
                                label = { Text("PO Note (Optional)", fontSize = 10.5.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier.weight(1.1f)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = glass.highlightCardBg
                        ) {
                            Text(
                                text = "Ready: $totalPosToCreate Split PO(s) • $totalSelectedParts Parts ($totalSelectedUnits qty) • ${PdfGenerator.formatInr(totalSelectedValue)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = AkPurplePrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(0.7f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Cancel", fontSize = 11.5.sp)
                        }
                        Button(
                            onClick = {
                                if (selectedGroups.isEmpty() || isSubmitting) {
                                    Toast.makeText(context, "Select at least 1 supplier group", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                isSubmitting = true
                                viewModel.createSplitPurchaseOrders(
                                    groups = selectedGroups,
                                    expectedDeliveryDate = expectedDelivery,
                                    customNotes = customNotes,
                                    markRequirementsOrdered = markPartsOrdered
                                ) { summary ->
                                    isSubmitting = false
                                    Toast.makeText(
                                        context,
                                        "Created ${summary.createdPos.size} PO(s)${if (summary.updatedRequirementsCount > 0) " • ${summary.updatedRequirementsCount} parts marked Ordered" else ""}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    createdPos = summary.createdPos
                                }
                            },
                            enabled = selectedGroups.isNotEmpty() && !isSubmitting,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("confirm_create_split_pos_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isSubmitting) "Creating..." else "Create $totalPosToCreate Split PO(s)",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
            }
        }
    }

    reassigningGroup?.let { grp ->
        AssignSupplierDialog(
            currentName = if (grp.isUnassigned) "" else grp.supplierName,
            suppliers = suppliers,
            onDismiss = { reassigningGroup = null },
            onSelect = { chosen ->
                val clean = chosen.trim().ifBlank { SplitPurchaseOrderHelper.UNASSIGNED_SUPPLIER_LABEL }
                val updated = SplitPurchaseOrderHelper.reassignSupplierInGroups(
                    groups = groups,
                    sourceGroupKey = grp.groupKey,
                    newSupplierName = clean,
                    suppliers = suppliers
                )
                groups = updated
                selectedGroupKeys = (selectedGroupKeys - grp.groupKey) + clean.lowercase()
                reassigningGroup = null
            }
        )
    }
}

@Composable
private fun AssignSupplierDialog(
    currentName: String,
    suppliers: List<Supplier>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var customName by remember { mutableStateOf(currentName) }
    val glass = LocalGlassTheme.current

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ASSIGN / CHANGE SUPPLIER",
                    fontWeight = FontWeight.Black,
                    fontSize = 13.5.sp,
                    color = AkPurplePrimary
                )
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("Supplier Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (suppliers.isNotEmpty()) {
                    Text("Or tap saved supplier:", fontSize = 10.5.sp, color = glass.subtleText)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(suppliers, key = { it.id }) { sup ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(sup.name) },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(sup.name, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text(sup.mobileNumber, fontSize = 10.5.sp, color = glass.subtleText)
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(0.8f), shape = RoundedCornerShape(9.dp)) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onSelect(customName) },
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(9.dp)
                    ) {
                        Text("Apply Supplier", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
