package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.example.data.entity.DeletedEstimateRecord
import com.example.data.entity.DeletedPartRecord
import com.example.data.entity.DeletedVehicleRecord
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.VehicleStatusBadge
import com.example.ui.theme.*
import com.example.viewmodel.GarageViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentlyDeletedScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBack() }

    val deletedVehicles by viewModel.deletedVehicles.collectAsStateWithLifecycle()
    val deletedParts by viewModel.deletedParts.collectAsStateWithLifecycle()
    val deletedEstimates by viewModel.deletedEstimates.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var selectedTab by remember { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showEmptyTrashDialog by remember { mutableStateOf(false) }

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US) }

    val filteredVehicles = remember(deletedVehicles, searchQuery) {
        if (searchQuery.isBlank()) deletedVehicles
        else deletedVehicles.filter { v ->
            v.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                v.make.contains(searchQuery, ignoreCase = true) ||
                v.model.contains(searchQuery, ignoreCase = true) ||
                v.sellerName.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredParts = remember(deletedParts, searchQuery) {
        if (searchQuery.isBlank()) deletedParts
        else deletedParts.filter { p ->
            p.partName.contains(searchQuery, ignoreCase = true) ||
                p.oemPartNumber.contains(searchQuery, ignoreCase = true) ||
                p.companyMake.contains(searchQuery, ignoreCase = true) ||
                p.vehicleModel.contains(searchQuery, ignoreCase = true) ||
                p.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                p.sourceType.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredEstimates = remember(deletedEstimates, searchQuery) {
        if (searchQuery.isBlank()) deletedEstimates
        else deletedEstimates.filter { e ->
            e.estimateNumber.contains(searchQuery, ignoreCase = true) ||
                e.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                e.makeAndModel.contains(searchQuery, ignoreCase = true) ||
                e.customerName.contains(searchQuery, ignoreCase = true)
        }
    }

    val totalTrashCount = deletedVehicles.size + deletedParts.size + deletedEstimates.size

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Recently Deleted", fontSize = 18.sp, fontWeight = FontWeight.Black)
                        Text(
                            text = "${deletedVehicles.size} vehicles • ${deletedParts.size} parts • ${deletedEstimates.size} estimates",
                            fontSize = 11.sp,
                            color = StatusRedPending
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (totalTrashCount > 0) {
                        TextButton(
                            onClick = { showEmptyTrashDialog = true },
                            modifier = Modifier.testTag("empty_trash_button")
                        ) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                contentDescription = "Empty Trash",
                                tint = Color(0xFFDC2626),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Empty", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search deleted vehicles, parts, estimates...") },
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
                    .testTag("recently_deleted_search"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(10.dp))

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                divider = {}
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = {
                        Text(
                            text = "Vehicles (${deletedVehicles.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            text = "Parts (${deletedParts.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = {
                        Text(
                            text = "Estimates (${deletedEstimates.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                0 -> {
                    if (filteredVehicles.isEmpty()) {
                        EmptyTrashPlaceholder(
                            title = "No Deleted Vehicles",
                            subtitle = "Deleted vehicles appear here so you can restore them anytime with one tap."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 90.dp)
                        ) {
                            items(filteredVehicles, key = { it.archiveId }) { record ->
                                DeletedVehicleCard(
                                    record = record,
                                    deletedOn = dateFormatter.format(Date(record.deletedAt)),
                                    onRestore = {
                                        viewModel.restoreDeletedVehicle(record) {
                                            Toast.makeText(
                                                context,
                                                "Vehicle ${record.registrationNumber} restored!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onPermanentDelete = {
                                        viewModel.permanentlyDeleteVehicleRecord(record)
                                        Toast.makeText(context, "Removed permanently", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
                1 -> {
                    if (filteredParts.isEmpty()) {
                        EmptyTrashPlaceholder(
                            title = "No Deleted Parts",
                            subtitle = "Deleted OEM parts, In-Store Stock items, and vehicle checklist parts appear here."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 90.dp)
                        ) {
                            items(filteredParts, key = { it.archiveId }) { record ->
                                DeletedPartCard(
                                    record = record,
                                    deletedOn = dateFormatter.format(Date(record.deletedAt)),
                                    onRestore = {
                                        viewModel.restoreDeletedPart(record) {
                                            Toast.makeText(
                                                context,
                                                "Part '${record.partName}' restored!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onPermanentDelete = {
                                        viewModel.permanentlyDeletePartRecord(record)
                                        Toast.makeText(context, "Removed permanently", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
                else -> {
                    if (filteredEstimates.isEmpty()) {
                        EmptyTrashPlaceholder(
                            title = "No Deleted Estimates",
                            subtitle = "Deleted estimates appear here with all line items so you can restore them anytime."
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 90.dp)
                        ) {
                            items(filteredEstimates, key = { it.archiveId }) { record ->
                                DeletedEstimateCard(
                                    record = record,
                                    deletedOn = dateFormatter.format(Date(record.deletedAt)),
                                    onRestore = {
                                        viewModel.restoreDeletedEstimate(record) {
                                            Toast.makeText(
                                                context,
                                                "Estimate ${record.estimateNumber} restored!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    onPermanentDelete = {
                                        viewModel.permanentlyDeleteEstimateRecord(record)
                                        Toast.makeText(context, "Removed permanently", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showEmptyTrashDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashDialog = false },
            title = { Text("Empty Recently Deleted?", fontWeight = FontWeight.Black) },
            text = {
                Text("Permanently remove all ${deletedVehicles.size} vehicles, ${deletedParts.size} parts, and ${deletedEstimates.size} estimates? This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllRecentlyDeleted()
                        showEmptyTrashDialog = false
                        Toast.makeText(context, "Trash emptied", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Empty Trash", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun EmptyTrashPlaceholder(title: String, subtitle: String) {
    val glass = LocalGlassTheme.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.RestoreFromTrash,
                contentDescription = null,
                tint = glass.subtleText,
                modifier = Modifier.size(54.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(subtitle, fontSize = 12.sp, color = glass.subtleText)
        }
    }
}

@Composable
private fun DeletedVehicleCard(
    record: DeletedVehicleRecord,
    deletedOn: String,
    onRestore: () -> Unit,
    onPermanentDelete: () -> Unit
) {
    val glass = LocalGlassTheme.current
    GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.registrationNumber,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp,
                    color = AkPurplePrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                VehicleStatusBadge(record.repairStatus)
            }

            Text(
                text = "${record.make} ${record.model} ${record.variant}".trim(),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "Purchase: ${PdfGenerator.formatInr(record.purchaseAmount)} • Seller: ${record.sellerName.ifBlank { "N/A" }}",
                fontSize = 11.5.sp,
                color = glass.subtleText
            )

            Text(
                text = "Deleted on: $deletedOn",
                fontSize = 10.5.sp,
                color = StatusRedPending,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRestore,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("restore_vehicle_${record.archiveId}"),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restore Vehicle", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onPermanentDelete,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626))
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = "Delete Forever", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Delete", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DeletedPartCard(
    record: DeletedPartRecord,
    deletedOn: String,
    onRestore: () -> Unit,
    onPermanentDelete: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val (sourceLabel, sourceBg, sourceFg) = when (record.sourceType.uppercase()) {
        "OEM" -> Triple("OEM MASTER", Color(0xFFEDE9FE), AkPurplePrimary)
        "INVENTORY" -> Triple("IN-STORE STOCK", Color(0xFFDBEAFE), Color(0xFF1D4ED8))
        else -> Triple("VEHICLE CHECKLIST", Color(0xFFFFEDD5), Color(0xFFC2410C))
    }

    GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.partName,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(sourceBg)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = sourceLabel,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        color = sourceFg,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Text(
                text = buildString {
                    append("OEM: ${record.oemPartNumber.ifBlank { "N/A" }}")
                    if (record.companyMake.isNotBlank() || record.vehicleModel.isNotBlank()) {
                        append(" • ${record.companyMake} ${record.vehicleModel}".trimEnd())
                    }
                    if (record.registrationNumber.isNotBlank()) {
                        append(" • Reg: ${record.registrationNumber}")
                    }
                },
                fontSize = 11.5.sp,
                color = glass.subtleText
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Qty: ${record.quantity} • Rate: ${PdfGenerator.formatInr(record.sellingPrice)}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (record.location.isNotBlank()) {
                    Text("Loc: ${record.location}", fontSize = 11.sp, color = glass.subtleText)
                }
            }

            Text(
                text = "Deleted on: $deletedOn",
                fontSize = 10.5.sp,
                color = StatusRedPending,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRestore,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("restore_part_${record.archiveId}"),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restore Part", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onPermanentDelete,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626))
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = "Delete Forever", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Delete", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DeletedEstimateCard(
    record: DeletedEstimateRecord,
    deletedOn: String,
    onRestore: () -> Unit,
    onPermanentDelete: () -> Unit
) {
    val glass = LocalGlassTheme.current
    GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 2.dp) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.estimateNumber,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp,
                    color = AkPurplePrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFEDE9FE))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = record.estimateStatus,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = AkPurplePrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Text(
                text = "${record.registrationNumber} • ${record.makeAndModel}".trim(),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = buildString {
                    append("${record.itemsCount} parts • Total: ${PdfGenerator.formatInr(record.grandTotal)}")
                    if (record.customerName.isNotBlank()) {
                        append(" • ${record.customerName}")
                    }
                },
                fontSize = 11.5.sp,
                color = glass.subtleText
            )

            Text(
                text = "Est Date: ${record.estimateDate.ifBlank { "N/A" }} • Deleted: $deletedOn",
                fontSize = 10.5.sp,
                color = StatusRedPending,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRestore,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("restore_estimate_${record.archiveId}"),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restore Estimate", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onPermanentDelete,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626))
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = "Delete Forever", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Delete", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
