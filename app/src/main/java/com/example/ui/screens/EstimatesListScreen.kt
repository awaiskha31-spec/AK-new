package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.entity.Estimate
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.theme.*
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen

@Composable
fun EstimatesListScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val estimates by viewModel.estimates.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current
    var searchQuery by remember { mutableStateOf("") }
    var estimateToDelete by remember { mutableStateOf<Estimate?>(null) }

    val filteredEstimates = remember(estimates, searchQuery) {
        estimates.filter {
            searchQuery.isEmpty() ||
                    it.estimateNumber.contains(searchQuery, ignoreCase = true) ||
                    it.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                    it.makeAndModel.contains(searchQuery, ignoreCase = true) ||
                    it.customerName.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.navigateTo(Screen.EstimateBuilder()) },
                containerColor = AkPurplePrimary,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.testTag("create_estimate_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Create Estimate")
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
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Vehicle Estimates",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${filteredEstimates.size} estimates generated",
                        fontSize = 11.5.sp,
                        color = glass.subtleText
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search Estimate No, Reg No, Customer...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (filteredEstimates.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Calculate, contentDescription = null, tint = glass.subtleText, modifier = Modifier.size(56.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No estimates found", fontWeight = FontWeight.Bold)
                        Text("Click '+' to build a new vehicle estimate.", fontSize = 12.sp, color = glass.subtleText)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 90.dp)
                ) {
                    items(filteredEstimates, key = { it.id }) { est ->
                        EstimateCard(
                            estimate = est,
                            onEditEstimate = {
                                viewModel.navigateTo(Screen.EstimateBuilder(vehicleId = est.vehicleId, estimateId = est.id))
                            },
                            onCustomerPdf = {
                                viewModel.generateCustomerEstimatePdf(context, est) { file ->
                                    viewModel.navigateTo(Screen.PdfPreview(file, "Customer Estimate - ${est.estimateNumber}"))
                                }
                            },
                            onInternalPdf = {
                                viewModel.generateInternalEstimatePdf(context, est) { file ->
                                    viewModel.navigateTo(Screen.PdfPreview(file, "Internal Profit - ${est.estimateNumber}"))
                                }
                            },
                            onOpenVehicle = {
                                viewModel.navigateTo(Screen.VehicleDetail(est.vehicleId))
                            },
                            onWhatsAppShare = {
                                viewModel.shareEstimateOnWhatsApp(context, est)
                            },
                            onDeleteEstimate = {
                                estimateToDelete = est
                            }
                        )
                    }
                }
            }
        }
        }
    }

    estimateToDelete?.let { est ->
        AlertDialog(
            onDismissRequest = { estimateToDelete = null },
            title = { Text("Delete Estimate?", fontWeight = FontWeight.Black) },
            text = { Text("Move estimate ${est.estimateNumber} (${est.registrationNumber}) to Recently Deleted? You can restore it anytime.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteEstimate(est) {
                            Toast.makeText(context, "Moved to Recently Deleted", Toast.LENGTH_SHORT).show()
                        }
                        estimateToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { estimateToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun EstimateCard(
    estimate: Estimate,
    onEditEstimate: () -> Unit,
    onCustomerPdf: () -> Unit,
    onInternalPdf: () -> Unit,
    onOpenVehicle: () -> Unit,
    onWhatsAppShare: () -> Unit,
    onDeleteEstimate: () -> Unit
) {
    val glass = LocalGlassTheme.current

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(estimate.estimateNumber, fontWeight = FontWeight.Black, fontSize = 14.sp, color = AkPurplePrimary)
                    Text("Date: ${estimate.estimateDate}", fontSize = 11.sp, color = glass.subtleText)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFEDE9FE))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(estimate.estimateStatus, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = AkPurplePrimary)
                    }
                    IconButton(
                        onClick = onDeleteEstimate,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Estimate", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${estimate.registrationNumber} • ${estimate.makeAndModel}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clickable { onOpenVehicle() }
            )
            if (estimate.customerName.isNotEmpty()) {
                Text("Customer: ${estimate.customerName} (${estimate.customerMobile})", fontSize = 11.5.sp, color = glass.subtleText)
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onEditEstimate,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onCustomerPdf,
                    modifier = Modifier.weight(1.1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Customer PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onInternalPdf,
                    modifier = Modifier.weight(0.95f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Internal", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }

                IconButton(
                    onClick = onWhatsAppShare,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFDCFCE7))
                        .testTag("estimate_whatsapp_${estimate.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = "Send Quote on WhatsApp",
                        tint = Color(0xFF15803D),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
