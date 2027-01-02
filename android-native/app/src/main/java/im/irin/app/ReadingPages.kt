package im.irin.app

import im.irin.app.ui.theme.WALLPAPER_OPT_IN

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import android.app.AlarmManager
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.semantics.*
import im.irin.app.ui.theme.MotionTokens
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import im.irin.app.ui.theme.spacing
import org.json.JSONObject
import java.time.LocalDate

@Composable
internal fun Preferences(a: MainActivity) {
    val preferences = a.prefs()
    val cache = a.modules.originals
    var used by remember { mutableStateOf(Ui.t("正在计算…")) }
    LaunchedEffect(cache) {
        a.pageRead({ cache.used() }, { used = MainActivity.cacheSize(it) + " / " + MainActivity.cacheSize(cache.limit) })
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = MaterialTheme.spacing.md)) {
        Title(Ui.t("外观与操作"))
        Preference(a,Ui.t("显示模式"),"mode",arrayOf(Ui.t("跟随系统"),Ui.t("浅色"),Ui.t("深色")))
        Preference(a,Ui.t("语言"),"language",arrayOf(Ui.t("跟随系统"),"中文","English","日本語","한국어"))
        Preference(a,Ui.t("字体"),"font",arrayOf(Ui.t("系统默认"),Ui.t("宋体")))
        PalettePicker(a)
        val dynamic = preferences.getBoolean(WALLPAPER_OPT_IN,false)
        Entry(Ui.t("壁纸强调色"),if (dynamic) Ui.t("已开启") else Ui.t("关闭")) {
            preferences.edit().putBoolean(WALLPAPER_OPT_IN,!dynamic).putInt("palette",0).apply()
            a.recreate()
        }
        Preference(a,Ui.t("字号"),"scale",arrayOf(Ui.t("标准"),Ui.t("大"),Ui.t("特大")))
        Preference(a,Ui.t("切页振动"),"haptic",arrayOf(Ui.t("关闭"),Ui.t("轻"),Ui.t("中"),Ui.t("强")))
        Title(Ui.t("存储"))
        Entry(Ui.t("下载中心")) { DriveDownloads.panel(a) }
        Entry(Ui.t("图片缓存上限"),used) { a.cacheLimit() }
        Entry(Ui.t("清理缓存")) { a.clearLocalCache() }
        Title(Ui.t("通知与提醒"))
        Entry(Ui.t("通知权限")) {
            a.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,a.packageName))
        }
        Entry(Ui.t("准时提醒"),if (a.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) Ui.t("已开启") else Ui.t("前往授权")) {
            a.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:"+a.packageName)))
        }
        Title(Ui.t("账户与版本"))
        Entry(Ui.t("检查更新"),"Rinvo "+BuildConfig.VERSION_NAME+" · "+BuildConfig.CORE) { a.updates.check() }
        Entry(Ui.t("退出登录"),a.api.ORIGIN) { a.confirm(Ui.t("退出当前账号？")) { a.api.logout(); a.loginPage() } }
    }
}

@Composable
private fun Preference(a: MainActivity, title: String, key: String, labels: Array<String>) {
    var index by remember { mutableIntStateOf(UiState.index(NavigationSettings.get(a,key),labels.size)) }
    Entry(title,labels[index]) {
        a.sheet(title,labels) { value ->
            NavigationSettings.set(a,key,value) {
                if (!a.isDestroyed && !a.isFinishing) {
                    index = value
                    if (key == "haptic") a.pulse() else a.recreate()
                }
            }
        }
    }
}

private const val OFFLINE_LABEL_SIZE = 14
internal class Reader(private val a: MainActivity) {
    var response by mutableStateOf<JSONObject?>(null)
    var rows by mutableStateOf(listOf<JSONObject>())
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var next by mutableIntStateOf(-1)
    fun fetch(path: String, key: String, offset: Int = 0, onPage: (JSONObject) -> Unit = {}) {
        if (loading) return
        loading = true
        a.shell.loading(true)
        failed = false
        val owner = a.api
        val epoch = a.epoch
        val session = owner.token
        val generation = owner.generation
        a.runTask({
            if (offset == 0 && owner.cached(path) == null) OfflineStore.load(owner,path)?.let { cached ->
                a.handler.post {
                    if (loading && a.epoch == epoch && owner.token === session && owner.loggedIn() && generation == owner.generation) {
                        val data = Api.array(cached,key)
                        rows = List(data.length()) { data.optJSONObject(it) }.filterNotNull()
                        response = cached
                        next = -1
                    }
                }
            }
            owner.get(path)
        }, { response ->
            val data = Api.array(response,key)
            val added = List(data.length()) { data.getJSONObject(it) }
            rows = if (offset == 0 || (offset==1 && path.startsWith("/pics/"))) added else rows + added
            this.response = response
            next = response.optInt("next_offset",response.optInt("next",-1)).takeIf { it > offset && added.isNotEmpty() } ?: -1
            onPage(response)
            loading = false
            a.shell.loading(false)
        }, { loading = false; failed = true; a.shell.loading(false) },a.epoch)
    }
}

