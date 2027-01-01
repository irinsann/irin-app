package im.irin.app

import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import im.irin.app.ui.theme.spacing
import org.json.JSONArray
import org.json.JSONObject
import java.time.YearMonth
import java.util.Locale

internal typealias Action = Pair<String, () -> Unit>

@Composable
internal fun Commands(a: MainActivity, vararg actions: Action) {
    val main = actions.first()
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = main.second) { Text(main.first) }
        if (actions.size>1) TextButton(onClick = {
            val more = actions.drop(1)
            a.sheet("选择操作",more.map { it.first }.toTypedArray()) { more[it].second() }
        }) { Text("更多") }
    }
    HorizontalDivider()
}

@Composable
internal fun Ledger(a: MainActivity) {
    val m = a.modules
    val month = Api.path(m.ledgerMonth)
    val journal = remember { Reader(a) }
    val totals = remember { Reader(a) }
    val url = "/ledger/transactions?month=$month&limit=500"+
        (if (m.ledgerQ.isEmpty()) "" else "&q="+Api.path(m.ledgerQ))+
        m.params(m.ledgerFilter,"tx_type","account_id","prepaid_card_id","category_id")
    fun read() {
        journal.fetch(url,"transactions")
        totals.fetch("/ledger/bootstrap?month=$month","accounts", onPage = { m.ledgerData=it })
    }
    LaunchedEffect(url,LocalRefresh.current) { read() }
    LazyColumn(state = a.shell.list("ledger"+url),contentPadding = PaddingValues(horizontal = MaterialTheme.spacing.sm)) {
        item {
            Commands(a,"新增流水" to { m.txEdit(null,null) },
                "AI 记账" to { m.ledgerAi(false) }, "识图记账" to { m.ledgerAi(true) },
                "账户与储值卡" to { m.ledgerAccounts() }, "筛选流水" to { m.ledgerFilters() },
                "搜索" to { m.search("搜索流水",m.ledgerQ) { m.ledgerQ=it;m.refresh() } },
                "记账工具" to { m.ledgerTools() })
            Entry(m.ledgerMonth+" · 月度收支","切换月份") {
                m.search("选择月份 YYYY-MM",m.ledgerMonth) {
                    if (runCatching { YearMonth.parse(it) }.isSuccess) {m.ledgerMonth=it;m.refresh()}
                    else a.toast("请输入有效的年月")
                }
            }
            if (totals.failed) Entry("重试读取月度数据") { read() }
            totals.response?.optJSONObject("summary")?.let { s ->
                Title("支出 "+m.cash(s,"expense_cents"))
                Text("收入 "+m.cash(s,"income_cents")+"    结余 "+m.money(s.optLong("income_cents")-s.optLong("expense_cents")))
                Text("待还分期 "+m.cash(s,"pending_installment_cents")+" · 总欠款 "+m.cash(s,"total_debt_cents")+" · 储值 "+m.cash(s,"total_prepaid_balance_cents"),
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (m.ledgerQ.isNotEmpty() || m.ledgerFilter.any { it.isNotBlank() })
                Entry("清除搜索和筛选",m.ledgerQ) { m.ledgerQ="";m.ledgerFilter.fill("");m.refresh() }
            Title("流水")
            journal.Feedback { read() }
        }
        items(journal.rows) { tx ->
            val kind = when (tx.optString("tx_type")) {
                "income" -> "收入"
                "transfer" -> "转账"
                "prepaid_topup" -> "充值"
                "prepaid_spend" -> "储值消费"
                "installment_payment" -> "分期还款"
                else -> "支出"
            }
            Entry(m.first(tx,"title","category_name")+"    "+kind+" "+m.cash(tx,"amount_cents"),
                listOf("occurred_at","occurred_time","account_name","prepaid_card_name","category_name","note")
                    .map { tx.optString(it,"") }.filter { it.isNotBlank() }.joinToString(" · ")) { m.txDetail(tx) }
        }
    }
}

@Composable
internal fun Members(a: MainActivity) {
    val m = a.modules
    val reader = remember { Reader(a) }
    fun load() = reader.fetch("/subscriptions/members","members")
    LaunchedEffect(reader,LocalRefresh.current) { load() }
    val rows = reader.rows.filter { (it.optString("name")+" "+it.optString("platform")).contains(m.memberQuery,true) }
    val sorted = when (m.memberSort) {
        0 -> rows.sortedBy { it.optInt("days_left",Int.MAX_VALUE) }
        1 -> rows.sortedWith(compareBy(java.text.Collator.getInstance(Locale.CHINA)) { it.optString("name") })
        else -> rows.sortedByDescending { m.cost(it) }
    }
    LazyColumn(state = a.shell.list("members"+m.memberQuery),contentPadding = PaddingValues(horizontal = MaterialTheme.spacing.sm)) {
        item {
            Commands(a,"新增会员" to { m.memberEdit(null) },
                "搜索会员" to { m.search("会员名称或平台",m.memberQuery) { m.memberQuery=it;m.refresh() } },
                "排序" to { a.sheet("排序",m.memberSortNames) { m.memberSort=it;m.refresh() } },
                "汇率" to { m.rate() }, "导出" to { m.export("subscriptions") })
            reader.response?.optJSONObject("summary")?.let { s ->
                val monthly = Api.item(s,"monthly")
                Title("月均 ¥"+monthly.optString("total_cny","—"))
                Text("日均 ¥"+Api.item(s,"daily").optString("total_cny","—")+" · 即将到期 "+
                    Api.array(s,"expiring_soon").length()+" · 已过期 "+Api.array(s,"expired").length())
                if (monthly.optDouble("usd_original",0.0)>0) Text("美元 $"+monthly.optString("usd_original")+" · "+
                    (if (monthly.isNull("rate")) "未折算" else "汇率 "+monthly.optString("rate")))
            }
            if (m.memberQuery.isNotBlank()) Entry(m.memberQuery,"清除搜索") { m.memberQuery="";m.refresh() }
            reader.Feedback { load() }
            if (reader.rows.isNotEmpty() && sorted.isEmpty()) Text("没有匹配的会员")
        }
        items(sorted) { member ->
            val expiry = m.s(member,"expiry_date")
            val days = member.optInt("days_left")
            val status = when { expiry.isBlank() -> "";days<0 -> "已过期";days==0 -> "今日到期";else -> "剩 $days 天" }
            val current = Api.item(member,"current")
            val price = if (current.length()==0) "" else listOf("currency","price","monthly_cost","daily_cost")
                .mapIndexed { i,k -> listOf("","","月均 ","日均 ")[i]+m.s(current,k) }.joinToString(" ")
            Entry(m.s(member,"name")+"   "+status,m.s(member,"platform")+" "+expiry+" "+price) { m.memberDetail(member) }
        }
    }
}

@Composable
internal fun FilesPage(a: MainActivity) {
    val m = a.modules
    val reader = remember { Reader(a) }
    val stats = remember { Reader(a) }
    val url = "/drive/list?sort="+listOf("name","date","size")[m.sort]+"&type="+
        listOf("","folder","image","video","audio","text","application")[m.fileType]+"&view="+Api.path(m.driveView)+
        (m.folder?.let { "&parent="+Api.path(it) } ?: "")+(if(m.driveQuery.isBlank()) "" else "&q="+Api.path(m.driveQuery))
    fun load(offset: Int) = reader.fetch(url+"&offset="+offset,"items",offset)
    LaunchedEffect(reader,LocalRefresh.current) { load(0);stats.fetch("/drive/stats","unused") }
    val views = linkedMapOf("files" to "全部文件","recent" to "最近文件","starred" to "收藏","trash" to "回收站")
    val commands = mutableListOf<Action>(
        "上传文件" to { a.pick("*/*",true) { a.stage(it,null) } },
        "新建文件夹" to { m.makeFolder() },
        "搜索" to { m.search("搜索云盘",m.driveQuery) { m.driveQuery=it;m.driveView=if(it.isEmpty()) "files" else "search";m.refresh() } },
        "排序" to { a.sheet("排序",m.sortNames) { m.sort=it;m.refresh() } },
        "文件类型" to { a.sheet("文件类型",m.fileNames) { m.fileType=it;m.refresh() } },
        "分享管理" to { m.shares() })
    views.forEach { (value,title) -> commands.add(title to {
        m.driveView=value;m.driveQuery="";m.folder=null;m.folderHistory.clear();m.refresh()
    }) }
    LazyColumn(state=a.shell.list(url),contentPadding = PaddingValues(horizontal = MaterialTheme.spacing.sm)) {
        item {
            Commands(a,*commands.toTypedArray())
            if (a.inbox.items().isNotEmpty()) Entry("继续上传") { a.sharePage() }
            stats.response?.let { data -> Entry(MainActivity.bytes(data.optLong("used"))+" / "+
                MainActivity.bytes(data.optLong("quota")),data.optString("files")+" 个文件 · 查看容量") { m.driveStats(data) } }
            if (stats.failed) Entry("重新读取容量") { stats.fetch("/drive/stats","unused") }
            val path = reader.response?.let { m.join(Api.array(it,"path")) }.orEmpty()
            if (m.folder!=null) Entry("上一级",path) { m.driveBack() }
            else Title(views[m.driveView] ?: m.driveQuery)
            reader.Feedback { load(reader.next.coerceAtLeast(0)) }
        }
        items(reader.rows) { node ->
            val directory = node.optString("kind")=="folder"
            val name = node.optString("name")
            val actions = listOf("查看详情","复制名称")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Entry((if(node.optBoolean("starred")) "收藏 · " else "")+name,
                        (if(directory) "文件夹" else MainActivity.bytes(node.optLong("size")))+" · "+
                            m.date(node,"updated_at")+" "+m.s(node,"note")+" "+m.join(Api.array(node,"tags"))) {
                        when {
                            m.driveView=="trash" -> m.driveDetail(node)
                            directory -> {
                                m.folderHistory.add(Modules.FolderState(m.folder,m.driveView,m.driveQuery,0))
                                m.folder=node.optString("id");m.driveView="files";m.driveQuery="";m.refresh()
                            }
                            FileKind.photo(node) -> m.openGroup(JSONArray(reader.rows),node,true)
                            else -> m.driveDetail(node)
                        }
                    }
                }
                TextButton(onClick = { a.sheet(name,actions.toTypedArray()) { if(it==0)m.driveDetail(node) else a.copy(name) } }) { Text("操作") }
            }
        }
        item { if (!reader.loading && reader.next>0) Entry("加载更多") { load(reader.next) } }
    }
}

