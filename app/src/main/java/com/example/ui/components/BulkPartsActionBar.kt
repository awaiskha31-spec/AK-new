package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.repository.GarageRepository
import com.example.ui.theme.*

fun formatPartInstallToast(outcome: GarageRepository.PartInstallOutcome?): String {
    if (outcome == null) return "Part marked as installed!"
    return buildString {
        append("${outcome.partName} marked Installed")
        if (outcome.deductedQty > 0 && outcome.matchedStockName != null) {
            append(" • Store stock -${outcome.deductedQty} (Left: ${outcome.remainingStockQty ?: 0})")
        }
        if (outcome.isLowStockAlert && outcome.matchedStockName != null) {
            append(" ⚠️ LOW STOCK!")
        }
    }
}

fun formatBulkPartsUpdateToast(outcome: GarageRepository.BulkPartsUpdateOutcome): String {
    if (outcome.updatedCount == 0) return "No parts updated"
    return buildString {
        append("${outcome.updatedCount} part(s) updated to ${outcome.targetStatus}")
        if (outcome.totalDeductedFromStock > 0) {
            append(" • Store stock deducted: -${outcome.totalDeductedFromStock}")
        }
        if (outcome.lowStockWarnings.isNotEmpty()) {
            append(" ⚠️ Low stock: ${outcome.lowStockWarnings.take(2).joinToString(", ")}")
        }
    }
}

@Composable
fun BulkPartsActionBar(
    selectedCount: Int,
    totalVisibleCount: Int,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onBulkStatusUpdate: (targetStatus: String, supplier: String) -> Unit,
    onBulkDelete: (() -> Unit)? = null,
    onSplitPos: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showBulkOrderDialog by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var bulkSupplier by remember { mutableStateOf("Amravati Auto Spares") }
    val glass = LocalGlassTheme.current

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("bulk_parts_action_bar"),
        backgroundColor = glass.highlightCardBg,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        elevation = 4.dp,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "$selectedCount Selected",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "1-Click Bulk Update",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (selectedCount < totalVisibleCount) {
                        TextButton(
                            onClick = onSelectAll,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Select All ($totalVisibleCount)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    TextButton(
                        onClick = onClearSelection,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Clear", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDC2626))
                    }
                }
            }

            if (selectedCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { onBulkStatusUpdate("PENDING", "") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bulk_status_pending_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusRedPending),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp)
                    ) {
                        Text("Pending", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }

                    Button(
                        onClick = { showBulkOrderDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bulk_status_ordered_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusYellowOrdered),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp)
                    ) {
                        Text("Ordered", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color.Black, maxLines = 1)
                    }

                    Button(
                        onClick = { onBulkStatusUpdate("RECEIVED", "") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bulk_status_received_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp)
                    ) {
                        Text("Received", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }

                    Button(
                        onClick = { onBulkStatusUpdate("INSTALLED", "") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bulk_status_installed_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusGreenInstalled),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp)
                    ) {
                        Text("Installed", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }

                if (onSplitPos != null || onBulkDelete != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onSplitPos != null) {
                            OutlinedButton(
                                onClick = onSplitPos,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bulk_split_po_btn"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AkOrangeAccent),
                                border = androidx.compose.foundation.BorderStroke(1.dp, AkOrangeAccent.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Split POs ($selectedCount)",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                        if (onBulkDelete != null) {
                            OutlinedButton(
                                onClick = { showBulkDeleteConfirm = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bulk_delete_selected_btn"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDC2626).copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Delete ($selectedCount)",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBulkDeleteConfirm && onBulkDelete != null) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text("Delete $selectedCount Selected Part(s)?", fontWeight = FontWeight.Black) },
            text = {
                Text("Selected parts will be removed from the checklist and moved to Recently Deleted so you can restore them if needed.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBulkDeleteConfirm = false
                        onBulkDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete ($selectedCount)", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBulkOrderDialog) {
        Dialog(onDismissRequest = { showBulkOrderDialog = false }) {
            GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "BULK ORDER ($selectedCount PARTS)",
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp,
                        color = StatusYellowOrdered
                    )
                    OutlinedTextField(
                        value = bulkSupplier,
                        onValueChange = { bulkSupplier = it },
                        label = { Text("Supplier Name (Optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showBulkOrderDialog = false },
                            modifier = Modifier.weight(0.8f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                showBulkOrderDialog = false
                                onBulkStatusUpdate("ORDERED", bulkSupplier.trim())
                            },
                            modifier = Modifier.weight(1.2f),
                            colors = ButtonDefaults.buttonColors(containerColor = StatusYellowOrdered),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mark Ordered", fontWeight = FontWeight.Bold, color = Color.Black)
                        }
                    }
                }
            }
        }
    }
}