private enum class ReadState { Initial, Refresh, Retry, Empty, Ready }

@Composable
internal fun Reader.Feedback(retry: () -> Unit) {
    val state=when {
        failed -> ReadState.Retry
        response==null && rows.isEmpty() -> ReadState.Initial
        loading -> ReadState.Refresh
        rows.isEmpty() -> ReadState.Empty
        else -> ReadState.Ready
    }
    val space=MaterialTheme.spacing
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().animateContentSize(tween(MotionTokens.short3,easing=MotionTokens.easing))) {
        when (state) {
            ReadState.Initial -> {
                val label=Ui.t("正在加载…")
                Column(Modifier.fillMaxWidth().padding(vertical=space.xs).semantics {
                    contentDescription=label
                    progressBarRangeInfo=ProgressBarRangeInfo.Indeterminate
                },verticalArrangement=Arrangement.spacedBy(space.xs)) {
                    Box(Modifier.width(space.xxxxl).height(space.sm).background(colors.surfaceContainerHighest,MaterialTheme.shapes.small))
                    Box(Modifier.fillMaxWidth().height(space.xs).background(colors.surfaceContainerHigh,MaterialTheme.shapes.small))
                }
            }
            ReadState.Refresh -> LinearProgressIndicator(Modifier.fillMaxWidth())
            ReadState.Retry -> Entry(Ui.t("读取失败，点此重试"),onClick = retry)
            ReadState.Empty -> Text(Ui.t("暂无记录"),Modifier.padding(vertical=space.md),color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
            ReadState.Ready -> Unit
        }
    }
}

// Repeated page boundaries and imported records can share an ID.
internal fun <T> LazyListScope.recordItems(rows:List<T>, id:(T)->String, content:@Composable (T)->Unit) {
    val counts=mutableMapOf<String,Int>()
    val keys=rows.map {
        val key=id(it)
        val index=counts.getOrDefault(key,0)
        counts[key]=index+1
        "$key:$index"
    }
    items(rows.size,key={keys[it]}) { index ->
        Column(Modifier.animateItem(fadeInSpec=tween(MotionTokens.short3),
            placementSpec=tween(MotionTokens.short3,easing=MotionTokens.easing),fadeOutSpec=tween(MotionTokens.short3))) {
            content(rows[index])
        }
    }
}

