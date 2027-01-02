package im.irin.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.patrykandpatrick.vico.compose.cartesian.*
import com.patrykandpatrick.vico.compose.cartesian.layer.*
import com.patrykandpatrick.vico.core.cartesian.data.*
import com.patrykandpatrick.vico.core.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.fill
import im.irin.app.ui.theme.spacing
import org.json.JSONObject

private const val ISO_LENGTH = 10
private const val SHORT_DATE = 5
private const val DAYS_SHOWN = 7
private const val CENTS = 100.0
private const val MINUTE = 60.0

@Composable
internal fun ActivityChart(rows: List<JSONObject>, focus: Boolean) {
    val points = remember(rows,focus) {
        rows.filter { if(focus) it.optString("type") == "focus" else it.optString("tx_type") == "expense" }
            .groupBy { it.optString(if(focus) "local_date" else "occurred_at").take(ISO_LENGTH) }
            .filterKeys { it.length == ISO_LENGTH }.toSortedMap().entries.toList().takeLast(DAYS_SHOWN).map { day ->
                day.key.takeLast(SHORT_DATE) to day.value.sumOf {
                    if(focus) it.optLong("actual_seconds")/MINUTE else it.optLong("amount_cents")/CENTS
                }
            }
    }
    if(points.size < 2 || points.none { it.second > 0 }) return
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Entry(Ui.t(if(focus) "专注时长" else "支出")+" · "+Ui.t("已载入记录"),points.first().first+" – "+points.last().first) { open = !open }
    androidx.compose.animation.AnimatedVisibility(visible=open,
        enter=androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(im.irin.app.ui.theme.MotionTokens.short3)),
        exit=androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(im.irin.app.ui.theme.MotionTokens.short3))) {
        Column { ChartBody(points,focus) }
    }
}

@Composable
private fun ChartBody(points: List<Pair<String,Double>>,focus:Boolean) {
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(points) {
        producer.runTransaction { columnSeries { series(points.map { it.second }) } }
    }
    val space = MaterialTheme.spacing
    val bar = rememberLineComponent(fill = fill(MaterialTheme.colorScheme.primary), thickness = space.sm)
    CartesianChartHost(
        chart = rememberCartesianChart(rememberColumnCartesianLayer(
            columnProvider = ColumnCartesianLayer.ColumnProvider.series(bar))),
        modelProducer = producer, modifier = Modifier.fillMaxWidth().height(space.xxxxl),
        scrollState = rememberVicoScrollState(scrollEnabled = false))
    points.forEach { (day,v) ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(day,style=MaterialTheme.typography.labelMedium)
            Text(String.format("%.2f",v)+if(focus) " "+Ui.t("分钟") else " ¥",style=MaterialTheme.typography.labelMedium)
        }
    }
}
