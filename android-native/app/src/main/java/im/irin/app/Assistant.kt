@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package im.irin.app

import im.irin.app.ui.theme.blush
import im.irin.app.ui.theme.glassEdge
import im.irin.app.ui.theme.panelGlass
import android.widget.EditText
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import im.irin.app.ui.theme.spacing
import org.json.JSONArray
import org.json.JSONObject

private const val MESSAGE_LIMIT = 8000
private const val BUBBLE_WIDTH = 0.84f
private const val INPUT_LINES = 5

internal class Conversation(private val host: MainActivity, val page: String) {
    val chat = page=="chat"
    val task = if(page=="language") "translate" else page
    private val api=host.api
    private val prefs=host.prefs()
    private val epoch=host.epoch
    private var key:String?=null
    private var serial=0
    var turns by mutableStateOf(listOf<JSONObject>())
    var stars by mutableStateOf(listOf<JSONObject>())
    var models by mutableStateOf(listOf<JSONObject>())
    var model by mutableStateOf<JSONObject?>(null)
    var submitted by mutableStateOf("")
    var pending by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var error by mutableStateOf("")
    var source by mutableStateOf(if(chat) "" else prefs.getString(page+"From","简体中文").orEmpty())
    var target by mutableStateOf(if(chat) "" else prefs.getString(page+"To","英语").orEmpty())
    private fun JSONArray.objects() = List(length()) { optJSONObject(it) }.filterNotNull()

    fun load() {
        loading=true
        host.runTask({
            InventoryStore(host,api).use { scope ->
                val name=(if(chat)"chat:" else "phrases:")+scope.owner
                name to api.vault.get(name)
            }
        }, { saved ->
            key=saved.first
            val history=saved.second?.optJSONArray("items")?.objects().orEmpty()
            if(chat) turns=history.filter { it.optString("text").isNotEmpty() && it.optString("input").isNotEmpty() }
                .takeLast(ChatHistory.LIMIT)
            else stars=history
            fetchModels()
        },{ fetchModels() },epoch)
    }

    private fun fetchModels() {
        host.runTask({ api.get("/assistant") }, {
            models=Api.array(it,"models").objects()
            model=models.firstOrNull { row -> row.optString("id")==prefs.getString("model"+chat,"") } ?: models.firstOrNull()
            loading=false
        },{ loading=false },epoch)
    }

    fun direction(from:String,to:String) {
        source=from;target=to
        prefs.edit().putString(page+"From",from).putString(page+"To",to).apply()
    }

    fun clear(input:EditText) {
        host.confirm(Ui.t("清空当前对话和输入？")) {
            serial++; pending=false; turns=emptyList();input.setText("");error=""
            key?.let { api.vault.delete(it) }
        }
    }

    // Invalidate only this request's callbacks. The draft stays editable.
    fun stop() {
        if (!pending) return
        serial++
        pending=false
        error=""
    }

    fun request(input: EditText) {
        val message=input.text.toString().trim()
        val chosen=model?.optString("id") ?: return
        if(pending)return
        if(message.isEmpty() || message.length>MESSAGE_LIMIT) { error=Ui.t("请输入 1–8000 字");return }
        error="";submitted=message;pending=true
        val ticket=++serial
        val from=source
        val to=target
        prefs.edit().putString("model"+chat,chosen).apply()
        val payload=Api.obj("task",task,"model",chosen,"source",from,"target",to,
            "messages",ChatHistory.messages(if(chat) turns else emptyList(),message))
        host.runTask({ api.post("/assistant",payload) },{ response ->
            if(ticket==serial) {
                pending=false
                response.put("input",message).put("target",to).put("source",from).put("task",task)
                turns=(turns+response).takeLast(ChatHistory.LIMIT)
                if(chat) {
                    if(message==input.text.toString().trim()) input.setText("")
                    save(turns)
                }
            }
        },{ if(ticket==serial){pending=false;error=Ui.t("请求未完成，原文已保留")} },epoch)
    }

    private fun save(items:List<JSONObject>):Boolean {
        val name=key ?: run { host.toast(Ui.t("本机存储不可用"));return false }
        return try {
            api.vault.put(name,Api.obj("items",JSONArray(items)));true
        } catch (_:Exception) { host.toast(Ui.t("未能保存到本机"));false }
    }
    fun star(turn:JSONObject,remove:Boolean) {
        val fields=listOf("input","source","target","task")
        val kept=stars.filterNot { other -> fields.all { other.optString(it)==turn.optString(it) } }
        val update=if(remove) kept else kept+turn
        if(save(update)){stars=update;host.toast(if(remove)Ui.t("已移除") else Ui.t("已收藏到本机"))}
    }
}

