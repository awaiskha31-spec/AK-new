package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.AkmPullToRefreshBox
import com.example.ui.components.GlassCard
import com.example.ui.theme.AkOrangeAccent
import com.example.ui.theme.AkPurplePrimary
import com.example.ui.theme.LocalGlassTheme
import com.example.viewmodel.GarageViewModel
import com.example.viewmodel.Screen

private data class HelpTopic(
    val id: String,
    val category: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentColor: Color,
    val steps: List<String>,
    val proTip: String,
    val actionLabel: String? = null,
    val actionType: HelpActionType? = null
)

private enum class HelpActionType {
    ADD_VEHICLE,
    OPEN_ESTIMATE,
    COPY_SAMPLE_CSV,
    OPEN_PARTS_CONTROL,
    OPEN_SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpCenterScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glass = LocalGlassTheme.current

    BackHandler { viewModel.navigateBack() }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var expandedTopicId by remember { mutableStateOf<String?>("rto_autofill") }

    val categories = remember {
        listOf(
            "All",
            "RTO Auto-Fill",
            "KYC & Crest PDF",
            "Estimates & Excel",
            "Used & OEM Parts",
            "Security & Backup"
        )
    }

    val sampleCsvText = remember {
        "Part Name,Part Number,Quality,Qty,Rate\n" +
            "Front Bumper Cover,542088500101,OEM Genuine,1,6850\n" +
            "Headlamp Assembly RH,542054400102,OEM Genuine,1,9200\n" +
            "AC Condenser,542050000110,OES,1,5400"
    }

