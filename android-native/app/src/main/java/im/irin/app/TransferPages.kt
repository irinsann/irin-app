package im.irin.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import im.irin.app.ui.theme.spacing

internal class TransferState {
    var identity by mutableStateOf("正在连接 Wi-Fi…")
    var status by mutableStateOf("正在准备加密连接…")
    var selection by mutableStateOf("等待接收，或选择文件发送")
    var progress by mutableFloatStateOf(0f)
    val devices = mutableStateListOf<LocalSend.Peer>()
}

private const val PIN_LENGTH = 12

@Composable
internal fun Transfers(a: MainActivity) {
    val lan = a.lan ?: return
    val transfer = lan.presentation
    LazyColumn(contentPadding=PaddingValues(horizontal=MaterialTheme.spacing.md)) {
        item {
            Title("局域网互传")
            Text(transfer.identity)
            Text(transfer.status,Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style=MaterialTheme.typography.bodyMedium)
            if (transfer.progress>0f) LinearProgressIndicator(progress={transfer.progress},modifier=Modifier.fillMaxWidth())
            Entry(transfer.selection,"选择文件") { lan.pick() }
            if (a.imports.lanFiles.isNotEmpty()) Entry("返回导入队列") { a.sharePage() }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick=lan::refresh) { Text("刷新设备") }
                TextButton(onClick=lan::cancel) { Text("取消传输") }
            }
            Title("附近设备")
            if (transfer.devices.isEmpty()) Text("两端连接同一 Wi-Fi，开启 LocalSend 加密传输并保持本页在前台。")
        }
        items(transfer.devices.toList()) { peer ->
            Entry(peer.alias(),peer.host()+" · "+peer.pin().take(PIN_LENGTH)) { lan.choose(peer) }
        }
        item { Text("接收前请核对设备与文件。文件保存至下载 / Rinvo。",Modifier.padding(vertical=MaterialTheme.spacing.md)) }
    }
}

