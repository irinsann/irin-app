package im.irin.app.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext

object MotionTokens {
    const val short1 = 50
    const val short3 = 150
    val easing = LinearEasing
}

@Composable
fun RinvoTheme(
    dark: Boolean = isSystemInDarkTheme(),
    dynamic: Boolean = true,
    content: @Composable () -> Unit,
) {
    val paper = if (dark) darkPaper else lightPaper
    val context = LocalContext.current
    val scheme = if (dynamic) {
        paper.withInk(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context))
    } else paper
    CompositionLocalProvider(LocalSpacing provides Spacing) {
        MaterialTheme(colorScheme = scheme, typography = editorialType, shapes = editorialShapes, content = content)
    }
}
