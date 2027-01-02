package im.irin.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import im.irin.app.ui.theme.MotionTokens
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import im.irin.app.ui.theme.spacing

internal class Notebook {
    var reading by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var metadata by mutableStateOf(false)
    var album by mutableStateOf(false)
}

@Composable
internal fun WritingPage(editor:NoteEditor) {
    val state=editor.screen
    val space=MaterialTheme.spacing
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow=maxWidth < space.dial * androidx.compose.ui.platform.LocalDensity.current.fontScale
            val scroll=rememberScrollState()
            Row(if(narrow) Modifier.horizontalScroll(scroll) else Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if(!state.reading) {
                TextButton(onClick={state.metadata=!state.metadata}) { Text(Ui.t("标签与置顶")) }
            }
            if(state.album) TextButton(onClick={editor.photos()}) { Text(Ui.t("查看图片")) }
            Spacer(if(narrow) Modifier.width(space.xs) else Modifier.weight(1f))
            if(!editor.m.notesTrash) TextButton(onClick={editor.toggle(!state.reading)},enabled=!state.busy) {
                Text(if(state.reading)Ui.t("继续编辑") else Ui.t("预览"))
            }
            }
        }
        AnimatedVisibility(state.metadata && !state.reading,
            enter=expandVertically(animationSpec=tween(MotionTokens.short3)),
            exit=shrinkVertically(animationSpec=tween(MotionTokens.short3))) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                AndroidView(factory={editor.tags},modifier=Modifier.weight(1f))
                AndroidView(factory={editor.pin})
            }
        }
        AndroidView(factory={editor.title},modifier=Modifier.fillMaxWidth())
        HorizontalDivider()
        if(state.reading) AndroidView(factory={editor.preview},modifier=Modifier.weight(1f).fillMaxWidth())
        else {
            AndroidView(factory={editor.content},modifier=Modifier.weight(1f).fillMaxWidth())
            HorizontalDivider()
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical=space.xs)) {
                TextButton(onClick={editor.a.dictate(editor.content)},enabled=!state.busy) { Text(Ui.t("语音")) }
                TextButton(onClick={editor.picture()},enabled=!state.busy) { Text(Ui.t("图片")) }
                editor.commands.forEach { command ->
                    TextButton(onClick={command.action().run()},enabled=!state.busy) { Text(command.name()) }
                }
            }
        }
    }
}
