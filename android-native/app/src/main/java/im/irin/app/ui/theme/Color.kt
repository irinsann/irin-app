package im.irin.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal val lightPaper = lightColorScheme(
    primary = Color(0xFF9C5052),
    onPrimary = Color(0xFFFFF5E4),
    primaryContainer = Color(0xFFECC2BF),
    onPrimaryContainer = Color(0xFF450A0A),
    secondary = Color(0xFF493D3C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E8E3),
    onSecondaryContainer = Color(0xFF211A1A),
    tertiary = Color(0xFF645453),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFF5E4),
    onTertiaryContainer = Color(0xFF302727),
    error = Color(0xFF991B1B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF450A0A),
    surface = Color(0xFFFFFCF8),
    onSurface = Color(0xFF211A1A),
    surfaceVariant = Color(0xFFEFE3E0),
    onSurfaceVariant = Color(0xFF493D3C),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFEFE3E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF9F7),
    surfaceContainer = Color(0xFFF9EFEA),
    surfaceContainerHigh = Color(0xFFF6EBE8),
    surfaceContainerHighest = Color(0xFFEFE3E0),
    outline = Color(0xFF645453),
    outlineVariant = Color(0xFF71717A),
    inverseSurface = Color(0xFF302727),
    inverseOnSurface = Color(0xFFFFF9F7),
    inversePrimary = Color(0xFFECC2BF),
    scrim = Color(0xFF000000),
    background = Color(0xFFFFFCF8),
    onBackground = Color(0xFF211A1A),
    surfaceTint = Color(0xFF9C5052),
    primaryFixed = Color(0xFFFEE2E2),
    onPrimaryFixed = Color(0xFF211A1A),
    primaryFixedDim = Color(0xFFECC2BF),
    onPrimaryFixedVariant = Color(0xFF493D3C),
    secondaryFixed = Color(0xFFEFE3E0),
    onSecondaryFixed = Color(0xFF211A1A),
    secondaryFixedDim = Color(0xFFDFCFCC),
    onSecondaryFixedVariant = Color(0xFF493D3C),
    tertiaryFixed = Color(0xFFEFE3E0),
    onTertiaryFixed = Color(0xFF211A1A),
    tertiaryFixedDim = Color(0xFFDFCFCC),
    onTertiaryFixedVariant = Color(0xFF493D3C),
)

internal val darkPaper = darkColorScheme(
    primary = Color(0xFFECC2BF),
    onPrimary = Color(0xFF450A0A),
    primaryContainer = Color(0xFF753C3E),
    onPrimaryContainer = Color(0xFFFEE2E2),
    secondary = Color(0xFFDFCFCC),
    onSecondary = Color(0xFF211A1A),
    secondaryContainer = Color(0xFF493D3C),
    onSecondaryContainer = Color(0xFFFFF9F7),
    tertiary = Color(0xFFEFE3E0),
    onTertiary = Color(0xFF302727),
    tertiaryContainer = Color(0xFF302727),
    onTertiaryContainer = Color(0xFFF4F1EC),
    error = Color(0xFFFECACA),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF753C3E),
    onErrorContainer = Color(0xFFFEF2F2),
    surface = Color(0xFF191415),
    onSurface = Color(0xFFFFF9F7),
    surfaceVariant = Color(0xFF302727),
    onSurfaceVariant = Color(0xFFDFCFCC),
    surfaceBright = Color(0xFF493D3C),
    surfaceDim = Color(0xFF171615),
    surfaceContainerLowest = Color(0xFF171615),
    surfaceContainerLow = Color(0xFF211A1A),
    surfaceContainer = Color(0xFF2C2223),
    surfaceContainerHigh = Color(0xFF302727),
    surfaceContainerHighest = Color(0xFF392B2D),
    outline = Color(0xFFA1A1AA),
    outlineVariant = Color(0xFFA1A1AA),
    inverseSurface = Color(0xFFF4F1EC),
    inverseOnSurface = Color(0xFF211A1A),
    inversePrimary = Color(0xFF991B1B),
    scrim = Color(0xFF000000),
    background = Color(0xFF171615),
    onBackground = Color(0xFFFFF9F7),
    surfaceTint = Color(0xFFECC2BF),
    primaryFixed = Color(0xFFFEE2E2),
    onPrimaryFixed = Color(0xFF211A1A),
    primaryFixedDim = Color(0xFFECC2BF),
    onPrimaryFixedVariant = Color(0xFF493D3C),
    secondaryFixed = Color(0xFFEFE3E0),
    onSecondaryFixed = Color(0xFF211A1A),
    secondaryFixedDim = Color(0xFFDFCFCC),
    onSecondaryFixedVariant = Color(0xFF493D3C),
    tertiaryFixed = Color(0xFFEFE3E0),
    onTertiaryFixed = Color(0xFF211A1A),
    tertiaryFixedDim = Color(0xFFDFCFCC),
    onTertiaryFixedVariant = Color(0xFF493D3C),
)

