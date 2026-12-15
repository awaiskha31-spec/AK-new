package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext

enum class AppThemeMode(val title: String) {
    LIGHT_GLASS("Premium Light Glass"),
    DARK_GLASS("Dark Glass"),
    CLEAN_WHITE("Clean White"),
    EMERALD_EXECUTIVE("Emerald Workshop"),
    MIDNIGHT_CARBON("Midnight Carbon Gold")
}

enum class AppAccentPreset(
    val label: String,
    val primaryArgb: Long?,
    val accentArgb: Long?
) {
    THEME_DEFAULT("Theme Default", null, null),
    ROYAL_PURPLE("Royal Violet", 0xFF6D28D9L, 0xFFF97316L),
    COBALT_RACING("Cobalt Blue", 0xFF2563EBL, 0xFF0EA5E9L),
    EMERALD_TEAL("Emerald Green", 0xFF047857L, 0xFFF59E0BL),
    CRIMSON_SPORT("Crimson Red", 0xFFDC2626L, 0xFFFB923CL),
    AMBER_GOLD("Champagne Gold", 0xFFD97706L, 0xFF6366F1L),
    CYAN_TURBO("Ocean Teal", 0xFF0891B2L, 0xFFF97316L),
    ROSE_STUDIO("Rose Magenta", 0xFFDB2777L, 0xFF8B5CF6L),
    SLATE_STEEL("Graphite Steel", 0xFF334155L, 0xFF10B981L)
}

data class ThemeCustomConfig(
    val themeMode: AppThemeMode = AppThemeMode.LIGHT_GLASS,
    val followSystemDarkMode: Boolean = false,
    val useSystemDynamicColor: Boolean = false,
    val customPrimaryArgb: Long? = null,
    val customAccentArgb: Long? = null,
    val tintSystemBars: Boolean = false
)

object ThemeColorHelper {
    fun relativeLuminance(argb: Long): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun isDarkColor(argb: Long): Boolean = relativeLuminance(argb) < 0.52

    fun readableOnColor(argb: Long): Long =
        if (relativeLuminance(argb) > 0.55) 0xFF0F172AL else 0xFFFFFFFFL

    fun blendArgb(baseArgb: Long, overlayArgb: Long, ratio: Float): Long {
        val clamped = ratio.coerceIn(0f, 1f)
        val a1 = (baseArgb ushr 24) and 0xFF
        val r1 = (baseArgb ushr 16) and 0xFF
        val g1 = (baseArgb ushr 8) and 0xFF
        val b1 = baseArgb and 0xFF

        val r2 = (overlayArgb ushr 16) and 0xFF
        val g2 = (overlayArgb ushr 8) and 0xFF
        val b2 = overlayArgb and 0xFF

        val r = (r1 + (r2 - r1) * clamped).toLong().coerceIn(0L, 255L)
        val g = (g1 + (g2 - g1) * clamped).toLong().coerceIn(0L, 255L)
        val b = (b1 + (b2 - b1) * clamped).toLong().coerceIn(0L, 255L)
        return (a1 shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun adjustForSurfaceContrast(argb: Long, isDarkSurface: Boolean): Long {
        val lum = relativeLuminance(argb)
        return when {
            isDarkSurface && lum < 0.22 -> blendArgb(argb, 0xFFFFFFFFL, 0.38f)
            !isDarkSurface && lum > 0.78 -> blendArgb(argb, 0xFF0F172AL, 0.35f)
            else -> argb
        }
    }

    fun resolveEffectiveThemeMode(
        selectedMode: AppThemeMode,
        followSystemDarkMode: Boolean,
        systemInDarkTheme: Boolean
    ): AppThemeMode {
        if (!followSystemDarkMode) return selectedMode
        val selectedIsDark = selectedMode == AppThemeMode.DARK_GLASS || selectedMode == AppThemeMode.MIDNIGHT_CARBON
        return when {
            systemInDarkTheme && !selectedIsDark -> AppThemeMode.DARK_GLASS
            !systemInDarkTheme && selectedIsDark -> AppThemeMode.LIGHT_GLASS
            else -> selectedMode
        }
    }

    fun parseHexColorArgb(raw: String): Long? {
        val cleaned = raw.trim().removePrefix("#").uppercase()
        val fullHex = when (cleaned.length) {
            6 -> "FF$cleaned"
            8 -> cleaned
            else -> return null
        }
        return fullHex.toLongOrNull(16)
    }

    fun formatHexColor(argb: Long): String {
        val rgb = argb and 0x00FFFFFFL
        return "#%06X".format(rgb)
    }
}

data class GlassThemeProperties(
    val cardBackground: Color,
    val cardBorder: Color,
    val surfaceBlurAlpha: Float,
    val backgroundBrush: Brush,
    val isGlass: Boolean,
    val subtleText: Color,
    val pillActiveBg: Color,
    val headerGradient: Brush = HeaderPurpleGradient,
    val isDark: Boolean = false,
    val highlightCardBg: Color = Color(0xFFF5F3FF),
    val warningCardBg: Color = Color(0xFFFEF3C7),
    val dangerCardBg: Color = Color(0xFFFEF2F2),
    val successCardBg: Color = Color(0xFFECFDF5)
)

val LocalGlassTheme = staticCompositionLocalOf {
    GlassThemeProperties(
        cardBackground = Color(0xCCFFFFFF),
        cardBorder = Color(0x44DDD6FE),
        surfaceBlurAlpha = 0.85f,
        backgroundBrush = LightGlassBackgroundGradient,
        isGlass = true,
        subtleText = Color(0xFF6B7280),
        pillActiveBg = Color(0xFFEDE9FE)
    )
}

private val LightGlassColorScheme = lightColorScheme(
    primary = AkPurplePrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF4C1D95),
    secondary = AkOrangeAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEDD5),
    onSecondaryContainer = Color(0xFF9A3412),
    tertiary = Color(0xFF6366F1),
    background = Color(0xFFF5F3FF),
    onBackground = Color(0xFF1E1B4B),
    surface = Color(0xDDFFFFFF),
    onSurface = Color(0xFF1F2937),
    surfaceVariant = Color(0xFFEDE9FE),
    onSurfaceVariant = Color(0xFF4C1D95),
    outline = Color(0xFFDDD6FE)
)

