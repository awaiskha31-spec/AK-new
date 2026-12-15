package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.entity.UsedCarPart
import com.example.data.entity.Vehicle
import com.example.pdf.PdfGenerator
import com.example.ui.components.GlassCard
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.AkOrangeAccent
import com.example.ui.theme.AkPurplePastel
import com.example.ui.theme.AkPurplePrimary
import com.example.ui.theme.LocalGlassTheme
import com.example.util.PartsDocumentHelper
import com.example.util.WhatsAppHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val USED_PART_STATUSES = listOf("PENDING", "ORDERED", "RECEIVED", "INSTALLED")
val USED_PART_CONDITIONS = listOf("Good Working", "Tested OK", "Minor Repair Needed", "Paint Required")

fun LazyListScope.vehicleUsedPartsTabItems(
    vehicle: Vehicle,
    usedParts: List<UsedCarPart>,
    selectedStatusFilter: String,
    onStatusFilterChange: (String) -> Unit,
    context: Context,
    onAddUsedPart: () -> Unit,
    onEditUsedPart: (UsedCarPart) -> Unit,
    onDeleteUsedPart: (UsedCarPart) -> Unit,
    onQuickStatusChange: (UsedCarPart, String) -> Unit,
    onZoomPhoto: (UsedCarPart) -> Unit,
    onShareUsedPartsPdf: () -> Unit
) {
    val pendingCount = usedParts.count { it.status == "PENDING" }
    val orderedCount = usedParts.count { it.status == "ORDERED" }
    val receivedCount = usedParts.count { it.status == "RECEIVED" }
    val installedCount = usedParts.count { it.status == "INSTALLED" }
    val totalAgreedSpend = usedParts.sumOf { it.agreedPrice }
    val totalSavings = usedParts.sumOf { (it.estimatedNewPrice - it.agreedPrice).coerceAtLeast(0.0) }

    val filteredParts = if (selectedStatusFilter == "All") {
        usedParts
    } else {
        usedParts.filter { it.status.equals(selectedStatusFilter, ignoreCase = true) }
    }

    item(key = "used_parts_header") {
        val glass = LocalGlassTheme.current
        GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 3.dp) {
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
                            text = "USED / SALVAGE CAR PARTS TRACKER",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = AkOrangeAccent
                        )
                        Text(
                            text = "Dedicated Used Parts Tracker • Separate from OEM Parts Control & Pending Hub",
                            fontSize = 10.5.sp,
                            color = glass.subtleText
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (glass.isDark) AkOrangeAccent.copy(alpha = 0.20f) else Color(0xFFFFEDD5))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "ISOLATED",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = if (glass.isDark) AkOrangeAccent else Color(0xFF9A3412)
                        )
                    }
                }

                // Summary KPI Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    UsedMetricPill("Pending", pendingCount, Color(0xFFDC2626))
                    UsedMetricPill("Ordered", orderedCount, Color(0xFFD97706))
                    UsedMetricPill("Received", receivedCount, Color(0xFF2563EB))
                    UsedMetricPill("Installed", installedCount, Color(0xFF047857))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Used Spend: ${PdfGenerator.formatInr(totalAgreedSpend)}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (totalSavings > 0) {
                        Text(
                            text = "Saved vs New OEM: ${PdfGenerator.formatInr(totalSavings)}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF047857)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onAddUsedPart,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_used_car_part_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Used Part", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    if (usedParts.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onShareUsedPartsPdf,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_used_parts_pdf_btn"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = AkOrangeAccent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Used Parts PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AkOrangeAccent)
                        }
                    }
                }

                // Filter Chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("All") + USED_PART_STATUSES) { status ->
                        FilterChip(
                            selected = selectedStatusFilter == status,
                            onClick = { onStatusFilterChange(status) },
                            label = { Text(status, fontSize = 11.sp) }
                        )
                    }
                }
            }
        }
    }

    if (filteredParts.isEmpty()) {
        item(key = "used_parts_empty") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CarRepair,
                        contentDescription = null,
                        tint = AkOrangeAccent.copy(alpha = 0.7f),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = if (usedParts.isEmpty()) "No used car parts added yet" else "No used parts with status $selectedStatusFilter",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Track used/salvage bumpers, doors, ECM, headlights or alloys with photo, condition grade, vendor rate & Pending/Received status.",
                        fontSize = 11.5.sp,
                        color = glass.subtleText
                    )
                }
            }
        }
    } else {
        items(filteredParts, key = { "used_part_${it.id}" }) { part ->
            UsedCarPartCard(
                part = part,
                vehicle = vehicle,
                context = context,
                onEdit = { onEditUsedPart(part) },
                onDelete = { onDeleteUsedPart(part) },
                onQuickStatusChange = { next -> onQuickStatusChange(part, next) },
                onZoomPhoto = { onZoomPhoto(part) }
            )
        }
    }
}