@Composable
internal fun Today(a: MainActivity) {
    val reader = remember { Reader(a) }
    fun load() = reader.fetch("/countdown/events","events")
    LaunchedEffect(reader,LocalRefresh.current) { load() }
    var day by remember { mutableStateOf(a.selectedDay) }
    fun select(date: LocalDate) { day = date; a.selectedDay = date }
    val planner = remember { Planner(a) }
    val events = reader.rows.mapNotNull { item ->
        val date = runCatching { LocalDate.parse(item.optString("target_date")) }.getOrNull() ?: return@mapNotNull null
        val recurring = item.optString("repeat") == "yearly"
        val target = if (recurring) date.withYear(day.year) else date
        (if (recurring && target < day) target.plusYears(1) else target) to item
    }.filter { it.first >= day }.sortedBy { it.first }
    val gap = MaterialTheme.spacing
    LazyColumn(contentPadding = pageInsets(top=gap.sm, extra=gap.sm)) {
        item {
            Dashboard(a)
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text(Ui.t("当日安排"),Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                EdgeAction(Ui.t("添加安排"),end=true) { planner.choose(day) }
            }
            Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(onClick={select(day.minusDays(1))}) { AppIcon(Icons.Outlined.ChevronLeft,Ui.t("前一天")) }
                    TextButton(modifier=Modifier.weight(1f),onClick = {
                        android.app.DatePickerDialog(a,{ _,year,month,date -> select(LocalDate.of(year,month+1,date)) },
                            day.year,day.monthValue-1,day.dayOfMonth).show()
                    }) { Text(Ui.date(day.toString())) }
                    IconButton(onClick={select(day.plusDays(1))}) { AppIcon(Icons.Outlined.ChevronRight,Ui.t("后一天")) }
                }
            }
            if (day.toString()!=DiaryTime.today()) TextButton(onClick = { select(LocalDate.now(DiaryTime.ZONE)) }) { Text(Ui.t("回到今天")) }
            Spacer(Modifier.height(gap.xs))
            a.modules.restoreTimer()
            if (a.modules.timer.optString("id").isNotEmpty()) {
                Entry(if (a.modules.timer.optBoolean("paused")) Ui.t("计时已暂停") else Ui.t("正在计时"),Ui.t("查看番茄钟")) { a.navigate("pomodoro") }
            }
            reader.Feedback { load() }
            if (reader.rows.isNotEmpty() && events.none { it.first == day }) Text(Ui.t("当天没有安排"))
        }
        items(events.filter { it.first == day }) { (_,item) ->
            Entry(item.optString("title"),item.optString("note")) { planner.edit(item,item,false) }
        }
        item { Recent(a) }
        if (events.any { it.first > day }) item { Title(Ui.t("接下来")) }
        items(events.filter { it.first > day }) { (date,item) ->
            Entry(item.optString("title"),Ui.date(date.toString())) { planner.edit(item,item,false) }
        }
    }
}

@Composable
internal fun Dates(a: MainActivity) {
    val m = a.modules
    val reader = remember { Reader(a) }
    fun load() = reader.fetch("/countdown/events","events")
    LaunchedEffect(reader,LocalRefresh.current) { load() }
    var mode by remember { mutableIntStateOf(m.mode) }
    val events = reader.rows.map { it to m.days(it.optString("target_date"),it.optString("repeat")=="yearly") }
        .filter { mode == 0 || (it.second >= 0) == (mode == 1) }
        .sortedByDescending { it.first.optInt("pinned") }
    LazyColumn(state = a.shell.list(a.current),contentPadding = pageInsets()) {
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                EdgeAction(m.eventModes[mode],Modifier.weight(1f)) { a.sheet(Ui.t("显示事件"),m.eventModes) { if(mode!=it)a.pulse(); mode = it; m.mode = it } }
                EdgeAction(Ui.t("添加倒数日"),end=true) { m.eventEdit(null) }
            }
            reader.Feedback { load() }
            if (events.isEmpty() && reader.rows.isNotEmpty()) Text(Ui.t("当前筛选没有结果"))
        }
        recordItems(events,{ it.first.optString("id") }) { (event,days) ->
            val title = (if (event.optInt("pinned")==1) Ui.t("置顶")+" · " else "") + event.optString("title")
            val repeat = if (event.optString("repeat")=="yearly") " · "+Ui.t("每年") else ""
            val label = when { days == 0L -> Ui.t("今天"); days > 0 -> Ui.days(days); else -> Ui.t("已过")+" "+(-days)+" "+Ui.t("天") }
            Entry(title,label+" · "+event.optString("target_date")+repeat+" "+event.optString("note")) { m.eventDetail(event) }
        }
    }
}

