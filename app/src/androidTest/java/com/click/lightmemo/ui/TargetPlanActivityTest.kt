package com.click.lightmemo.ui

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.PlannedTargetDay
import com.click.lightmemo.data.TargetPlanSchedule
import com.click.lightmemo.network.FoodChatMessage
import com.click.lightmemo.network.FoodChatQuestion
import com.click.lightmemo.ui.screens.ChatBubble
import com.click.lightmemo.ui.screens.AssistantChatInput
import com.click.lightmemo.ui.screens.FoodChatContent
import com.click.lightmemo.ui.secondary.CalorieTargetActivity
import com.click.lightmemo.ui.secondary.TargetPlanActivity
import com.click.lightmemo.ui.theme.FoodTheme
import com.click.lightmemo.viewmodel.AddFoodUiState
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TargetPlanActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation

    @Test fun planOptionConfirmIsVisibleAndDisabledUntilAnAnswerIsSelected() {
        val app = instrumentation.targetContext.applicationContext
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val answer = AtomicReference<String>()
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        Box(Modifier.fillMaxSize().padding(16.dp)) {
                            ChatBubble(
                                text = "先确定训练频率。",
                                fromUser = false,
                                question = "每周训练几次？",
                                answerOptions = listOf("两次", "三次"),
                                optionsEnabled = true,
                                onOption = { answer.set(it) },
                                spacedMessageText = true,
                            )
                        }
                    }
                }
            }
            assertFalse(waitForText("确认选择").isEnabled)
            click("两次")
            click("确认选择")
            assertEquals("两次", waitFor("已提交选项") { answer.get() })
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun foodRecognitionUsesTheSameConfirmIconForPortionOptions() {
        val app = instrumentation.targetContext.applicationContext
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val answer = AtomicReference<String>()
        val question = FoodChatQuestion("米饭大约吃了多少？", listOf("半碗", "一碗"))
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        FoodChatContent(
                            padding = PaddingValues(),
                            state = AddFoodUiState(chatMessages = listOf(
                                FoodChatMessage("吃了米饭", fromUser = true),
                                FoodChatMessage("还需要确认份量。", fromUser = false, question = question),
                            )),
                            configured = true,
                            onInputChange = {},
                            onSend = {},
                            onOption = { answer.set(it) },
                            onSupplement = {},
                            onRetry = {},
                            onRecognize = {},
                        )
                    }
                }
            }
            assertFalse(waitForText("确认选择").isEnabled)
            waitForText("记不清，按常见份量估算")
            waitForText("自行输入")
            click("半碗")
            assertNull(answer.get())
            click("确认选择")
            assertEquals("半碗", waitFor("已提交份量") { answer.get() })
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun stopReplacesSendInTheComposerEvenWithNoInput() {
        val app = instrumentation.targetContext.applicationContext
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val sending = mutableStateOf(true)
        val sent = AtomicBoolean(false)
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        AssistantChatInput(
                            input = "",
                            label = "输入饮食目标或回复",
                            enabled = !sending.value,
                            onInputChange = {},
                            onSend = { sent.set(true) },
                            modifier = Modifier.padding(top = 32.dp),
                            floating = true,
                            onStop = if (sending.value) ({ sending.value = false }) else null,
                        )
                    }
                }
            }
            val stopBounds = waitForText("停止生成").bounds()
            click("停止生成")
            val sendBounds = waitForText("发送").bounds()
            assertTrue(stopBounds.contains(sendBounds))
            tap(sendBounds)
            assertFalse(sent.get())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun externalPlanWithoutApiCanBePreviewedCancelledAppliedAndPaused() = runBlocking {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val repository = app.settingsRepository
        val backup = repository.exportBackupJson()
        val clean = JSONObject(backup.getJSONObject("settings").toString()).apply {
            remove("targetPlan")
            val presets = getJSONArray("apiPresets")
            for (index in 0 until presets.length()) presets.getJSONObject(index).put("apiKey", "")
        }
        repository.importBackupJson(clean, backup.getJSONArray("foodPresets"))
        val date = LocalDate.now()
        val epoch = date.toEpochDay()
        val text = """
            {"schemaVersion":1,"startDate":"$date","endDate":"$date","days":[
              {"date":"$date","label":"训练日","caloriesKcal":2100,"proteinG":130,"fatG":68,"carbsG":242}
            ]}
        """.trimIndent()
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click("进阶目标")
            val calendar = waitForText("月视图").bounds()
            val targets = waitForText("热量").bounds()
            val planButton = waitForText("AI 制定计划")
            val planAction = planButton.bounds()
            val calendarWindow = planButton.windowId
            assertTrue(calendar.bottom < targets.top && targets.bottom < planAction.top)
            click("AI 制定计划")
            waitForText("未配置 AI")
            assertFalse(nodes(automation.rootInActiveWindow).any { it.isVisibleToUser && it.text?.toString() == "进阶目标" })
            click("使用外部 AI")
            val intro = waitForText("用自己的 AI 制定计划")
            assertNotEquals(calendarWindow, intro.windowId)
            val back = waitForText("返回").bounds()
            val title = waitFor("外部 AI 的展开标题") {
                nodes(automation.rootInActiveWindow)
                    .firstOrNull { it.matches("外部 AI") && it.bounds().top >= back.bottom }
            }
            val density = app.resources.displayMetrics.density
            assertTrue(intro.bounds().top - title.bounds().bottom >= (28 * density).toInt())
            assertTrue(intro.bounds().bottom < waitForText("导出计划资料").bounds().top)
            assertTrue(intro.bounds().bottom < waitForText("粘贴 AI 计划").bounds().top)
            click("导出计划资料")
            click("生成 Markdown 资料")
            waitForText("复制开场白")
            goBack()
            waitForText("生成 Markdown 资料")
            goBack()
            click("粘贴 AI 计划")
            enterText(text)
            click("预览计划")
            waitForText("应用并启用计划")
            assertEquals(TargetPlanSchedule(), repository.settings.first().targetPlan)
            click("返回修改")
            waitForText("预览计划")
            assertEquals(TargetPlanSchedule(), repository.settings.first().targetPlan)
            click("预览计划")
            click("应用并启用计划")
            assertEquals(calendarWindow, waitForText("暂停计划").windowId)
            assertEquals(2100f, repository.settings.first().targetPlan.activeDay(epoch)?.caloriesKcal)
            click("一般目标")
            waitForText("保存目标")
            click("进阶目标")
            assertEquals(2100f, repository.settings.first().targetPlan.activeDay(epoch)?.caloriesKcal)
            click("暂停计划")
            waitForText("继续计划")
            assertNull(repository.settings.first().targetPlan.activeDay(epoch))
            click("继续计划")
            waitForText("暂停计划")
            assertEquals(2100f, repository.settings.first().targetPlan.activeDay(epoch)?.caloriesKcal)
            click("月视图")
            click("周视图")
            click("编辑当天")
            enterText("手动训练日")
            click("保存当天")
            waitForText("手动训练日 · 手动")
            click("使用外部 AI")
            click("粘贴 AI 计划")
            click("预览计划")
            waitForText("保留手动 1")
            click("应用计划")
            waitForText("手动训练日 · 手动")
            assertTrue(repository.settings.first().targetPlan.days.getValue(epoch).manuallyEdited)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            repository.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
        }
    }

    @Test fun existingPlanDayFillsAnEditableDraftAndOnlySavesTheSelectedDate() = runBlocking {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val repository = app.settingsRepository
        val backup = repository.exportBackupJson()
        val today = LocalDate.now()
        val sourceDate = today.minusDays(1)
        val source = PlannedTargetDay(sourceDate.toString(), "常规训练日", 2185f, 135.5f, 67f, 260f)
        val original = PlannedTargetDay(today.toString(), "原休息日", 1800f, 110f, 60f, 205f)
        val clean = JSONObject(backup.getJSONObject("settings").toString()).apply { remove("targetPlan") }
        repository.importBackupJson(clean, backup.getJSONArray("foodPresets"))
        repository.saveTargetPlanDay(source)
        repository.saveTargetPlanDay(original)
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click("进阶目标")
            click("编辑当天")
            click("复用已有目标")
            click("一般目标")
            waitForRadioSelection("一般目标", selected = true)
            click("确定")
            waitFor("原标签") { editable()?.takeIf { it.text?.toString() == original.label } }

            click("复用已有目标")
            click(source.label)
            waitForRadioSelection(source.label, selected = true)
            waitForRadioSelection("一般目标", selected = false)
            click("确定")
            waitFor("复用后的标签") { editable()?.takeIf { it.text?.toString() == source.label } }
            assertEquals(original, repository.settings.first().targetPlan.days.getValue(today.toEpochDay()).day)
            enterText("临时训练日")
            click("复用已有目标")
            click(source.label)
            click("取消")
            waitFor("修改后的标签") { editable()?.takeIf { it.text?.toString() == "临时训练日" } }
            click("保存当天")
            waitForText("沿用一般目标 · 临时训练日 · 手动")

            val saved = repository.settings.first().targetPlan.days
            assertEquals(source.copy(date = today.toString(), label = "临时训练日"), saved.getValue(today.toEpochDay()).day)
            assertTrue(saved.getValue(today.toEpochDay()).manuallyEdited)
            assertEquals(source, saved.getValue(sourceDate.toEpochDay()).day)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            repository.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
        }
    }

    @Test fun planChatRetainsInputAcrossNativeDetailPages(): Unit = runBlocking {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val repository = app.settingsRepository
        val backup = repository.exportBackupJson()
        val configured = JSONObject(backup.getJSONObject("settings").toString()).apply {
            val presets = getJSONArray("apiPresets")
            for (index in 0 until presets.length()) {
                presets.getJSONObject(index).put("apiKey", "ui-test-placeholder")
            }
        }
        repository.importBackupJson(configured, backup.getJSONArray("foodPresets"))
        val root = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click("进阶目标")
            val rootWindow = waitForText("进阶目标").windowId
            click("AI 制定计划")
            val setupWindow = waitForText("进入计划对话").windowId
            assertNotEquals(rootWindow, setupWindow)
            click("进入计划对话")
            val chatWindow = waitForText("新计划范围").windowId
            assertNotEquals(setupWindow, chatWindow)
            val restingComposer = waitFor("输入框") { editable() }.bounds()
            val field = waitFor("输入框") { editable() }
            assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            waitFor("键盘弹出") {
                editable()?.bounds()?.takeIf { imeVisible() && it.bottom < restingComposer.bottom }
            }
            goBack()
            waitFor("输入框回到导航栏上方") {
                editable()?.bounds()?.takeIf { !imeVisible() && it == restingComposer }
            }
            enterText("训练日想多吃一点")
            click("新计划范围")
            waitForText("进入计划对话")
            goBack()
            assertEquals(chatWindow, waitForText("训练日想多吃一点").windowId)
            click("返回")
            assertEquals(rootWindow, waitForText("进阶目标").windowId)
            click("AI 制定计划")
            waitForText("训练日想多吃一点")
        } finally {
            instrumentation.runOnMainSync { root.finishAndRemoveTask() }
            repository.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
        }
    }

    private fun goBack() {
        assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        instrumentation.waitForIdleSync()
    }

    private fun click(text: String) {
        val node = waitFor(text) {
            nodes(automation.rootInActiveWindow)
                .firstNotNullOfOrNull { if (it.matches(text)) clickable(it) else null }
        }
        assertTrue("无法点击 $text", node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun clickable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        return if (node.isClickable && node.isEnabled) node else clickable(node.parent)
    }

    private fun waitForText(text: String) = waitFor(text) {
        nodes(automation.rootInActiveWindow).firstOrNull { it.matches(text) }
    }

    @Suppress("DEPRECATION")
    private fun waitForRadioSelection(label: String, selected: Boolean) = waitFor("$label 的单选状态为 $selected") {
        nodes(automation.rootInActiveWindow)
            .firstOrNull { it.matches(label) }
            ?.let { generateSequence(it) { node -> node.parent }.firstOrNull { node -> node.isCheckable } }
            ?.takeIf { it.isChecked == selected }
    }

    private fun AccessibilityNodeInfo.matches(label: String): Boolean =
        isVisibleToUser && (text?.toString() == label || contentDescription?.toString() == label)

    private fun AccessibilityNodeInfo.bounds(): Rect = Rect().also(::getBoundsInScreen)

    private fun tap(bounds: Rect) {
        val downTime = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0).let { event ->
                try {
                    instrumentation.sendPointerSync(event)
                } finally {
                    event.recycle()
                }
            }
        }
        instrumentation.waitForIdleSync()
    }

    private fun editable() = nodes(automation.rootInActiveWindow).firstOrNull { it.isEditable && it.isVisibleToUser }

    private fun imeVisible(): Boolean {
        var visible = false
        instrumentation.runOnMainSync {
            val chat = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<TargetPlanActivity>().firstOrNull()
            visible = chat?.window?.decorView?.let(ViewCompat::getRootWindowInsets)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        return visible
    }

    private fun enterText(value: String) {
        val edit = waitFor("可编辑输入框", ::editable)
        assertTrue(edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
    }

    private fun nodes(node: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
        if (node != null) {
            yield(node)
            for (index in 0 until node.childCount) yieldAll(nodes(node.getChild(index)))
        }
    }

    private fun <T : Any> waitFor(label: String, probe: () -> T?): T {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            // Reused Compose nodes can outlive their rendered text in UiAutomation's cache.
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            probe()?.let { return it }
            SystemClock.sleep(100)
        }
        val visible = nodes(automation.rootInActiveWindow)
            .mapNotNull { it.text ?: it.contentDescription }.take(45).joinToString("，")
        error("界面元素未找到：$label。当前文字：$visible")
    }
}
