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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.viewmodel.compose.viewModel
import com.click.lightmemo.R
import com.click.lightmemo.ui.screens.ConversationPopup
import com.click.lightmemo.ui.screens.rememberConversationMenuState
import com.click.lightmemo.ui.screens.ConversationMenu
import com.click.lightmemo.FoodApp
import com.click.lightmemo.MainActivity
import com.click.lightmemo.data.ApiPreset
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.network.FoodRecognitionClient
import com.click.lightmemo.ui.basic.rememberSharedScrollBehavior
import com.click.lightmemo.ui.screens.AssistantScreen
import com.click.lightmemo.ui.screens.AssistantThread
import com.click.lightmemo.ui.screens.AssistantQuery
import com.click.lightmemo.ui.screens.QueryKind
import com.click.lightmemo.ui.screens.Turn
import com.click.lightmemo.ui.screens.statsCard
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Pipe
import okio.buffer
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

    @Test fun assistantCardScreenshots(): Unit = runBlocking {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val repo = app.settingsRepository
        val original = repo.settings.first()
        if (original.apiKey.isBlank()) repo.updateActiveApiKey("ui-test-placeholder")
        val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun capture(name: String) {
            automation.waitForIdle(600, 4000)
            val image = requireNotNull(automation.takeScreenshot())
            try {
                java.io.File(app.cacheDir, "$name.png").outputStream().use {
                    check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally {
                image.recycle()
            }
        }
        try {
            tap(waitForText("助手").bounds())
            waitForGreeting()
            click("展开快捷菜单")
            click("吃什么")
            waitForText("记录")
            waitForText("查看详情")
            assertTrue(waitForText("查看详情").bounds().centerX() > waitForText("喜欢").bounds().centerX())
            capture("recommendation")
            click("换一个")
            waitFor("另一道菜") {
                val thread = androidx.lifecycle.ViewModelProvider(activity)[AssistantThread::class.java]
                val dishes = thread.turns.mapNotNull { it.card?.preset?.name }
                true.takeIf { dishes.size >= 2 && dishes.last() != dishes[dishes.lastIndex - 1] }
            }
            click("对话菜单")
            click("新对话")
            waitForGreeting()
            val start = LocalDate.of(2026, 12, 21).toEpochDay()
            val week = AssistantQuery(QueryKind.STATS, start, start + 6)
            val sample = com.click.lightmemo.viewmodel.StatsViewModel.StatsUiState(
                loggedDays = 7, daysHitTarget = 5, daysOverTarget = 2, averageKcal = 1943.0,
                averageNutrition = com.click.lightmemo.domain.Nutrition(1943.0, 116.0, 202.0, 72.0),
                mealCalories = mapOf(com.click.lightmemo.domain.MealType.DINNER to 5300.0),
            )
            instrumentation.runOnMainSync {
                val thread = androidx.lifecycle.ViewModelProvider(activity)[AssistantThread::class.java]
                thread.turns.addAll(listOf(Turn(request = "统计"), Turn(card = statsCard(week, sample, emptyList()))))
            }
            waitForText("1943")
            waitForText("目标内 5 天")
            waitForText("超出 2 天")
            assertTrue(waitForText("晚餐的热量占比最高。").bounds().bottom < waitForText("饮食统计").bounds().top)
            capture("statistics")
            val question = "最近五天晚餐怎么样"
            val query = requireNotNull(com.click.lightmemo.ui.screens.assistantQuery(
                question, LocalDate.ofEpochDay(week.end), week))
            val meals = listOf(720, 674, 676, 1327, 970).mapIndexed { i, kcal ->
                com.click.lightmemo.domain.FoodLog(name = "测试晚餐", grams = 400.0,
                    mealType = com.click.lightmemo.domain.MealType.DINNER,
                    nutrition = com.click.lightmemo.domain.Nutrition(kcal.toDouble(), 38.0, 97.0, 37.0),
                    dateEpochDay = query.start + i)
            }
            instrumentation.runOnMainSync {
                val thread = androidx.lifecycle.ViewModelProvider(activity)[AssistantThread::class.java]
                thread.turns.addAll(listOf(Turn(request = question),
                    Turn(card = statsCard(query, sample.copy(elapsedDays = 5), meals))))
            }
            waitForText("873")
            waitForText("晚餐分析")
            capture("dinner")
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            if (original.apiKey.isBlank()) repo.updateActiveApiKey("")
        }
    }

    @Test fun longHistoryOpensAtFirstMessageAfterLeavingTheBottom() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val directory = java.io.File(app.noBackupFilesDir, "assistant").apply { mkdirs() }
        val history = java.io.File.createTempFile("history", ".json", directory)
        val messages = (1..60).joinToString(",") {
            """{"food":{"text":"历史消息$it","fromUser":${it % 2 == 1}}}"""
        }
        history.writeText("长对话测试\n" +
            """{"turns":[$messages],"foodCount":60,"planCount":0,"summary":"","ready":false,"planning":false}""")
        val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            tap(waitForText("助手").bounds())
            waitForGreeting()
            repeat(2) {
                click("对话菜单")
                click("长对话测试")
                waitForText("回到底部")
                automation.waitForIdle(300, 3000)
                waitForText("历史消息1")
                click("回到底部")
                waitForText("历史消息60")
                click("对话菜单")
                click("新对话")
                waitForGreeting()
            }
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            history.delete()
        }
    }

    @Test fun compactAssistantHeaderSurvivesConversationAndTabSwitches() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun tab(title: String) {
            val button = waitFor("底部导航$title") {
                nodes(automation.rootInActiveWindow).filter { it.matches(title) }.maxByOrNull { it.bounds().bottom }
            }
            tap(button.bounds())
        }
        fun checkCompact() {
            automation.waitForIdle(300, 3000)
            val menu = waitForText("对话菜单").bounds()
            waitFor("切换后助手保持小标题") {
                nodes(automation.rootInActiveWindow).firstOrNull {
                    it.matches("饮食助手") && it.bounds().centerY() in menu.top..menu.bottom
                }
            }
        }
        try {
            tab("助手")
            val label = waitForGreeting().bounds()
            fun swipeUp(x: Float, y: Float, distance: Float) {
                val down = SystemClock.uptimeMillis()
                for (step in 0..12) {
                    val action = when (step) {
                        0 -> MotionEvent.ACTION_DOWN
                        12 -> MotionEvent.ACTION_UP
                        else -> MotionEvent.ACTION_MOVE
                    }
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        x, y - step * distance / 12f, 0)
                    try { instrumentation.sendPointerSync(event) } finally { event.recycle() }
                    SystemClock.sleep(16)
                }
            }
            swipeUp(label.exactCenterX(), label.exactCenterY(), label.height() * 5.4f)
            checkCompact()
            click("对话菜单")
            click("新对话")
            checkCompact()
            val row = waitForText("对话菜单").bounds()
            val metrics = app.resources.displayMetrics
            fun checkHeader(title: String, compact: Boolean) {
                automation.waitForIdle(300, 3000)
                waitFor("$title compact=$compact") {
                    nodes(automation.rootInActiveWindow).firstOrNull {
                        val y = it.bounds().centerY()
                        it.matches(title) && y in row.top..(row.bottom + row.height() * 2) &&
                            (y <= row.bottom) == compact
                    }
                }
            }
            tab("今日")
            checkHeader("今日", false)
            swipeUp(metrics.widthPixels / 2f, metrics.heightPixels * 0.65f, 48f * metrics.density)
            checkHeader("今日", true)
            tab("统计")
            checkHeader("统计", false)
            tab("今日")
            checkHeader("今日", true)
            tab("统计")
            checkHeader("统计", false)
            waitFor("离开助手") { true.takeIf { nodes(automation.rootInActiveWindow).none { it.matches("对话菜单") } } }
            tab("助手")
            checkCompact()
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        }
    }

    @Test fun assistantKeepsDraftAcrossFullScreenDishesAndBothBackActions(): Unit = runBlocking {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val repo = app.settingsRepository
        val original = repo.settings.first()
        try {
            repo.updateGlassEffectsEnabled(true)
            if (original.apiKey.isBlank()) repo.updateActiveApiKey("ui-test-placeholder")
            val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                tap(waitForText("助手").bounds())
                val example = "帮我记录今天的早餐"
                val heading = waitForGreeting().bounds()
                waitFor("助手大标题位于菜单下方") {
                    val menuBottom = waitForText("对话菜单").bounds().bottom
                    nodes(automation.rootInActiveWindow).firstOrNull {
                        it.matches("饮食助手") && it.bounds().top >= menuBottom && it.bounds().bottom < heading.top
                    }
                }
                val subtitle = waitForText("记录饮食、分析营养，或一起规划下一餐。").bounds()
                assertEquals(heading.left, subtitle.left)
                val exampleButton = requireNotNull(clickable(waitForText(example)))
                assertEquals(exampleButton.bounds().left, heading.left)
                val restingField = waitFor("输入框") { editable() }.bounds()
                val initialWidth = restingField.width()
                val navigationTop = waitForText("助手").bounds().top
                click("展开快捷菜单")
                waitForText("吃什么")
                waitFor("展开输入框") { editable()?.takeIf { it.bounds().width() > initialWidth } }
                tap(requireNotNull(editable()).bounds())
                waitFor("点击输入框隐藏快捷按钮") {
                    true.takeIf { nodes(automation.rootInActiveWindow).none { it.matches("吃什么") } }
                }
                goBack()
                waitFor("收起输入框") { editable()?.takeIf { it.bounds().width() == initialWidth } }
                click(example)
                waitFor("示例光标位于末尾") {
                    editable()?.takeIf {
                        it.text?.toString() == example && it.textSelectionStart == example.length &&
                            it.textSelectionEnd == example.length
                    }
                }
                waitFor("输入框随键盘上移，导航栏留在屏幕底部") {
                    val field = editable()?.bounds() ?: return@waitFor null
                    true.takeIf {
                        field.bottom < restingField.top && nodes(automation.rootInActiveWindow).none {
                            it.matches("助手") && it.bounds().top < navigationTop
                        }
                    }
                }
                click("展开快捷菜单")
                click("吃什么")
                waitForText("记录")
                click("记录")
                waitForText("记录饮食")
                click("取消")
                click("喜欢")
                waitForText("已喜欢")
                click("已喜欢")
                waitForText("喜欢")
                click("换一个")
                waitFor("新推荐") {
                    true.takeIf { nodes(automation.rootInActiveWindow).count { it.matches("记录") } >= 2 }
                }
                repeat(2) { index ->
                    click("查看详情")
                    waitForText("随便吃")
                    assertFalse(nodes(automation.rootInActiveWindow).any { it.matches("助手") })
                    if (index == 0) click("返回") else goBack()
                    waitFor<AccessibilityNodeInfo>("保留助手草稿") { editable()?.takeIf { it.text?.toString() == example } }
                }
                click("对话菜单")
                waitForText("新对话")
                goBack()
                waitFor("关闭菜单后保留原对话") {
                    editable()?.takeIf { it.text?.toString() == example && nodes(automation.rootInActiveWindow).none { node -> node.matches("新对话") } }
                }
                click("对话菜单")
                click("新对话")
                waitFor<AccessibilityNodeInfo>("清空草稿") { editable()?.takeIf { it.text.isNullOrEmpty() } }
                click("展开快捷菜单")
                val shortcut = waitForText("吃什么").bounds()
                val stats = waitFor("统计快捷按钮") {
                    nodes(automation.rootInActiveWindow).firstOrNull {
                        it.matches("统计") && it.bounds().centerY() in shortcut.top..shortcut.bottom
                    }
                }
                tap(stats.bounds())
                click("查看完整统计")
                waitForText("展开月视图")
                tap(waitForText("助手").bounds())
                waitForText("查看完整统计")
                click("对话菜单")
                click("新对话")
                waitForGreeting()
                click("展开快捷菜单")
                click("制定计划")
                waitForText("输入目标、日期或回复…")
                waitFor("对话隐藏快捷入口") {
                    true.takeIf { nodes(automation.rootInActiveWindow).none { it.matches("我的计划") || it.matches("吃什么") } }
                }
                assertFalse(nodes(automation.rootInActiveWindow).any { it.matches("开始日期") })
                Unit
            } finally {
                instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            }
        } finally {
            repo.updateGlassEffectsEnabled(original.glassEffectsEnabled)
            if (original.apiKey.isBlank()) repo.updateActiveApiKey("")
        }
    }

    @Test fun conversationPopupKeepsNewChatAboveThreeScrollableRows() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        val thread: AssistantThread = viewModel()
                        val menu = rememberConversationMenuState()
                        androidx.compose.runtime.LaunchedEffect(thread) {
                            thread.recent = (1..10).map { it.toString() to "最近对话$it" }
                            androidx.compose.runtime.withFrameNanos { }
                            menu.expanded = true
                        }
                        Box(Modifier.fillMaxSize()) {
                            Box(Modifier.align(androidx.compose.ui.Alignment.TopEnd).padding(top = 48.dp)) {
                                ConversationMenu(menu, thread, viewModel(),
                                    com.kyant.backdrop.backdrops.rememberLayerBackdrop(), 0f, 0f)
                            }
                            ConversationPopup(menu, thread, viewModel(), null)
                        }
                    }
                }
            }
            waitForText("最近对话3")
            automation.waitForIdle(300, 3000)
            val header = requireNotNull(clickable(waitForText("新对话"))).bounds()
            val list = waitFor("最近对话列表") {
                generateSequence(waitForText("最近对话2")) { it.parent }.firstOrNull { it.isScrollable }
            }
            assertFalse(nodes(automation.rootInActiveWindow).any { it.isVisibleToUser && it.matches("最近对话4") })
            assertTrue(list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
            waitForText("最近对话5")
            automation.waitForIdle(300, 3000)
            val afterScroll = requireNotNull(clickable(waitForText("新对话"))).bounds()
            // The spring can still be rounding the panel width by a pixel.
            assertEquals(header.top, afterScroll.top)
            assertEquals(header.bottom, afterScroll.bottom)
            assertTrue(kotlin.math.abs(header.left - afterScroll.left) <= 1)
            goBack()
            waitForText("对话菜单")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun sendCommand(command: String) {
        automation.waitForIdle(350, 3000)
        enterText(command)
        waitForText(command)
        automation.waitForIdle(250, 2000)
        click("发送")
    }

    @Test fun assistantReportCommands() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            tap(waitForText("助手").bounds())
            waitForGreeting()
            sendCommand("本周饮食周报")
            waitForText("每日摄入")
            sendCommand("上一周")
            sendCommand("午餐对比")
            waitForText("餐次明细")
            sendCommand("对比前7天")
            sendCommand("本周计划执行")
            waitForText("计划执行")
            sendCommand("今天营养缺口")
            waitForText("营养缺口")
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        }
    }

    @Test fun assistantDraftAdjustsAndSwapsBeforeSaving() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            fun answer(json: String) = """{"choices":[{"message":{"content":${JSONObject.quote(json)}}}]}""".toResponseBody()
            val body = answer("""{"reply":"整理完成","summary":"米饭150克，鸡胸肉120克","ready":true}""")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body).build()
        }.build()
        val client = FoodRecognitionClient(httpClient = http)
        val settings = AppSettings(apiPresets = listOf(ApiPreset(apiKey = "test", baseUrl = "https://example.test")))
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        val thread: AssistantThread = viewModel {
                            AssistantThread(app, client, java.io.File(app.cacheDir, "assistant-swap-test"))
                        }
                        val owner = androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner(parent = null)
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner provides owner,
                        ) {
                            top.yukonga.miuix.kmp.basic.Scaffold {
                                AssistantScreen(thread, viewModel(), viewModel(), settings,
                                    PaddingValues(vertical = 48.dp), rememberLazyListState(), covered = false,
                                    stats = viewModel(), onStats = { _, _ -> }, onDishes = {}, onDetail = {}, onFood = {},
                                    inputBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop())
                            }
                        }
                    }
                }
            }
            waitForGreeting()
            automation.waitForIdle(400, 3000)
            enterText("午餐吃了米饭和鸡胸肉")
            waitForText("午餐吃了米饭和鸡胸肉")
            click("发送")
            waitForText("372")
            sendCommand("米饭改成75克")
            waitForText("285")
            sendCommand("替换米饭")
            waitForText("应用到本餐")
            sendCommand("换一个")
            automation.waitForIdle(400, 2000)
            click("应用到本餐")
            automation.waitForIdle(300, 2000)
            waitForText("确认记录")
            instrumentation.runOnMainSync {
                val thread = androidx.lifecycle.ViewModelProvider(activity)[AssistantThread::class.java]
                val draft = requireNotNull(thread.draft)
                assertTrue(draft.items.first().food.name != "米饭")
                assertTrue(kotlin.math.abs(draft.calories - 285) < 4)
            }
            // Persistence checks run only on a disposable emulator, never in the default device suite.
            if (InstrumentationRegistry.getArguments().getString("disposableMealTest") == "true") {
                val before = runBlocking { app.foodLogRepository.readAll() }.map { it.id }.toSet()
                val thread = androidx.lifecycle.ViewModelProvider(activity)[AssistantThread::class.java]
                val expected = requireNotNull(thread.draft)
                click("确认记录")
                instrumentation.runOnMainSync { thread.confirmDraft(expected) }
                waitFor("草稿已写入") {
                    nodes(automation.rootInActiveWindow).firstOrNull { it.text?.toString()?.contains("已记录今日") == true }
                }
                val saved = runBlocking { app.foodLogRepository.readAll() }.filterNot { it.id in before }
                assertEquals(expected.items.size, saved.size)
                assertEquals(expected.calories, saved.sumOf { it.nutrition.caloriesKcal }, 0.01)
                assertTrue(saved.all { it.mealType == expected.meal })
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun supplementAfterBreakfastRecoversEmptyStreamWithoutLosingEggs() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            fun answer(json: String) = """{"choices":[{"message":{"content":${JSONObject.quote(json)}}}]}""".toResponseBody()
            val body = when (calls.incrementAndGet()) {
                1 -> answer("""{"reply":"已整理早餐","summary":"鸡蛋2个","ready":true}""")
                2 -> "data: [DONE]\n\n".toResponseBody("text/event-stream".toMediaType())
                else -> answer("""{"reply":"","summary":"鸡蛋2个，牛奶250毫升","ready":true,"question":{"options":[]}}""")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body).build()
        }.build()
        val client = FoodRecognitionClient(httpClient = http)
        val settings = AppSettings(apiPresets = listOf(ApiPreset(apiKey = "test", baseUrl = "https://example.test")))
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        val thread: AssistantThread = viewModel {
                            AssistantThread(app, client, java.io.File(app.cacheDir, "assistant-supplement-test"))
                        }
                        AssistantScreen(thread, viewModel(), viewModel(), settings,
                            PaddingValues(vertical = 48.dp), rememberLazyListState(), covered = false,
                            stats = viewModel(), onStats = { _, _ -> }, onDishes = {}, onDetail = {}, onFood = {},
                            inputBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop())
                    }
                }
            }
            enterText("早餐吃了两个蛋")
            click("发送")
            waitForText("鸡蛋")
            sendCommand("补充食物")
            enterText("还有牛奶250毫升")
            click("发送")
            waitForText("牛奶")
            waitForText("鸡蛋")
            waitForText("生成记录")
            assertEquals(3, calls.get())
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun assistantPreviewsTextBeforeOptionsAndRaisesTheComposerAboveTheKeyboard() {
        val app = instrumentation.targetContext.applicationContext as FoodApp
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val pipe = Pipe(8192)
        pipe.source.timeout().timeout(20, TimeUnit.SECONDS)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val response = object : ResponseBody() {
                private val input = pipe.source.buffer()
                override fun contentLength() = -1L
                override fun contentType() = "text/event-stream".toMediaType()
                override fun source() = input
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(response).build()
        }.build()
        val client = FoodRecognitionClient(httpClient = http)
        val settings = AppSettings(apiPresets = listOf(ApiPreset(apiKey = "test", baseUrl = "https://example.test")))
        val example = "帮我记录今天的早餐"
        val output = pipe.sink.buffer()
        fun emit(text: String) {
            output.writeUtf8("data: {\"choices\":[{\"delta\":{\"content\":${JSONObject.quote(text)}}}]}\n\n").flush()
        }
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        val thread: AssistantThread = viewModel {
                            AssistantThread(app, client, java.io.File(app.cacheDir, "assistant-test"))
                        }
                        AssistantScreen(thread, viewModel(), viewModel(), settings,
                            PaddingValues(vertical = 48.dp), rememberLazyListState(), covered = false,
                            stats = viewModel(), onStats = { _, _ -> }, onDishes = {}, onDetail = {}, onFood = {},
                            inputBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop())
                    }
                }
            }
            waitForText(example)
            val resting = waitFor("输入框", ::editable).bounds()
            click(example)
            waitFor("示例已填写且输入框上移") {
                editable()?.takeIf { it.text?.toString() == example && it.bounds().bottom < resting.bottom }
            }
            click("发送")
            waitForText("停止生成")
            emit("""{"reply":"已整理""")
            waitForText("已整理")
            assertFalse(nodes(automation.rootInActiveWindow).any { it.matches("确认选择") })
            emit("""两枚鸡蛋","summary":"两个鸡蛋和牛奶","ready":false,"question":{"prompt":"牛奶喝了多少？","options":["半杯","一杯"]}}""")
            output.writeUtf8("data: [DONE]\n\n").flush()
            waitForText("已整理两枚鸡蛋")
            waitForText("牛奶喝了多少？")
            click("一杯")
            waitFor("可确认选项") { waitForText("确认选择").takeIf { it.isEnabled } }
        } finally {
            output.close()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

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
            waitForText("预览计划")
            assertFalse(nodes(automation.rootInActiveWindow).any { it.matches("保留手动 1") })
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
            click(app.getString(R.string.target_plan_reuse))
            click(app.getString(R.string.target_plan_reuse_general))
            waitForRadioSelection(app.getString(R.string.target_plan_reuse_general), selected = true)
            click("确定")
            waitFor("原标签") { editable()?.takeIf { it.text?.toString() == original.label } }

            click(app.getString(R.string.target_plan_reuse))
            click(source.label)
            waitForRadioSelection(source.label, selected = true)
            waitForRadioSelection(app.getString(R.string.target_plan_reuse_general), selected = false)
            click("确定")
            waitFor("复用后的标签") { editable()?.takeIf { it.text?.toString() == source.label } }
            assertEquals(original, repository.settings.first().targetPlan.days.getValue(today.toEpochDay()).day)
            enterText("临时训练日")
            // The old edit value also labels a radio option in the next dialog.
            waitFor("标签修改完成") { editable()?.takeIf { it.text?.toString() == "临时训练日" } }
            click(app.getString(R.string.target_plan_reuse))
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

    private fun waitForGreeting() = waitFor("助手问候语") {
        nodes(automation.rootInActiveWindow).firstOrNull {
            it.isVisibleToUser && it.text?.toString()?.endsWith("好，今天吃了什么？") == true
        }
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
