package im.irin.app

import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import im.irin.app.ui.theme.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private const val EDGE_ON = 90f
private const val TICK = 1000L
private const val ACCENT_BACKGROUND = 3

internal class FlipClock(private val a:MainActivity) : ComponentDialog(a,android.R.style.Theme_Material_NoActionBar_Fullscreen) {
    private val prefs=a.prefs()
    private var settings by mutableStateOf(false)
    private var mode by mutableIntStateOf(UiState.index(prefs.getInt("flipTheme",0),styles.size))
    private var seconds by mutableStateOf(prefs.getBoolean("flipSeconds",false))
    private var date by mutableStateOf(prefs.getBoolean("flipDate",true))
    private var hours by mutableStateOf(prefs.getBoolean("flip24",true))
    private var keep by mutableStateOf(prefs.getBoolean("flipKeep",true))
    private var animate by mutableStateOf(prefs.getBoolean("flipAnimate",true))

    init {
        setContentView(ComposeView(a).apply {
            setContent {
                RinvoTheme(a.dark,prefs.getBoolean(WALLPAPER_OPT_IN,false)) {
                    BackHandler { if(settings) settings=false else dismiss() }
                    if(settings) Options() else Face()
                }
            }
        })
        show()
        window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
            insetsController?.apply {
                systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        }
        awake()
        a.toast(Ui.t("轻触时钟可以调整显示"))
    }

    private fun awake() {
        if(keep) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Composable private fun Face() {
        var time by remember { mutableStateOf(LocalDateTime.now()) }
        LaunchedEffect(Unit) {
            while(true) { time=LocalDateTime.now();delay(TICK-System.currentTimeMillis()%TICK) }
        }
        val palette=MaterialTheme.colorScheme
        val background=when(mode) {1->palette.onSurface;ACCENT_BACKGROUND->palette.primary;else->palette.surface}
        val ink=when(mode) {1->palette.surface;2->palette.primary;ACCENT_BACKGROUND->palette.onPrimary;else->palette.onSurface}
        val format=(if(hours)"HH:mm" else "hh:mm")+(if(seconds)":ss" else "")
        val text=time.format(DateTimeFormatter.ofPattern(format,Locale.ROOT))
        Surface(Modifier.fillMaxSize().clickable(onClickLabel=Ui.t("时钟设置")) {settings=true},color=background,contentColor=ink) {
            BoxWithConstraints(Modifier.safeDrawingPadding(),contentAlignment=Alignment.Center) {
                val stacked=maxWidth<maxHeight && maxHeight>=TabletWidth/2f
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    if(!hours) Text(if(time.hour<NOON)Ui.t("上午") else Ui.t("下午"))
                    val parts=if(stacked)text.split(":") else listOf(text)
                    parts.forEach { part ->
                        AnimatedContent(part,transitionSpec={
                            val duration=if(animate) MotionTokens.short3 else 0
                            fadeIn(tween(duration,easing=MotionTokens.easing)) togetherWith fadeOut(tween(duration,easing=MotionTokens.easing))
                        },label="时钟换页") {
                            val angle by transition.animateFloat(
                                transitionSpec={ tween(if(animate) MotionTokens.short3 else 0,easing=MotionTokens.easing) },
                                label="数字翻转"
                            ) { phase ->
                                when(phase) {
                                    EnterExitState.PreEnter -> -EDGE_ON
                                    EnterExitState.Visible -> 0f
                                    EnterExitState.PostExit -> EDGE_ON
                                }
                            }
                            Text(it,Modifier.graphicsLayer { rotationX=angle },
                                style=MaterialTheme.typography.displayLarge.copy(fontFamily=codeFamily),
                                textAlign=TextAlign.Center,maxLines=1)
                        }
                        if(stacked) HorizontalDivider(Modifier.width(MaterialTheme.spacing.xxxxl),color=ink)
                    }
                    if(date) Text(time.format(DateTimeFormatter.ofPattern("M 月 d 日  EEEE",Locale.CHINA)),
                        Modifier.padding(top=MaterialTheme.spacing.sm),style=MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    @Composable private fun Options() {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(MaterialTheme.spacing.md)) {
                Title(Ui.t("翻页时钟"))
                Entry(Ui.t("配色"),styles[mode]) {
                    mode=(mode+1)%styles.size
                    prefs.edit().putInt("flipTheme",mode).apply()
                }
                Option(Ui.t("显示秒钟"),"flipSeconds",seconds) {seconds=it}
                Option(Ui.t("24 小时制"),"flip24",hours) {hours=it}
                Option(Ui.t("日期"),"flipDate",date) {date=it}
                Option(Ui.t("切换淡入"),"flipAnimate",animate) {animate=it}
                Option(Ui.t("常亮"),"flipKeep",keep) {keep=it;awake()}
                Entry(Ui.t("返回时钟")) {settings=false}
                Entry(Ui.t("退出时钟")) {dismiss()}
            }
        }
    }

    @Composable private fun Option(label:String,key:String,enabled:Boolean,onChange:(Boolean)->Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min=MaterialTheme.spacing.touch).toggleable(enabled,role=Role.Switch) {
            prefs.edit().putBoolean(key,it).apply();onChange(it)
        },verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f))
            Switch(enabled,null)
        }
    }

    private companion object {
        const val NOON=12
        val styles get()=arrayOf(Ui.t("纸面"),Ui.t("反白"),Ui.t("强调数字"),Ui.t("强调底色"))
    }
}