@Composable
internal fun Hosting(a: MainActivity) {
    val m = a.modules
    val reader = remember { Reader(a) }
    val query = m.params(m.picFilter,"ext","tag")+(if(m.picsQ.isBlank()) "" else "&q="+Api.path(m.picsQ))
    fun load(page: Int) = reader.fetch("/pics/images?limit=36&page=$page$query","items",page,
        onPage = { data -> reader.next=if(data.optBoolean("hasMore")) page+1 else -1 })
    LaunchedEffect(reader,LocalRefresh.current) { load(1) }
    val visible = remember(reader.rows) {
        val paired = m.galleryLinks(JSONArray(reader.rows)).values.toSet()
        reader.rows.filterNot { it.optString("url") in paired }
    }
    SideEffect { m.gallery = JSONArray(visible) }
    LazyColumn(state=a.shell.list("pics"+query),contentPadding = PaddingValues(horizontal=MaterialTheme.spacing.sm)) {
        item {
            Commands(a,"上传图片或视频" to { a.pick("irin/media",true) { a.stage(it,null) } },
                "HTML 网站托管" to { SiteLibrary(a).open() }, "批量复制直链" to { m.copyImages(m.gallery) },
                "搜索" to { m.search("搜索托管",m.picsQ) { m.picsQ=it;m.refresh() } },
                "格式与标签" to { m.fields("筛选托管",m.picFilter,arrayOf("格式，如 jpg","标签")) })
            if(query.isNotBlank()) Entry("清除筛选",m.picsQ) { m.picsQ="";m.picFilter.fill("");m.refresh() }
        }
        items(visible.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth().padding(vertical=MaterialTheme.spacing.xs),
                horizontalArrangement=Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                pair.forEach { media ->
                    key(media.optString("url")) {
                        Column(Modifier.weight(1f).clickable { m.picDetail(media) }) {
                            val label = m.first(media,"original_name","key")
                            if (!m.video(media)) AndroidView(factory = {
                                ImageView(it).apply { scaleType=ImageView.ScaleType.CENTER_CROP
                                    m.thumbnail(media.optString("url"),this) }
                            }, modifier=Modifier.fillMaxWidth().aspectRatio(1f))
                            val kind = when { m.video(media) -> "视频 · ";media.has("live") -> "Live · ";else -> "" }
                            Text(kind+label,style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if(pair.size==1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            reader.Feedback { load(reader.next.coerceAtLeast(1)) }
            if (!reader.loading && reader.next>0) Entry("加载更多") { load(reader.next) }
        }
    }
}

@Composable
internal fun Journal(a: MainActivity) {
    val m=a.modules
    val entries=remember { Reader(a) }
    val stats=remember { Reader(a) }
    val filters=m.params(m.diaryFilters,"date","tag","location")+
        (if(m.diaryTrash) "&trash=1" else "")+(if(m.diaryQ.isEmpty()) "" else "&q="+Api.path(m.diaryQ))
    fun load(offset:Int) = entries.fetch("/diary/entries?limit=30&offset=$offset$filters","entries",offset)
    LaunchedEffect(entries,LocalRefresh.current) { load(0);stats.fetch("/diary/me","unused") }
    LazyColumn(state=a.shell.list("diary"+filters),contentPadding=PaddingValues(horizontal=MaterialTheme.spacing.sm)) {
        item {
            Commands(a,"写日迹" to { m.diaryEdit(null) },
                "AI 回忆" to { m.recall() }, "日历" to { m.calendar(YearMonth.now(DiaryTime.ZONE)) },
                "搜索" to { m.search("搜索日迹",m.diaryQ) { m.diaryQ=it;m.refresh() } },
                "标签与足迹" to { m.fields("日迹筛选",m.diaryFilters,arrayOf("日期 YYYY-MM-DD","标签","地点")) },
                "回顾与导出" to { m.reviewDiary() },
                (if(m.diaryTrash)"返回日迹" else "回收站") to { m.diaryTrash=!m.diaryTrash;m.refresh() })
            if(m.diaryTrash) Entry("回收站","返回日迹") { m.diaryTrash=false;m.refresh() }
            else stats.response?.optJSONObject("stats")?.let {
                Text("记录 "+it.optString("total_entries")+" 条 · "+it.optString("total_days")+" 天 · 连续 "+
                    it.optString("streak_days")+" 天",Modifier.padding(vertical=MaterialTheme.spacing.sm))
            }
            if(stats.failed) Entry("重新读取统计") { stats.fetch("/diary/me","unused") }
            if(m.diaryQ.isNotEmpty() || m.diaryFilters.any { it.isNotBlank() })
                Entry("清除搜索和筛选",(m.diaryFilters.toList()+m.diaryQ).filter { it.isNotEmpty() }.joinToString()) {
                    m.diaryQ="";m.diaryFilters.fill("");m.refresh()
                }
        }
        val rows=entries.rows.distinctBy { it.optString("id") }
        itemsIndexed(rows,key={ _,post -> post.optString("id") }) { index,post ->
            val day=post.optString("entry_date")
            if(index==0 || rows[index-1].optString("entry_date")!=day) Title(DiaryTime.heading(day))
            Column(Modifier.fillMaxWidth().clickable { m.diaryDetail(post) }) {
                Text(m.stamp(post),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                key(post) { AndroidView(factory = { m.a.col().apply { m.diaryPost(this,post,false) } }, modifier=Modifier.fillMaxWidth()) }
            }
            HorizontalDivider()
        }
        item {
            entries.Feedback { load(entries.next.coerceAtLeast(0)) }
            if(entries.next>0 && !entries.loading) Entry("更早的日迹") { load(entries.next) }
        }
    }
}

private const val SECONDS = 60
private const val SECOND_MS = 1000L

@Composable
internal fun Focus(a: MainActivity) {
    val m=a.modules
    val stats=remember { Reader(a) }
    val history=remember { Reader(a) }
    var cursor by remember { mutableStateOf("") }
    val filters=m.params(m.focusFilter,"from","to","tag")
    fun read(first:Boolean = false) = history.fetch("/pomodoro/sessions?limit=30"+filters+
        (if(first || cursor.isEmpty()) "" else "&cursor="+Api.path(cursor)),"sessions",if(first)0 else history.rows.size) {
        cursor=m.s(it,"cursor")
    }
    fun totals() = stats.fetch("/pomodoro/stats/summary?today="+MainActivity.today(),"unused")
    LaunchedEffect(history,LocalRefresh.current) { read(true);totals();m.tick() }
    LazyColumn(state=a.shell.list("focus"+filters),contentPadding=PaddingValues(horizontal=MaterialTheme.spacing.md)) {
        item {
            var seconds by remember { mutableLongStateOf(m.remaining()) }
            var paused by remember { mutableStateOf(m.timer.optBoolean("paused")) }
            LaunchedEffect(m) {
                while(true) { seconds=m.remaining();kotlinx.coroutines.delay(SECOND_MS) }
            }
            val ready=m.timer.optString("id").isBlank()
            val mode=when {ready -> "准备专注";paused -> "已暂停";m.timer.optString("type")=="focus" -> "专注中";else -> "休息中"}
            Title(mode)
            Text(String.format(Locale.US,"%02d:%02d",seconds/SECONDS,seconds%SECONDS),
                style=MaterialTheme.typography.displayLarge,color=MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Button(onClick={
                    if(ready) m.startTimerForm("focus")
                    else {m.pauseOrResume();paused=m.timer.optBoolean("paused")}
                },shape=MaterialTheme.shapes.small) { Text(if(ready) "开始专注" else if(paused) "继续" else "暂停") }
                TextButton(onClick={
                    if(ready) a.sheet("休息类型",arrayOf("短休息","长休息")) { m.startTimerForm(if(it==0)"short_break" else "long_break") }
                    else a.confirm("结束本次计时？") { m.endTimer(false) }
                }) { Text(if(ready)"休息" else "结束") }
            }
            stats.response?.optJSONObject("summary")?.let {
                Entry("今日 "+it.optInt("today_count")+" / "+it.optInt("daily_goal_count")+" 次 · "+it.optLong("today_seconds")/SECONDS+" 分钟",
                    "连续 "+it.optInt("streak")+" 天 · 查看统计") {
                    a.alert("专注统计","本周 "+it.optLong("week_seconds")/SECONDS+" 分钟\n本月 "+it.optLong("month_seconds")/SECONDS+
                        " 分钟\n累计 "+it.optLong("all_seconds")/SECONDS+" 分钟 · "+it.optInt("all_count")+" 次")
                }
            }
            if(stats.failed) Entry("重试统计") { totals() }
            Commands(a,"计时设置" to { m.pomSettings() },
                "筛选记录" to { m.fields("专注记录",m.focusFilter,arrayOf("开始日期 YYYY-MM-DD","结束日期 YYYY-MM-DD","标签")) },
                "导出记录" to { m.export("pomodoro") })
            if(filters.isNotBlank()) Entry("清除筛选") { m.focusFilter.fill("");m.refresh() }
            Title("专注记录")
        }
        items(history.rows) { session ->
            val type=when(session.optString("type")) { "focus" -> "专注";"short_break" -> "短休";else -> "长休" }
            Entry(type+" · "+session.optInt("actual_seconds")/SECONDS+" 分钟 "+m.s(session,"tag"),
                m.s(session,"local_date")+" "+m.s(session,"note")) { m.sessionDetail(session) }
        }
        item {
            history.Feedback { read() }
            if(!history.loading && cursor.isNotEmpty()) Entry("更早记录") { read() }
        }
    }
}
