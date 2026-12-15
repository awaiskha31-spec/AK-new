package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Brand Core Colors - AK MOTORS AMRAVATI
val AkPurpleDark = Color(0xFF4C1D95)
val AkPurplePrimary = Color(0xFF6D28D9)
val AkPurpleLight = Color(0xFFDDD6FE)
val AkPurplePastel = Color(0xFFF5F3FF)

val AkOrangeAccent = Color(0xFFF97316)
val AkOrangeDark = Color(0xFFC2410C)
val AkOrangeLight = Color(0xFFFFEDD5)

// Status Colors
val StatusRedPending = Color(0xFFEF4444)
val StatusRedBg = Color(0xFFFEE2E2)

val StatusYellowOrdered = Color(0xFFF59E0B)
val StatusYellowBg = Color(0xFFFEF3C7)

val StatusBlueReceived = Color(0xFF3B82F6)
val StatusBlueBg = Color(0xFFDBEAFE)

val StatusGreenInstalled = Color(0xFF10B981)
val StatusGreenBg = Color(0xFFD1FAE5)

val StatusPurpleReturn = Color(0xFF8B5CF6)
val StatusPurpleReturnBg = Color(0xFFEDE9FE)

// Gradient Brushes
val LightGlassBackgroundGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFFF5F3FF),
        Color(0xFFEDE9FE),
        Color(0xFFFDF4FF),
        Color(0xFFFAF5FF)
    )
)

val DarkGlassBackgroundGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF090D16),
        Color(0xFF0F172A),
        Color(0xFF1E1B4B),
        Color(0xFF0A0F1D)
    )
)

val CleanWhiteBackgroundGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFFF8FAFC),
        Color(0xFFF1F5F9),
        Color(0xFFFFFFFF)
    )
)

val EmeraldExecutiveBackgroundGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFFECFDF5),
        Color(0xFFD1FAE5),
        Color(0xFFF0FDFA),
        Color(0xFFF8FAFC)
    )
)

val MidnightCarbonBackgroundGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF0A0A0F),
        Color(0xFF141824),
        Color(0xFF1E1B18),
        Color(0xFF090B10)
    )
)

val HeaderPurpleGradient = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFF4C1D95),
        Color(0xFF6D28D9),
        Color(0xFF7C3AED)
    )
)

val AutomotiveOrangeGradient = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFFEA580C),
        Color(0xFFF97316),
        Color(0xFFFB923C)
    )
)
