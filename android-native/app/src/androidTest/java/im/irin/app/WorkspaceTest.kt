package im.irin.app

import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class WorkspaceTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    @Test fun loginValidationAndPreferences() {
        check(Ui.resolve(0,null)=="en" && Ui.resolve(0,"es")=="en")
        check(Ui.resolve(0,"ko")=="ko" && Ui.resolve(0,"ja")=="ja" && Ui.resolve(1,"en")=="zh")
        check(Api.location(org.json.JSONObject("""{"location":null}""")).isEmpty())
        check(Api.location(org.json.JSONObject("""{"location":" null "}""")).isEmpty())
        app.onNodeWithText(Ui.t("登录 Rinvo")).assertExists()
        app.onNode(hasSetTextAction()).performTextReplacement("http://example.invalid")
        app.onNodeWithText(Ui.t("登录 Rinvo")).performClick()
        app.waitForIdle()
        app.runOnIdle {
            val a=app.activity
            check(!a.api.loggedIn())
            val shortcuts=a.getSystemService(android.content.pm.ShortcutManager::class.java).manifestShortcuts
            check(shortcuts.map { it.id }.toSet()==setOf("quick","countdown","chat","pomodoro"))
            shortcuts.forEach { check(ShortcutActivity.route(it.intent)==it.id && !it.shortLabel.isNullOrBlank()) }
            check(ShortcutActivity.route(android.content.Intent("im.irin.app.shortcut.unknown"))==null)
            val group=a.col()
            ReplyMarkdown(a,true).show(group,"# Heading\n\n**Preview**")
            check((group.getChildAt(0) as android.widget.TextView).text.toString()=="Heading")
            check((group.getChildAt(1) as android.widget.TextView).text.toString()=="Preview")
            val original=Ui.language
            try {
                for ((code,label) in mapOf("zh" to "设置","en" to "Settings","ja" to "設定","ko" to "설정")) {
                    Ui.language=code
                    check(Ui.t("设置")==label)
                }
            } finally { Ui.language=original }
        }
    }

    @Test fun sectionsAndEditors() {
        app.waitUntil(15000) { runCatching { app.onNodeWithText(Ui.t("登录 Rinvo")).assertExists() }.isSuccess }
        app.runOnIdle {
            val a=app.activity
            check(a.api.ORIGIN=="https://app.example.invalid")
            a.api.token=Api.obj("access_token","synthetic","expires_at",Long.MAX_VALUE)
            a.navigate("home")
        }
        app.onNodeWithText(Ui.t("记录这一刻…")).assertExists()
        val owner=app.activity.api
        val path="/notes/notes/synthetic"
        check(!OfflineStore.allowed("/session") && !OfflineStore.allowed("/assistant"))
        OfflineStore.save(owner,path,Api.obj("test","local"))
        app.waitUntil(10000) { OfflineStore.load(owner,path)?.optString("test") == "local" }
        val original=owner.token
        owner.token=Api.obj("access_token","other","expires_at",Long.MAX_VALUE)
        check(OfflineStore.load(owner,path)==null)
        owner.token=original
        OfflineStore.clear(owner.context,owner.scope())
        app.waitUntil(10000) { OfflineStore.load(owner,path)==null }
        fun systemBack(destination:String) {
            app.onNodeWithText(Ui.t("返回")).assertDoesNotExist()
            app.onNodeWithText(Ui.t("速记")).assertDoesNotExist()
            app.runOnIdle {
                val activity=app.activity
                check(activity.onBackPressedDispatcher.hasEnabledCallbacks()) { "No return handler on ${activity.current}" }
            }
            val active=app.runOnIdle { app.activity.hasWindowFocus() }
            if(active) {
                val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
                android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    automation.executeShellCommand("input keyevent KEYCODE_BACK")
                ).use { it.readBytes() }
            } else {
                // Global key injection targets another window when the emulator loses focus.
                app.runOnIdle { app.activity.onBackPressedDispatcher.onBackPressed() }
            }
            try {
                app.waitUntil(10000) {
                    app.activity.current==destination &&
                        app.onAllNodesWithTag("floatingDock").fetchSemanticsNodes().isNotEmpty()
                }
            } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
                val a=app.activity
                error("Back expected $destination, reached ${a.current}, focused=${a.hasWindowFocus()}, state=${a.lifecycle.currentState}")
            }
            app.waitForIdle()
        }
        fun launch(id: String) {
            app.onNodeWithContentDescription(Ui.t("应用启动器")).performClick()
            sections.drop(1).flatMap { it.routes.keys }.forEach {
                app.onNodeWithTag("launch-$it").assertExists()
            }
            app.onNodeWithTag("launch-$id").performScrollTo().performClick()
            app.onNodeWithTag("launch-$id").assertDoesNotExist()
        }
        val dock=app.onNodeWithTag("floatingDock").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val root=app.onRoot().fetchSemanticsNode().boundsInRoot
        check(dock.left>root.left && dock.right<root.right && dock.bottom<root.bottom)
        app.onNodeWithText(Ui.t("今日")).assertDoesNotExist()
        app.onNodeWithText(Ui.t("记录")).assertDoesNotExist()
        val today=app.onNodeWithContentDescription(Ui.t("今日")).assertIsSelected().fetchSemanticsNode().boundsInRoot
        val records=app.onNodeWithContentDescription(Ui.t("应用启动器")).fetchSemanticsNode().boundsInRoot
        check(records.left > today.right && today.left > dock.left && today.top > dock.top)
        app.onNodeWithText(Ui.t("智能")).assertDoesNotExist()
        app.onNodeWithContentDescription(Ui.t("导航菜单")).assertDoesNotExist()
        app.onNodeWithContentDescription(Ui.t("设置")).assertDoesNotExist()
        app.onNodeWithText(Ui.t("番茄钟")).performScrollTo().performClick()
        app.onNodeWithTag("floatingDock").assertDoesNotExist()
        app.onNode(hasText(Ui.t("短休息")) and hasClickAction()).performClick().assertIsSelected()
        systemBack("工具")
        launch("notes")
        systemBack("记录")
        app.onNodeWithText(Ui.t("日迹")).performClick()
        app.onNodeWithContentDescription(Ui.t("写日迹")).assertExists()
        app.onNodeWithText(Ui.t("搜索日迹")).assertIsDisplayed()
        app.onNodeWithContentDescription(Ui.t("日历")).assertIsDisplayed()
        app.onNodeWithText(Ui.t("日迹")).assertIsDisplayed()
        launch("drive")
        app.onNodeWithText(Ui.t("云盘")).assertExists()
        launch("chat")
        app.onNodeWithContentDescription(Ui.t("附加功能")).performClick()
        app.onNodeWithText(Ui.t("语音输入")).assertIsDisplayed()
        app.onNodeWithText(Ui.t("粘贴文本")).assertIsDisplayed()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        app.waitForIdle()
        val composer=app.onNodeWithTag("assistantComposer").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        check(composer.bottom<=app.onNodeWithTag("floatingDock").fetchSemanticsNode().boundsInRoot.top)
        systemBack("工具")
        app.onNodeWithText(Ui.t("查词")).assertExists()
        app.onNodeWithText(Ui.t("设置")).performScrollTo().performClick()
        app.onNodeWithText(Ui.t("壁纸强调色")).assertExists()
        systemBack("工具")
        app.onNodeWithText(Ui.t("翻译")).performScrollTo().performClick()
        fun bounds(tag:String)=app.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val pair=bounds("languagePair")
        val header=bounds("pageHeader")
        check(header.left==root.left && header.right==root.right && header.bottom<=pair.top)
        app.onNodeWithText(Ui.t("翻译")).assertIsDisplayed()
        app.onNodeWithContentDescription(Ui.t("收藏夹")).assertIsDisplayed()
        val composerBox=bounds("assistantComposer")
        val dockBox=bounds("floatingDock")
        check(pair.left==composerBox.left && pair.right==composerBox.right)
        check(dockBox.width < pair.width && kotlin.math.abs(pair.center.x - dockBox.center.x) <= 1f)
        val source=bounds("sourceChoice")
        val target=bounds("targetChoice")
        check(source.top==target.top && kotlin.math.abs(source.width-target.width)<=1f)
        app.onNodeWithContentDescription(Ui.t("交换语言")).assertIsDisplayed()
        systemBack("工具")
        app.runOnIdle { app.activity.modules.diaryEdit(null) }
        app.onNodeWithText(Ui.t("保存")).assertExists()
        val sheet=app.onNodeWithTag("compactSheet").fetchSemanticsNode().boundsInRoot
        check(sheet.height < root.height && sheet.top > 0f)
        app.onNodeWithText(Ui.t("关闭")).performClick()
        app.waitForIdle()
        app.runOnIdle {
            val a=app.activity
            val preview=androidx.compose.ui.platform.ComposeView(a)
            preview.setContent {
                im.irin.app.ui.theme.RinvoTheme {
                    Row(Modifier.fillMaxWidth()) {
                        HostingTile(Modifier.weight(1f).testTag("videoSlot"),"IMG_20270101_170523.mp4",true,false,{}) {}
                        HostingTile(Modifier.weight(1f).testTag("liveSlot"),"IMG_20270101_170523.jpg",false,true,{}) {
                            it.setImageBitmap(android.graphics.Bitmap.createBitmap(1200,240,android.graphics.Bitmap.Config.ARGB_8888))
                        }
                    }
                }
            }
            EditorialDialog(a).apply { editor("托管",preview,"",Runnable {});show() }
        }
        val left=app.onNodeWithTag("videoSlot").fetchSemanticsNode().boundsInRoot
        val right=app.onNodeWithTag("liveSlot").fetchSemanticsNode().boundsInRoot
        check(left.right<=right.left && right.right<=root.right && kotlin.math.abs(left.height-right.height)<=1f)
        app.onNodeWithText(Ui.t("关闭")).performClick()
        app.waitForIdle()
        app.runOnIdle { app.activity.modules.noteEdit(null) }
        app.onNodeWithText(Ui.t("预览")).assertExists()
        app.onNodeWithText(Ui.t("关闭")).performClick()
        app.waitForIdle()
        app.runOnIdle {
            val host=app.activity
            val preview=androidx.compose.ui.platform.ComposeView(host)
            preview.setContent {
                val density=androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density,1.6f)
                ) {
                    im.irin.app.ui.theme.RinvoTheme(dark=true) {
                        check(androidx.compose.material3.MaterialTheme.typography.titleMedium.fontFeatureSettings=="tnum")
                        androidx.compose.foundation.layout.Column {
                            Entry("标题".repeat(90),"非常长的说明".repeat(50)) {}
                            SummaryStrip("支出" to "¥123,456.78","收入" to "¥987,654.32")
                        }
                    }
                }
            }
            EditorialDialog(host).apply { editor("排版",preview,"",Runnable {});show() }
        }
        val expense=bounds("compactSheet")
        val out=app.onNodeWithText("¥123,456.78",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val income=app.onNodeWithText("¥987,654.32",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        check(out.left>=expense.left && income.right<=expense.right && out.bottom<=income.top)
        app.onNodeWithText(Ui.t("关闭")).performClick()
        app.waitForIdle()
        val host=app.activity
        val initialIntent=android.content.Intent(host.intent)
        val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shell(cmd:String)=android.os.ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(cmd)
        ).bufferedReader().use { it.readText() }
        for (page in listOf("countdown","pomodoro","chat","quick")) {
            val result=shell("am start -W -f 0x10008000 -n im.irin.app/.ShortcutActivity -a im.irin.app.shortcut.$page")
            val targetPage=if(page=="quick") "home" else page
            try {
                app.waitUntil(10000) { host.current == targetPage }
            } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
                val state=shell("dumpsys activity activities").lineSequence()
                    .filter { "mResumedActivity" in it || "im.irin.app/" in it }.take(12).joinToString()
                error("Shortcut $page expected $targetPage, got ${host.current}, signed in=${host.api.loggedIn()}, result=$result, state=$state")
            }
            app.waitForIdle()
            check(initialIntent.filterEquals(host.intent))
        }
        app.onNodeWithText(Ui.t("智能记录")).assertExists()
        app.onNodeWithText(Ui.t("关闭")).performClick()
        app.waitForIdle()
    }
}