@Composable
private fun UsedMetricPill(label: String, count: Int, tint: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$count",
            fontSize = 15.sp,
            fontWeight = FontWeight.Black,
            color = tint
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint.copy(alpha = 0.85f)
        )
    }
}

@Composable
private fun UsedCarPartCard(
    part: UsedCarPart,
    vehicle: Vehicle,
    context: Context,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onQuickStatusChange: (String) -> Unit,
    onZoomPhoto: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val (statusBg, statusFg) = when (part.status) {
        "INSTALLED" -> (if (glass.isDark) Color(0xFF10B981).copy(alpha = 0.22f) else Color(0xFFD1FAE5)) to (if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF065F46))
        "RECEIVED" -> (if (glass.isDark) Color(0xFF3B82F6).copy(alpha = 0.22f) else Color(0xFFDBEAFE)) to (if (glass.isDark) Color(0xFF93C5FD) else Color(0xFF1E40AF))
        "ORDERED" -> (if (glass.isDark) Color(0xFFF59E0B).copy(alpha = 0.22f) else Color(0xFFFEF3C7)) to (if (glass.isDark) Color(0xFFFCD34D) else Color(0xFF92400E))
        else -> (if (glass.isDark) Color(0xFFEF4444).copy(alpha = 0.22f) else Color(0xFFFEE2E2)) to (if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B))
    }
    val savings = (part.estimatedNewPrice - part.agreedPrice).coerceAtLeast(0.0)

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("used_part_card_${part.id}"),
        elevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AkPurplePastel)
                        .border(0.8.dp, glass.cardBorder, RoundedCornerShape(10.dp))
                        .clickable(enabled = part.photoUri.isNotBlank()) { onZoomPhoto() },
                    contentAlignment = Alignment.Center
                ) {
                    if (part.photoUri.isNotBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(part.photoUri)
                                .size(220)
                                .crossfade(true)
                                .build(),
                            contentDescription = part.partName,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.BuildCircle,
                            contentDescription = null,
                            tint = AkOrangeAccent,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(statusBg)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(part.status, fontSize = 9.5.sp, fontWeight = FontWeight.Black, color = statusFg)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(glass.pillActiveBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(part.conditionGrade, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = AkPurplePrimary)
                        }
                    }

                    Text(
                        text = part.partName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (part.partCode.isNotBlank()) {
                        Text("Part Code: ${part.partCode}", fontSize = 11.sp, color = glass.subtleText)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Rate: ${PdfGenerator.formatInr(part.agreedPrice)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = AkPurplePrimary
                        )
                        if (savings > 0) {
                            Text(
                                text = "Saved ${PdfGenerator.formatInr(savings)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF047857)
                            )
                        }
                    }

                    if (part.vendorName.isNotBlank() || part.vendorMobile.isNotBlank()) {
                        Text(
                            text = "Vendor: ${listOf(part.vendorName, part.vendorMobile).filter { it.isNotBlank() }.joinToString(" • ")}",
                            fontSize = 11.sp,
                            color = glass.subtleText
                        )
                    }

                    if (part.receivedDate.isNotBlank()) {
                        Text(
                            text = "Received on ${part.receivedDate}",
                            fontSize = 10.5.sp,
                            color = Color(0xFF047857),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (part.notes.isNotBlank()) {
                        Text(
                            text = part.notes,
                            fontSize = 10.5.sp,
                            color = glass.subtleText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = glass.cardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (part.status) {
                    "PENDING" -> {
                        OutlinedButton(
                            onClick = { onQuickStatusChange("ORDERED") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp)
                        ) {
                            Text("Mark Ordered", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { onQuickStatusChange("RECEIVED") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 5.dp)
                        ) {
                            Text("Mark Received", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    "ORDERED" -> {
                        Button(
                            onClick = { onQuickStatusChange("RECEIVED") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)
                        ) {
                            Text("Mark Received", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    "RECEIVED" -> {
                        Button(
                            onClick = { onQuickStatusChange("INSTALLED") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)
                        ) {
                            Text("Mark Installed", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    else -> {
                        OutlinedButton(
                            onClick = { onQuickStatusChange("PENDING") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)
                        ) {
                            Text("Reopen Pending", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                IconButton(
                    onClick = {
                        val inquiry = "AK Motors Amravati Used Part Inquiry\n" +
                            "Vehicle: ${vehicle.make} ${vehicle.model} (${vehicle.registrationNumber})\n" +
                            "Required Used Part: ${part.partName}" +
                            (if (part.partCode.isNotBlank()) " (${part.partCode})" else "") +
                            "\nCondition Needed: ${part.conditionGrade}\nPlease share availability & best rate."
                        WhatsAppHelper.openWhatsAppMessage(context, part.vendorMobile.ifBlank { null }, inquiry)
                    },
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF15803D).copy(alpha = if (glass.isDark) 0.22f else 0.14f))
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "WhatsApp Used Part Vendor", tint = if (glass.isDark) Color(0xFF4ADE80) else Color(0xFF15803D), modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(glass.pillActiveBg)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Used Part", tint = AkPurplePrimary, modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFDC2626).copy(alpha = if (glass.isDark) 0.22f else 0.14f))
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Used Part", tint = Color(0xFFDC2626), modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
fun AddEditUsedCarPartModal(
    vehicle: Vehicle,
    existingPart: UsedCarPart?,
    context: Context,
    onDismiss: () -> Unit,
    onSave: (UsedCarPart) -> Unit
) {
    val scope = rememberCoroutineScope()
    var partName by remember { mutableStateOf(existingPart?.partName ?: "") }
    var partCode by remember { mutableStateOf(existingPart?.partCode ?: "") }
    var photoUri by remember { mutableStateOf(existingPart?.photoUri ?: "") }
    var status by remember { mutableStateOf(existingPart?.status ?: "PENDING") }
    var conditionGrade by remember { mutableStateOf(existingPart?.conditionGrade ?: USED_PART_CONDITIONS.first()) }
    var vendorName by remember { mutableStateOf(existingPart?.vendorName ?: "") }
    var vendorMobile by remember { mutableStateOf(existingPart?.vendorMobile ?: "") }
    var agreedPriceText by remember {
        mutableStateOf(
            if (existingPart != null && existingPart.agreedPrice > 0) {
                if (existingPart.agreedPrice % 1.0 == 0.0) existingPart.agreedPrice.toInt().toString()
                else existingPart.agreedPrice.toString()
            } else ""
        )
    }
    var newOemPriceText by remember {
        mutableStateOf(
            if (existingPart != null && existingPart.estimatedNewPrice > 0) {
                if (existingPart.estimatedNewPrice % 1.0 == 0.0) existingPart.estimatedNewPrice.toInt().toString()
                else existingPart.estimatedNewPrice.toString()
            } else ""
        )
    }
    var notes by remember { mutableStateOf(existingPart?.notes ?: "") }
    var isCopyingPhoto by remember { mutableStateOf(false) }

    val photoSourcePicker = rememberImageSourcePicker(
        title = "Upload Used Part Photo"
    ) { picked ->
        isCopyingPhoto = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, picked, "used_parts", "used")
            }
            isCopyingPhoto = false
            if (!saved.isNullOrBlank()) {
                photoUri = saved
                Toast.makeText(context, "Used part photo attached!", Toast.LENGTH_SHORT).show()
            }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (existingPart != null) "Edit Used Car Part" else "Add Used Car Part",
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            color = AkOrangeAccent
                        )
                        Text(
                            text = "${vehicle.registrationNumber} • ${vehicle.make} ${vehicle.model}",
                            fontSize = 11.sp,
                            color = AkPurplePrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                // Photo Upload Box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AkPurplePastel)
                        .border(1.dp, AkPurplePrimary.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                        .clickable {
                            photoSourcePicker.launchChooser()
                        }
                        .testTag("used_part_modal_photo_box"),
                    contentAlignment = Alignment.Center
                ) {
                    if (photoUri.isNotBlank()) {
                        AsyncImage(
                            model = photoUri,
                            contentDescription = "Used Part Photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = AkPurplePrimary, modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Tap to upload Used Part Photo", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary)
                        }
                    }
                }

                if (isCopyingPhoto) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AkOrangeAccent)
                }

                OutlinedTextField(
                    value = partName,
                    onValueChange = { partName = it },
                    label = { Text("Used Part Name *") },
                    placeholder = { Text("e.g. Left Front Door Shell / Headlight") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("used_part_modal_name_input"),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )

                OutlinedTextField(
                    value = partCode,
                    onValueChange = { partCode = it },
                    label = { Text("Part Number / Yard Tag (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )

                Text("Status", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(USED_PART_STATUSES) { s ->
                        FilterChip(
                            selected = status == s,
                            onClick = { status = s },
                            label = { Text(s, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                }

                Text("Condition Grade", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(USED_PART_CONDITIONS) { grade ->
                        FilterChip(
                            selected = conditionGrade == grade,
                            onClick = { conditionGrade = grade },
                            label = { Text(grade, fontSize = 10.5.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = agreedPriceText,
                        onValueChange = { agreedPriceText = it },
                        label = { Text("Used Rate (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newOemPriceText,
                        onValueChange = { newOemPriceText = it },
                        label = { Text("New OEM Price (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = vendorName,
                        onValueChange = { vendorName = it },
                        label = { Text("Salvage Vendor Name") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = vendorMobile,
                        onValueChange = { vendorMobile = it },
                        label = { Text("Vendor Mobile") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Testing / Warranty / Fitment Notes") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    maxLines = 2
                )

                Button(
                    onClick = {
                        val cleanName = partName.trim()
                        if (cleanName.isBlank()) {
                            Toast.makeText(context, "Please enter Used Part Name", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val today = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
                        val recDate = when {
                            status == "RECEIVED" && (existingPart?.receivedDate.isNullOrBlank()) -> today
                            else -> existingPart?.receivedDate.orEmpty()
                        }
                        val part = UsedCarPart(
                            id = existingPart?.id ?: 0L,
                            vehicleId = vehicle.id,
                            registrationNumber = vehicle.registrationNumber,
                            partName = cleanName,
                            partCode = partCode.trim(),
                            photoUri = photoUri,
                            status = status,
                            conditionGrade = conditionGrade,
                            vendorName = vendorName.trim(),
                            vendorMobile = vendorMobile.trim(),
                            agreedPrice = agreedPriceText.toDoubleOrNull() ?: 0.0,
                            estimatedNewPrice = newOemPriceText.toDoubleOrNull() ?: 0.0,
                            receivedDate = recDate,
                            notes = notes.trim(),
                            createdAt = existingPart?.createdAt ?: System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                        onSave(part)
                    },
                    enabled = !isCopyingPhoto,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("used_part_modal_save_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (existingPart != null) "Update Used Part" else "Save Used Part", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
