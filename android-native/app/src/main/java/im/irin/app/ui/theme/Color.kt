package im.irin.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal val lightPaper = lightColorScheme(
    primary = Color(0xFFB91C1C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFEE2E2),
    onPrimaryContainer = Color(0xFF450A0A),
    secondary = Color(0xFF3F3F46),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4E4E7),
    onSecondaryContainer = Color(0xFF18181B),
    tertiary = Color(0xFF52525B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF4F4F5),
    onTertiaryContainer = Color(0xFF27272A),
    error = Color(0xFF991B1B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF450A0A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFE4E4E7),
    onSurfaceVariant = Color(0xFF3F3F46),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD4D4D8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF4F4F5),
    surfaceContainerHigh = Color(0xFFEDEDEF),
    surfaceContainerHighest = Color(0xFFE4E4E7),
    outline = Color(0xFF52525B),
    outlineVariant = Color(0xFF71717A),
    inverseSurface = Color(0xFF27272A),
    inverseOnSurface = Color(0xFFFAFAFA),
    inversePrimary = Color(0xFFFCA5A5),
    scrim = Color(0xFF000000),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF18181B),
    surfaceTint = Color(0xFFB91C1C),
    primaryFixed = Color(0xFFFEE2E2),
    onPrimaryFixed = Color(0xFF18181B),
    primaryFixedDim = Color(0xFFFCA5A5),
    onPrimaryFixedVariant = Color(0xFF3F3F46),
    secondaryFixed = Color(0xFFE4E4E7),
    onSecondaryFixed = Color(0xFF18181B),
    secondaryFixedDim = Color(0xFFD4D4D8),
    onSecondaryFixedVariant = Color(0xFF3F3F46),
    tertiaryFixed = Color(0xFFE4E4E7),
    onTertiaryFixed = Color(0xFF18181B),
    tertiaryFixedDim = Color(0xFFD4D4D8),
    onTertiaryFixedVariant = Color(0xFF3F3F46),
)

internal val darkPaper = darkColorScheme(
    primary = Color(0xFFFCA5A5),
    onPrimary = Color(0xFF450A0A),
    primaryContainer = Color(0xFF7F1D1D),
    onPrimaryContainer = Color(0xFFFEE2E2),
    secondary = Color(0xFFD4D4D8),
    onSecondary = Color(0xFF18181B),
    secondaryContainer = Color(0xFF3F3F46),
    onSecondaryContainer = Color(0xFFFAFAFA),
    tertiary = Color(0xFFE4E4E7),
    onTertiary = Color(0xFF27272A),
    tertiaryContainer = Color(0xFF27272A),
    onTertiaryContainer = Color(0xFFF4F4F5),
    error = Color(0xFFFECACA),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEF2F2),
    surface = Color(0xFF09090B),
    onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF27272A),
    onSurfaceVariant = Color(0xFFD4D4D8),
    surfaceBright = Color(0xFF3F3F46),
    surfaceDim = Color(0xFF09090B),
    surfaceContainerLowest = Color(0xFF09090B),
    surfaceContainerLow = Color(0xFF18181B),
    surfaceContainer = Color(0xFF202023),
    surfaceContainerHigh = Color(0xFF27272A),
    surfaceContainerHighest = Color(0xFF303035),
    outline = Color(0xFFA1A1AA),
    outlineVariant = Color(0xFFA1A1AA),
    inverseSurface = Color(0xFFF4F4F5),
    inverseOnSurface = Color(0xFF18181B),
    inversePrimary = Color(0xFF991B1B),
    scrim = Color(0xFF000000),
    background = Color(0xFF09090B),
    onBackground = Color(0xFFFAFAFA),
    surfaceTint = Color(0xFFFCA5A5),
    primaryFixed = Color(0xFFFEE2E2),
    onPrimaryFixed = Color(0xFF18181B),
    primaryFixedDim = Color(0xFFFCA5A5),
    onPrimaryFixedVariant = Color(0xFF3F3F46),
    secondaryFixed = Color(0xFFE4E4E7),
    onSecondaryFixed = Color(0xFF18181B),
    secondaryFixedDim = Color(0xFFD4D4D8),
    onSecondaryFixedVariant = Color(0xFF3F3F46),
    tertiaryFixed = Color(0xFFE4E4E7),
    onTertiaryFixed = Color(0xFF18181B),
    tertiaryFixedDim = Color(0xFFD4D4D8),
    onTertiaryFixedVariant = Color(0xFF3F3F46),
)

private fun Color.contrast(other: Color): Float {
    val a = luminance() + 0.05f
    val b = other.luminance() + 0.05f
    return maxOf(a, b) / minOf(a, b)
}

internal fun ColorScheme.withInk(system: ColorScheme): ColorScheme {
    val papers = listOf(surface, surfaceDim, surfaceBright, surfaceContainerHighest)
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
