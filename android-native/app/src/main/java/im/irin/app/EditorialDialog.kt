package im.irin.app

import im.irin.app.ui.theme.WALLPAPER_OPT_IN

import im.irin.app.ui.theme.sheetGlass
import im.irin.app.ui.theme.glassEdge
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import im.irin.app.ui.theme.RinvoTheme
import im.irin.app.ui.theme.spacing
import java.util.function.IntConsumer

class EditorialDialog(private val a:MainActivity) : ComponentDialog(a) {
    var enabled by mutableStateOf(true)
    var actionEnabled by mutableStateOf(true)
    var buttonLabel by mutableStateOf("")
    var error by mutableStateOf("")
    var onExit: Runnable? = null
    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(a.paper))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
    }

    private fun mount(title:String,positive:String,action:Runnable,compact:Boolean=false,body:@Composable () -> Unit) {
        if(compact) window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        setContentView(ComposeView(a).apply {
            setContent {
                RinvoTheme(a.dark,a.prefs().getBoolean(WALLPAPER_OPT_IN,false)) {
                    val s=MaterialTheme.spacing
                    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.BottomCenter) {
                        val panel = if(compact) Modifier.fillMaxWidth().testTag("compactSheet") else Modifier.fillMaxSize()
                        val colors=MaterialTheme.colorScheme
                        Surface(panel,color=if(compact) colors.sheetGlass else colors.surface,
                            contentColor=colors.onSurface,border=if(compact) colors.glassEdge else null,
                            shape=if(compact) MaterialTheme.shapes.extraLarge.copy(
                            bottomStart=androidx.compose.foundation.shape.CornerSize(s.none),
                            bottomEnd=androidx.compose.foundation.shape.CornerSize(s.none))
                            else androidx.compose.ui.graphics.RectangleShape) {
                        BackHandler { if(enabled) leave() }
                        Column(Modifier.padding(horizontal=s.sm,vertical=if(compact) s.xs else s.none)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                TextButton(enabled=enabled,onClick={ leave() }) { Text("关闭") }
                                Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                                if(positive.isNotEmpty()) TextButton(enabled=enabled && actionEnabled,onClick={action.run()}) {
                                    Text(if(enabled)buttonLabel.ifEmpty { positive } else "处理中…")
                                }
                            }
                            HorizontalDivider(color=colors.surfaceContainerHighest)
                            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                            Box(Modifier.weight(1f, fill=!compact)) { body() }
                        }
                        }
                    }
                }
            }
        })
        setCanceledOnTouchOutside(false)
    }

    private fun leave() { onExit?.run() ?: dismiss() }

    fun editor(title:String,view:View,positive:String,action:Runnable) {
        mount(title,positive,action,compact=true) {
            AndroidView(factory={ view },modifier=Modifier.fillMaxWidth())
        }
    }

    @JvmName("notebook")
    internal fun notebookBody(editor:NoteEditor) {
        mount("记事本",if(editor.m.notesTrash) "" else "保存",Runnable {editor.saveNote()}) { WritingPage(editor) }
    }


    @JvmName("media")
    internal fun mediaBody(shelf:MediaShelf) {
        mount("选择媒体","完成",Runnable { shelf.finish() }) { Gallery(shelf) }
    }

    fun language(names:Set<String>,lookup:Map<String,String>,source:Boolean,choose:java.util.function.Consumer<String>) {
        mount(if(source)"源语言" else "目标语言","",Runnable {}) { Languages(this,names,lookup,source,choose) }
        show()
    }

    fun choices(title:String,items:Array<String>,select:IntConsumer) {
        mount(title,"",Runnable {},compact=true) {
            LazyColumn {
                itemsIndexed(items) { index,item ->
                    Entry(item) { dismiss();select.accept(index) }
                }
            }
        }
        show()
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
    }
}
