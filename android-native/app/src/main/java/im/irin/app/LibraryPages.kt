@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package im.irin.app

import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.foundation.combinedClickable

import android.widget.ImageView
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.runtime.saveable.rememberSaveable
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

private const val SUMMARY_DIGITS = 8
internal typealias Action = Pair<String, () -> Unit>

@Composable
internal fun SummaryStrip(vararg values:Pair<String,String>) {
    val s=MaterialTheme.spacing
    val c=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(vertical=s.xs),shape=MaterialTheme.shapes.large,
        color=c.surfaceContainer,contentColor=c.onSurface) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(s.sm)) {
            val scale=androidx.compose.ui.platform.LocalDensity.current.fontScale
            val wideNumbers = values.any { it.second.length > SUMMARY_DIGITS }
            val cell = if(wideNumbers) s.xxxxl else s.xxxl
            if(maxWidth < (cell*values.size + s.xs*(values.size-1))*scale) {
                Column(verticalArrangement=Arrangement.spacedBy(s.xs)) {
                    values.forEach { (label,value) ->
                        Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){},
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(s.xs)) {
                            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                            Text(value,Modifier.weight(2f),textAlign=androidx.compose.ui.text.style.TextAlign.End,
                                style=MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            } else {
                Row(horizontalArrangement=Arrangement.spacedBy(s.xs)) {
                    values.forEach { (label,value) ->
                        Column(Modifier.weight(1f).semantics(mergeDescendants=true) {},
                            verticalArrangement=Arrangement.spacedBy(s.xs/2)) {
                            Text(value,style=MaterialTheme.typography.titleMedium)
                            Text(label,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Commands(a: MainActivity, vararg actions: Action) {
    val main = actions.first()
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        EdgeAction(main.first,Modifier.weight(1f),click=main.second)
        if (actions.size>1) EdgeAction(Ui.t("更多"),end=true) {
            val more = actions.drop(1)
            a.sheet(Ui.t("选择操作"),more.map { it.first }.toTypedArray()) { more[it].second() }
        }
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.surfaceContainerHighest)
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
    LazyColumn(state = a.shell.list("ledger"+url),contentPadding = pageInsets()) {
        item {
            Commands(a,Ui.t("新增流水") to { m.txEdit(null,null) },
                Ui.t("AI 记账") to { m.ledgerAi(false) }, Ui.t("识图记账") to { m.ledgerAi(true) },
                Ui.t("账户与储值卡") to { m.ledgerAccounts() }, Ui.t("筛选流水") to { m.ledgerFilters() },
                Ui.t("搜索") to { m.search(Ui.t("搜索流水"),m.ledgerQ) { m.ledgerQ=it;m.refresh() } },
                Ui.t("记账工具") to { m.ledgerTools() })
            Entry(m.ledgerMonth+" · "+Ui.t("月度收支"),Ui.t("切换月份")) {
                m.search(Ui.t("选择月份 YYYY-MM"),m.ledgerMonth) {
                    if (runCatching { YearMonth.parse(it) }.isSuccess) {m.ledgerMonth=it;m.refresh()}
                    else a.toast(Ui.t("请输入有效的年月"))
                }
            }
            if (totals.failed) Entry(Ui.t("重试读取月度数据")) { read() }
            totals.response?.optJSONObject("summary")?.let { s ->
                SummaryStrip(Ui.t("支出") to m.cash(s,"expense_cents"),Ui.t("收入") to m.cash(s,"income_cents"),
                    Ui.t("结余") to m.money(s.optLong("income_cents")-s.optLong("expense_cents")))
                SummaryStrip(Ui.t("待还分期") to m.cash(s,"pending_installment_cents"),
                    Ui.t("总欠款") to m.cash(s,"total_debt_cents"),Ui.t("储值") to m.cash(s,"total_prepaid_balance_cents"))
            }
            if (m.ledgerQ.isNotEmpty() || m.ledgerFilter.any { it.isNotBlank() })
                Entry(Ui.t("清除搜索和筛选"),m.ledgerQ) { m.ledgerQ="";m.ledgerFilter.fill("");m.refresh() }
            ActivityChart(journal.rows,false)
            Title(Ui.t("流水"))
            journal.Feedback { read() }
        }
        recordItems(journal.rows,{ it.optString("id") }) { tx ->
            val kind = when (tx.optString("tx_type")) {
                "income" -> Ui.t("收入")
                "transfer" -> Ui.t("转账")
                "prepaid_topup" -> Ui.t("充值")
                "prepaid_spend" -> Ui.t("储值消费")
                "installment_payment" -> Ui.t("分期还款")
                else -> Ui.t("支出")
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
    LazyColumn(state = a.shell.list("members"+m.memberQuery),contentPadding = pageInsets()) {
        item {
            Commands(a,Ui.t("新增会员") to { m.memberEdit(null) },
                Ui.t("搜索会员") to { m.search(Ui.t("会员名称或平台"),m.memberQuery) { m.memberQuery=it;m.refresh() } },
                Ui.t("排序") to { a.sheet(Ui.t("排序"),m.memberSortNames) { m.memberSort=it;m.refresh() } },
                Ui.t("汇率") to { m.rate() }, Ui.t("导出") to { m.export("subscriptions") })
            reader.response?.optJSONObject("summary")?.let { s ->
                val monthly = Api.item(s,"monthly")
                Title(Ui.t("月均")+" ¥"+monthly.optString("total_cny","—"))
                SummaryStrip(Ui.t("日均") to ("¥"+Api.item(s,"daily").optString("total_cny","—")),
                    Ui.t("即将到期") to Api.array(s,"expiring_soon").length().toString(),
                    Ui.t("已过期") to Api.array(s,"expired").length().toString())
                if (monthly.optDouble("usd_original",0.0)>0) Text(Ui.t("美元")+" $"+monthly.optString("usd_original")+" · "+
                    (if (monthly.isNull("rate")) Ui.t("未折算") else Ui.t("汇率")+" "+monthly.optString("rate")))
            }
            if (m.memberQuery.isNotBlank()) Entry(m.memberQuery,Ui.t("清除搜索")) { m.memberQuery="";m.refresh() }
            reader.Feedback { load() }
            if (reader.rows.isNotEmpty() && sorted.isEmpty()) Text(Ui.t("没有匹配的会员"))
        }
        recordItems(sorted,{ it.optString("id") }) { member ->
            val expiry = m.s(member,"expiry_date")
            val days = member.optInt("days_left")
            val status = when { expiry.isBlank() -> "";days<0 -> Ui.t("已过期");days==0 -> Ui.t("今日到期");else -> Ui.days(days.toLong()) }
            val current = Api.item(member,"current")
            val price = if (current.length()==0) "" else listOf("currency","price","monthly_cost","daily_cost")
                .mapIndexed { i,k -> listOf("","",Ui.t("月均")+" ",Ui.t("日均")+" ")[i]+m.s(current,k) }.joinToString(" ")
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
    val views = linkedMapOf("files" to Ui.t("全部文件"),"recent" to Ui.t("最近文件"),"starred" to Ui.t("收藏"),"trash" to Ui.t("回收站"))
    val commands = mutableListOf<Action>(
        Ui.t("上传文件") to { a.pick("*/*",true) { a.stage(it,null) } },
        Ui.t("下载中心") to { DriveDownloads.panel(a) },
        Ui.t("新建文件夹") to { m.makeFolder() },
        Ui.t("搜索") to { m.search(Ui.t("搜索云盘"),m.driveQuery) { m.driveQuery=it;m.driveView=if(it.isEmpty()) "files" else "search";m.refresh() } },
        Ui.t("排序") to { a.sheet(Ui.t("排序"),m.sortNames) { m.sort=it;m.refresh() } },
        Ui.t("文件类型") to { a.sheet(Ui.t("文件类型"),m.fileNames) { m.fileType=it;m.refresh() } },
        Ui.t("分享管理") to { m.shares() })
    views.forEach { (value,title) -> commands.add(title to {
        m.driveView=value;m.driveQuery="";m.folder=null;m.folderHistory.clear();m.refresh()
    }) }
    LazyColumn(state=a.shell.list(url),contentPadding = pageInsets()) {
        item {
            Commands(a,*commands.toTypedArray())
            if (a.inbox.items().isNotEmpty()) Entry(Ui.t("继续上传")) { a.sharePage() }
            stats.response?.let { data -> Entry(MainActivity.bytes(data.optLong("used"))+" / "+
                MainActivity.bytes(data.optLong("quota")),data.optString("files")+" "+Ui.t("个文件")+" · "+Ui.t("查看容量")) { m.driveStats(data) } }
            if (stats.failed) Entry(Ui.t("重新读取容量")) { stats.fetch("/drive/stats","unused") }
            val path = reader.response?.let { m.join(Api.array(it,"path")) }.orEmpty()
            if (m.folder!=null) Entry(Ui.t("上一级"),path) { m.driveBack() }
            else Title(views[m.driveView] ?: m.driveQuery)
            reader.Feedback { load(reader.next.coerceAtLeast(0)) }
        }
        recordItems(reader.rows,{ it.optString("id") }) { node ->
            val directory = node.optString("kind")=="folder"
            val name = node.optString("name")
            val actions = listOf(Ui.t("查看详情"),Ui.t("复制名称"))
            val space = MaterialTheme.spacing
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                .combinedClickable(
                    onLongClickLabel = Ui.t("更多"),
                    hapticFeedbackEnabled = false,
                    onLongClick = { a.feedback(android.view.HapticFeedbackConstants.LONG_PRESS); a.sheet(name,actions.toTypedArray()) { if(it==0)m.driveDetail(node) else a.copy(name) } },
                    onClick = {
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
                ).heightIn(min=space.xxl).padding(vertical=space.xs),
                horizontalArrangement=Arrangement.spacedBy(space.sm),
                verticalAlignment=Alignment.CenterVertically) {
                AppIcon(when {
                    directory -> Icons.Outlined.Folder
                    FileKind.photo(node) -> Icons.Outlined.Image
                    else -> Icons.AutoMirrored.Outlined.InsertDriveFile
                },null,tint=colors.primary)
                Column(Modifier.weight(1f)) {
                    Text((if(node.optBoolean("starred")) "★ " else "")+name,
                        style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(listOf(if(directory) Ui.t("文件夹") else MainActivity.bytes(node.optLong("size")),
                        m.date(node,"updated_at"),Api.str(node,"note"),m.join(Api.array(node,"tags")))
                        .filter { it.isNotBlank() }.joinToString(" · "),
                        maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
            }
            HorizontalDivider(color=colors.surfaceContainerHighest)
        }
        item { if (!reader.loading && reader.next>0) Entry(Ui.t("加载更多")) { load(reader.next) } }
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
    LazyColumn(state=a.shell.list("pics"+query),contentPadding = pageInsets()) {
        item {
            Commands(a,Ui.t("上传图片或视频") to { a.pick("irin/media",true) { a.stage(it,null) } },
                Ui.t("HTML 网站托管") to { SiteLibrary(a).open() }, Ui.t("批量复制直链") to { m.copyImages(m.gallery) },
                Ui.t("搜索") to { m.search(Ui.t("搜索托管"),m.picsQ) { m.picsQ=it;m.refresh() } },
                Ui.t("格式与标签") to { m.fields(Ui.t("筛选托管"),m.picFilter,arrayOf(Ui.t("格式，如 jpg"),Ui.t("标签"))) })
            if(query.isNotBlank()) Entry(Ui.t("清除筛选"),m.picsQ) { m.picsQ="";m.picFilter.fill("");m.refresh() }
        }
        items(visible.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth().padding(vertical=MaterialTheme.spacing.xs),
                horizontalArrangement=Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                pair.forEach { media ->
                    key(media.optString("url")) {
                        HostingTile(Modifier.weight(1f),m.first(media,"original_name","key"),
                            m.video(media),media.optJSONObject("live") != null,{ m.picDetail(media) }) {
                            m.thumbnail(media.optString("url"),it)
                        }
                    }
                }
                if(pair.size==1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            reader.Feedback { load(reader.next.coerceAtLeast(1)) }
            if (!reader.loading && reader.next>0) Entry(Ui.t("加载更多")) { load(reader.next) }
        }
    }
}

@Composable
internal fun HostingTile(modifier: Modifier, name: String, video: Boolean, live: Boolean,
                         open: () -> Unit, load: (ImageView) -> Unit) {
    val s = MaterialTheme.spacing
    val c = MaterialTheme.colorScheme
    Column(modifier.clip(MaterialTheme.shapes.medium).clickable(onClick=open)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
            .background(c.surfaceContainerHigh), contentAlignment=Alignment.Center) {
            AppIcon(if(video) Icons.Outlined.PlayCircle else Icons.Outlined.Image,null,
                Modifier.size(s.lg), tint=c.onSurfaceVariant)
            if(!video) AndroidView(factory = { context ->
                ImageView(context).apply {
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    cropToPadding=true
                    load(this)
                }
            }, modifier=Modifier.matchParentSize().clip(MaterialTheme.shapes.medium))
            if(video || live) Surface(Modifier.align(Alignment.BottomStart).padding(s.xs),
                shape=MaterialTheme.shapes.small,color=c.inverseSurface) {
                Text(if(video) Ui.t("视频") else "Live",Modifier.padding(horizontal=s.xs,vertical=s.xs/2),
                    style=MaterialTheme.typography.labelSmall,color=c.inverseOnSurface)
            }
        }
        Text(name.ifBlank { if(video) Ui.t("视频") else Ui.t("图片") }, Modifier.fillMaxWidth().padding(top=s.xs),
            maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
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
    val s=MaterialTheme.spacing
    val c=MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
    LazyColumn(state=a.shell.list("diary"+filters),contentPadding=pageInsets(extra=MaterialTheme.spacing.xxxl)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top=s.xs),verticalAlignment=Alignment.CenterVertically) {
                Surface(onClick={m.search(Ui.t("搜索日迹"),m.diaryQ) { m.diaryQ=it;m.refresh() }},
                    modifier=Modifier.weight(1f),shape=MaterialTheme.shapes.medium,color=c.surfaceContainer) {
                    Row(Modifier.heightIn(min=s.touch).padding(horizontal=s.xs),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(s.xs)) {
                        AppIcon(Icons.Outlined.Search,null,tint=c.onSurfaceVariant)
                        Text(Ui.t("搜索日迹"),style=MaterialTheme.typography.bodyMedium,color=c.onSurfaceVariant)
                    }
                }
                IconButton(onClick={m.recall()}) { AppIcon(Icons.Outlined.AutoAwesome,Ui.t("AI 回忆")) }
                IconButton(onClick={m.calendar(YearMonth.now(DiaryTime.ZONE))}) { AppIcon(Icons.Outlined.CalendarMonth,Ui.t("日历")) }
                IconButton(onClick={
                    a.sheet(Ui.t("更多"),arrayOf(Ui.t("标签与足迹"),Ui.t("回顾与导出"),if(m.diaryTrash)Ui.t("返回日迹") else Ui.t("回收站"))) {
                        when(it) {
                            0 -> m.fields(Ui.t("日迹筛选"),m.diaryFilters,arrayOf(Ui.t("日期 YYYY-MM-DD"),Ui.t("标签"),Ui.t("地点")))
                            1 -> m.reviewDiary()
                            else -> {m.diaryTrash=!m.diaryTrash;m.refresh()}
                        }
                    }
                }) { AppIcon(Icons.Outlined.MoreHoriz,Ui.t("更多")) }
            }
            if(m.diaryTrash) Entry(Ui.t("回收站"),Ui.t("返回日迹")) { m.diaryTrash=false;m.refresh() }
            else stats.response?.optJSONObject("stats")?.let {
                SummaryStrip(Ui.t("记录条数") to it.optString("total_entries"),Ui.t("记录天数") to it.optString("total_days"),
                    Ui.t("连续天数") to it.optString("streak_days"))
            }
            if(stats.failed) Entry(Ui.t("重新读取统计")) { stats.fetch("/diary/me","unused") }
            if(m.diaryQ.isNotEmpty() || m.diaryFilters.any { it.isNotBlank() })
                Entry(Ui.t("清除搜索和筛选"),(m.diaryFilters.toList()+m.diaryQ).filter { it.isNotEmpty() }.joinToString()) {
                    m.diaryQ="";m.diaryFilters.fill("");m.refresh()
                }
        }
        val rows=entries.rows.distinctBy { it.optString("id") }
        itemsIndexed(rows,key={ _,post -> post.optString("id") }) { index,post ->
            val day=post.optString("entry_date")
            if(index==0 || rows[index-1].optString("entry_date")!=day) {
                Text(Ui.date(day),Modifier.padding(top=s.sm,bottom=s.xs).semantics { heading() },
                    style=MaterialTheme.typography.headlineSmall)
            }
            Surface(onClick={m.diaryDetail(post)},modifier=Modifier.animateItem().fillMaxWidth().padding(bottom=s.sm),
                shape=MaterialTheme.shapes.large,color=c.surfaceContainerLow,
                border=androidx.compose.foundation.BorderStroke(s.hairline,c.surfaceContainerHighest)) {
                Column(Modifier.fillMaxWidth().padding(s.sm)) {
                    val time=m.stamp(post).substringAfter("  ","")
                    Row(Modifier.padding(bottom=s.xs),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(s.xs)) {
                        if(time.isNotBlank()) {
                            AppIcon(Icons.Outlined.Schedule,null,Modifier.size(s.inlineIcon),tint=c.primary)
                            Text(time,style=MaterialTheme.typography.labelSmall,color=c.onSurfaceVariant)
                        }
                        if(post.optBoolean("pinned") || post.optInt("pinned")==1)
                            AppIcon(Icons.Outlined.PushPin,Ui.t("置顶"),Modifier.size(s.inlineIcon),tint=c.primary)
                    }
                    key(post) { AndroidView(factory = { m.a.col().apply { m.diaryPost(this,post,false) } }, modifier=Modifier.fillMaxWidth()) }
                    val place=Api.location(post)
                    if(place.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(s.xs)) {
                        AppIcon(Icons.Outlined.LocationOn,null,Modifier.size(s.inlineIcon),tint=c.onSurfaceVariant)
                        Text(place,maxLines=1,overflow=TextOverflow.Ellipsis,
                            style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            entries.Feedback { load(entries.next.coerceAtLeast(0)) }
            if(entries.next>0 && !entries.loading) Entry(Ui.t("更早的日迹")) { load(entries.next) }
        }
    }
    if(!m.diaryTrash) FloatingActionButton(onClick={m.diaryEdit(null)},
        modifier=Modifier.align(Alignment.BottomEnd).padding(bottom=LocalDockSpace.current).padding(MaterialTheme.spacing.sm),
        shape=MaterialTheme.shapes.large,
        elevation=FloatingActionButtonDefaults.elevation(MaterialTheme.spacing.elevation,MaterialTheme.spacing.elevation,
            MaterialTheme.spacing.elevation,MaterialTheme.spacing.elevation),
        containerColor=MaterialTheme.colorScheme.primary,contentColor=MaterialTheme.colorScheme.onPrimary) {
        AppIcon(Icons.Outlined.Edit,Ui.t("写日迹"))
    }
    }
}

private const val DEFAULT_FOCUS=25
private const val DEFAULT_BREAK=5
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
    val settings=remember { Reader(a) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val modes=listOf("focus","short_break","long_break")
    LaunchedEffect(history,LocalRefresh.current) {
        read(true);totals();m.tick()
        settings.fetch("/pomodoro/settings","unused")
    }
    LazyColumn(state=a.shell.list("focus"+filters),contentPadding = pageInsets()) {
        item {
            var seconds by remember { mutableLongStateOf(m.remaining()) }
            var paused by remember { mutableStateOf(m.timer.optBoolean("paused")) }
            LaunchedEffect(m) {
                while(true) { seconds=m.remaining();kotlinx.coroutines.delay(SECOND_MS) }
            }
            val ready=m.timer.optString("id").isBlank()
            val mode=when {ready -> Ui.t("准备专注");paused -> Ui.t("已暂停");m.timer.optString("type")=="focus" -> Ui.t("专注中");else -> Ui.t("休息中")}
            val active=if(ready) selected else modes.indexOf(m.timer.optString("type")).coerceAtLeast(0)
            val minutes=settings.response?.optJSONObject("settings")?.optInt(modes[active]+"_minutes",
                if(active==0) DEFAULT_FOCUS else DEFAULT_BREAK) ?: if(active==0) DEFAULT_FOCUS else DEFAULT_BREAK
            val left=if(ready) minutes.toLong()*SECONDS else seconds
            val total=if(ready) left else m.timer.optLong("planned_seconds").coerceAtLeast(1L)
            val labels=listOf(Ui.t("专注"),Ui.t("短休息"),Ui.t("长休息"))
            SwitchStrip(labels,active) { if(ready) selected=it else a.toast(Ui.t("请先结束当前计时")) }
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                Dial(if(ready) 1f else 1f-left.toFloat()/total,
                    String.format(Locale.US,"%02d:%02d",left/SECONDS,left%SECONDS),
                    if(ready) labels[active] else mode)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
                Button(onClick={
                    if(ready) m.startTimerForm(modes[active])
                    else {m.pauseOrResume();paused=m.timer.optBoolean("paused")}
                },modifier=Modifier.weight(1f).heightIn(min=MaterialTheme.spacing.touch)) {
                    AppIcon(if(ready || paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,null)
                    Text(if(ready) Ui.t("开始") else if(paused) Ui.t("继续") else Ui.t("暂停"))
                }
                FilledTonalButton(onClick={
                    if(ready) m.pomSettings() else a.confirm(Ui.t("结束本次计时？")) { m.endTimer(false) }
                },modifier=Modifier.heightIn(min=MaterialTheme.spacing.touch)) { Text(if(ready)Ui.t("设置") else Ui.t("结束")) }
            }
            stats.response?.optJSONObject("summary")?.let {
                Entry(Ui.t("今日")+" "+it.optInt("today_count")+" / "+it.optInt("daily_goal_count")+" "+Ui.t("次")+" · "+it.optLong("today_seconds")/SECONDS+" "+Ui.t("分钟"),
                    Ui.t("连续")+" "+it.optInt("streak")+" "+Ui.t("天")+" · "+Ui.t("查看统计")) {
                    a.alert(Ui.t("专注统计"),Ui.t("本周")+" "+it.optLong("week_seconds")/SECONDS+" "+Ui.t("分钟")+"\n"+Ui.t("本月")+" "+it.optLong("month_seconds")/SECONDS+
                        " "+Ui.t("分钟")+"\n"+Ui.t("累计")+" "+it.optLong("all_seconds")/SECONDS+" "+Ui.t("分钟")+" · "+it.optInt("all_count")+" "+Ui.t("次"))
                }
            }
            if(stats.failed) Entry(Ui.t("重试统计")) { totals() }
            Commands(a,Ui.t("计时设置") to { m.pomSettings() },
                Ui.t("筛选记录") to { m.fields(Ui.t("专注记录"),m.focusFilter,arrayOf(Ui.t("开始日期 YYYY-MM-DD"),Ui.t("结束日期 YYYY-MM-DD"),Ui.t("标签"))) },
                Ui.t("导出记录") to { m.export("pomodoro") })
            if(filters.isNotBlank()) Entry(Ui.t("清除筛选")) { m.focusFilter.fill("");m.refresh() }
            ActivityChart(history.rows,true)
            Title(Ui.t("专注记录"))
        }
        recordItems(history.rows,{ it.optString("id") }) { session ->
            val type=when(session.optString("type")) { "focus" -> Ui.t("专注");"short_break" -> Ui.t("短休");else -> Ui.t("长休") }
            Entry(type+" · "+session.optInt("actual_seconds")/SECONDS+" "+Ui.t("分钟")+" "+m.s(session,"tag"),
                m.s(session,"local_date")+" "+m.s(session,"note")) { m.sessionDetail(session) }
        }
        item {
            history.Feedback { read() }
            if(!history.loading && cursor.isNotEmpty()) Entry(Ui.t("更早记录")) { read() }
        }
    }
}