    val topics = remember {
        listOf(
            HelpTopic(
                id = "rto_autofill",
                category = "RTO Auto-Fill",
                title = "AI RTO, Chassis/VIN & RC Auto-Fill Guide",
                subtitle = "1-Tap Built-In AI Auto-Fill, RC Photo/PDF Scan & VIN/Engine Decode",
                icon = Icons.Default.AutoFixHigh,
                accentColor = AkPurplePrimary,
                steps = listOf(
                    "1. Open Add / Edit Vehicle -> enter Registration No (e.g. MH27AB1234), Chassis / VIN, Engine No, or Mfg Year/Date. Brand, Fuel & Mfg Year decode automatically as you type.",
                    "2. Tap 'AI Auto-Fill' to automatically fill Make, Model, Variant, Mfg Year, Fuel & Transmission using built-in AI + VIN/Engine/RTO decoders without relying on external sites.",
                    "3. Or tap 'Scan RC' and pick a Photo OR PDF of Original RC, mParivahan, or DigiLocker — Vision AI + offline OCR extracts every vehicle field automatically.",
                    "4. Or tap 'Paste Text' to paste copied RC details from WhatsApp/SMS in one tap."
                ),
                proTip = "Hindi/Hinglish Tip: Gadi ka Number, Chassis No ya Engine No dalkar sidha 'AI Auto-Fill' dabaye — Make, Model, Variant, Year, Fuel aur Transmission apne aap fill ho jayenge.",
                actionLabel = "Open Add Vehicle",
                actionType = HelpActionType.ADD_VEHICLE
            ),
            HelpTopic(
                id = "kyc_vault",
                category = "KYC & Crest PDF",
                title = "Vehicle KYC Docs Vault & Front+Back PDF",
                subtitle = "RC, Aadhaar, PAN & Insurance (Front & Back) centered with AK Motors Crest",
                icon = Icons.Default.VerifiedUser,
                accentColor = Color(0xFF047857),
                steps = listOf(
                    "1. Save any vehicle or open Vehicle Detail -> 'Docs & KYC' tab (tab 8).",
                    "2. Upload Front Side & Back Side of Original RC, Aadhaar Card, PAN Card, Insurance Policy, or Other KYC as Photo OR PDF.",
                    "3. Front & Back copies render cleanly centered together on 1 single A4 page with ONLY the AK Motors crest logo and Vehicle Registration Number (no watermarks or shop address clutter).",
                    "4. Tap Edit to update Front/Back sides, Delete to remove, or 'Share All Docs PDF' to export clean KYC pages for RTO/insurance."
                ),
                proTip = "Tip: RC ya Aadhaar card ke Front aur Back dono photo/PDF ek sath upload karein — dono side ek single A4 page ke centre mein print hote hain."
            ),
            HelpTopic(
                id = "estimate_excel",
                category = "Estimates & Excel",
                title = "Estimate Builder & Excel / CSV Import Format",
                subtitle = "Auto-fill Part Name, Part Number, Quality, Qty & Rate from sheets",
                icon = Icons.Default.TableView,
                accentColor = Color(0xFF0284C7),
                steps = listOf(
                    "1. Open Estimate Builder -> tap 'Import Excel / CSV' in the Spare Parts section.",
                    "2. Supported formats: .xlsx, .xls, .csv, .tsv. First row should contain column headers: Part Name, Part Number, Quality, Qty, Rate.",
                    "3. Flexible header aliases also work automatically (e.g. Description/Item, OEM/Part No, Grade/OEM/OES/Aftermarket, Quantity, MRP/Price/Amount).",
                    "4. Every imported row auto-fills into editable part cards with live subtotal, GST/Workshop charges, and clean PDF export."
                ),
                proTip = "Tap 'Copy Sample CSV' below to copy a ready-to-use Excel/CSV template directly to your clipboard.",
                actionLabel = "Copy Sample CSV",
                actionType = HelpActionType.COPY_SAMPLE_CSV
            ),
            HelpTopic(
                id = "used_vs_oem",
                category = "Used & OEM Parts",
                title = "Used Car Parts Tracker vs OEM Parts Control",
                subtitle = "Separate tracking for second-hand/salvage parts & OEM store orders",
                icon = Icons.Default.BuildCircle,
                accentColor = AkOrangeAccent,
                steps = listOf(
                    "1. Used Car Parts (Vehicle Detail -> 'Used Parts' tab): Dedicated tracker for second-hand/salvage parts with photo upload, condition grade (A-Grade/Good/Refurbished), status (Pending -> Ordered -> Received -> Installed), WhatsApp inquiry, PDF export, Edit & Delete.",
                    "2. OEM Parts Control & Pending Parts: Strictly tracks new OEM/OES workshop procurement, suppliers, purchase orders, and central inventory.",
                    "3. Keeping both modules separate ensures used salvage items never mix into new OEM purchase ledgers."
                ),
                proTip = "Use 'Parts Control Center' for multi-select bulk status updates and vendor PDF lists.",
                actionLabel = "Open Parts Control",
                actionType = HelpActionType.OPEN_PARTS_CONTROL
            ),
            HelpTopic(
                id = "security_backup",
                category = "Security & Backup",
                title = "5-Device Live Sync, App Lock PIN & Backup",
                subtitle = "Real-time cloud sharing across 5+ phones, biometric lock & .zip/.json backup",
                icon = Icons.Default.Lock,
                accentColor = Color(0xFFDC2626),
                steps = listOf(
                    "1. Open More -> Settings -> Team & 5-Device Live Sync to see connected phones, invite staff Google accounts, or revoke a lost phone.",
                    "2. Open More -> Settings -> App Security to set a 4-digit PIN and enable Fingerprint / Biometric unlock.",
                    "3. Use 'Save Full (.zip)' or 'Save .json' regularly to export all 21 database tables plus bundled photos and KYC PDFs."
                ),
                proTip = "Sabhi 5 phones par ek hi Google account ya invited staff Gmail se sign in karein — har entry aur update bina refresh ke automatically sync hota hai.",
                actionLabel = "Open Settings & Sync",
                actionType = HelpActionType.OPEN_SETTINGS
            )
        )
    }

