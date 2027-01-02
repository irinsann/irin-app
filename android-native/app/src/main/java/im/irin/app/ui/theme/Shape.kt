package im.irin.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object ShapeTokens {
    const val TINY = 4
    const val SMALL = 8
    const val MEDIUM = 12
    const val LARGE = 16
    const val SHEET = 24
}

internal val compactShapes = Shapes(
    extraSmall = RoundedCornerShape(ShapeTokens.TINY.dp),
    small = RoundedCornerShape(ShapeTokens.SMALL.dp),
    medium = RoundedCornerShape(ShapeTokens.MEDIUM.dp),
    large = RoundedCornerShape(ShapeTokens.LARGE.dp),
    extraLarge = RoundedCornerShape(ShapeTokens.SHEET.dp),
)
