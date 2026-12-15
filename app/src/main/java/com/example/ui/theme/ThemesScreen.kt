package com.example.ui.theme

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Palette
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
import com.example.ui.components.GlassCard
import com.example.viewmodel.GarageViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemesScreen(
    viewModel: GarageViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { viewModel.navigateBack() }

    val currentTheme by viewModel.themeMode.collectAsStateWithLifecycle()
    val themeConfig by viewModel.themeCustomConfig.collectAsStateWithLifecycle()
    val glass = LocalGlassTheme.current
    var hexColorPickerTarget by remember { mutableStateOf<String?>(null) } // "PRIMARY" or "ACCENT"

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Theme & Color Studio", fontSize = 18.sp, fontWeight = FontWeight.Black) },
                navigationIcon = {
                    IconButton(onClick = { viewModel.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Live UI Header & Palette Preview Card
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 4.dp) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(glass.headerGradient)
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "LIVE THEME PREVIEW",
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "AK MOTORS AMRAVATI",
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.primary)
                                        .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Primary",
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.secondary)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "Accent",
                                        color = MaterialTheme.colorScheme.onSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Active Theme: ${currentTheme.displayLabel()}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (themeConfig.customPrimaryArgb != null ||
                            themeConfig.customAccentArgb != null ||
                            themeConfig.useSystemDynamicColor ||
                            themeConfig.tintSystemBars
                        ) {
                            TextButton(
                                onClick = {
                                    viewModel.resetCustomColorsToDefault()
                                    Toast.makeText(context, "Colors reset to theme default", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("reset_custom_colors_btn")
                            ) {
                                Text("Reset Colors", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDC2626))
                            }
                        }
                    }
                }
            }

            // Executive Theme Selector Cards
            GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 3.dp) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "EXECUTIVE WORKSPACE THEMES",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.sp
                    )

                    ThemeOptionTile(
                        title = "Premium Light Glass (Default)",
                        desc = "Frosted translucent glass, pastel lavender gradients, orange accents",
                        previewColors = listOf(Color(0xFFF5F3FF), Color(0xFF6D28D9), Color(0xFFF97316)),
                        isSelected = currentTheme == AppThemeMode.LIGHT_GLASS,
                        onClick = { viewModel.setThemeMode(AppThemeMode.LIGHT_GLASS) },
                        testTag = "theme_light_glass"
                    )

                    ThemeOptionTile(
                        title = "Dark Glass Executive",
                        desc = "Deep obsidian slate with luminous violet and amber glowing accents",
                        previewColors = listOf(Color(0xFF0F172A), Color(0xFFA78BFA), Color(0xFFFB923C)),
                        isSelected = currentTheme == AppThemeMode.DARK_GLASS,
                        onClick = { viewModel.setThemeMode(AppThemeMode.DARK_GLASS) },
                        testTag = "theme_dark_glass"
                    )

                    ThemeOptionTile(
                        title = "Clean White Studio",
                        desc = "High-contrast crisp automotive ERP presentation with refined borders",
                        previewColors = listOf(Color(0xFFFFFFFF), Color(0xFF5B21B6), Color(0xFFEA580C)),
                        isSelected = currentTheme == AppThemeMode.CLEAN_WHITE,
                        onClick = { viewModel.setThemeMode(AppThemeMode.CLEAN_WHITE) },
                        testTag = "theme_clean_white"
                    )

                    ThemeOptionTile(
                        title = "Emerald Workshop",
                        desc = "Refined emerald green & crisp mint frosted glass for high daylight clarity",
                        previewColors = listOf(Color(0xFFECFDF5), Color(0xFF047857), Color(0xFF0EA5E9)),
                        isSelected = currentTheme == AppThemeMode.EMERALD_EXECUTIVE,
                        onClick = { viewModel.setThemeMode(AppThemeMode.EMERALD_EXECUTIVE) },
                        testTag = "theme_emerald_executive"
                    )

                    ThemeOptionTile(
                        title = "Midnight Carbon Gold",
                        desc = "Executive carbon slate with champagne gold and cobalt highlights",
                        previewColors = listOf(Color(0xFF0A0A0F), Color(0xFFF59E0B), Color(0xFF38BDF8)),
                        isSelected = currentTheme == AppThemeMode.MIDNIGHT_CARBON,
                        onClick = { viewModel.setThemeMode(AppThemeMode.MIDNIGHT_CARBON) },
                        testTag = "theme_midnight_carbon"
                    )
                }
            }

            // System & App UI Custom Color Studio
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_custom_colors_card"),
                elevation = 3.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "SYSTEM & APP UI CUSTOM COLORS",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Customize Android status bar, buttons, headers & accents",
                                fontSize = 11.sp,
                                color = glass.subtleText
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Follow Android System Light / Dark", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            Text("Auto-switch Light Glass & Dark Glass with phone setting", fontSize = 10.5.sp, color = glass.subtleText)
                        }
                        Switch(
                            checked = themeConfig.followSystemDarkMode,
                            onCheckedChange = { viewModel.setFollowSystemDarkMode(it) },
                            modifier = Modifier.testTag("settings_follow_system_dark_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("System Dynamic Color (Material You)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    "Match Android wallpaper palette automatically (Android 12+)"
                                } else {
                                    "Android 12+ wallpaper palette (uses custom presets on this OS)"
                                },
                                fontSize = 10.5.sp,
                                color = glass.subtleText
                            )
                        }
                        Switch(
                            checked = themeConfig.useSystemDynamicColor,
                            onCheckedChange = { viewModel.setUseSystemDynamicColor(it) },
                            modifier = Modifier.testTag("settings_dynamic_color_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Tint System Status & Navigation Bars", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            Text("Apply custom theme color tint to top status & bottom Android bars", fontSize = 10.5.sp, color = glass.subtleText)
                        }
                        Switch(
                            checked = themeConfig.tintSystemBars,
                            onCheckedChange = { viewModel.setTintSystemBars(it) },
                            modifier = Modifier.testTag("settings_tint_system_bars_switch")
                        )
                    }

                    HorizontalDivider(color = glass.cardBorder, thickness = 0.6.dp)

                    Text("QUICK COLOR COMBINATIONS", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = glass.subtleText)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AppAccentPreset.entries) { preset ->
                            val isPresetSelected =
                                themeConfig.customPrimaryArgb == preset.primaryArgb &&
                                    themeConfig.customAccentArgb == preset.accentArgb
                            FilterChip(
                                selected = isPresetSelected,
                                onClick = { viewModel.applyAccentPreset(preset) },
                                leadingIcon = if (preset.primaryArgb != null) {
                                    {
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(preset.primaryArgb))
                                            )
                                            preset.accentArgb?.let { acc ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(10.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(acc))
                                                )
                                            }
                                        }
                                    }
                                } else null,
                                label = { Text(preset.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                    }

                    CustomColorSwatchRow(
                        title = "Primary UI Color (Headers, Buttons, Tabs)",
                        selectedArgb = themeConfig.customPrimaryArgb,
                        swatches = listOf(
                            0xFF6D28D9L, 0xFF2563EBL, 0xFF047857L, 0xFFDC2626L,
                            0xFFD97706L, 0xFF0891B2L, 0xFFDB2777L, 0xFF334155L
                        ),
                        onSelect = { viewModel.setCustomPrimaryColor(it) },
                        onOpenHex = { hexColorPickerTarget = "PRIMARY" }
                    )

                    CustomColorSwatchRow(
                        title = "Secondary / Accent Color (Badges, FAB, Highlights)",
                        selectedArgb = themeConfig.customAccentArgb,
                        swatches = listOf(
                            0xFFF97316L, 0xFF0EA5E9L, 0xFFF59E0BL, 0xFF10B981L,
                            0xFFEC4899L, 0xFF6366F1L, 0xFFEF4444L, 0xFF14B8A6L
                        ),
                        onSelect = { viewModel.setCustomAccentColor(it) },
                        onOpenHex = { hexColorPickerTarget = "ACCENT" }
                    )
                }
            }

            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    hexColorPickerTarget?.let { target ->
        val isPrimary = target == "PRIMARY"
        val currentArgb = if (isPrimary) themeConfig.customPrimaryArgb else themeConfig.customAccentArgb
        CustomHexColorDialog(
            title = if (isPrimary) "Custom Primary UI Color" else "Custom Accent UI Color",
            initialHex = currentArgb?.let { ThemeColorHelper.formatHexColor(it) } ?: if (isPrimary) "#6D28D9" else "#F97316",
            onDismiss = { hexColorPickerTarget = null },
            onApply = { parsedArgb ->
                if (isPrimary) viewModel.setCustomPrimaryColor(parsedArgb)
                else viewModel.setCustomAccentColor(parsedArgb)
                hexColorPickerTarget = null
            }
        )
    }
}