@Composable
internal fun Notes(a: MainActivity) {
    val m = a.modules
    val reader = remember { Reader(a) }
    fun load(offset: Int) = reader.fetch("/notes/notes?limit=60&offset="+offset+
        m.params(m.noteFilter,"tag")+(if (m.notesTrash) "&trashed=1" else "")+
        (if (m.notesQ.isEmpty()) "" else "&q="+Api.path(m.notesQ)),"notes",offset)
    LaunchedEffect(reader,LocalRefresh.current) { load(0) }
    LazyColumn(state = a.shell.list(a.current),contentPadding = pageInsets()) {
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                EdgeAction(Ui.t("新建")) { m.noteEdit(null) }
                TextButton(onClick = { m.search(Ui.t("搜索笔记"),m.notesQ) { m.notesQ = it; m.refresh() } }) { Text(Ui.t("搜索")) }
                EdgeAction(Ui.t("更多"),end=true) { a.sheet(Ui.t("笔记"),arrayOf(Ui.t("标签筛选"),if (m.notesTrash) Ui.t("返回笔记") else Ui.t("回收站"),Ui.t("导出"))) {
                    when (it) {
                        0 -> m.fields(Ui.t("笔记"),m.noteFilter,arrayOf(Ui.t("标签")))
                        1 -> { m.notesTrash = !m.notesTrash; m.refresh() }
                        else -> m.export("notes")
                    }
                } }
            }
            if (m.notesTrash) Title(Ui.t("回收站"))
            val filters = listOf(m.notesQ,m.noteFilter.first()).filter(String::isNotEmpty)
            if (filters.isNotEmpty()) Entry(filters.joinToString(),Ui.t("清除筛选")) { m.notesQ = ""; m.noteFilter[0] = ""; m.refresh() }
        }
        recordItems(reader.rows,{ it.optString("id") }) { note ->
            val title = (if (note.optInt("is_pinned")==1) Ui.t("置顶")+" · " else "") + m.first(note,"display_title","title")
            Entry(title.ifBlank { Ui.t("未命名") },m.date(note,"updated_at")+" "+m.brief(m.first(note,"excerpt","preview","content"))+" "+m.join(Api.array(note,"tags"))) {
                val path = "/notes/notes/"+m.id(note)
                a.pageRead({
                    try { a.api.get(path) to false }
                    catch(e:java.io.IOException) {
                        if (e is Api.Failure) throw e
                        (OfflineStore.load(a.api,path) ?: throw e) to true
                    }
                }, { (data,offline) ->
                    val saved=Api.item(data,"note")
                    if (!offline) m.noteDetail(saved) else {
                        a.page(m.first(saved,"display_title","title"))
                        val card=a.card(a.body)
                        a.line(card,Ui.t("离线副本")+" · "+m.date(saved,"updated_at"),OFFLINE_LABEL_SIZE,false)
                        ReplyMarkdown(a,true).show(card,m.s(saved,"content"))
                    }
                })
            }
        }
        item {
            reader.Feedback { load(reader.next.coerceAtLeast(0)) }
            if (!reader.loading && !reader.failed && reader.next>0) Entry(Ui.t("加载更多")) { load(reader.next) }
        }
    }
}

@Composable
private fun PalettePicker(a: MainActivity) {
    val prefs = a.prefs()
    val options = arrayOf(Ui.t("图标原色"),Ui.t("马卡龙"),Ui.t("莫兰迪"),Ui.t("自定义"))
    var editing by remember { mutableStateOf(false) }
    var hex by remember { mutableStateOf(String.format(java.util.Locale.ROOT,"#%06X",
        prefs.getInt("seed",a.accent) and android.graphics.Color.WHITE.ushr(java.lang.Byte.SIZE))) }
    fun applyColor(index: Int, seed: Int? = null) {
        val change = prefs.edit().putInt("palette",index).putBoolean(WALLPAPER_OPT_IN,false)
        if (seed != null) change.putInt("seed",seed)
        change.apply()
        a.recreate()
    }
    val index = UiState.index(prefs.getInt("palette",0),options.size)
    Entry(Ui.t("配色"),if(prefs.getBoolean(WALLPAPER_OPT_IN,false)) Ui.t("壁纸强调色") else options[index]) {
        a.sheet(Ui.t("配色"),options) { if(it==options.lastIndex) editing=true else applyColor(it) }
    }
    if(editing) {
        val valid = hex.matches(Regex("#[0-9a-fA-F]{6}"))
        AlertDialog(onDismissRequest={editing=false},shape=MaterialTheme.shapes.extraLarge,
            title={Text(Ui.t("自定义配色"))},
            text={
                OutlinedTextField(hex,{hex=it.trim()},singleLine=true,label={Text("#RRGGBB")},
                    shape=MaterialTheme.shapes.medium,isError=!valid,
                    leadingIcon={ if(valid) Surface(Modifier.size(MaterialTheme.spacing.icon),
                        shape=MaterialTheme.shapes.small,
                        color=androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(hex))) {} })
            },
            confirmButton={TextButton(enabled=valid,onClick={applyColor(options.lastIndex,android.graphics.Color.parseColor(hex))}) {Text(Ui.t("应用"))} },
            dismissButton={TextButton(onClick={editing=false}) {Text(Ui.t("取消"))} })
    }
}
