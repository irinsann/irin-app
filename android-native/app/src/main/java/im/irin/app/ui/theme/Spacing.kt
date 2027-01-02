package im.irin.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

object Spacing {
    val xs = 8.dp
    val sm = 16.dp
    val md = 16.dp
    val icon = 24.dp
    val dial = 288.dp
    val lg = 32.dp
    val xl = 48.dp
    val xxl = 64.dp
    val xxxl = 96.dp
    val xxxxl = 128.dp
    val gutter = sm
    val touch = xl
    val dockMaxWidth = 392.dp
    val dockGap = icon
    val dockInset = xs + xs / 2
    val dockItemGap = xs
    val hairline = androidx.compose.ui.unit.Dp.Hairline
    val none = 0.dp
    val elevation = none
}

internal val LocalSpacing = staticCompositionLocalOf { Spacing }
val MaterialTheme.spacing: Spacing
    @Composable @ReadOnlyComposable get() = LocalSpacing.current

internal val TabletWidth = 840.dp
internal val RailWidth = 96.dp
internal val IndexWidth = 224.dp
