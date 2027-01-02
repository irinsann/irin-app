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
    var identity by mutableStateOf(Ui.t("正在连接 Wi-Fi…"))
    var status by mutableStateOf(Ui.t("正在准备加密连接…"))
    var selection by mutableStateOf(Ui.t("等待接收，或选择文件发送"))
    var progress by mutableFloatStateOf(0f)
    val devices = mutableStateListOf<LocalSend.Peer>()
}

private const val PIN_LENGTH = 12

@Composable
internal fun Transfers(a: MainActivity) {
    val lan = a.lan
    if(lan==null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val transfer = lan.presentation
    LazyColumn(contentPadding = pageInsets()) {
        item {
            Text(transfer.identity)
            Text(transfer.status,Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style=MaterialTheme.typography.bodyMedium)
            if(transfer.status==Ui.t("正在准备加密连接…")) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (transfer.progress>0f) LinearProgressIndicator(progress={transfer.progress},modifier=Modifier.fillMaxWidth())
            Entry(transfer.selection,Ui.t("选择文件")) { lan.pick() }
            if (a.imports.lanFiles.isNotEmpty()) Entry(Ui.t("返回导入队列")) { a.sharePage() }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                EdgeAction(Ui.t("刷新设备"),click=lan::refresh)
                EdgeAction(Ui.t("取消传输"),end=true,click=lan::cancel)
            }
            Title(Ui.t("附近设备"))
            if (transfer.devices.isEmpty()) Text(Ui.t("两端连接同一 Wi-Fi，开启 LocalSend 加密传输并保持本页在前台。"))
        }
        items(transfer.devices.toList()) { peer ->
            Entry(peer.alias(),peer.host()+" · "+peer.pin().take(PIN_LENGTH)) { lan.choose(peer) }
        }
        item { Text(Ui.t("接收前请核对设备与文件。文件保存至下载 / Rinvo。"),Modifier.padding(vertical=MaterialTheme.spacing.md)) }
    }
}