@Composable
internal fun Assistant(a:MainActivity,page:String) {
    val vm=remember(page) { Conversation(a,page) }
    val space=MaterialTheme.spacing
    val bodySize=MaterialTheme.typography.bodyLarge.fontSize
    val inputSize=with(androidx.compose.ui.platform.LocalDensity.current) { bodySize.toPx() }
    val input=remember(page) {
        EditText(a).apply {
            hint=when(page) { "chat" -> Ui.t("输入问题"); "lookup" -> Ui.t("输入单词或短语");else -> Ui.t("输入原文") }
            typeface=a.song;contentDescription=hint;minLines=1;maxLines=INPUT_LINES
            setTextColor(a.ink);setHintTextColor(a.muted);setSelectAllOnFocus(false)
            background=null
            setPadding(0,0,0,0)
            gravity=android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            minimumHeight=a.dp(ViewTokens.TOUCH.toFloat())
        }
    }
    SideEffect {
        if(input.textSize != inputSize) input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,inputSize)
    }
    val colors=MaterialTheme.colorScheme
    val state=rememberLazyListState()
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.load() }
    LaunchedEffect(vm.turns,saved,vm.pending) {
        if(vm.chat && (vm.turns.isNotEmpty() || vm.pending))
            state.scrollToItem(if(vm.pending) vm.turns.size else vm.turns.lastIndex)
        else state.scrollToItem(0)
    }
    BackHandler(saved) { saved=false }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=space.sm).padding(bottom=LocalDockSpace.current)) {
    val compactInput=WindowInsets.isImeVisible && maxHeight < space.dial
    SideEffect { input.maxLines=if(compactInput) 1 else INPUT_LINES }
    Column(Modifier.fillMaxSize()) {
        if(saved) EdgeAction(Ui.t("返回原文")) { saved=false }
        if(!vm.chat && !saved && !compactInput) {
            Spacer(Modifier.height(space.sm))
            Surface(Modifier.fillMaxWidth().testTag("languagePair"),shape=MaterialTheme.shapes.large,
                color=colors.surfaceContainer,contentColor=colors.onSurface) {
                Row(Modifier.height(IntrinsicSize.Min).padding(horizontal=space.xs),verticalAlignment=Alignment.CenterVertically) {
                    LanguageChoice(Ui.t("原文"),vm.source,!vm.pending,Modifier.weight(1f).fillMaxHeight().testTag("sourceChoice")) {
                        LanguagePicker.open(a,true){vm.direction(it,vm.target)}
                    }
                    IconButton(onClick={vm.direction(vm.target,vm.source)},
                        enabled=!vm.pending && vm.source!=LanguagePicker.AUTO) {
                        AppIcon(Icons.Outlined.SwapHoriz,Ui.t("交换语言"))
                    }
                    LanguageChoice(if(page=="lookup")Ui.t("释义") else Ui.t("译文"),vm.target,!vm.pending,Modifier.weight(1f).fillMaxHeight().testTag("targetChoice")) {
                        LanguagePicker.open(a,false){vm.direction(vm.source,it)}
                    }
                }
            }
        }
        val rows=when {saved -> vm.stars.asReversed();vm.chat -> vm.turns;else -> vm.turns.takeLast(1)}
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=state,
            contentPadding=PaddingValues(vertical=space.xs),verticalArrangement=Arrangement.spacedBy(space.sm)) {
            items(rows,key={ System.identityHashCode(it) }) { row ->
                Question(row.optString("input"))
                Text(row.optString("model")+(if(vm.chat)"" else " · "+row.optString("source")+" → "+row.optString("target")),
                    Modifier.padding(top=space.sm,bottom=space.xs),style=MaterialTheme.typography.labelSmall,
                    color=colors.onSurfaceVariant)
                AndroidView(factory={ a.col().also { ReplyMarkdown(a).show(it,row.optString("text")) } },
                    modifier=Modifier.fillMaxWidth())
                if(row.optBoolean("truncated")) Text(Ui.t("已达到单次输出上限"),style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={a.copy(row.optString("text"))}) { AppIcon(Icons.Outlined.ContentCopy,Ui.t("复制")) }
                    if(!saved) IconButton(onClick={Intelligence.usage(a,vm.turns,row)}) {
                        AppIcon(Icons.Outlined.BarChart,Ui.t("用量"))
                    }
                    if(!vm.chat) TextButton(onClick={ vm.star(row,saved) }) { Text(if(saved)Ui.t("移除") else Ui.t("收藏")) }
                }
            }
            if(vm.pending && !saved) item {
                Question(vm.submitted)
                Text(Ui.t("正在生成…"),Modifier.padding(vertical=space.sm).semantics { liveRegion=LiveRegionMode.Polite },
                    color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if(rows.isEmpty() && !vm.pending && (saved || vm.chat)) item {
                Text(if(saved)Ui.t("还没有收藏") else Ui.t("最近 12 轮对话加密保存在本机"),
                    Modifier.padding(vertical=space.xs),style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
            }
        }
        if(vm.error.isNotBlank()) Text(vm.error,Modifier.semantics { liveRegion=LiveRegionMode.Polite },
            maxLines=2,overflow=TextOverflow.Ellipsis,color=colors.error,style=MaterialTheme.typography.bodySmall)
        if(!saved) {
            if(!compactInput) {
            val retry=!vm.loading && vm.models.isEmpty()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(
                enabled=!vm.pending && !vm.loading,role=Role.Button,onClickLabel=if(retry)Ui.t("重新加载模型") else Ui.t("选择模型")) {
                if(retry) vm.load() else a.sheet(Ui.t("选择模型"),vm.models.map { it.optString("name") }.toTypedArray()) {
                    vm.model=vm.models[it]
                }
            }.heightIn(min=space.touch),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(space.xs)) {
                AppIcon(Icons.Outlined.AutoAwesome,Ui.t("模型"),Modifier.size(space.icon),tint=colors.primary)
                Text(vm.model?.optString("name") ?: if(vm.loading)Ui.t("加载中…") else Ui.t("加载失败，点此重试"),
                    Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,
                    color=if(retry)colors.error else colors.onSurface,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(!vm.loading) AppIcon(if(retry)Icons.Outlined.Refresh else Icons.Outlined.ExpandMore,null,
                    tint=colors.onSurfaceVariant)
            }
            IconButton(onClick={ if(vm.chat) vm.clear(input) else saved=true }) {
                AppIcon(if(vm.chat) Icons.Outlined.Edit else Icons.Outlined.BookmarkBorder,
                    if(vm.chat) Ui.t("新对话") else Ui.t("收藏夹"),tint=colors.primary)
            }
            }
            }
            Composer(a,vm,input)
        }
        }
    }
}