private val DarkGlassColorScheme = darkColorScheme(
    primary = Color(0xFFA78BFA),
    onPrimary = Color(0xFF2E1065),
    primaryContainer = Color(0xFF4C1D95),
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = Color(0xFFFB923C),
    onSecondary = Color(0xFF7C2D12),
    secondaryContainer = Color(0xFF9A3412),
    onSecondaryContainer = Color(0xFFFFEDD5),
    tertiary = Color(0xFF818CF8),
    background = Color(0xFF090D16),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xD01E293B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF334155),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0x448B5CF6)
)

private val CleanWhiteColorScheme = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEEF2FF),
    onPrimaryContainer = Color(0xFF312E81),
    secondary = Color(0xFFEA580C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEDD5),
    onSecondaryContainer = Color(0xFF9A3412),
    tertiary = Color(0xFF0284C7),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF334155),
    outline = Color(0xFFE2E8F0)
)

private val EmeraldExecutiveColorScheme = lightColorScheme(
    primary = Color(0xFF047857),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFFF97316),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEDD5),
    onSecondaryContainer = Color(0xFF9A3412),
    tertiary = Color(0xFF0284C7),
    background = Color(0xFFECFDF5),
    onBackground = Color(0xFF064E3B),
    surface = Color(0xEBFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFD1FAE5),
    onSurfaceVariant = Color(0xFF065F46),
    outline = Color(0xFFA7F3D0)
)

private val MidnightCarbonColorScheme = darkColorScheme(
    primary = Color(0xFFF59E0B),
    onPrimary = Color(0xFF1F1600),
    primaryContainer = Color(0xFF451A03),
    onPrimaryContainer = Color(0xFFFEF3C7),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF0A0A0F),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xDB18181B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF27272A),
    onSurfaceVariant = Color(0xFFD4D4D8),
    outline = Color(0x55F59E0B)
)

private fun applyCustomColorsToScheme(
    baseScheme: ColorScheme,
    isDark: Boolean,
    customPrimaryArgb: Long?,
    customAccentArgb: Long?
): ColorScheme {
    var result = baseScheme
    if (customPrimaryArgb != null) {
        val rawPrimary = Color(customPrimaryArgb)
        val primaryArgb = ThemeColorHelper.adjustForSurfaceContrast(customPrimaryArgb, isDark)
        val primary = Color(primaryArgb)
        val onPrimary = Color(ThemeColorHelper.readableOnColor(primaryArgb))
        val containerArgb = if (isDark) {
            ThemeColorHelper.blendArgb(0xFF0F172AL, customPrimaryArgb, 0.38f)
        } else {
            ThemeColorHelper.blendArgb(0xFFFFFFFFL, customPrimaryArgb, 0.14f)
        }
        val onContainerArgb = if (isDark) {
            ThemeColorHelper.blendArgb(0xFFFFFFFFL, customPrimaryArgb, 0.18f)
        } else {
            ThemeColorHelper.blendArgb(0xFF0F172AL, rawPrimary.toArgb().toLong() and 0xFFFFFFFFL, 0.45f)
        }
        result = result.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = Color(containerArgb),
            onPrimaryContainer = Color(onContainerArgb),
            outline = primary.copy(alpha = if (isDark) 0.42f else 0.30f)
        )
    }
    if (customAccentArgb != null) {
        val accentArgb = ThemeColorHelper.adjustForSurfaceContrast(customAccentArgb, isDark)
        val secondary = Color(accentArgb)
        val onSecondary = Color(ThemeColorHelper.readableOnColor(accentArgb))
        val secContainerArgb = if (isDark) {
            ThemeColorHelper.blendArgb(0xFF0F172AL, customAccentArgb, 0.36f)
        } else {
            ThemeColorHelper.blendArgb(0xFFFFFFFFL, customAccentArgb, 0.15f)
        }
        val onSecContainerArgb = if (isDark) {
            ThemeColorHelper.blendArgb(0xFFFFFFFFL, customAccentArgb, 0.18f)
        } else {
            ThemeColorHelper.blendArgb(0xFF0F172AL, customAccentArgb, 0.45f)
        }
        result = result.copy(
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = Color(secContainerArgb),
            onSecondaryContainer = Color(onSecContainerArgb)
        )
    }
    return result
}