@Composable
internal fun Imports(a: MainActivity) {
    val queue = a.imports
    if(a.staging || a.uploading) {
        Column(Modifier.padding(MaterialTheme.spacing.md)) {
            Text(a.shell.progress,Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if(a.uploading) TextButton(onClick={CloudUpload.cancel(a);queue.show()}) { Text(Ui.t("取消")) }
        }
        return
    }
    val files = remember { a.inbox.items() }
    val excluded = remember { mutableStateListOf<java.io.File>().apply { addAll(queue.excluded) } }
    val chosen = files.filterNot { it.file in excluded }
    val photos = chosen.filter { ImportQueue.media(it) }
    fun sync() { queue.excluded.clear();queue.excluded.addAll(excluded) }
    LazyColumn(contentPadding = pageInsets()) {
        item {
            Commands(a,Ui.t("添加文件") to { queue.appendFiles() },
                (if(chosen.size==files.size) Ui.t("取消全选") else Ui.t("全选")) to {
                    excluded.clear()
                    if(chosen.size==files.size) excluded.addAll(files.map { it.file })
                    sync()
                },
                Ui.t("移除所选") to { if(chosen.isNotEmpty()) queue.removeCopies(chosen) else a.toast(Ui.t("请先选择文件")) })
            if(files.isEmpty()) Text(Ui.t("从文件管理器打开，或从其他应用分享至 Rinvo。"))
            else {
                Text(Ui.t("已选")+" "+chosen.size+" / "+files.size+" · "+MainActivity.bytes(chosen.sumOf { it.size }),
                    Modifier.padding(vertical=MaterialTheme.spacing.xs))
                if (!a.api.loggedIn()) Entry(Ui.t("登录后继续")) { a.loginPage() }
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
                        ImportQueue.media(file) -> Ui.t("可上传托管")
                        file.size > ImportMedia.LIMIT -> Ui.t("超出托管限制")
                        else -> file.mime
                    }
                    Text(MainActivity.bytes(file.size)+" · "+kind,style=MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
        }
        if(a.api.loggedIn() && chosen.isNotEmpty()) item {
            Title(Ui.t("发送到"))
            Entry(Ui.t("云盘"),Ui.t("选择文件夹")) { queue.sendDrive(chosen) }
            Entry("LocalSend",Ui.t("选择附近设备")) { queue.sendLan(chosen) }
            if(photos.isNotEmpty()) Entry(Ui.t("托管"),Ui.t("仅上传")+" "+photos.size+" "+Ui.t("个图片或视频")) { queue.sendMedia(photos) }
            if(chosen.size>photos.size) Text(Ui.t("托管仅支持单个不超过 50 MiB 的图片和视频。"))
        }
    }
}

@Composable
internal fun Assets(a: MainActivity) {
    val inventory=a.belongings
    if(inventory==null || inventory.snap==null) {
        Entry(Ui.t("重新读取归物"),inventory?.syncText?.value ?: Ui.t("本地数据不可用")) { a.navigate("belongings") }
        return
    }
    val view = inventory.summary ?: return
    val filters=listOf(inventory.query,inventory.category,inventory.state,inventory.group).filter { it.isNotBlank() }
    val choices = mutableListOf<Action>()
    when (inventory.tab) {
        0 -> { choices.add(Ui.t("物品建档") to { inventory.edit(null,false) });choices.add(Ui.t("成本分布") to { inventory.chart(view.all()) }) }
        1 -> choices.add(Ui.t("添加心愿") to { inventory.edit(null,true) })
        else -> if (view.filtered().isNotEmpty()) {
            choices.add(Ui.t("全部恢复") to { inventory.batch(false) })
            choices.add(Ui.t("清空回收站") to { inventory.batch(true) })
        }
    }
    if(inventory.tab!=2) choices.add(Ui.t("智能记录") to { QuickEntry(a).inventory() })
    choices.add(Ui.t("全局搜索") to { inventory.search() })
    choices.add(Ui.t("筛选与排序") to { inventory.filter(view.categories()) })
    choices.add(Ui.t("备份与同步") to { inventory.backup() })
    LazyColumn(state=a.shell.list("inventory"+inventory.tab+filters),contentPadding = pageInsets()) {
        item {
            Commands(a,*choices.toTypedArray())
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                inventory.tabs.forEachIndexed { index, name ->
                    TextButton(modifier=Modifier.weight(1f),onClick={ if(inventory.tab!=index)a.pulse();inventory.tab=index;inventory.reset();inventory.render() }) {
                        Text(Ui.t(name),color=if(inventory.tab==index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            if(inventory.tab==0) {
                Title(Ui.t("总资产")+" "+Inventory.yuan(view.gross().toDouble()))
                SummaryStrip(Ui.t("在用件数") to view.count().toString(),Ui.t("在用价值") to Inventory.yuan(view.active().toDouble()),
                    Ui.t("日均") to Inventory.yuan(view.daily()))
            } else if (inventory.tab==1) Title(Ui.t("预算")+" "+Inventory.yuan(view.budget().toDouble()))
            Entry(inventory.syncText.value,Ui.t("同步选项")) { inventory.syncMenu() }
            if(filters.isNotEmpty()) Entry(Ui.t("清除筛选"),filters.joinToString()) { inventory.reset();inventory.render() }
            Text(view.filtered().size.toString()+" "+Ui.t("条")+" · "+Ui.t(inventory.sortNames[inventory.sort])+if(inventory.reverse)" "+Ui.t("升序") else " "+Ui.t("降序"))
            if(view.filtered().isEmpty()) Text(Ui.t("暂无记录"))
        }
        recordItems(view.filtered(),{it.optString("id")}) { x ->
            val price = if(x.optString("state")=="心愿") Ui.t("预算")+" "+Inventory.yuan(x.optDouble("price",0.0))
                else Inventory.yuan(Inventory.net(x).toDouble())+" · "+Ui.t("日均")+" "+Inventory.yuan(Inventory.daily(x,DiaryTime.today()))
            Entry(x.optString("icon")+" "+x.optString("name"),(if(x.optBoolean("deleted"))Ui.t("回收站")+" · " else "")+
                Ui.t(x.optString("state"))+" · "+x.optString("category")+" · "+price) {
                inventory.detail=x.optString("id");inventory.render()
            }
        }
    }
}

class SyncText {
    var value by mutableStateOf(Ui.t("读取本地数据…"))
}
