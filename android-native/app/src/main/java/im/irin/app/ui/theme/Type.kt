package im.irin.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import im.irin.app.R

private val headline = FontFamily.SansSerif
private val body = FontFamily.Default
val codeFamily = FontFamily(Font(R.font.jetbrains_mono))

private fun face(size: Int, line: Int, family: FontFamily, weight: FontWeight) =
    TextStyle(fontFeatureSettings = "tnum", fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

internal val compactType = typeScale(headline,body)
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val songType by lazy {
    val song = FontFamily(Font(R.font.song,weight=FontWeight.Normal,
        variationSettings=androidx.compose.ui.text.font.FontVariation.Settings(
            androidx.compose.ui.text.font.FontVariation.weight(FontWeight.Normal.weight))))
    typeScale(song,song)
}

private fun typeScale(headline: FontFamily, body: FontFamily) = Typography(
    displayLarge = face(56, 60, headline, FontWeight.Normal),
    displayMedium = face(40, 42, headline, FontWeight.Normal),
    displaySmall = face(28, 30, headline, FontWeight.Normal),
    headlineLarge = face(28, 36, headline, FontWeight.Bold),
    headlineMedium = face(21, 28, headline, FontWeight.Bold),
    headlineSmall = face(17, 24, headline, FontWeight.Bold),
    titleLarge = face(21, 28, body, FontWeight.Medium),
    titleMedium = face(17, 24, body, FontWeight.Medium),
    titleSmall = face(15, 20, body, FontWeight.Medium),
    bodyLarge = face(17, 26, body, FontWeight.Normal),
    bodyMedium = face(15, 24, body, FontWeight.Normal),
    bodySmall = face(13, 20, body, FontWeight.Normal),
    labelLarge = face(15, 20, body, FontWeight.Medium),
    labelMedium = face(15, 20, body, FontWeight.Medium),
    labelSmall = face(13, 20, body, FontWeight.Medium),
)

internal fun userScale(index: Int) = when (index) { 1 -> 1.09f; 2 -> 1.18f; else -> 1f }