@Composable
fun AkMotorsTheme(
    themeMode: AppThemeMode = AppThemeMode.LIGHT_GLASS,
    customConfig: ThemeCustomConfig = ThemeCustomConfig(themeMode = themeMode),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val effectiveMode = ThemeColorHelper.resolveEffectiveThemeMode(
        selectedMode = customConfig.themeMode,
        followSystemDarkMode = customConfig.followSystemDarkMode,
        systemInDarkTheme = systemDark
    )
    val isDark = effectiveMode == AppThemeMode.DARK_GLASS || effectiveMode == AppThemeMode.MIDNIGHT_CARBON

    val basePair = when (effectiveMode) {
        AppThemeMode.LIGHT_GLASS -> Pair(
            LightGlassColorScheme,
            GlassThemeProperties(
                cardBackground = Color(0xD8FFFFFF),
                cardBorder = Color(0x66DDD6FE),
                surfaceBlurAlpha = 0.85f,
                backgroundBrush = LightGlassBackgroundGradient,
                isGlass = true,
                subtleText = Color(0xFF6B7280),
                pillActiveBg = Color(0xFFEDE9FE),
                headerGradient = HeaderPurpleGradient,
                isDark = false,
                highlightCardBg = Color(0xFFF5F3FF),
                warningCardBg = Color(0xFFFEF3C7),
                dangerCardBg = Color(0xFFFEF2F2),
                successCardBg = Color(0xFFECFDF5)
            )
        )
        AppThemeMode.DARK_GLASS -> Pair(
            DarkGlassColorScheme,
            GlassThemeProperties(
                cardBackground = Color(0xC81E293B),
                cardBorder = Color(0x4D8B5CF6),
                surfaceBlurAlpha = 0.78f,
                backgroundBrush = DarkGlassBackgroundGradient,
                isGlass = true,
                subtleText = Color(0xFF94A3B8),
                pillActiveBg = Color(0xFF312E81),
                headerGradient = Brush.horizontalGradient(
                    listOf(Color(0xFF312E81), Color(0xFF4C1D95), Color(0xFF6D28D9))
                ),
                isDark = true,
                highlightCardBg = Color(0xFF1E1B4B),
                warningCardBg = Color(0xFF422006),
                dangerCardBg = Color(0xFF450A0A),
                successCardBg = Color(0xFF064E3B)
            )
        )
        AppThemeMode.CLEAN_WHITE -> Pair(
            CleanWhiteColorScheme,
            GlassThemeProperties(
                cardBackground = Color(0xFFFFFFFF),
                cardBorder = Color(0xFFE2E8F0),
                surfaceBlurAlpha = 1.0f,
                backgroundBrush = CleanWhiteBackgroundGradient,
                isGlass = false,
                subtleText = Color(0xFF64748B),
                pillActiveBg = Color(0xFFE0E7FF),
                headerGradient = Brush.horizontalGradient(
                    listOf(Color(0xFF312E81), Color(0xFF4338CA), Color(0xFF4F46E5))
                ),
                isDark = false,
                highlightCardBg = Color(0xFFEEF2FF),
                warningCardBg = Color(0xFFFEF3C7),
                dangerCardBg = Color(0xFFFEF2F2),
                successCardBg = Color(0xFFECFDF5)
            )
        )
        AppThemeMode.EMERALD_EXECUTIVE -> Pair(
            EmeraldExecutiveColorScheme,
            GlassThemeProperties(
                cardBackground = Color(0xEBFFFFFF),
                cardBorder = Color(0x886EE7B7),
                surfaceBlurAlpha = 0.90f,
                backgroundBrush = EmeraldExecutiveBackgroundGradient,
                isGlass = true,
                subtleText = Color(0xFF475569),
                pillActiveBg = Color(0xFFD1FAE5),
                headerGradient = Brush.horizontalGradient(
                    listOf(Color(0xFF064E3B), Color(0xFF047857), Color(0xFF059669))
                ),
                isDark = false,
                highlightCardBg = Color(0xFFECFDF5),
                warningCardBg = Color(0xFFFEF3C7),
                dangerCardBg = Color(0xFFFEF2F2),
                successCardBg = Color(0xFFD1FAE5)
            )
        )
        AppThemeMode.MIDNIGHT_CARBON -> Pair(
            MidnightCarbonColorScheme,
            GlassThemeProperties(
                cardBackground = Color(0xD918181B),
                cardBorder = Color(0x55F59E0B),
                surfaceBlurAlpha = 0.85f,
                backgroundBrush = MidnightCarbonBackgroundGradient,
                isGlass = true,
                subtleText = Color(0xFFA1A1AA),
                pillActiveBg = Color(0xFF451A03),
                headerGradient = Brush.horizontalGradient(
                    listOf(Color(0xFF27272A), Color(0xFF451A03), Color(0xFF92400E))
                ),
                isDark = true,
                highlightCardBg = Color(0xFF27221B),
                warningCardBg = Color(0xFF451A03),
                dangerCardBg = Color(0xFF450A0A),
                successCardBg = Color(0xFF064E3B)
            )
        )
    }

    val dynamicOrBaseScheme = if (customConfig.useSystemDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val sysScheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        basePair.first.copy(
            primary = sysScheme.primary,
            onPrimary = sysScheme.onPrimary,
            primaryContainer = sysScheme.primaryContainer,
            onPrimaryContainer = sysScheme.onPrimaryContainer,
            secondary = sysScheme.secondary,
            onSecondary = sysScheme.onSecondary,
            secondaryContainer = sysScheme.secondaryContainer,
            onSecondaryContainer = sysScheme.onSecondaryContainer,
            tertiary = sysScheme.tertiary,
            surfaceVariant = sysScheme.surfaceVariant,
            onSurfaceVariant = sysScheme.onSurfaceVariant,
            outline = sysScheme.outline
        )
    } else {
        basePair.first
    }

    val finalColorScheme = applyCustomColorsToScheme(
        baseScheme = dynamicOrBaseScheme,
        isDark = isDark,
        customPrimaryArgb = customConfig.customPrimaryArgb,
        customAccentArgb = customConfig.customAccentArgb
    )

    val hasColorOverride = customConfig.useSystemDynamicColor || customConfig.customPrimaryArgb != null || customConfig.customAccentArgb != null
    val finalGlass = if (hasColorOverride) {
        val primaryArgb = customConfig.customPrimaryArgb ?: (finalColorScheme.primary.toArgb().toLong() and 0xFFFFFFFFL)
        val darkBannerStart = Color(ThemeColorHelper.blendArgb(0xFF0F172AL, primaryArgb, if (isDark) 0.45f else 0.72f))
        val midBanner = Color(ThemeColorHelper.blendArgb(if (isDark) 0xFF1E293BL else 0xFF0F172AL, primaryArgb, if (isDark) 0.65f else 0.88f))
        val endBanner = Color(ThemeColorHelper.blendArgb(primaryArgb, 0xFFFFFFFFL, if (isDark) 0.08f else 0.12f))
        val bgBrush = if (isDark) {
            Brush.verticalGradient(
                listOf(
                    Color(ThemeColorHelper.blendArgb(0xFF090D16L, primaryArgb, 0.08f)),
                    Color(ThemeColorHelper.blendArgb(0xFF0F172AL, primaryArgb, 0.14f)),
                    Color(ThemeColorHelper.blendArgb(0xFF0A0F1DL, primaryArgb, 0.10f))
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(ThemeColorHelper.blendArgb(0xFFFFFFFFL, primaryArgb, 0.07f)),
                    Color(ThemeColorHelper.blendArgb(0xFFFFFFFFL, primaryArgb, 0.12f)),
                    Color(0xFFFDFDFF)
                )
            )
        }
        basePair.second.copy(
            cardBorder = finalColorScheme.primary.copy(alpha = if (isDark) 0.36f else 0.28f),
            pillActiveBg = finalColorScheme.primaryContainer,
            headerGradient = Brush.horizontalGradient(listOf(darkBannerStart, midBanner, endBanner)),
            backgroundBrush = bgBrush,
            highlightCardBg = if (isDark) {
                Color(ThemeColorHelper.blendArgb(0xFF0F172AL, primaryArgb, 0.25f))
            } else {
                Color(ThemeColorHelper.blendArgb(0xFFFFFFFFL, primaryArgb, 0.08f))
            }
        )
    } else {
        basePair.second
    }

    CompositionLocalProvider(LocalGlassTheme provides finalGlass) {
        MaterialTheme(
            colorScheme = finalColorScheme,
            typography = Typography,
            content = content
        )
    }
}