    val filteredTopics = remember(searchQuery, selectedCategory, topics) {
        topics.filter { topic ->
            val catMatch = selectedCategory == "All" || topic.category == selectedCategory
            val q = searchQuery.trim()
            val qMatch = q.isBlank() ||
                topic.title.contains(q, ignoreCase = true) ||
                topic.subtitle.contains(q, ignoreCase = true) ||
                topic.proTip.contains(q, ignoreCase = true) ||
                topic.steps.any { it.contains(q, ignoreCase = true) }
            catMatch && qMatch
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "AK Motors Help Center",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "Step-by-step Workshop Guides & Quick Actions",
                            fontSize = 11.sp,
                            color = glass.subtleText
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search Bar
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search AI autofill, Excel, KYC Front/Back, Themes, PIN...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AkPurplePrimary) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("help_center_search_input")
                )
            }

            // Category Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
                        )
                    }
                }
            }

            // Topic Accordion Cards
            items(filteredTopics, key = { it.id }) { topic ->
                val isExpanded = expandedTopicId == topic.id
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("help_topic_${topic.id}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedTopicId = if (isExpanded) null else topic.id
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(topic.accentColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = topic.icon,
                                    contentDescription = null,
                                    tint = topic.accentColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = topic.category.uppercase(),
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Black,
                                    color = topic.accentColor
                                )
                                Text(
                                    text = topic.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = topic.subtitle,
                                    fontSize = 11.sp,
                                    color = glass.subtleText
                                )
                            }
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isExpanded) "Collapse" else "Expand",
                                tint = glass.subtleText
                            )
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = glass.cardBorder, thickness = 0.6.dp)
                                topic.steps.forEach { step ->
                                    Text(
                                        text = step,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = topic.accentColor.copy(alpha = 0.10f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lightbulb,
                                            contentDescription = null,
                                            tint = topic.accentColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = topic.proTip,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }

                                if (topic.actionLabel != null && topic.actionType != null) {
                                    Button(
                                        onClick = {
                                            when (topic.actionType) {
                                                HelpActionType.ADD_VEHICLE -> viewModel.navigateTo(Screen.AddEditVehicle())
                                                HelpActionType.OPEN_ESTIMATE -> viewModel.navigateTo(Screen.EstimateBuilder())
                                                HelpActionType.COPY_SAMPLE_CSV -> {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    if (cm != null) {
                                                        cm.setPrimaryClip(ClipData.newPlainText("Sample Parts CSV", sampleCsvText))
                                                        Toast.makeText(context, "Sample CSV copied! Paste into Excel or save as .csv", Toast.LENGTH_LONG).show()
                                                    } else {
                                                        Toast.makeText(context, "Clipboard unavailable on this device", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                                HelpActionType.OPEN_PARTS_CONTROL -> viewModel.navigateTo(Screen.PartsControl)
                                                HelpActionType.OPEN_SETTINGS -> viewModel.navigateToTab(Screen.Settings)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = topic.accentColor),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(topic.actionLabel, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Direct Workshop Support Card
            item {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = AkPurplePrimary.copy(alpha = 0.08f),
                    borderColor = AkPurplePrimary.copy(alpha = 0.25f)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(AkOrangeAccent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.SupportAgent, contentDescription = null, tint = Color.White)
                            }
                            Column {
                                Text("AK Motors Direct Support", fontWeight = FontWeight.Black, fontSize = 14.sp)
                                Text("Navsari Ring Road, Amravati • +91 8788552484", fontSize = 11.sp, color = glass.subtleText)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:8788552484")))
                                    }.onFailure {
                                        Toast.makeText(context, "No phone dialer app available", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Call Helpline", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val uri = Uri.parse("https://wa.me/918788552484?text=${Uri.encode("Hello AK Motors Support, I need help with the workshop app.")}")
                                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                    }.onFailure {
                                        Toast.makeText(context, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF16A34A))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("WhatsApp Help", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF16A34A))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(80.dp)) }
        }
        }
    }
}
