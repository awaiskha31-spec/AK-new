package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.entity.Vehicle
import com.example.pdf.PdfGenerator
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.VehicleStatusBadge
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.*
import com.example.util.PartsDocumentHelper
import com.example.util.WhatsAppHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun VehicleListScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val requirements by viewModel.requirements.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    var searchQuery by remember { mutableStateOf("") }
    var selectedStatusFilter by remember { mutableStateOf("All") }
    var selectedConditionFilter by remember { mutableStateOf("All") }
    var dpPickerTargetVehicleId by rememberSaveable { mutableStateOf<String?>(null) }

    val dpSourcePicker = rememberImageSourcePicker(
        title = "Set Vehicle Display Photo"
    ) { uri ->
        val targetId = dpPickerTargetVehicleId
        dpPickerTargetVehicleId = null
        if (targetId != null) {
            scope.launch {
                val persisted = withContext(Dispatchers.IO) {
                    PartsDocumentHelper.copyUriToInternalPhoto(context, uri, "vehicle_dps", "dp")
                } ?: uri.toString()
                viewModel.setVehicleMainPhoto(targetId, persisted)
                Toast.makeText(context, "Vehicle DP updated!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val statusFilters = listOf("All", "Purchased", "Inspection Pending", "Parts Pending", "Repair Started", "Ready for Delivery", "Delivered")
    val conditionFilters = listOf("All", "Accidental", "Flood", "Total Loss", "Repairable")

    val filteredVehicles = remember(vehicles, searchQuery, selectedStatusFilter, selectedConditionFilter) {
        vehicles.filter { vehicle ->
            val matchesSearch = searchQuery.isEmpty() ||
                    vehicle.registrationNumber.contains(searchQuery, ignoreCase = true) ||
                    vehicle.make.contains(searchQuery, ignoreCase = true) ||
                    vehicle.model.contains(searchQuery, ignoreCase = true) ||
                    vehicle.id.contains(searchQuery, ignoreCase = true) ||
                    vehicle.sellerName.contains(searchQuery, ignoreCase = true)

            val matchesStatus = selectedStatusFilter == "All" || vehicle.repairStatus == selectedStatusFilter
            val matchesCondition = selectedConditionFilter == "All" || vehicle.vehicleCondition == selectedConditionFilter

            matchesSearch && matchesStatus && matchesCondition
        }
    }

    val pendingCountByVehicle = remember(requirements) {
        requirements.groupBy { it.vehicleId }.mapValues { (_, list) ->
            list.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(0) }
        }
    }
    val receivedCountByVehicle = remember(requirements) {
        requirements.groupBy { it.vehicleId }.mapValues { (_, list) ->
            list.sumOf { it.receivedQuantity }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.navigateTo(Screen.AddEditVehicle()) },
                containerColor = AkOrangeAccent,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.testTag("add_vehicle_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Vehicle")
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
            // Screen Title & Count
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Vehicle Management",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${filteredVehicles.size} vehicles displayed • ${vehicles.size} total in yard",
                        fontSize = 11.5.sp,
                        color = glass.subtleText
                    )
                }
            }

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vehicle_search_input"),
                placeholder = { Text("Search Reg No, Make, Model, ID, Seller...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AkPurplePrimary,
                    unfocusedBorderColor = glass.cardBorder,
                    focusedContainerColor = glass.cardBackground,
                    unfocusedContainerColor = glass.cardBackground
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Status Filter Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(statusFilters) { status ->
                    val isSelected = selectedStatusFilter == status
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedStatusFilter = status },
                        label = { Text(status, fontSize = 11.5.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AkPurplePrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            // Condition Filter Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(conditionFilters) { cond ->
                    val isSelected = selectedConditionFilter == cond
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedConditionFilter = cond },
                        label = { Text("Condition: $cond", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AkOrangeAccent,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Vehicles List
            if (filteredVehicles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.DirectionsCar,
                            contentDescription = null,
                            tint = glass.subtleText,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No vehicles match the filter",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Try clearing filters or add a new vehicle.",
                            fontSize = 12.sp,
                            color = glass.subtleText
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 90.dp)
                ) {
                    items(filteredVehicles, key = { it.id }) { vehicle ->
                        val pendingCnt = pendingCountByVehicle[vehicle.id] ?: 0
                        val receivedCnt = receivedCountByVehicle[vehicle.id] ?: 0
                        VehicleCard(
                            vehicle = vehicle,
                            pendingPartsCount = pendingCnt,
                            onChangeDpClick = {
                                dpPickerTargetVehicleId = vehicle.id
                                dpSourcePicker.launchChooser()
                            },
                            onWhatsAppClick = {
                                val msg = WhatsAppHelper.buildVehicleDeliveryStatusMessage(
                                    vehicle = vehicle,
                                    isReadyForDelivery = vehicle.repairStatus.equals("Ready for Delivery", ignoreCase = true),
                                    pendingPartsCount = pendingCnt,
                                    receivedPartsCount = receivedCnt
                                )
                                WhatsAppHelper.openWhatsAppMessage(context, vehicle.sellerMobile, msg)
                            },
                            onClick = { viewModel.navigateTo(Screen.VehicleDetail(vehicle.id)) }
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun VehicleCard(
    vehicle: Vehicle,
    pendingPartsCount: Int,
    onChangeDpClick: () -> Unit,
    onWhatsAppClick: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val glass = LocalGlassTheme.current

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("vehicle_card_${vehicle.id}"),
        elevation = 3.dp,
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = vehicle.id,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = vehicle.registrationNumber,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                VehicleStatusBadge(vehicle.repairStatus)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AkPurplePastel)
                        .clickable(onClick = onChangeDpClick)
                        .testTag("vehicle_dp_${vehicle.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    if (vehicle.mainPhotoUri.isNotBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(vehicle.mainPhotoUri)
                                .size(192)
                                .crossfade(true)
                                .build(),
                            contentDescription = "${vehicle.registrationNumber} Photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.DirectionsCar,
                            contentDescription = "Set Vehicle DP",
                            tint = AkPurplePrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(AkPurplePrimary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Change DP",
                            tint = Color.White,
                            modifier = Modifier.size(10.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = listOf(vehicle.make, vehicle.model, vehicle.variant)
                            .filter { it.isNotBlank() }
                            .joinToString(" "),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${vehicle.fuelType} • ${vehicle.transmission} • ${vehicle.vehicleCondition}",
                        fontSize = 12.sp,
                        color = glass.subtleText
                    )
                }
                IconButton(
                    onClick = onWhatsAppClick,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(glass.successCardBg)
                        .testTag("vehicle_whatsapp_${vehicle.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = "WhatsApp Status",
                        tint = if (glass.isDark) Color(0xFF34D399) else Color(0xFF15803D),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = glass.cardBorder, thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Purchase Price", fontSize = 10.sp, color = glass.subtleText)
                    Text(
                        text = PdfGenerator.formatInr(vehicle.purchaseAmount),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (pendingPartsCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(StatusRedBg)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "⚠️ $pendingPartsCount Parts Pending",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = StatusRedPending
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(StatusGreenBg)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "✓ Parts Ready",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = StatusGreenInstalled
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "View Profile",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AkOrangeAccent
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = AkOrangeAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
