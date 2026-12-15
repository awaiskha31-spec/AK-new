package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.entity.Vehicle
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.components.RtoLookupHelper
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.*
import com.example.util.PartsDocumentHelper
import com.example.util.RtoAutofillResult
import com.example.util.RtoVehicleAutofillHelper
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditVehicleScreen(
    viewModel: GarageViewModel,
    vehicleId: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val archivedVehicles by viewModel.archivedVehicles.collectAsStateWithLifecycle()
    val deletedVehicles by viewModel.deletedVehicles.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current

    BackHandler { viewModel.navigateBack() }

    val isEditMode = vehicleId != null
    val existingVehicle = remember(vehicleId, vehicles, archivedVehicles) {
        if (vehicleId != null) {
            vehicles.find { it.id == vehicleId } ?: archivedVehicles.find { it.id == vehicleId }
        } else null
    }

    val nextUniqueAutoId = remember(vehicles, archivedVehicles, deletedVehicles) {
        val usedIds = (vehicles.map { it.id } + archivedVehicles.map { it.id } + deletedVehicles.map { it.vehicleId })
            .map { it.trim().uppercase() }
            .toSet()
        val maxNum = usedIds.mapNotNull { id ->
            Regex("AKM-V(\\d+)", RegexOption.IGNORE_CASE).find(id)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        var candidateNum = maxNum + 1
        while ("AKM-V${String.format(Locale.US, "%03d", candidateNum)}" in usedIds) {
            candidateNum++
        }
        "AKM-V${String.format(Locale.US, "%03d", candidateNum)}"
    }

    // Vehicle Form Fields
    var hasEditedIdManually by remember { mutableStateOf(false) }
    var autoId by remember {
        mutableStateOf(existingVehicle?.id ?: nextUniqueAutoId)
    }
    var mainPhotoUri by remember { mutableStateOf(existingVehicle?.mainPhotoUri ?: "") }
    LaunchedEffect(nextUniqueAutoId, isEditMode) {
        if (!isEditMode && !hasEditedIdManually) {
            autoId = nextUniqueAutoId
        }
    }
    LaunchedEffect(existingVehicle?.id) {
        if (isEditMode && existingVehicle != null) {
            if (mainPhotoUri.isBlank()) mainPhotoUri = existingVehicle.mainPhotoUri
        }
    }

    val dpSourcePicker = rememberImageSourcePicker(
        title = "Set Vehicle Display Photo"
    ) { pickedUri ->
        coroutineScope.launch {
            val persisted = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalPhoto(context, pickedUri, "vehicle_dps", "dp")
            } ?: pickedUri.toString()
            mainPhotoUri = persisted
            Toast.makeText(context, "Vehicle DP selected!", Toast.LENGTH_SHORT).show()
        }
    }
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    var registrationNumber by remember { mutableStateOf(existingVehicle?.registrationNumber ?: "") }
    var make by remember { mutableStateOf(existingVehicle?.make ?: "") }
    var model by remember { mutableStateOf(existingVehicle?.model ?: "") }
    var variant by remember { mutableStateOf(existingVehicle?.variant ?: "") }
    var manufacturingYear by remember { mutableStateOf(existingVehicle?.manufacturingYear?.toString() ?: currentYear.toString()) }
    var registrationYear by remember { mutableStateOf(existingVehicle?.registrationYear?.toString() ?: currentYear.toString()) }
    var hasEditedRegYearManually by remember { mutableStateOf(existingVehicle != null) }
    var fuelType by remember { mutableStateOf(existingVehicle?.fuelType ?: "Petrol") }
    var transmission by remember { mutableStateOf(existingVehicle?.transmission ?: "Manual") }
    var ownership by remember { mutableStateOf(existingVehicle?.ownership ?: "1st Owner") }
    var engineNumber by remember { mutableStateOf(existingVehicle?.engineNumber ?: "") }
    var chassisNumber by remember { mutableStateOf(existingVehicle?.chassisNumber ?: "") }
    var rcAvailable by remember { mutableStateOf(existingVehicle?.rcAvailable ?: true) }
    var showRcSpecsSection by remember {
        mutableStateOf(
            existingVehicle != null && (
                existingVehicle.engineNumber.isNotBlank() ||
                    existingVehicle.chassisNumber.isNotBlank() ||
                    existingVehicle.ownership != "1st Owner" ||
                    !existingVehicle.rcAvailable
                )
        )
    }
    var purchaseDate by remember {
        mutableStateOf(
            existingVehicle?.purchaseDate?.ifEmpty {
                SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
            } ?: SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
        )
    }
    var purchaseAmount by remember { mutableStateOf(existingVehicle?.purchaseAmount?.toString() ?: "") }
    var sellerName by remember { mutableStateOf(existingVehicle?.sellerName ?: "") }
    var sellerMobile by remember { mutableStateOf(existingVehicle?.sellerMobile ?: "") }
    var vehicleLocation by remember { mutableStateOf(existingVehicle?.vehicleLocation ?: "Navsari Workshop, Amravati") }
    var vehicleCondition by remember { mutableStateOf(existingVehicle?.vehicleCondition ?: "Accidental") }
    var arrivalDate by remember {
        mutableStateOf(
            existingVehicle?.arrivalDate?.ifEmpty {
                SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
            } ?: SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
        )
    }
    var expectedDeliveryDate by remember { mutableStateOf(existingVehicle?.expectedDeliveryDate ?: "") }
    var repairStatus by remember { mutableStateOf(existingVehicle?.repairStatus ?: "Purchased") }
    var notes by remember { mutableStateOf(existingVehicle?.notes ?: "") }

    // RTO Suggestion & Duplicate Check State
    var rtoSuggestion by remember { mutableStateOf("") }
    var duplicateWarning by remember { mutableStateOf<String?>(null) }

    // Dropdown Expanded states
    var makeExpanded by remember { mutableStateOf(false) }
    var modelExpanded by remember { mutableStateOf(false) }
    var variantExpanded by remember { mutableStateOf(false) }
    var mfgYearExpanded by remember { mutableStateOf(false) }
    var fuelExpanded by remember { mutableStateOf(false) }
    var transmissionExpanded by remember { mutableStateOf(false) }
    var ownershipExpanded by remember { mutableStateOf(false) }
    var conditionExpanded by remember { mutableStateOf(false) }
    var statusExpanded by remember { mutableStateOf(false) }

    val makeModelsMap = remember {
        linkedMapOf(
            "Tata" to listOf("Nexon", "Punch", "Altroz", "Tiago", "Tigor", "Harrier", "Safari", "Curvv", "Hexa", "Zest"),
            "Maruti Suzuki" to listOf("Swift", "Baleno", "Wagon R", "Dzire", "Ertiga", "Brezza", "Alto K10", "Fronx", "Grand Vitara", "Celerio", "Ignis", "Ciaz", "XL6"),
            "Hyundai" to listOf("Creta", "i20", "Grand i10 Nios", "Venue", "Verna", "Exter", "Aura", "Alcazar", "Tucson", "Santro"),
            "Mahindra" to listOf("Scorpio-N", "Scorpio Classic", "XUV 3XO", "XUV300", "XUV500", "XUV700", "Bolero", "Bolero Neo", "Thar", "Thar Roxx"),
            "Honda" to listOf("City", "Amaze", "Elevate", "Jazz", "WR-V", "Civic"),
            "Toyota" to listOf("Innova Crysta", "Innova Hycross", "Fortuner", "Glanza", "Urban Cruiser Hyryder", "Taisor", "Etios"),
            "Kia" to listOf("Seltos", "Sonet", "Carens", "Syros", "Carnival"),
            "Volkswagen" to listOf("Taigun", "Virtus", "Polo", "Vento", "Tiguan"),
            "Skoda" to listOf("Kushaq", "Slavia", "Kylaq", "Rapid", "Octavia", "Superb"),
            "MG" to listOf("Hector", "Astor", "Gloster", "ZS EV", "Comet EV", "Windsor EV"),
            "Renault" to listOf("Kwid", "Triber", "Kiger", "Duster"),
            "Nissan" to listOf("Magnite", "Kicks", "Terrano", "Sunny"),
            "Ford" to listOf("EcoSport", "Endeavour", "Figo", "Aspire", "Freestyle"),
            "Jeep" to listOf("Compass", "Meridian", "Wrangler"),
            "Citroen" to listOf("C3", "C3 Aircross", "Basalt", "C5 Aircross"),
            "BMW" to listOf("3 Series", "5 Series", "X1", "X3", "X5"),
            "Mercedes-Benz" to listOf("C-Class", "E-Class", "GLA", "GLC", "GLE"),
            "Audi" to listOf("A4", "A6", "Q3", "Q5", "Q7")
        )
    }

    val variantPresetsMap = remember {
        mapOf(
            "tata" to listOf("Smart", "Pure", "Creative", "Fearless", "XE", "XM", "XT", "XZ", "XZ+", "XZ+ Dual Tone", "XZA+"),
            "maruti suzuki" to listOf("STD", "LXI", "VXI", "VXI+", "ZXI", "ZXI+", "Sigma", "Delta", "Zeta", "Alpha", "LDI", "VDI", "ZDI"),
            "hyundai" to listOf("E", "EX", "S", "S(O)", "SX", "SX(O)", "Magna", "Sportz", "Asta", "Asta(O)", "N Line"),
            "mahindra" to listOf("MX", "AX", "AX5", "AX7", "AX7L", "Z2", "Z4", "Z6", "Z8", "Z8L", "S5", "S9", "S11", "W6", "W8", "W11"),
            "honda" to listOf("E", "S", "V", "VX", "ZX", "SV", "V CVT", "ZX CVT"),
            "toyota" to listOf("E", "G", "GX", "VX", "ZX", "Legender", "Sigma 4", "Base", "Top"),
            "kia" to listOf("HTE", "HTK", "HTK+", "HTX", "HTX+", "GTX+", "X-Line"),
            "volkswagen" to listOf("Comfortline", "Highline", "Topline", "GT", "GT Plus"),
            "skoda" to listOf("Classic", "Signature", "Prestige", "Monte Carlo", "Ambition", "Style"),
            "mg" to listOf("Style", "Super", "Smart", "Sharp", "Savvy", "Select", "Essence"),
            "renault" to listOf("RXE", "RXL", "RXT", "RXZ"),
            "nissan" to listOf("XE", "XL", "XV", "XV Premium", "Kuro"),
            "ford" to listOf("Ambiente", "Trend", "Titanium", "Titanium+")
        )
    }

    val defaultVariantSuggestions = remember {
        listOf("Base", "Mid", "Top", "LXI", "VXI", "ZXI", "XZ+", "SX", "VX", "ZX")
    }

    val yearOptions = remember(currentYear) {
        ((currentYear + 1) downTo 2000).map { it.toString() }
    }
    val fuelOptions = remember {
        listOf("Petrol", "Diesel", "CNG", "Petrol + CNG", "Electric", "Hybrid", "LPG", "Other")
    }
    val transmissionOptions = remember {
        listOf("Manual", "Automatic", "AMT", "CVT", "DCT", "iMT", "EV Single-Speed")
    }
    val ownershipOptions = remember {
        listOf("1st Owner", "2nd Owner", "3rd Owner", "4th+ Owner", "Commercial / Company")
    }

    val matchingMakeKey = remember(make, makeModelsMap) {
        makeModelsMap.keys.firstOrNull { it.equals(make.trim(), ignoreCase = true) }
    }
    val modelSuggestions = remember(make, matchingMakeKey, makeModelsMap) {
        val base = matchingMakeKey?.let { makeModelsMap[it] }.orEmpty()
        if (make.isBlank() || base.isEmpty()) base
        else {
            val filtered = base.filter { it.contains(model.trim(), ignoreCase = true) }
            filtered.ifEmpty { base }
        }
    }
    val variantSuggestions = remember(make, variant, variantPresetsMap, defaultVariantSuggestions) {
        val base = variantPresetsMap[make.trim().lowercase(Locale.US)] ?: defaultVariantSuggestions
        val filtered = base.filter { it.contains(variant.trim(), ignoreCase = true) }
        filtered.ifEmpty { base }
    }

    var isRtoAutofilling by remember { mutableStateOf(false) }
    var lastAutofillSummary by remember { mutableStateOf<String?>(null) }
    var showRtoPortalDialog by remember { mutableStateOf(false) }
    var showPasteRtoDialog by remember { mutableStateOf(false) }

    fun onRegistrationChanged(newVal: String) {
        val uppercase = newVal.uppercase().replace(" ", "")
        registrationNumber = uppercase

        // RTO auto lookup suggestion
        if (uppercase.length >= 4) {
            val rto = RtoLookupHelper.lookup(uppercase)
            rtoSuggestion = "${rto.rtoDivision}, ${rto.state}"
        } else {
            rtoSuggestion = ""
        }

        // Duplicate check
        coroutineScope.launch {
            val dup = viewModel.checkDuplicateRegistration(uppercase.trim())
            if (dup != null && dup.id != existingVehicle?.id) {
                duplicateWarning = "Warning: Vehicle with Reg '$uppercase' already exists (${dup.make} ${dup.model}, ID: ${dup.id})"
            } else {
                duplicateWarning = null
            }
        }
    }

    fun applyAutofillResult(result: RtoAutofillResult) {
        if (result.registrationNumber.isNotBlank()) {
            onRegistrationChanged(result.registrationNumber)
        }
        if (result.make.isNotBlank()) make = result.make
        if (result.model.isNotBlank()) model = result.model
        if (result.variant.isNotBlank()) variant = result.variant
        result.manufacturingYear?.let { yr ->
            manufacturingYear = yr.toString()
        }
        result.registrationYear?.let { ryr ->
            registrationYear = ryr.toString()
            hasEditedRegYearManually = true
        }
        if (result.fuelType.isNotBlank()) fuelType = result.fuelType
        if (result.transmission.isNotBlank()) transmission = result.transmission
        if (result.ownership.isNotBlank()) ownership = result.ownership
        if (result.engineNumber.isNotBlank()) engineNumber = result.engineNumber
        if (result.chassisNumber.isNotBlank()) chassisNumber = result.chassisNumber
        if (result.ownerOrSellerName.isNotBlank() && sellerName.isBlank()) {
            sellerName = result.ownerOrSellerName
        }
        if (result.rtoOffice.isNotBlank() && rtoSuggestion.isBlank()) {
            rtoSuggestion = result.rtoOffice
        }
        rcAvailable = true
        if (result.engineNumber.isNotBlank() || result.chassisNumber.isNotBlank() || result.ownership.isNotBlank()) {
            showRcSpecsSection = true
        }
        lastAutofillSummary = "${result.summaryLine()} • Source: ${result.sourceLabel}"
        Toast.makeText(context, result.summaryLine(), Toast.LENGTH_LONG).show()
    }

    val rcAutofillPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { pickedUri ->
            isRtoAutofilling = true
            viewModel.extractVehicleFromRcUri(pickedUri) { parsed ->
                isRtoAutofilling = false
                if (parsed != null && parsed.hasUsefulData()) {
                    applyAutofillResult(parsed)
                } else {
                    Toast.makeText(
                        context,
                        "Could not read RC/RTO text from file. Enter Reg/Chassis/Engine & tap AI Auto-Fill.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val rcScanSourcePicker = rememberImageSourcePicker(
        title = "Scan RC Photo or Document",
        subtitle = "Click a photo of the RC with Camera, choose from Gallery, or pick an RC PDF file.",
        onPickDocument = {
            rcAutofillPickerLauncher.launch(arrayOf("image/*", "application/pdf"))
        },
        documentButtonLabel = "Choose RC PDF / File"
    ) { pickedUri ->
        isRtoAutofilling = true
        viewModel.extractVehicleFromRcUri(pickedUri) { parsed ->
            isRtoAutofilling = false
            if (parsed != null && parsed.hasUsefulData()) {
                applyAutofillResult(parsed)
            } else {
                Toast.makeText(
                    context,
                    "Could not read RC/RTO text from photo. Enter Reg/Chassis/Engine & tap AI Auto-Fill.",
                    Toast.LENGTH_LONG
                ).show()
            }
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
                        text = if (isEditMode) "Edit Vehicle Details" else "Add New Vehicle",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.navigateTo(Screen.HelpCenter) },
                        modifier = Modifier.testTag("add_vehicle_help_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "Help Center", tint = AkPurplePrimary)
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
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Duplicate Warning Banner
            duplicateWarning?.let { warningText ->
                val warnFg = if (glass.isDark) Color(0xFFFCA5A5) else Color(0xFF991B1B)
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = glass.dangerCardBg,
                    borderColor = Color(0xFFEF4444)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = StatusRedPending)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = warningText,
                            color = warnFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Vehicle Display Photo (DP) Card
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .clickable {
                                dpSourcePicker.launchChooser()
                            }
                            .testTag("vehicle_dp_picker_box"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (mainPhotoUri.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(mainPhotoUri)
                                    .size(240)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Vehicle DP",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AddAPhoto,
                                contentDescription = "Select Vehicle DP",
                                tint = AkPurplePrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "VEHICLE DISPLAY PHOTO (DP)",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black,
                            color = AkPurplePrimary
                        )
                        Text(
                            text = if (mainPhotoUri.isBlank()) "Tap to set an individual photo for this vehicle" else "Custom vehicle DP attached",
                            fontSize = 11.sp,
                            color = glass.subtleText
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    dpSourcePicker.launchChooser()
                                },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("vehicle_dp_select_button")
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (mainPhotoUri.isBlank()) "Choose DP" else "Change DP", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            if (mainPhotoUri.isNotBlank()) {
                                TextButton(
                                    onClick = { mainPhotoUri = "" },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Remove", fontSize = 11.sp, color = Color(0xFFDC2626))
                                }
                            }
                        }
                    }
                }
            }

            // Identification Card
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "VEHICLE IDENTIFICATION",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = AkPurplePrimary,
                        letterSpacing = 1.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = autoId,
                            onValueChange = {
                                hasEditedIdManually = true
                                autoId = it
                            },
                            label = { Text("Vehicle ID", maxLines = 1, softWrap = false) },
                            readOnly = isEditMode,
                            modifier = Modifier.weight(1f).testTag("vehicle_id_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = registrationNumber,
                            onValueChange = { onRegistrationChanged(it) },
                            label = { Text("Reg Number", maxLines = 1, softWrap = false) },
                            placeholder = { Text("MH27AB1234") },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier.weight(1.5f).testTag("vehicle_reg_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                    }

                    if (rtoSuggestion.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, tint = AkOrangeAccent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "RTO Match: $rtoSuggestion",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = AkOrangeAccent
                            )
                        }
                    }

                    // Chassis / VIN & Engine No upfront for 1-tap AI Auto-Fill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = chassisNumber,
                            onValueChange = { rawChassis ->
                                val clean = rawChassis.uppercase().replace(" ", "")
                                chassisNumber = clean
                                if (clean.length >= 3) {
                                    val (vinMake, vinYear) = RtoVehicleAutofillHelper.decodeVinOrChassis(clean)
                                    if (vinMake.isNotBlank() && make.isBlank()) make = vinMake
                                    if (vinYear != null) {
                                        manufacturingYear = vinYear.toString()
                                        if (!hasEditedRegYearManually) registrationYear = vinYear.toString()
                                    }
                                    if (clean.length == 17 && (vinMake.isNotBlank() || vinYear != null)) {
                                        lastAutofillSummary = "VIN Decoded: ${listOfNotNull(vinMake.ifBlank { null }, vinYear?.toString()).joinToString(" • ")}"
                                    }
                                }
                            },
                            label = { Text("Chassis / VIN", maxLines = 1, softWrap = false) },
                            placeholder = { Text("17-char VIN") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vehicle_chassis_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                        )

                        OutlinedTextField(
                            value = engineNumber,
                            onValueChange = { rawEng ->
                                val cleanEng = rawEng.uppercase().replace(" ", "")
                                engineNumber = cleanEng
                                if (cleanEng.length >= 3) {
                                    val (engMake, engFuel) = RtoVehicleAutofillHelper.inferMakeAndFuelFromEngine(cleanEng)
                                    if (engMake.isNotBlank() && make.isBlank()) make = engMake
                                    if (engFuel.isNotBlank()) fuelType = engFuel
                                }
                            },
                            label = { Text("Engine No", maxLines = 1, softWrap = false) },
                            placeholder = { Text("Engine Serial") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vehicle_engine_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                        )
                    }

                    // AI RTO / VIN / RC Auto-Fill Panel
                    RtoAutofillActionPanel(
                        registrationNumber = registrationNumber,
                        hasIdentifiers = chassisNumber.isNotBlank() || engineNumber.isNotBlank(),
                        isAutofilling = isRtoAutofilling,
                        lastAutofillSummary = lastAutofillSummary,
                        onAiAutofill = {
                            if (registrationNumber.isBlank() && chassisNumber.isBlank() && engineNumber.isBlank()) {
                                Toast.makeText(
                                    context,
                                    "Enter Reg No, Chassis/VIN, or Engine No — or tap Scan RC",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@RtoAutofillActionPanel
                            }
                            isRtoAutofilling = true
                            viewModel.autoFillVehicleWithAi(
                                registrationNumber = registrationNumber,
                                chassisNumber = chassisNumber,
                                engineNumber = engineNumber,
                                dateOrYear = manufacturingYear
                            ) { parsed ->
                                isRtoAutofilling = false
                                if (parsed != null && parsed.hasUsefulData()) {
                                    applyAutofillResult(parsed)
                                } else {
                                    Toast.makeText(
                                        context,
                                        "Enter full 17-char VIN or Scan RC Photo/PDF for instant AI fill.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        onScanRcPhoto = {
                            rcScanSourcePicker.launchChooser()
                        },
                        onOpenPasteDialog = { showPasteRtoDialog = true }
                    )

                    // Quick popular brand chips when Make is not set yet
                    if (make.isBlank()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(listOf("Tata", "Maruti Suzuki", "Hyundai", "Mahindra", "Honda", "Toyota", "Kia")) { quickBrand ->
                                SuggestionChip(
                                    onClick = {
                                        make = quickBrand
                                        model = makeModelsMap[quickBrand]?.firstOrNull() ?: ""
                                        variant = ""
                                    },
                                    label = { Text(quickBrand, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    // Make & Model (Editable + Searchable Dropdowns)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = makeExpanded,
                            onExpandedChange = { makeExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = make,
                                onValueChange = { newMake ->
                                    make = newMake
                                    makeExpanded = true
                                },
                                label = { Text("Make", maxLines = 1, softWrap = false) },
                                placeholder = { Text("Tata / Maruti") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = makeExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
                                    .testTag("vehicle_make_input"),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                            )
                            val filteredMakes = makeModelsMap.keys.filter {
                                make.isBlank() || it.contains(make.trim(), ignoreCase = true)
                            }.ifEmpty { makeModelsMap.keys.toList() }
                            ExposedDropdownMenu(
                                expanded = makeExpanded,
                                onDismissRequest = { makeExpanded = false }
                            ) {
                                filteredMakes.forEach { m ->
                                    DropdownMenuItem(
                                        text = { Text(m) },
                                        onClick = {
                                            val changedMake = !make.equals(m, ignoreCase = true)
                                            make = m
                                            if (changedMake) {
                                                model = makeModelsMap[m]?.firstOrNull() ?: ""
                                                variant = ""
                                            }
                                            makeExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = modelExpanded,
                            onExpandedChange = { modelExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = model,
                                onValueChange = { newModel ->
                                    model = newModel
                                    if (modelSuggestions.isNotEmpty()) modelExpanded = true
                                },
                                label = { Text("Model", maxLines = 1, softWrap = false) },
                                placeholder = { Text("Nexon / Swift") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
                                    .testTag("vehicle_model_input"),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
                            )
                            if (modelSuggestions.isNotEmpty()) {
                                ExposedDropdownMenu(
                                    expanded = modelExpanded,
                                    onDismissRequest = { modelExpanded = false }
                                ) {
                                    modelSuggestions.forEach { mod ->
                                        DropdownMenuItem(
                                            text = { Text(mod) },
                                            onClick = {
                                                model = mod
                                                modelExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Variant & Mfg Year
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = variantExpanded,
                            onExpandedChange = { variantExpanded = it },
                            modifier = Modifier.weight(1.3f)
                        ) {
                            OutlinedTextField(
                                value = variant,
                                onValueChange = { newVariant ->
                                    variant = newVariant
                                },
                                label = { Text("Variant", maxLines = 1, softWrap = false) },
                                placeholder = { Text("e.g. XZ+ / VXI") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = variantExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
                                    .testTag("vehicle_variant_input"),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                            )
                            ExposedDropdownMenu(
                                expanded = variantExpanded,
                                onDismissRequest = { variantExpanded = false }
                            ) {
                                variantSuggestions.forEach { preset ->
                                    DropdownMenuItem(
                                        text = { Text(preset) },
                                        onClick = {
                                            variant = preset
                                            variantExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = mfgYearExpanded,
                            onExpandedChange = { mfgYearExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = manufacturingYear,
                                onValueChange = { raw ->
                                    val digits = raw.filter(Char::isDigit).take(4)
                                    manufacturingYear = digits
                                    if (!hasEditedRegYearManually && digits.length == 4) {
                                        registrationYear = digits
                                    }
                                },
                                label = { Text("Mfg Year", maxLines = 1, softWrap = false) },
                                placeholder = { Text("YYYY") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = mfgYearExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
                                    .testTag("vehicle_mfg_year_input"),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                            )
                            ExposedDropdownMenu(
                                expanded = mfgYearExpanded,
                                onDismissRequest = { mfgYearExpanded = false }
                            ) {
                                yearOptions.forEach { yr ->
                                    DropdownMenuItem(
                                        text = { Text(yr) },
                                        onClick = {
                                            manufacturingYear = yr
                                            if (!hasEditedRegYearManually) {
                                                registrationYear = yr
                                            }
                                            mfgYearExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Fuel & Transmission
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = fuelExpanded,
                            onExpandedChange = { fuelExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = fuelType,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Fuel", maxLines = 1, softWrap = false) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fuelExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                                    .testTag("vehicle_fuel_input"),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            ExposedDropdownMenu(
                                expanded = fuelExpanded,
                                onDismissRequest = { fuelExpanded = false }
                            ) {
                                fuelOptions.forEach { f ->
                                    DropdownMenuItem(
                                        text = { Text(f) },
                                        onClick = { fuelType = f; fuelExpanded = false }
                                    )
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = transmissionExpanded,
                            onExpandedChange = { transmissionExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = transmission,
                                onValueChange = { transmission = it },
                                label = { Text("Transmission", maxLines = 1, softWrap = false) },
                                placeholder = { Text("Manual / AT") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = transmissionExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true)
                                    .testTag("vehicle_transmission_input"),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            ExposedDropdownMenu(
                                expanded = transmissionExpanded,
                                onDismissRequest = { transmissionExpanded = false }
                            ) {
                                transmissionOptions.forEach { tr ->
                                    DropdownMenuItem(
                                        text = { Text(tr) },
                                        onClick = {
                                            transmission = tr
                                            transmissionExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Collapsible RC, Ownership, Engine & Chassis Identification
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showRcSpecsSection = !showRcSpecsSection }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                            .testTag("toggle_rc_specs_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DirectionsCar,
                                contentDescription = null,
                                tint = AkPurplePrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Reg Year, Ownership & RC Status",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (rcAvailable) Color(0xFFDCFCE7) else Color(0xFFFEF3C7)
                            ) {
                                Text(
                                    text = if (rcAvailable) "RC Yes" else "RC No",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (rcAvailable) Color(0xFF166534) else Color(0xFF92400E),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Icon(
                                imageVector = if (showRcSpecsSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (showRcSpecsSection) "Collapse RC details" else "Expand RC details",
                                tint = glass.subtleText
                            )
                        }
                    }

                    AnimatedVisibility(visible = showRcSpecsSection) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = registrationYear,
                                    onValueChange = { raw ->
                                        hasEditedRegYearManually = true
                                        registrationYear = raw.filter(Char::isDigit).take(4)
                                    },
                                    label = { Text("Reg Year", maxLines = 1, softWrap = false) },
                                    placeholder = { Text("YYYY") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("vehicle_reg_year_input"),
                                    shape = RoundedCornerShape(10.dp),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                )

                                ExposedDropdownMenuBox(
                                    expanded = ownershipExpanded,
                                    onExpandedChange = { ownershipExpanded = it },
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    OutlinedTextField(
                                        value = ownership,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Ownership", maxLines = 1, softWrap = false) },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = ownershipExpanded) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                                            .testTag("vehicle_ownership_input"),
                                        shape = RoundedCornerShape(10.dp),
                                        singleLine = true
                                    )
                                    ExposedDropdownMenu(
                                        expanded = ownershipExpanded,
                                        onDismissRequest = { ownershipExpanded = false }
                                    ) {
                                        ownershipOptions.forEach { own ->
                                            DropdownMenuItem(
                                                text = { Text(own) },
                                                onClick = {
                                                    ownership = own
                                                    ownershipExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Original RC Available",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Mark if physical/digital RC is verified with vehicle",
                                        fontSize = 11.sp,
                                        color = glass.subtleText
                                    )
                                }
                                Switch(
                                    checked = rcAvailable,
                                    onCheckedChange = { rcAvailable = it },
                                    modifier = Modifier.testTag("vehicle_rc_available_switch")
                                )
                            }
                        }
                    }
                }
            }

            // Purchase & Salvage Details Card
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "PURCHASE & SALVAGE COMMERCIALS",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = AkOrangeAccent,
                        letterSpacing = 1.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = purchaseAmount,
                            onValueChange = { input -> purchaseAmount = input.filter { it.isDigit() || it == '.' } },
                            label = { Text("Purchase Amount (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1.2f).testTag("purchase_amount_input"),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = purchaseDate,
                            onValueChange = { purchaseDate = it },
                            label = { Text("Purchase Date") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = sellerName,
                            onValueChange = { sellerName = it },
                            label = { Text("Seller / Insurance Co.") },
                            modifier = Modifier.weight(1.2f),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = sellerMobile,
                            onValueChange = { input -> sellerMobile = input.filter { it.isDigit() || it == '+' }.take(13) },
                            label = { Text("Seller Mobile") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            singleLine = true
                        )
                    }

                    // Condition & Status Dropdowns
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = conditionExpanded,
                            onExpandedChange = { conditionExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = vehicleCondition,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Condition") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = conditionExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            ExposedDropdownMenu(
                                expanded = conditionExpanded,
                                onDismissRequest = { conditionExpanded = false }
                            ) {
                                listOf("Accidental", "Flood", "Total Loss", "Engine Damage", "Mechanical Damage", "Body Damage", "Repairable", "Other").forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text(c) },
                                        onClick = { vehicleCondition = c; conditionExpanded = false }
                                    )
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = statusExpanded,
                            onExpandedChange = { statusExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = repairStatus,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Repair Status") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = statusExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true),
                                shape = RoundedCornerShape(10.dp),
                                singleLine = true
                            )
                            ExposedDropdownMenu(
                                expanded = statusExpanded,
                                onDismissRequest = { statusExpanded = false }
                            ) {
                                listOf("Purchased", "Documents Pending", "Inspection Pending", "Estimate Pending", "Parts Pending", "Repair Started", "Repair Completed", "Ready for Delivery", "Delivered").forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s) },
                                        onClick = { repairStatus = s; statusExpanded = false }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = vehicleLocation,
                        onValueChange = { vehicleLocation = it },
                        label = { Text("Workshop Location / Bay") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Inspection Notes & Damage Observations") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        minLines = 3
                    )
                }
            }

            // Save Vehicle Button
            Button(
                onClick = {
                    if (registrationNumber.isBlank()) {
                        Toast.makeText(context, "Registration number is required", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (make.isBlank()) {
                        Toast.makeText(context, "Vehicle Make is required", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (model.isBlank()) {
                        Toast.makeText(context, "Vehicle Model is required", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val parsedMfgYear = manufacturingYear.trim().toIntOrNull()
                    if (parsedMfgYear == null || parsedMfgYear !in 1980..(currentYear + 1)) {
                        Toast.makeText(context, "Enter a valid 4-digit Manufacturing Year", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val parsedRegYear = registrationYear.trim().toIntOrNull()?.takeIf { it in 1980..(currentYear + 1) }
                        ?: parsedMfgYear
                    if (!isEditMode && duplicateWarning != null) {
                        Toast.makeText(context, "This registration number already exists!", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    val pAmount = (purchaseAmount.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)

                    val vehicle = Vehicle(
                        id = autoId.trim(),
                        registrationNumber = registrationNumber.trim().uppercase(),
                        make = make.trim(),
                        model = model.trim(),
                        variant = variant.trim(),
                        manufacturingYear = parsedMfgYear,
                        registrationYear = parsedRegYear,
                        fuelType = fuelType.trim().ifBlank { "Petrol" },
                        transmission = transmission.trim().ifBlank { "Manual" },
                        ownership = ownership.trim().ifBlank { "1st Owner" },
                        engineNumber = engineNumber.trim().uppercase(),
                        chassisNumber = chassisNumber.trim().uppercase(),
                        rcAvailable = rcAvailable,
                        purchaseDate = purchaseDate,
                        purchaseAmount = pAmount,
                        sellerName = sellerName.trim(),
                        sellerMobile = sellerMobile.trim(),
                        vehicleLocation = vehicleLocation.trim(),
                        vehicleCondition = vehicleCondition,
                        arrivalDate = arrivalDate,
                        expectedDeliveryDate = expectedDeliveryDate,
                        repairStatus = repairStatus,
                        notes = notes.trim(),
                        mainPhotoUri = mainPhotoUri.ifBlank { existingVehicle?.mainPhotoUri ?: "" },
                        isArchived = existingVehicle?.isArchived ?: false,
                        updatedAt = System.currentTimeMillis()
                    )

                    if (isEditMode) {
                        viewModel.saveVehicle(vehicle) {
                            Toast.makeText(context, "Vehicle updated successfully!", Toast.LENGTH_SHORT).show()
                            viewModel.navigateBack()
                        }
                    } else {
                        viewModel.saveNewVehicle(vehicle) { saved ->
                            Toast.makeText(
                                context,
                                "Vehicle ${saved.registrationNumber} saved! Upload RC/KYC Docs or Used Parts.",
                                Toast.LENGTH_SHORT
                            ).show()
                            viewModel.navigateBack()
                            viewModel.navigateTo(com.example.viewmodel.Screen.VehicleDetail(saved.id, initialTab = 8))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("save_vehicle_submit_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary)
            ) {
                Icon(Icons.Default.Save, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isEditMode) "Update Vehicle" else "Save & Register Vehicle",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (isEditMode && existingVehicle != null) {
                var showDeleteConfirm by remember { mutableStateOf(false) }

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("delete_vehicle_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                    border = BorderStroke(1.dp, Color(0xFFDC2626))
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFDC2626))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Delete Vehicle Record",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFDC2626)
                    )
                }

                if (showDeleteConfirm) {
                    AlertDialog(
                        onDismissRequest = { showDeleteConfirm = false },
                        title = { Text("Delete Vehicle?", fontWeight = FontWeight.Black) },
                        text = {
                            Text("Are you sure you want to permanently delete vehicle ${existingVehicle.registrationNumber} (${existingVehicle.make} ${existingVehicle.model})? All associated photos, parts, estimates, and expenses will also be deleted.")
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showDeleteConfirm = false
                                    viewModel.deleteVehicle(existingVehicle) {
                                        Toast.makeText(context, "Vehicle deleted successfully", Toast.LENGTH_SHORT).show()
                                        viewModel.navigateBack()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                            ) {
                                Text("Delete Permanently", fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteConfirm = false }) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(80.dp))
        }
        }
    }

    if (showRtoPortalDialog) {
        RtoPortalWebViewDialog(
            registrationNumber = registrationNumber,
            isExtracting = isRtoAutofilling,
            onDismiss = { showRtoPortalDialog = false },
            onExtractPageText = { pageText, portalLabel ->
                isRtoAutofilling = true
                viewModel.extractVehicleFromRtoText(pageText, sourceLabel = portalLabel) { parsed ->
                    isRtoAutofilling = false
                    if (parsed != null && parsed.hasUsefulData()) {
                        showRtoPortalDialog = false
                        applyAutofillResult(parsed)
                    } else {
                        Toast.makeText(
                            context,
                            "No RC details found on this page yet. Search your vehicle reg no first, then tap Auto-Fill.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            onSwitchToScanRc = {
                rcScanSourcePicker.launchChooser()
            },
            onSwitchToPasteText = {
                showPasteRtoDialog = true
            }
        )
    }

    if (showPasteRtoDialog) {
        PasteRtoTextDialog(
            onDismiss = { showPasteRtoDialog = false },
            onParseAndAutofill = { pastedText ->
                showPasteRtoDialog = false
                isRtoAutofilling = true
                viewModel.extractVehicleFromRtoText(pastedText, sourceLabel = "Pasted RTO Text") { parsed ->
                    isRtoAutofilling = false
                    if (parsed != null && parsed.hasUsefulData()) {
                        applyAutofillResult(parsed)
                    } else {
                        Toast.makeText(
                            context,
                            "Could not detect Make/Model/Reg from pasted text.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )
    }
}
