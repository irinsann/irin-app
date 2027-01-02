@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package im.irin.app

import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.SystemBarStyle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.compose.*
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateDpAsState
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import im.irin.app.ui.theme.*

internal fun applyBarIcons(window: android.view.Window, dark: Boolean) {
    val bars = androidx.core.view.WindowCompat.getInsetsController(window,window.decorView)
    bars.isAppearanceLightStatusBars = !dark
    bars.isAppearanceLightNavigationBars = !dark
}

internal data class Section(val title: String, val routes: Map<String,String>)

internal val sections = listOf(
    Section("今日", mapOf("home" to "今日")),
    Section("记录", linkedMapOf("diary" to "日迹", "ledger" to "记账", "notes" to "记事")),
    Section("空间", linkedMapOf("drive" to "云盘", "pics" to "托管", "belongings" to "归物", "localsend" to "局域网互传", "share" to "文件导入")),
    Section("工具", linkedMapOf(
        "pomodoro" to "番茄钟", "countdown" to "倒数日", "subscriptions" to "订阅管理", "clock" to "翻页时钟",
        "chat" to "AI 对话", "language" to "翻译", "lookup" to "查词", "settings" to "设置",
    )),
)

internal fun destination(key: String) = sections.firstOrNull { key in it.routes || key == it.title }

private val LocalPageTop = compositionLocalOf { Spacing.none }
internal val LocalDockSpace = compositionLocalOf { Spacing.none }

@Composable
internal fun pageInsets(top: Dp = Spacing.none, extra: Dp = Spacing.none): PaddingValues {
    val gutter = MaterialTheme.spacing.gutter
    return PaddingValues(start=gutter, end=gutter, top=top+LocalPageTop.current, bottom=LocalDockSpace.current + extra)
}

internal val LocalRefresh = compositionLocalOf { 0 }

private const val LARGE_LABEL_SCALE = 1.2f
private const val LARGE_GRID = 3
private const val PANE_DIVISOR = 4
private const val STANDARD_GRID = 4
private const val ENTRY_DETAIL_LINES = 3
private const val MAX_HISTORY = 24

