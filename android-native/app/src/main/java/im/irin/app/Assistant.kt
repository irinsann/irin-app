package im.irin.app

import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.viewinterop.AndroidView
import im.irin.app.ui.theme.spacing
import org.json.JSONArray
import org.json.JSONObject

private const val MESSAGE_LIMIT = 8000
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
        host.confirm("清空当前对话和输入？") {
            serial++; pending=false; turns=emptyList();input.setText("");error=""
            key?.let { api.vault.delete(it) }
        }
    }

    fun request(input: EditText) {
        val message=input.text.toString().trim()
        val chosen=model?.optString("id") ?: return
        if(pending)return
        if(message.isEmpty() || message.length>MESSAGE_LIMIT) { error="请输入 1–8000 字";return }
        error="";pending=true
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
        },{ if(ticket==serial){pending=false;error="请求未完成，原文已保留"} },epoch)
    }

    private fun save(items:List<JSONObject>):Boolean {
        val name=key ?: run { host.toast("本机存储不可用");return false }
        return try {
            api.vault.put(name,Api.obj("items",JSONArray(items)));true
        } catch (_:Exception) { host.toast("未能保存到本机");false }
    }
    fun star(turn:JSONObject,remove:Boolean) {
        val fields=listOf("input","source","target","task")
        val kept=stars.filterNot { other -> fields.all { other.optString(it)==turn.optString(it) } }
        val update=if(remove) kept else kept+turn
        if(save(update)){stars=update;host.toast(if(remove)"已移除" else "已收藏到本机")}
    }
}

@Composable
internal fun Assistant(a:MainActivity,page:String) {
    val vm=remember(page) { Conversation(a,page) }
    val space=MaterialTheme.spacing
    val input=remember(page) {
        EditText(a).apply {
            hint=when(page) { "chat" -> "输入问题"; "lookup" -> "输入单词或短语";else -> "输入原文" }
            contentDescription=hint;minLines=1;maxLines=INPUT_LINES
            setTextColor(a.ink);setHintTextColor(a.muted);setSelectAllOnFocus(false)
            minimumHeight=a.dp(ViewTokens.TOUCH.toFloat())
        }
    }
    val focus=LocalFocusManager.current
    val state=rememberLazyListState()
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.load() }
    LaunchedEffect(vm.turns,saved) { state.scrollToItem(0) }
    BackHandler(saved) { saved=false }
    Column(Modifier.fillMaxSize().padding(horizontal=space.sm)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(enabled=!vm.pending && vm.models.isNotEmpty(),onClick={
                a.sheet("选择模型",vm.models.map { it.optString("name") }.toTypedArray()) { vm.model=vm.models[it] }
            },modifier=Modifier.weight(1f)) { Text(vm.model?.optString("name") ?: if(vm.loading)"加载模型…" else "无可用模型") }
            TextButton(onClick={ if(vm.chat) vm.clear(input) else saved=!saved }) {
                Text(if(vm.chat)"新对话" else if(saved)"返回原文" else "收藏夹")
            }
        }
        if(!vm.loading && vm.models.isEmpty()) Entry("重新加载模型") { vm.load() }
        if(!vm.chat && !saved) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick={LanguagePicker.open(a,true){vm.direction(it,vm.target)}},enabled=!vm.pending) { Text(vm.source) }
            TextButton(onClick={vm.direction(vm.target,vm.source)},enabled=!vm.pending && vm.source!=LanguagePicker.AUTO) { Text("交换") }
            TextButton(onClick={LanguagePicker.open(a,false){vm.direction(vm.source,it)}},enabled=!vm.pending) { Text(vm.target) }
        }
        val rows=when {saved -> vm.stars.asReversed();vm.chat -> vm.turns.asReversed();else -> vm.turns.takeLast(1)}
        LazyColumn(Modifier.weight(1f),state=state) {
            if(rows.isEmpty() && !vm.loading) item { Text(when {
                saved -> "还没有收藏";vm.chat -> "最近 12 轮对话加密保存在本机";else -> "输入原文后可收藏结果"
            },style=MaterialTheme.typography.bodyMedium) }
            items(rows,key={ System.identityHashCode(it) }) { row ->
                HorizontalDivider()
                SelectionContainer { Text(row.optString("input"),Modifier.padding(vertical=space.sm)) }
                Text(row.optString("model")+(if(vm.chat)"" else " · "+row.optString("source")+" → "+row.optString("target")),
                    color=MaterialTheme.colorScheme.primary)
                AndroidView(factory={ a.col().also { ReplyMarkdown(a).show(it,row.optString("text")) } },modifier=Modifier.fillMaxWidth())
                if(row.optBoolean("truncated")) Text("已达到单次输出上限")
                Row {
                    TextButton(onClick={a.copy(row.optString("text"))}) { Text("复制") }
                    if(!saved) TextButton(onClick={Intelligence.usage(a,vm.turns,row)}) { Text("用量") }
                    if(!vm.chat) TextButton(onClick={ vm.star(row,saved) }) { Text(if(saved)"移除" else "收藏") }
                }
            }
        }
        if(vm.pending) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(vm.error.isNotBlank()) Text(vm.error,color=MaterialTheme.colorScheme.error)
        if(!saved) {
            AndroidView(factory={input},modifier=Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={a.dictate(input)},enabled=!vm.pending) { Text("语音") }
                Button(onClick={ input.clearFocus();focus.clearFocus();vm.request(input) },
                    enabled=!vm.pending && vm.model!=null,shape=MaterialTheme.shapes.small) {
                    Text(when { vm.pending -> "处理中…";vm.chat -> "发送";page=="lookup" -> "查词";else -> "翻译" })
                }
            }
        }
    }
}