private fun Color.contrast(other: Color): Float {
    val a = luminance() + 0.05f
    val b = other.luminance() + 0.05f
    return maxOf(a, b) / minOf(a, b)
}

internal fun ColorScheme.withInk(system: ColorScheme): ColorScheme {
    val papers = listOf(surface, surfaceDim, surfaceBright, surfaceContainerLowest, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest)
    if (papers.any { it.contrast(system.primary) < 4.5f } ||
        system.primary.contrast(system.onPrimary) < 4.5f ||
        system.primaryContainer.contrast(system.onPrimaryContainer) < 4.5f
    ) return this
    return copy(
        primary = system.primary, onPrimary = system.onPrimary,
        primaryContainer = system.primaryContainer, onPrimaryContainer = system.onPrimaryContainer,
        surfaceTint = system.primary,
    )
}

// The new palette starts with the launcher colors, even on older wallpaper-themed installs.
internal const val WALLPAPER_OPT_IN = "rinvoWallpaperAccent"

private const val DOCK_OPACITY = 0.92f
private const val SHEET_OPACITY = 0.97f
private const val EDGE_OPACITY = 0.24f
private const val TINT_OPACITY = 0.38f
private const val PANEL_OPACITY = 0.76f

internal val ColorScheme.dockGlass get() = surfaceContainerLow.copy(alpha = DOCK_OPACITY)
internal val ColorScheme.sheetGlass get() = surface.copy(alpha = SHEET_OPACITY)
internal val ColorScheme.panelGlass get() = surfaceContainerHigh.copy(alpha = PANEL_OPACITY)
internal val ColorScheme.blush get() = primaryContainer.copy(alpha = TINT_OPACITY)
internal val ColorScheme.glassEdge get() = BorderStroke(Spacing.hairline,primary.copy(alpha = EDGE_OPACITY))

internal fun ColorScheme.personal(context: android.content.Context, dark: Boolean): ColorScheme {
    val prefs = context.getSharedPreferences("irin",0)
    val seed = when (prefs.getInt("palette",0)) {
        1 -> Color(0xFFA48BEF)
        2 -> Color(0xFF77928B)
        3 -> Color(prefs.getInt("seed",android.graphics.Color.GRAY))
        else -> return this
    }
    val ink = if (dark) Color.White else Color.Black
    val paper = if (dark) Color.Black else Color.White
    fun tint(amount: Float) = androidx.compose.ui.graphics.lerp(paper,seed,amount)
    val highest = tint(if (dark) 0.25f else 0.13f)
    var accent = seed
    while (accent.contrast(highest) < 4.5f || accent.contrast(paper) < 4.5f) {
        accent = androidx.compose.ui.graphics.lerp(accent,ink,0.08f)
    }
    val base = tint(if (dark) 0.10f else 0.025f)
    val strong = tint(if (dark) 0.38f else 0.24f)
    return copy(primary=accent,onPrimary=paper,surfaceTint=accent,primaryContainer=strong,
        onPrimaryContainer=ink,surface=base,background=base,surfaceDim=highest,
        surfaceBright=if(dark) highest else paper,surfaceVariant=highest,
        surfaceContainerLowest=if(dark) tint(0.06f) else paper,
        surfaceContainerLow=tint(if(dark) 0.13f else 0.04f),
        surfaceContainer=tint(if(dark) 0.16f else 0.07f),
        surfaceContainerHigh=tint(if(dark) 0.21f else 0.10f),
        surfaceContainerHighest=highest,secondaryContainer=highest,onSecondaryContainer=ink)
}