@Composable
private fun LanguageChoice(label:String,value:String,enabled:Boolean,modifier:Modifier,select:()->Unit) {
    val s=MaterialTheme.spacing
    Column(modifier.clip(MaterialTheme.shapes.medium).clickable(enabled=enabled,role=Role.Button,onClick=select)
        .heightIn(min=s.touch).padding(horizontal=s.xs,vertical=s.xs+s.xs/2),
        verticalArrangement=Arrangement.spacedBy(s.xs/2)) {
        Text(label,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(Ui.t(value),Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,
                style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onSurface)
            AppIcon(Icons.Outlined.ExpandMore,null,Modifier.size(s.sm),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Question(message:String) {
    val s=MaterialTheme.spacing
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterEnd) {
        Surface(modifier=Modifier.widthIn(max=maxWidth*BUBBLE_WIDTH),
            shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.blush,
            contentColor=MaterialTheme.colorScheme.onSurface) {
            SelectionContainer {
                Text(message,Modifier.padding(horizontal=s.sm,vertical=s.xs+s.xs/2),
                    style=MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun Composer(a:MainActivity,vm:Conversation,input:EditText) {
    val s=MaterialTheme.spacing
    var menu by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth().padding(vertical=s.xs).testTag("assistantComposer"),
        shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.panelGlass,
        contentColor=MaterialTheme.colorScheme.onSurface,border=MaterialTheme.colorScheme.glassEdge) {
        Row(Modifier.padding(s.xs),verticalAlignment=Alignment.Bottom) {
            Box {
                IconButton(enabled=!vm.pending,onClick={menu=true}) { AppIcon(Icons.Outlined.Add,Ui.t("附加功能")) }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    DropdownMenuItem(text={Text(Ui.t("语音输入"))},leadingIcon={AppIcon(Icons.Outlined.Mic,null)},
                        onClick={menu=false;a.dictate(input)})
                    DropdownMenuItem(text={Text(Ui.t("粘贴文本"))},leadingIcon={AppIcon(Icons.Outlined.ContentPaste,null)},
                        onClick={
                            menu=false
                            input.requestFocus()
                            if(!input.onTextContextMenuItem(android.R.id.pasteAsPlainText)) a.toast(Ui.t("没有可粘贴的文本"))
                        })
                }
            }
            AndroidView(factory={input},
                modifier=Modifier.weight(1f).padding(horizontal=s.xs))
            FilledIconButton(enabled=vm.pending || vm.model!=null,
                onClick={ if(vm.pending) vm.stop() else vm.request(input) }) {
                if(vm.pending) AppIcon(Icons.Outlined.Stop,Ui.t("停止"))
                else AppIcon(Icons.Outlined.ArrowUpward,when(vm.page){"chat"->Ui.t("发送");"lookup"->Ui.t("查词");else->Ui.t("翻译")})
            }
        }
    }
}
