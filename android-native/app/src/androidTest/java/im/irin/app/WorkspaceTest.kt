package im.irin.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class WorkspaceTest {
    @get:Rule val app = createAndroidComposeRule<MainActivity>()

    @Test fun loginValidationAndPreferences() {
        app.onNodeWithText("登录 Rinvo").assertExists()
        app.onNode(hasSetTextAction()).performTextReplacement("http://example.invalid")
        app.onNodeWithText("登录 Rinvo").performClick()
        app.waitForIdle()
        app.runOnIdle { check(!app.activity.api.loggedIn()) }
    }

    @Test fun sectionsAndEditors() {
        app.waitUntil(15000) { runCatching { app.onNodeWithText("登录 Rinvo").assertExists() }.isSuccess }
        app.runOnIdle {
            val a=app.activity
            check(a.api.ORIGIN=="https://app.example.invalid")
            a.api.token=Api.obj("access_token","synthetic","expires_at",Long.MAX_VALUE)
            a.navigate("记录")
        }
        app.onNodeWithText("日迹").assertExists()
        app.onNodeWithText("空间").performClick()
        app.onNodeWithText("云盘").assertExists()
        app.onNodeWithText("工具").performClick()
        app.onNodeWithText("翻页时钟").assertExists()
        app.onNodeWithText("智能").performClick()
        app.onNodeWithText("查词").assertExists()
        app.onNodeWithContentDescription("设置").performClick()
        app.onNodeWithText("壁纸强调色").assertExists()
        app.onNodeWithText("返回").performClick()
        app.onNodeWithText("翻译").assertExists()
        app.runOnIdle { app.activity.modules.diaryEdit(null) }
        app.onNodeWithText("保存").assertExists()
        app.onNodeWithText("关闭").performClick()
        app.waitForIdle()
        app.runOnIdle { app.activity.modules.noteEdit(null) }
        app.onNodeWithText("预览").assertExists()
        app.onNodeWithText("关闭").performClick()
        app.waitForIdle()
    }
}