fun AppThemeMode.displayLabel(): String = when (this) {
    AppThemeMode.LIGHT_GLASS -> "Light Glass"
    AppThemeMode.DARK_GLASS -> "Dark Glass"
    AppThemeMode.CLEAN_WHITE -> "Clean White"
    AppThemeMode.EMERALD_EXECUTIVE -> "Emerald Workshop"
    AppThemeMode.MIDNIGHT_CARBON -> "Midnight Carbon Gold"
}

@Composable
private fun ThemeOptionTile(
    title: String,
    desc: String,
    previewColors: List<Color>,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val glass = LocalGlassTheme.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) glass.pillActiveBg else Color.Transparent,
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else BorderStroke(0.6.dp, glass.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick,
                colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(desc, fontSize = 11.sp, color = glass.subtleText)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                previewColors.forEach { swatch ->
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomColorSwatchRow(
    title: String,
    selectedArgb: Long?,
    swatches: List<Long>,
    onSelect: (Long?) -> Unit,
    onOpenHex: () -> Unit
) {
    val glass = LocalGlassTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = selectedArgb?.let { ThemeColorHelper.formatHexColor(it) } ?: "Theme Default",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item {
                FilterChip(
                    selected = selectedArgb == null,
                    onClick = { onSelect(null) },
                    label = { Text("Auto", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                )
            }
            items(swatches) { argb ->
                val isSelected = selectedArgb == argb
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.55f),
                            shape = CircleShape
                        )
                        .clickable { onSelect(argb) },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = "Selected Color",
                            tint = Color(ThemeColorHelper.readableOnColor(argb)),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = onOpenHex,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Colorize, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Hex", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = glass.subtleText)
                }
            }
        }
    }
}

@Composable
private fun CustomHexColorDialog(
    title: String,
    initialHex: String,
    onDismiss: () -> Unit,
    onApply: (Long) -> Unit
) {
    var hexInput by remember { mutableStateOf(initialHex) }
    val parsedColor = remember(hexInput) { ThemeColorHelper.parseHexColorArgb(hexInput) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Black, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Enter any 6-digit Hex color code (e.g. #2563EB or #0F766E):", fontSize = 12.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(parsedColor?.let { Color(it) } ?: Color.Gray)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            val clean = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(9)
                            hexInput = clean
                        },
                        label = { Text("Hex Code") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (parsedColor == null) {
                    Text("Invalid hex format — use #RRGGBB", fontSize = 11.sp, color = Color(0xFFDC2626))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedColor?.let(onApply) },
                enabled = parsedColor != null
            ) {
                Text("Apply Color", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
