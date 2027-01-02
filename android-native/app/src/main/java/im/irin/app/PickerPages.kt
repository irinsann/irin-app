package im.irin.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import com.github.panpf.zoomimage.CoilZoomAsyncImage
import coil3.compose.AsyncImage
import androidx.compose.ui.draw.clip
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import im.irin.app.ui.theme.spacing
import java.util.function.Consumer

internal class GalleryState {
    var status by mutableStateOf(Ui.t("正在加载…"))
    var album by mutableStateOf(Ui.t("全部相册"))
    var visible by mutableStateOf(listOf<MediaShelf.Asset>())
    var selection by mutableStateOf(listOf<Uri>())
    val dynamic = mutableStateMapOf<Uri,Boolean>()
}

@Composable
internal fun Gallery(shelf:MediaShelf) {
    val state=shelf.screen
    val space=MaterialTheme.spacing
    Column {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=shelf::albums,enabled=shelf.dialog.enabled,modifier=Modifier.weight(1f)) { Text(state.album) }
            TextButton(onClick=shelf::request,enabled=shelf.dialog.enabled) { Text(Ui.t("访问权限")) }
        }
        Text(state.status,style=MaterialTheme.typography.bodyMedium,modifier=Modifier.padding(vertical=space.xs))
        key(state.album) {
            LazyVerticalGrid(columns=GridCells.Adaptive(space.xxxl),horizontalArrangement=Arrangement.spacedBy(space.xs),
                verticalArrangement=Arrangement.spacedBy(space.xs)) {
                items(state.visible,key={it.uri().toString()}) { item ->
                    val uri=item.uri()
                    val index=state.selection.indexOf(uri)
                    var image by remember(uri) { mutableStateOf<Bitmap?>(null) }
                    var failed by remember(uri) { mutableStateOf(false) }
                    LaunchedEffect(uri) { shelf.thumbnail(item) { image=it;failed=it==null } }
                    Box(Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.medium).semantics {
                        contentDescription=item.name() ?: Ui.t("媒体")
                        selected=index>=0
                    }.combinedClickable(enabled=shelf.dialog.enabled,hapticFeedbackEnabled=false,
                        onClickLabel=Ui.t("选择"),onClick={shelf.toggle(item)},onLongClickLabel=Ui.t("预览"),onLongClick={shelf.a.feedback(android.view.HapticFeedbackConstants.LONG_PRESS);shelf.preview(item)})) {
                        if (!item.video()) AsyncImage(model=uri,contentDescription=null,modifier=Modifier.fillMaxSize(),
                            onError={failed=true},contentScale=ContentScale.Crop)
                        else image?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
                        if(failed) Text(Ui.t("无法预览"))
                        if(index>=0) Surface(Modifier.align(Alignment.TopEnd).padding(space.xs),shape=MaterialTheme.shapes.small,color=MaterialTheme.colorScheme.primary) {
                            Text((index+1).toString(),Modifier.padding(space.xs))
                        }
                        if(item.video() || state.dynamic[uri]==true || shelf.links.containsKey(uri))
                            Surface(Modifier.align(Alignment.BottomStart).padding(space.xs),shape=MaterialTheme.shapes.small) {
                                Text(if(item.video())Ui.t("视频") else "Live",Modifier.padding(horizontal=space.xs,vertical=space.xs/2),
                                    style=MaterialTheme.typography.labelSmall)
                            }
                    }
                }
            }
        }
    }
}

private const val LANGUAGE_MAX = 64
@Composable
internal fun Languages(dialog:EditorialDialog,names:Set<String>,lookup:Map<String,String>,source:Boolean,choose:Consumer<String>) {
    var query by remember { mutableStateOf("") }
    val name=query.trim()
    val matches=names.filter { (it+" "+lookup[it].orEmpty()).contains(name,true) }
    val valid=name.length<=LANGUAGE_MAX && name.matches(Regex("[\\p{L}][\\p{L}\\p{M}\\p{N} ()（）'’·._-]*")) &&
        (source || name!=LanguagePicker.AUTO)
    Column {
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
            label={Text(Ui.t("搜索语言或输入语言代码"))},isError=name.isNotBlank() && !valid)
        if(valid && name !in matches) Entry("使用「$name」") { dialog.dismiss();choose.accept(name) }
        LazyColumn {
            items(matches) { label -> Entry(label) { dialog.dismiss();choose.accept(label) } }
        }
    }
}

internal object StillPreview {
    @JvmStatic fun open(a: MainActivity, uri: Uri) {
        val window = androidx.activity.ComponentDialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val preview = androidx.compose.ui.platform.ComposeView(a)
        window.setContentView(preview)
        preview.setContent {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
                CoilZoomAsyncImage(model=uri, contentDescription=Ui.t("预览"),modifier=Modifier.fillMaxSize())
                TextButton(onClick={window.dismiss()},modifier=Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
                    Text(Ui.t("关闭"),color=androidx.compose.ui.graphics.Color.White)
                }
            }
        }
        window.show()
    }
}
