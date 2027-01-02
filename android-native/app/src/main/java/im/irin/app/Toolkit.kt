package im.irin.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import im.irin.app.ui.theme.spacing
import im.irin.app.ui.theme.panelGlass
import kotlin.math.*

internal val navIcons = listOf(Icons.Outlined.Home, Icons.Outlined.Book, Icons.Outlined.Folder,
    Icons.Outlined.Widgets)

@Composable
internal fun SwitchStrip(options:List<String>, active:Int, select:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    val host=LocalActivity.current as? MainActivity
    Row(Modifier.fillMaxWidth().selectableGroup().clip(MaterialTheme.shapes.large)
        .background(c.panelGlass).padding(MaterialTheme.spacing.xs)) {
        options.forEachIndexed { index,name ->
            val selected=index==active
            val fill by animateColorAsState(if(selected)c.primary else Color.Transparent,label=Ui.t("选项"))
            Box(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).background(fill)
                .selectable(selected,role=Role.Tab) {
                    if(!selected) { host?.pulse();select(index) }
                }.heightIn(min=MaterialTheme.spacing.touch),contentAlignment=Alignment.Center) {
                Text(name,maxLines=2,overflow=TextOverflow.Ellipsis,color=if(selected)c.onPrimary else c.onSurfaceVariant,modifier=Modifier.padding(MaterialTheme.spacing.xs),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private data class Shortcut(val label:String,val icon:ImageVector,val action:()->Unit)
private const val PRESS_SCALE=0.94f

@Composable
private fun ShortcutTile(item:Shortcut,modifier:Modifier,compact:Boolean) {
    val c=MaterialTheme.colorScheme
    val s=MaterialTheme.spacing
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) PRESS_SCALE else 1f,label="快捷操作")
    val touch=modifier.graphicsLayer { scaleX=scale;scaleY=scale }.clip(MaterialTheme.shapes.medium)
        .clickable(interactionSource=source,indication=LocalIndication.current,role=Role.Button,onClick=item.action)
    if(compact) Column(touch.heightIn(min=s.touch).padding(vertical=s.xs),
        horizontalAlignment=Alignment.CenterHorizontally) {
        AppIcon(item.icon,null,tint=c.primary)
        Text(item.label,Modifier.padding(top=s.xs),maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelSmall,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    } else Row(touch.background(c.panelGlass).heightIn(min=s.touch).padding(horizontal=s.sm),
        horizontalArrangement=Arrangement.spacedBy(s.xs),verticalAlignment=Alignment.CenterVertically) {
        AppIcon(item.icon,null,tint=c.primary)
        Text(item.label,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun Dashboard(a:MainActivity) {
    val s=MaterialTheme.spacing
    val c=MaterialTheme.colorScheme
    val m=a.modules
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(c.primary)
        .padding(horizontal=s.icon,vertical=s.sm)) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel=Ui.t("智能记录")) { QuickEntry(a).open("") }
            .padding(vertical=s.xs)) {
            Text(Ui.date(DiaryTime.today()),color=c.onPrimary,style=MaterialTheme.typography.labelMedium)
            Text(Ui.t("记录这一刻…"),Modifier.padding(top=s.xs),color=c.onPrimary,style=MaterialTheme.typography.headlineLarge)
        }
        Row(Modifier.padding(top=s.xs),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={QuickEntry(a).withImage()}) { AppIcon(Icons.Outlined.Image,Ui.t("添加图片"),tint=c.onPrimary) }
            IconButton(onClick={QuickEntry(a).open("")}) { AppIcon(Icons.Outlined.Edit,Ui.t("文字输入"),tint=c.onPrimary) }
            Spacer(Modifier.weight(1f))
            Button(onClick={QuickEntry(a).withVoice()},contentPadding=PaddingValues(horizontal=s.sm,vertical=s.xs),colors=ButtonDefaults.buttonColors(
                containerColor=c.onPrimary,contentColor=c.primary)) {
                AppIcon(Icons.Outlined.Mic,null)
                Text(Ui.t("语音"),Modifier.padding(start=s.xs))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top=s.sm)) {
        listOf(Shortcut(Ui.t("写日迹"),Icons.Outlined.CalendarToday){m.diaryEdit(null)},
            Shortcut(Ui.t("记一笔"),Icons.Outlined.Receipt){m.txEdit(null,null)},
            Shortcut(Ui.t("新建笔记"),Icons.Outlined.Description){m.noteEdit(null)},
            Shortcut(Ui.t("上传"),Icons.Outlined.CloudUpload){a.pick("*/*",true){a.stage(it,null)}})
            .forEach { ShortcutTile(it,Modifier.weight(1f),true) }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=s.xs),
        horizontalArrangement=Arrangement.spacedBy(s.xs)) {
    listOf(Shortcut(Ui.t("番茄钟"),Icons.Outlined.Timer){a.navigate("pomodoro")},
        Shortcut(Ui.t("云盘"),Icons.Outlined.Cloud){a.navigate("drive")},
        Shortcut(Ui.t("翻译"),Icons.Outlined.Translate){a.navigate("language")},
        Shortcut(Ui.t("倒数日"),Icons.Outlined.Event){a.navigate("countdown")}).forEach {
            ShortcutTile(it,Modifier,false)
        }
    }
}

private data class Latest(val stamp:String,val label:String,val icon:ImageVector,val action:()->Unit)
private const val MAX_RECENT=3

@Composable
internal fun Recent(a:MainActivity) {
    val m=a.modules
    val diary=remember { Reader(a) }
    val notes=remember { Reader(a) }
    val ledger=remember { Reader(a) }
    fun read() {
        diary.fetch("/diary/entries?limit=5&offset=0","entries")
        notes.fetch("/notes/notes?limit=5&offset=0","notes")
        ledger.fetch("/ledger/transactions?month="+MainActivity.today().take(YEAR_MONTH)+"&limit=5","transactions")
    }
    LaunchedEffect(diary,LocalRefresh.current) { read() }
    val rows=diary.rows.map { j -> Latest(m.first(j,"created_at","entry_date"),
        m.first(j,"title","content","excerpt").ifBlank{Ui.t("日迹")},Icons.Outlined.Book){m.diaryDetail(j)} } +
        notes.rows.map { j -> Latest(m.first(j,"updated_at","created_at"),
            m.first(j,"display_title","title").ifBlank{Ui.t("记事")},Icons.Outlined.Description){
            a.pageRead({a.api.get("/notes/notes/"+m.id(j))},{m.noteDetail(Api.item(it,"note"))}) } } +
        ledger.rows.map { j -> Latest(m.first(j,"created_at","occurred_at"),
            m.first(j,"title","category_name")+"  "+m.cash(j,"amount_cents"),Icons.Outlined.Receipt){m.txDetail(j)} }
    Title(Ui.t("最近记录"))
    rows.sortedByDescending { it.stamp }.take(MAX_RECENT).forEach { entry ->
        Row(Modifier.fillMaxWidth().heightIn(min=MaterialTheme.spacing.touch).clickable(onClick=entry.action),
            horizontalArrangement=Arrangement.spacedBy(MaterialTheme.spacing.xs),verticalAlignment=Alignment.CenterVertically) {
            AppIcon(entry.icon,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(entry.label,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            AppIcon(Icons.Outlined.ChevronRight,null)
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.surfaceContainerHighest)
    }
    val sources=listOf(diary,notes,ledger)
    when {
        sources.any { it.loading || (it.response==null && !it.failed) } -> LinearProgressIndicator(Modifier.fillMaxWidth())
        sources.any { it.failed } -> TextButton(onClick=::read){Text(Ui.t("部分记录读取失败，重试"))}
        rows.isEmpty() -> Text(Ui.t("暂无记录"),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
private const val YEAR_MONTH=7

private const val STEPS=360
private const val WAVES=12
private const val WAVE_DEPTH=0.016f
private const val TRACK_WIDTH=0.038f

@Composable
internal fun Dial(progress:Float,clock:String,mode:String) {
    val c=MaterialTheme.colorScheme
    val fraction by animateFloatAsState(progress.coerceIn(0f,1f),label="计时进度")
    Box(Modifier.padding(vertical=MaterialTheme.spacing.sm).size(MaterialTheme.spacing.dial),
        contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width=size.minDimension*TRACK_WIDTH
            val radius=size.minDimension/2-width
            drawCircle(c.secondaryContainer,radius,style=Stroke(width))
            if(fraction>0f) {
                val path=Path()
                for(i in 0..STEPS) {
                    val angle=i*2*PI/STEPS*fraction
                    val r=radius*(1+WAVE_DEPTH*sin(WAVES*angle))
                    val x=center.x+(r*sin(angle)).toFloat()
                    val y=center.y-(r*cos(angle)).toFloat()
                    if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
                }
                drawPath(path,c.primary,style=Stroke(width,cap=StrokeCap.Round))
            }
        }
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Text(clock,style=MaterialTheme.typography.displayLarge,maxLines=1,
                autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(maxFontSize=MaterialTheme.typography.displayLarge.fontSize))
            Text(mode,style=MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun AppIcon(image: ImageVector, description: String?, modifier: Modifier=Modifier, tint: Color=LocalContentColor.current) {
    Icon(image,description,modifier.size(MaterialTheme.spacing.icon),tint=tint)
}