@Composable
internal fun Imports(a: MainActivity) {
    val queue = a.imports
    if(a.staging || a.uploading) {
        Column(Modifier.padding(MaterialTheme.spacing.md)) {
            Text(a.shell.progress,Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val files = remember { a.inbox.items() }
    val excluded = remember { mutableStateListOf<java.io.File>().apply { addAll(queue.excluded) } }
    val chosen = files.filterNot { it.file in excluded }
    val photos = chosen.filter { ImportQueue.media(it) }
    fun sync() { queue.excluded.clear();queue.excluded.addAll(excluded) }
    LazyColumn(contentPadding=PaddingValues(horizontal=MaterialTheme.spacing.sm)) {
        item {
            Commands(a,"添加文件" to { queue.appendFiles() },
                (if(chosen.size==files.size) "取消全选" else "全选") to {
                    excluded.clear()
                    if(chosen.size==files.size) excluded.addAll(files.map { it.file })
                    sync()
                },
                "移除所选" to { if(chosen.isNotEmpty()) queue.removeCopies(chosen) else a.toast("请先选择文件") })
            if(files.isEmpty()) Text("从文件管理器打开，或从其他应用分享至 Rinvo。")
            else {
                Text("已选 "+chosen.size+" / "+files.size+" · "+MainActivity.bytes(chosen.sumOf { it.size }),
                    Modifier.padding(vertical=MaterialTheme.spacing.xs))
                if (!a.api.loggedIn()) Entry("登录后继续") { a.loginPage() }
            }
        }
        items(files) { file ->
            val selected = file.file !in excluded
            Row(Modifier.fillMaxWidth().toggleable(selected,role=Role.Checkbox) {
                if(it) excluded.remove(file.file) else excluded.add(file.file)
                sync()
            }.heightIn(min=MaterialTheme.spacing.touch),verticalAlignment=Alignment.CenterVertically) {
                Checkbox(selected,null)
                Column(Modifier.weight(1f).padding(MaterialTheme.spacing.xs)) {
                    Text(file.name)
                    val kind = when {
                        ImportQueue.media(file) -> "可上传托管"
                        file.size > ImportMedia.LIMIT -> "超出托管限制"
                        else -> file.mime
                    }
                    Text(MainActivity.bytes(file.size)+" · "+kind,style=MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
        }
        if(a.api.loggedIn() && chosen.isNotEmpty()) item {
            Title("发送到")
            Entry("云盘","选择文件夹") { queue.sendDrive(chosen) }
            Entry("LocalSend","选择附近设备") { queue.sendLan(chosen) }
            if(photos.isNotEmpty()) Entry("托管","仅上传 "+photos.size+" 个图片或视频") { queue.sendMedia(photos) }
            if(chosen.size>photos.size) Text("托管仅支持单个不超过 50 MiB 的图片和视频。")
        }
    }
}

@Composable
internal fun Assets(a: MainActivity) {
    val inventory=a.belongings
    if(inventory==null || inventory.snap==null) {
        Entry("重新读取归物",inventory?.syncText?.value ?: "本地数据不可用") { a.navigate("belongings") }
        return
    }
    val view = inventory.summary ?: return
    val filters=listOf(inventory.query,inventory.category,inventory.state,inventory.group).filter { it.isNotBlank() }
    val choices = mutableListOf<Action>()
    when (inventory.tab) {
        0 -> { choices.add("物品建档" to { inventory.edit(null,false) });choices.add("成本分布" to { inventory.chart(view.all()) }) }
        1 -> choices.add("添加心愿" to { inventory.edit(null,true) })
        else -> if (view.filtered().isNotEmpty()) {
            choices.add("全部恢复" to { inventory.batch(false) })
            choices.add("清空回收站" to { inventory.batch(true) })
        }
    }
    if(inventory.tab!=2) choices.add("智能记录" to { QuickEntry(a).inventory() })
    choices.add("全局搜索" to { inventory.search() })
    choices.add("筛选与排序" to { inventory.filter(view.categories()) })
    choices.add("备份与同步" to { inventory.backup() })
    LazyColumn(state=a.shell.list("inventory"+inventory.tab+filters),contentPadding=PaddingValues(horizontal=MaterialTheme.spacing.sm)) {
        item {
            Commands(a,*choices.toTypedArray())
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                inventory.tabs.forEachIndexed { index, name ->
                    TextButton(onClick={ inventory.tab=index;inventory.reset();inventory.render() }) {
                        Text(name,color=if(inventory.tab==index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            if(inventory.tab==0) {
                Title("总资产 "+Inventory.yuan(view.gross().toDouble()))
                Text("在用 "+view.count()+" 件 · "+Inventory.yuan(view.active().toDouble())+" · 日均 "+Inventory.yuan(view.daily()))
            } else if (inventory.tab==1) Title("预算 "+Inventory.yuan(view.budget().toDouble()))
            Entry(inventory.syncText.value,"同步选项") { inventory.syncMenu() }
            if(filters.isNotEmpty()) Entry("清除筛选",filters.joinToString()) { inventory.reset();inventory.render() }
            Text(view.filtered().size.toString()+" 条 · "+inventory.sortNames[inventory.sort]+if(inventory.reverse)" 升序" else " 降序")
            if(view.filtered().isEmpty()) Text("暂无记录")
        }
        items(view.filtered()) { x ->
            val price = if(x.optString("state")=="心愿") "预算 "+Inventory.yuan(x.optDouble("price",0.0))
                else Inventory.yuan(Inventory.net(x).toDouble())+" · 日均 "+Inventory.yuan(Inventory.daily(x,DiaryTime.today()))
            Entry(x.optString("icon")+" "+x.optString("name"),(if(x.optBoolean("deleted"))"回收站 · " else "")+
                x.optString("state")+" · "+x.optString("category")+" · "+price) {
                inventory.detail=x.optString("id");inventory.render()
            }
        }
    }
}

class SyncText {
    var value by mutableStateOf("读取本地数据…")
}
