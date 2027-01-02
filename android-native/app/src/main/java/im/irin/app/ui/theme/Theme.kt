package im.irin.app.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext

object MotionTokens {
    const val backScale = 0.035f
    const val short1 = 50
    const val short3 = 150
    val easing = FastOutSlowInEasing
}

@Composable
fun RinvoTheme(
    dark: Boolean = isSystemInDarkTheme(),
    dynamic: Boolean = false,
    content: @Composable () -> Unit,
) {
    val paper = if (dark) darkPaper else lightPaper
    val context = LocalContext.current
    val scheme = if (dynamic) {
        paper.withInk(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context))
    } else paper.personal(context,dark)
    CompositionLocalProvider(LocalSpacing provides Spacing) {
        MaterialTheme(colorScheme = scheme, typography = if (context.getSharedPreferences("irin",0).getInt("font",0)==1) songType else compactType, shapes = compactShapes, content = content)
    }
}
