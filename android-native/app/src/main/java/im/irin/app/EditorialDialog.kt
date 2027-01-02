package im.irin.app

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

    private fun mount(title:String,positive:String,action:Runnable,body:@Composable () -> Unit) {
        setContentView(ComposeView(a).apply {
            setContent {
                RinvoTheme(a.dark,a.prefs().getBoolean("dynamicInk",false)) {
                    Surface(Modifier.fillMaxSize()) {
                        BackHandler { if(enabled) leave() }
                        Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=MaterialTheme.spacing.sm)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                TextButton(enabled=enabled,onClick={ leave() }) { Text("关闭") }
                                Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                                if(positive.isNotEmpty()) TextButton(enabled=enabled && actionEnabled,onClick={action.run()}) {
                                    Text(if(enabled)buttonLabel.ifEmpty { positive } else "处理中…")
                                }
                            }
                            HorizontalDivider()
                            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                            Box(Modifier.weight(1f)) { body() }
                        }
                    }
                }
            }
        })
        setCanceledOnTouchOutside(false)
    }

    private fun leave() { onExit?.run() ?: dismiss() }

    fun editor(title:String,view:View,positive:String,action:Runnable) {
        mount(title,positive,action) {
            AndroidView(factory={ view },modifier=Modifier.fillMaxSize())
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
        mount(title,"",Runnable {}) {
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
