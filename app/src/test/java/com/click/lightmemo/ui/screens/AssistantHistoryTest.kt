package com.click.lightmemo.ui.screens

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.TargetPlanRange
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = FoodApp::class)
class AssistantHistoryTest {
    @Test fun restoredCheckpointWaitsForConsentAndResumesOnlyPendingTasks(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        val dir = File(app.cacheDir, "resume-tasks").apply { mkdirs() }
        val record = Conversation(listOf(Turn(request = "先记餐再查"), Turn(reply = "本餐已保存。")),
            0, 0, "", false, false, checkpoint = listOf(AssistantTask("昨天热量"), AssistantTask("今天蛋白质")))
        File(dir, "paused.json").writeText(record.title + "\n" +
            kotlinx.serialization.json.Json.encodeToString(Conversation.serializer(), record))
        Dispatchers.setMain(Dispatchers.Unconfined)
        val plan = TargetPlanViewModel(app)
        val stats = com.click.lightmemo.viewmodel.StatsViewModel(app)
        val thread = AssistantThread(app, app.recognitionClient, dir)
        try {
            withTimeout(15000) {
                thread.select("paused", plan)
                while (thread.loading) delay(10)
                assertNotNull(thread.turns.last().retryTask)
                assertTrue(thread.turns.none { it.card != null || it.food != null })
                thread.send("继续任务", com.click.lightmemo.data.AppSettings(), plan, stats = stats)
                while (thread.loading) delay(10)
                assertEquals(listOf(QueryKind.REMAINING, QueryKind.GAP), thread.turns.mapNotNull { it.card?.query?.kind })
                assertFalse(thread.ready)
                thread.select(null, plan)
                while (thread.loading) delay(10)
                thread.select("paused", plan)
                while (thread.loading) delay(10)
                assertNull(thread.turns.last().retryTask)
                assertEquals(2, thread.turns.count { it.card != null })
            }
        } finally {
            thread.viewModelScope.cancel()
            stats.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun clearOnlyAfterThreeAndReviewBeforeSaving(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        Dispatchers.setMain(Dispatchers.Unconfined)
        val plan = TargetPlanViewModel(app)
        val dir = File(app.cacheDir, "history-test")
        val thread = AssistantThread(app, app.recognitionClient, dir)
        val food = com.click.lightmemo.viewmodel.AddFoodViewModel(app)
        try {
            withTimeout(15000) {
                repeat(3) {
                    thread.localReply("问题$it", "回答")
                    thread.select(null, plan)
                    while (thread.loading) delay(10)
                }
                thread.refresh()
                assertEquals(3, thread.recent.size)
                thread.clearHistory(plan)
                thread.refresh()
                assertEquals(3, thread.recent.size)
                val stats = com.click.lightmemo.viewmodel.StatsViewModel(app)
                try {
                    thread.send("晚餐吃什么", app.settingsRepository.settings.first(), plan, stats = stats)
                    while (thread.loading) delay(10)
                    val index = thread.turns.lastIndex
                    val before = app.foodLogRepository.readAll()
                    assertTrue(thread.openDish(index, food))
                    val review = food.uiState.value.step as com.click.lightmemo.viewmodel.AddStep.Review
                    assertEquals(com.click.lightmemo.domain.MealType.DINNER, food.uiState.value.mealType)
                    assertNotNull(review.assistantReviewId)
                    assertEquals(before, app.foodLogRepository.readAll())
                    assertFalse(thread.turns[index].card!!.recorded)
                    thread.refresh()
                    assertEquals(4, thread.recent.size)
                    thread.clearHistory(plan)
                    while (thread.loading) delay(10)
                    thread.refresh()
                    assertTrue(thread.recent.isEmpty())
                    assertTrue(thread.turns.isEmpty())
                } finally {
                    stats.viewModelScope.cancel()
                }
            }
        } finally {
            food.viewModelScope.cancel()
            thread.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun localCardsAndFollowUpsSurviveReopeningWithoutApi(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        Dispatchers.setMain(Dispatchers.Unconfined)
        val plan = TargetPlanViewModel(app)
        val stats = com.click.lightmemo.viewmodel.StatsViewModel(app)
        val thread = AssistantThread(app)
        val settings = com.click.lightmemo.data.AppSettings()
        try {
            withTimeout(20_000) {
                suspend fun query(text: String): QueryCard {
                    val index = thread.turns.size
                    thread.input = text
                    thread.send(text, settings, plan, stats = stats)
                    assertEquals(text, thread.turns[index].request)
                    assertEquals("", thread.input)
                    while (thread.loading) delay(10)
                    assertEquals(index + 2, thread.turns.size)
                    assertNull(thread.warning)
                    return requireNotNull(thread.turns.last().card)
                }
                val week = query("统计")
                val recent = query("换成近三天")
                assertEquals(QueryKind.STATS, recent.query.kind)
                assertEquals(LocalDate.now().toEpochDay(), recent.query.end)
                assertEquals(recent.query.end - 2, recent.query.start)
                val before = thread.turns.toList()
                thread.send("换个范围", settings, plan, stats = stats)
                assertEquals(before, thread.turns.take(before.size))
                assertEquals("换个范围", thread.turns[before.size].request)
                assertTrue(thread.turns.last().reply.orEmpty().contains("时间或指标"))
                assertTrue(thread.turns.none { it.food != null })
                assertEquals(week.query.start - 7, query("上周呢").query.start)
                thread.planning = true
                val execution = query("今天饮食计划执行得怎么样")
                assertEquals(QueryKind.EXECUTION, execution.query.kind)
                assertEquals(1, requireNotNull(execution.report).days.size)
                val dinner = query("昨天今天晚餐对比")
                assertEquals(QueryKind.COMPARE, dinner.query.kind)
                assertEquals(com.click.lightmemo.domain.MealType.DINNER, dinner.query.meal)
                assertEquals(2, requireNotNull(dinner.report).days.size)
                val dish = requireNotNull(query("吃什么").preset)
                val id = thread.id
                val turns = thread.turns.toList()
                thread.select(null, plan)
                while (thread.loading) delay(10)
                thread.select(id, plan)
                while (thread.loading) delay(10)
                assertEquals(turns, thread.turns.toList())
                assertNotEquals(dish.name, requireNotNull(query("换一个").preset).name)
                assertEquals(QueryKind.REMAINING, query("今天还能吃多少").query.kind)
            }
        } finally {
            stats.viewModelScope.cancel()
            thread.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun restoresLegacyThreadAndLocksSwitchingUntilCancellation() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        app.settingsRepository.updateActiveApiKey("test-key")
        val history = File(app.noBackupFilesDir, "assistant").apply { mkdirs() }
        File(history, "old.json").writeText(
            "早餐\n" + """{"turns":[{"food":{"text":"早餐","fromUser":true}},{"food":{"text":"已整理","fromUser":false}},{"plan":{"text":"做计划","fromUser":true}}],"foodCount":2,"planCount":1,"summary":"牛奶","ready":true,"planning":true}"""
        )
        Dispatchers.setMain(Dispatchers.Unconfined)
        val started = CompletableDeferred<Unit>()
        val plan = TargetPlanViewModel(app) { _, _, _, _ ->
            started.complete(Unit)
            awaitCancellation()
        }
        val thread = AssistantThread(app)
        val observer = launch(Dispatchers.Unconfined) { thread.observe(plan) }
        try {
            withTimeout(15_000) {
                thread.select("old", plan)
                while (thread.loading) delay(10)
                assertEquals("old", thread.id)
                assertEquals("牛奶", thread.summary)
                assertTrue(thread.ready)
                assertEquals(3, thread.turns.size)
                val day = LocalDate.now().plusDays(1)
                plan.startChat(TargetPlanRange(day, day), streaming = true) {
                    plan.resumeMessages(thread.resumePlan())
                    plan.send("继续")
                }
                started.await()
                thread.select(null, plan)
                assertEquals("old", thread.id)
                assertEquals(listOf("早餐", "已整理", "做计划", "继续"), thread.turns.map { it.text })
                plan.cancelReply()
                assertFalse(plan.chat.value!!.sending)
                assertTrue(plan.preview.value.isEmpty())
                plan.busy.first { !it }
                thread.select(null, plan)
                assertNotEquals("old", thread.id)
                assertTrue(thread.turns.isEmpty())
                assertTrue(thread.summary.isEmpty())
                thread.select("old", plan)
                while (thread.loading) delay(10)
                assertEquals(4, thread.turns.size)
                assertEquals("继续", thread.turns.last().text)
            }
        } finally {
            observer.cancel()
            thread.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun planAnswersResumeInChatWithoutDuplicatingRequestsOrTurns(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        app.settingsRepository.updateActiveApiKey("test-key")
        val settings = app.settingsRepository.settings.first()
        Dispatchers.setMain(Dispatchers.Unconfined)
        val requests = mutableListOf<Long>()
        val plan = TargetPlanViewModel(app) { _, _, _, days ->
            requests.add(days)
            """{"reply":"我们来确认运动安排。","question":{"prompt":"一周通常训练几天？","options":["两天","三天"],"selectTrainingDays":true}}"""
        }
        val thread = AssistantThread(app)
        val observer = launch(Dispatchers.Unconfined) { thread.observe(plan) }
        try {
            withTimeout(15_000) {
                suspend fun reopen() {
                    val id = thread.id
                    thread.select(null, plan)
                    while (thread.loading) delay(10)
                    assertTrue(thread.turns.isEmpty())
                    thread.select(id, plan)
                    while (thread.loading || plan.busy.value) delay(10)
                    assertEquals(id, thread.id)
                }
                thread.send("制定计划", settings, plan)
                assertNotNull(thread.pendingDates)
                reopen()
                assertNotNull(thread.pendingDates)
                thread.send("不行", settings, plan)
                assertTrue(requests.isEmpty())
                assertEquals(4, thread.turns.size)
                thread.send("明天开始，减脂一周", settings, plan)
                plan.chat.first { it?.messages?.size == 6 && !it.sending }
                while (thread.turns.size < 6 || plan.busy.value) delay(10)
                assertNull(thread.pendingDates)
                assertEquals(listOf(7L), requests)
                val previous = thread.turns.toList()
                reopen()
                assertEquals(previous, thread.turns.toList())
                assertEquals(6, plan.chat.value!!.messages.size)
                assertEquals(listOf(7L), requests)
                thread.send("改成两周", settings, plan)
                plan.chat.first { it?.messages?.size == 8 && !it.sending }
                while (thread.turns.size < 8 || plan.busy.value) delay(10)
                assertEquals(listOf(7L, 14L), requests)
                assertEquals(8, thread.turns.size)
                thread.select(null, plan)
                thread.send("制定计划", settings, plan)
                thread.send("取消", settings, plan)
                assertNull(thread.pendingDates)
                assertFalse(thread.planning)
                assertEquals(listOf(7L, 14L), requests)
            }
        } finally {
            observer.cancel()
            thread.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