class RinvoShell(private val a: MainActivity) {
    private var reload by mutableIntStateOf(0)
    private var reads by mutableIntStateOf(0)
    private var refreshing by mutableStateOf(false)
    internal fun loading(start: Boolean) {
        reads = (reads + if(start) 1 else -1).coerceAtLeast(0)
        if(reads==0) refreshing=false
    }
    @Composable
    private fun Routes(content: @Composable () -> Unit) {
        val controller = rememberNavController()
        val path = "page/" + android.net.Uri.encode(if (!signed) "guest" else if (detail) "detail" else screen)
        val render by rememberUpdatedState(content)
        val currentPath by rememberUpdatedState(path)
        NavHost(controller, startDestination = "page/{key}", enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None }) {
            composable("page/{key}", arguments = listOf(androidx.navigation.navArgument("key") { defaultValue = "home" })) { entry ->
                if ("page/" + android.net.Uri.encode(entry.arguments?.getString("key")) == currentPath) render()
            }
        }
        LaunchedEffect(path) {
            controller.navigate(path) {
                popUpTo(controller.graph.id) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    @Composable
    private fun Content(content: @Composable () -> Unit) {
        val supported = screen in setOf("home","notes","ledger","diary","drive","countdown","pics","pomodoro","subscriptions")
        if(!detail && signed && supported) {
            PullToRefreshBox(isRefreshing=refreshing,onRefresh={
                if(reads==0) {
                    a.api.invalidate()
                    refreshing=true
                    reload++
                }
            }, modifier=Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalRefresh provides reload) { content() }
            }
        } else Box(Modifier.fillMaxSize()) { content() }
    }

    var progress by mutableStateOf("")
    private val commands = mutableStateListOf<Action>()
    fun addAction(label: String, primary: Boolean, action: Runnable) {
        val item: Action = label to { action.run() }
        if (primary) commands.add(0,item) else commands.add(item)
    }

    @Composable
    private fun Document(current:View) {
        Column(Modifier.fillMaxSize().padding(bottom=LocalDockSpace.current)) {
            AndroidView(factory = { current }, modifier = Modifier.fillMaxWidth().weight(1f))
            if (commands.isNotEmpty()) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    val primary = commands.first()
                    TextButton(onClick=primary.second,modifier=Modifier.weight(1f)) { Text(primary.first) }
                    if (commands.size == 2) {
                        val second = commands.last()
                        TextButton(onClick=second.second,modifier=Modifier.weight(1f)) { Text(second.first) }
                    } else if (commands.size>2) {
                        TextButton(onClick={
                            val remaining=commands.drop(1)
                            a.sheet(Ui.t("更多操作"),remaining.map { it.first }.toTypedArray()) { remaining[it].second() }
                        }) { Text(Ui.t("更多操作")) }
                    }
                }
            }
        }
    }

    private var screen by mutableStateOf("home")
    private var caption by mutableStateOf("")
    private var detail by mutableStateOf(false)
    private var signed by mutableStateOf(false)
    private var revision by mutableIntStateOf(0)
    private var panel by mutableStateOf<View?>(null)
    private val positions = linkedMapOf<String, androidx.compose.foundation.lazy.LazyListState>()
    internal fun list(key: String) = positions.getOrPut(key) {
        if (positions.size >= MAX_HISTORY) positions.remove(positions.keys.first())
        androidx.compose.foundation.lazy.LazyListState()
    }
    private val saved = mutableMapOf<String, Int>()
    fun palette() {
        val fixed = if (a.dark) darkPaper else lightPaper
        val colors = if (!a.prefs().getBoolean(WALLPAPER_OPT_IN,false)) fixed.personal(a,a.dark) else
            fixed.withInk(if (a.dark) dynamicDarkColorScheme(a) else dynamicLightColorScheme(a))
        a.paper = colors.surface.toArgb()
        a.surface = colors.surfaceContainerLowest.toArgb()
        a.ink = colors.onSurface.toArgb()
        a.muted = colors.onSurfaceVariant.toArgb()
        a.accent = colors.primary.toArgb()
        a.soft = colors.surfaceContainerHigh.toArgb()
        a.danger = colors.error.toArgb()
        a.border = colors.outlineVariant.toArgb()
        a.onAccent = colors.onPrimary.toArgb()
    }
    private var backProgress by mutableFloatStateOf(0f)
    private var trackingBack by mutableStateOf(false)
    private val pageBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            trackingBack = android.animation.ValueAnimator.areAnimatorsEnabled()
        }
        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            if (trackingBack) backProgress = backEvent.progress
        }
        override fun handleOnBackCancelled() {
            trackingBack = false
            backProgress = 0f
        }
        override fun handleOnBackPressed() {
            handleOnBackCancelled()
            this@RinvoShell.back()
        }
    }

    fun display(title: String) {
        pageBack.handleOnBackCancelled()
        commands.clear()
        screen = a.current
        caption = title
        signed = a.api.loggedIn()
        if (!signed) { saved.clear(); positions.clear() }
        detail = a.detail
        pageBack.isEnabled = (signed || screen == "share" || detail) && (screen != "home" || detail)
        panel = a.root
        refreshing=false;reads=0
        revision++
    }
    fun rememberPosition() {
        if (!a.detail && signed) saved[screen] = a.pages.scrollY
    }
    fun position(key: String) = saved[key] ?: 0
    fun back() {
        when {
            a.detail -> a.returnToList()
            screen == "drive" && a.modules.driveBack() -> return
            !signed && screen == "share" -> a.loginPage()
            !signed -> a.finish()
            screen == "settings" -> a.navigate(a.beforeSettings)
            screen == "home" -> a.moveTaskToBack(true)
            else -> a.navigate(destination(screen)?.title?.takeUnless { it == screen } ?: "home")
        }
    }
    fun install() {
        val clear = android.graphics.Color.TRANSPARENT
        val style = SystemBarStyle.auto(clear,clear) { a.dark }
        a.enableEdgeToEdge(statusBarStyle=style,navigationBarStyle=style)
        a.window.isNavigationBarContrastEnforced=false
        a.onBackPressedDispatcher.addCallback(a, pageBack)
        a.setContent {
            val current = panel ?: return@setContent
            RinvoTheme(a.dark, a.prefs().getBoolean(WALLPAPER_OPT_IN,false)) {
                SideEffect { applyBarIcons(a.window,a.dark) }
                val density = androidx.compose.ui.platform.LocalDensity.current
                val scale = userScale(NavigationSettings.get(a,"scale"))
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(density.density, density.fontScale * scale)) {
                Surface(Modifier.fillMaxSize()) {
                    val section = destination(screen)
                    val atIndex = screen == section?.title
                    val login = !signed && screen != "share" && !detail
                    val nav = signed && !detail && screen != "settings" && screen != "pomodoro"
                    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                        val wide = maxWidth >= TabletWidth
                        val paneWidth = (maxWidth / PANE_DIVISOR).coerceIn(IndexWidth,Spacing.dial)
                        val back by animateFloatAsState(backProgress,
                            animationSpec=if(trackingBack) snap() else tween(MotionTokens.short3,easing=MotionTokens.easing),
                            label="返回手势")
                        val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
                        val header = !login && !atIndex && (detail || screen != "home")
                        val immersiveHome = !wide && !login && !detail && screen == "home"
                        val space = MaterialTheme.spacing
                        Row(Modifier.fillMaxSize()) {
                            if (wide && nav) {
                                Column(Modifier.width(RailWidth).padding(top=safeTop).verticalScroll(rememberScrollState())) {
                                    sections.forEach { Tab(it, section, Modifier.fillMaxWidth()) }
                                }
                                VerticalDivider()
                            }
                            val floating = !wide && nav && !WindowInsets.isImeVisible
                            val densityNow = LocalDensity.current
                            var dockPixels by remember { mutableIntStateOf(0) }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                // Consume only the part of the Dock not already displaced by the IME.
                                val keyboard = WindowInsets.ime.exclude(WindowInsets.navigationBars).getBottom(densityNow)
                                val clearance = if (!wide && nav) with(densityNow) {
                                    (dockPixels - keyboard).coerceAtLeast(0).toDp()
                                } else Spacing.none
                                CompositionLocalProvider(LocalDockSpace provides clearance, LocalPageTop provides if(immersiveHome) safeTop else Spacing.none) {
                                    Column(Modifier.fillMaxSize().graphicsLayer {
                                        val ratio=1f-back*MotionTokens.backScale
                                        scaleX=ratio
                                        scaleY=ratio
                                    }.padding(top=if(immersiveHome) Spacing.none else safeTop).semantics { paneTitle=if(detail) caption else Ui.t(caption) }) {
                                        if (header) {
                                            Row(Modifier.fillMaxWidth().testTag("pageHeader")
                                                .heightIn(min=space.touch+space.xs).padding(start=space.xs,end=space.gutter),
                                                verticalAlignment=Alignment.CenterVertically) {
                                                IconButton(onClick={back()}) {
                                                    AppIcon(Icons.Outlined.ChevronLeft,Ui.t("返回"))
                                                }
                                                Text(if(detail) caption else Ui.t(caption),
                                                    modifier=Modifier.weight(1f).semantics { heading() },
                                                    maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    style=MaterialTheme.typography.headlineSmall)
                                            }
                                        }
                                        Row(Modifier.weight(1f).fillMaxWidth()) {
                                            val split = wide && section != null && screen != "home" && !atIndex && nav
                                            if (split) {
                                                Directory(a,section,screen,Modifier.width(paneWidth))
                                                VerticalDivider()
                                            }
                                            Box(Modifier.weight(1f).fillMaxHeight()) { Routes { Content {
                                                when {
                                                    login -> Login(a)
                                                    atIndex -> Directory(a, section,screen,Modifier.fillMaxSize())
                                                    !detail && screen == "settings" -> key(revision) { Preferences(a) }
                                                    !detail && screen == "home" -> key(revision) { Today(a) }
                                                    !detail && screen == "countdown" -> key(revision) { Dates(a) }
                                                    !detail && screen == "notes" -> key(revision) { Notes(a) }
                                                    !detail && screen == "ledger" -> key(revision) { Ledger(a) }
                                                    !detail && screen == "drive" -> key(revision) { FilesPage(a) }
                                                    !detail && screen == "subscriptions" -> key(revision) { Members(a) }
                                                    !detail && screen == "pics" -> key(revision) { Hosting(a) }
                                                    !detail && screen == "diary" -> key(revision) { Journal(a) }
                                                    !detail && screen == "pomodoro" -> key(revision) { Focus(a) }
                                                    !detail && screen == "share" -> key(revision) { Imports(a) }
                                                    !detail && screen == "localsend" -> key(revision) { Transfers(a) }
                                                    !detail && screen == "belongings" -> key(revision) { Assets(a) }
                                                    !detail && screen in setOf("language","chat","lookup") -> key(revision) { Assistant(a,screen) }
                                                    else -> key(current) { Document(current) }
                                                }
                                            } } }
                                        }
                                    }
                                }
                                if (immersiveHome) {
                                    Box(Modifier.fillMaxWidth().height(safeTop).background(MaterialTheme.colorScheme.panelGlass))
                                }
                                if (floating) {
                                    FloatingDock(section,Modifier.align(Alignment.BottomCenter)
                                        .onSizeChanged { dockPixels = it.height })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    }

    @Composable
    private fun FloatingDock(active: Section?, modifier: Modifier) {
        val space = MaterialTheme.spacing
        val colors = MaterialTheme.colorScheme
        var expanded by remember(screen) { mutableStateOf(false) }
        if (expanded) {
            ModalBottomSheet(
                onDismissRequest = { expanded = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = colors.sheetGlass,
            ) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = space.gutter).padding(bottom = space.sm)) {
                    val columns = if (LocalDensity.current.fontScale > LARGE_LABEL_SCALE) LARGE_GRID else STANDARD_GRID
                    sections.drop(1).forEach { group ->
                        Text(Ui.t(group.title), Modifier.padding(vertical = space.xs).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium)
                        group.routes.entries.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { (id, name) ->
                                    val current = screen == id
                                    Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                                        .testTag("launch-$id").clickable(role = Role.Button) {
                                            expanded = false
                                            if (id == "clock") FlipClock(a)
                                            else if (!current) a.navigate(id)
                                        }.padding(vertical = space.xs),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(space.xs)) {
                                        Box(Modifier.size(space.touch).background(
                                            if (current) colors.primary else colors.blush,
                                            MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
                                            AppIcon(moduleIcon(id), null, tint = if (current) colors.onPrimary else colors.primary)
                                        }
                                        Text(Ui.t(name), maxLines=2,overflow=TextOverflow.Ellipsis,textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        Surface(
            modifier = modifier.padding(horizontal = space.gutter, vertical = space.dockGap)
                .width(space.xxl * 2 + space.dockInset * 2 + space.dockItemGap).testTag("floatingDock"),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.dockGlass,
            contentColor = colors.onSurface,
            border = colors.glassEdge,
            tonalElevation = space.elevation,
            shadowElevation = space.elevation,
        ) {
            Row(Modifier.padding(space.dockInset),
                horizontalArrangement = Arrangement.spacedBy(space.dockItemGap),
                verticalAlignment = Alignment.CenterVertically) {
                repeat(2) { index ->
                    val home = index == 0
                    val selected = if (home) active == sections.first() else active != null && active != sections.first()
                    val fill = if (selected) colors.primary else Color.Transparent
                    val ink = if (selected) colors.onPrimary else colors.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(fill)
                            .selectable(selected, role = Role.Button) {
                                if (home) openSection(sections.first()) else { a.pulse(); expanded = true }
                            }
                            .heightIn(min = space.touch).padding(vertical = space.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        AppIcon(if (home) navIcons.first() else Icons.Outlined.Apps, Ui.t(if (home) "今日" else "应用启动器"), modifier=Modifier.size(space.icon), tint=ink)
                    }
                }
            }
        }
    }

    private fun openSection(item: Section) {
        val route = when(item.title) { "今日" -> "home"; else -> item.title }
        if (screen != route) a.navigate(route)
    }

    @Composable private fun Tab(item: Section, active: Section?, modifier: Modifier) {
        val selected = item == active
        val spacing = MaterialTheme.spacing
        Column(modifier.selectable(selected,role = Role.Tab) {
            openSection(item)
        }.heightIn(min = spacing.touch).padding(vertical = spacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val width by animateDpAsState(if(selected) spacing.xxl else spacing.lg,label="导航选中")
            Box(Modifier.width(width).height(spacing.lg).background(
                if(selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                MaterialTheme.shapes.extraLarge),contentAlignment=Alignment.Center) {
                AppIcon(navIcons[sections.indexOf(item)],null,tint=if(selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(Ui.t(item.title),maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall,
                color=if(selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun EdgeAction(label:String,modifier:Modifier=Modifier,end:Boolean=false,enabled:Boolean=true,click:()->Unit) {
    val s=MaterialTheme.spacing
    val c=MaterialTheme.colorScheme
    Box(modifier.sizeIn(minWidth=s.touch,minHeight=s.touch).clip(MaterialTheme.shapes.small)
        .clickable(enabled=enabled,role=Role.Button,onClick=click),
        contentAlignment=if(end) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(label,style=MaterialTheme.typography.labelLarge,color=if(enabled)c.primary else c.onSurfaceVariant)
    }
}

@Composable
internal fun Entry(label: String, value: String = "", selected: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val s = MaterialTheme.spacing
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium, color = if (selected) c.secondaryContainer else Color.Transparent) {
        Row(Modifier.heightIn(min=s.touch).padding(vertical=s.xs),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start=if(selected)s.xs else s.none,end=s.xs),
                verticalArrangement=Arrangement.spacedBy(s.xs/2)) {
                Text(label,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium,color=if(selected)c.primary else c.onSurface)
                if(value.isNotBlank()) Text(value,maxLines=ENTRY_DETAIL_LINES,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium,color=c.onSurfaceVariant)
            }
            AppIcon(Icons.Outlined.ChevronRight,null,tint=c.onSurfaceVariant)
        }
    }
    HorizontalDivider(color=c.surfaceContainerHighest)
}

@Composable
internal fun Title(text: String) {
    val space = MaterialTheme.spacing
    Text(text,Modifier.padding(top = space.md,bottom = space.xs).semantics { heading() },
        style = MaterialTheme.typography.headlineSmall)
}

private fun moduleIcon(id: String) = when(id) {
    "settings" -> Icons.Outlined.Settings
    "ledger" -> Icons.Outlined.Receipt
    "notes" -> Icons.Outlined.Description
    "lookup" -> Icons.Outlined.Search
    "drive" -> Icons.Outlined.Cloud
    "pics" -> Icons.Outlined.Image
    "belongings" -> Icons.Outlined.Inventory2
    "localsend" -> Icons.Outlined.Wifi
    "share" -> Icons.Outlined.CloudUpload
    "pomodoro" -> Icons.Outlined.Timer
    "countdown" -> Icons.Outlined.Event
    "subscriptions" -> Icons.Outlined.CreditCard
    "clock" -> Icons.Outlined.Schedule
    "chat" -> Icons.Outlined.AutoAwesome
    "language" -> Icons.Outlined.Translate
    else -> Icons.Outlined.Book
}

@Composable
private fun Directory(a: MainActivity, section: Section, current: String, modifier: Modifier) {
    Column(modifier.padding(bottom=LocalDockSpace.current).verticalScroll(rememberScrollState()).padding(horizontal=MaterialTheme.spacing.gutter)) {
        if (section.title != current) Title(section.title)
        else Spacer(Modifier.height(MaterialTheme.spacing.sm))
        val s = MaterialTheme.spacing
        val c = MaterialTheme.colorScheme
        section.routes.forEach { (id, name) ->
            if (id == "chat" || id == "settings") {
                HorizontalDivider(Modifier.padding(vertical=s.xs),color=c.surfaceContainerHighest)
            }
            val symbol = moduleIcon(id)
            Surface(onClick={ if(id=="clock") FlipClock(a) else a.navigate(id) },
                shape=MaterialTheme.shapes.large,
                contentColor=c.onSurface, color=if(current==id)c.blush else c.panelGlass) {
                Row(Modifier.fillMaxWidth().heightIn(min=s.xxl).padding(horizontal=s.sm,vertical=s.xs),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(s.sm)) {
                    AppIcon(symbol,null,tint=c.primary)
                    Text(Ui.t(name),Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                    AppIcon(Icons.Outlined.ChevronRight,null,tint=c.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(s.xs))
        }
    }
}

@Composable
private fun Login(a: MainActivity) {
    var server by rememberSaveable { mutableStateOf(a.api.ORIGIN) }
    var error by remember { mutableStateOf("") }
    val space = MaterialTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(space.lg),
        verticalArrangement = Arrangement.spacedBy(space.sm)) {
        AndroidView(factory = { android.widget.ImageView(it).apply { setImageResource(R.mipmap.ic_launcher) } },
            modifier = Modifier.size(space.xxl))
        Text("Rinvo", style = MaterialTheme.typography.displayMedium)
        Text(Ui.t("连接工作台"),style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(server, { server = it; error = "" }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(Ui.t("服务器地址")) },isError = error.isNotEmpty(),
            supportingText = { Text(error.ifEmpty { Ui.t("使用 HTTPS 和 Cloudflare Access 登录") }) })
        Button(onClick = { error = a.connect(server) },modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small) { Text(Ui.t("登录 Rinvo")) }
        if (a.inbox.items().isNotEmpty()) Text(Ui.t("导入文件保留在本机，登录后可继续上传。"))
        TextButton(onClick = { a.updates.check() }) { Text(Ui.t("检查更新")+" · "+BuildConfig.VERSION_NAME) }
    }
}
