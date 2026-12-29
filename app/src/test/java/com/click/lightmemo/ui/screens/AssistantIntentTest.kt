package com.click.lightmemo.ui.screens

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.ApiPreset
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.network.FoodRecognitionClient
import com.click.lightmemo.viewmodel.StatsViewModel
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = FoodApp::class)
class AssistantIntentTest {
    @Test fun onlySupportedReadOnlyScopesBecomeCards() {
        val today = LocalDate.of(2027, 1, 1)
        val day = today.toEpochDay()
        for (kind in QueryKind.entries) {
            val intent = if (kind == QueryKind.COMPARE)
                CardIntent(kind.name, "2026-12-31", "2027-01-01", "晚餐") else CardIntent(kind.name)
            assertEquals(kind, intent.query(today)?.kind)
        }
        assertEquals(AssistantQuery(QueryKind.GAP, day, day, metric = "蛋白质"),
            readCardIntent("""{"kind":"GAP","metric":"蛋白"}""")?.query(today))
        assertNull(readCardIntent("不是 JSON"))
        assertNull(readCardIntent("""{"kind":"STATS","calories":888}"""))
        for (bad in listOf(CardIntent("SAVE"), CardIntent("GAP", metric="维生素"),
            CardIntent("HISTORY", "2027-02-30"), CardIntent("STATS", "2027-01-02"),
            CardIntent("STATS", "2020-01-01", "2027-01-01"), CardIntent("COMPARE"),
            CardIntent("COMPARE", "2026-12-25", "2026-12-23", "午餐"))) assertNull(bad.query(today))
        for (text in listOf("制定计划", "调整计划", "早餐吃了两个蛋", "还有牛奶250毫升", "确认记录"))
            assertFalse(text, needsCardIntent(text, null))
        for (text in listOf("我今天还缺点啥", "这星期吃得咋样", "今天还能放纵多少", "晚上吃点清淡的"))
            assertTrue(text, needsCardIntent(text, assistantQuery(text, today)))
    }

    @Test fun routesNaturalQuestionsWithoutSendingLocalQueriesToTheModel(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        val today = LocalDate.now()
        val answers = listOf("""{"kind":"GAP","metric":"脂肪"}""",
            """{"kind":"COMPARE"}""", "bad json", """{"kind":"WEEK"}""",
            """{"reply":"已整理","summary":"牛奶 250 克","ready":true,"question":{"options":[]}}""",
            """{"tasks":[{"kind":"HISTORY"},{"kind":"REMAINING"}]}""",
            "bad json", """{"kind":"HISTORY"}""", "bad json", "明细")
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            requests.add(buffer.readUtf8())
            val result = JSONObject.quote(answers[requests.size - 1])
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"choices":[{"message":{"content":$result}}]}""".toResponseBody()).build()
        }.build()
        val settings = AppSettings(apiPresets = listOf(ApiPreset(apiKey = "test", baseUrl = "https://example.test")))
        Dispatchers.setMain(Dispatchers.Unconfined)
        val thread = AssistantThread(app, FoodRecognitionClient(httpClient = http), File(app.cacheDir, "intent-test"))
        val plan = TargetPlanViewModel(app)
        val stats = StatsViewModel(app)
        val food = com.click.lightmemo.viewmodel.AddFoodViewModel(app)
        try {
            withTimeout(20000) {
                suspend fun send(text: String): Turn {
                    val n = thread.turns.size
                    thread.send(text, settings, plan, stats = stats)
                    assertEquals(text, thread.turns[n].request)
                    while (thread.loading) delay(10)
                    assertEquals(n + 2, thread.turns.size)
                    return thread.turns.last()
                }
                assertEquals(QueryKind.GAP, send("今天差多少蛋白质").card?.query?.kind)
                val yesterday = LocalDate.now().minusDays(1).toEpochDay()
                val gap = requireNotNull(send("昨天蛋白质情况").card)
                assertEquals("营养缺口", gap.title)
                assertEquals(AssistantQuery(QueryKind.GAP, yesterday, yesterday, metric = "蛋白质"), gap.query)
                assertEquals(yesterday, requireNotNull(gap.report).days.single().date)
                assertTrue(requests.isEmpty())
                assertEquals("脂肪", send("油脂这块还欠多少").card?.query?.metric)
                assertTrue(requests.first().contains("蛋白质"))
                val compare = send("昨晚是不是比今晚吃得多").card
                assertEquals(1, requests.size)
                assertEquals(MealType.DINNER, compare?.query?.meal)
                assertEquals(2, compare?.report?.days?.size)
                assertTrue(send("两天的差异呢").reply.orEmpty().contains("哪一餐"))
                assertNotNull(send("还有什么余地").reply)
                assertEquals(QueryKind.WEEK, send("这星期吃得咋样").card?.query?.kind)
                assertEquals(4, requests.size)
                assertTrue(send("对比昨天和今天").reply.orEmpty().contains("哪一餐"))
                val dinner = send("晚餐").card?.query
                assertEquals(AssistantQuery(QueryKind.COMPARE, yesterday, yesterday + 1, MealType.DINNER), dinner)
                assertEquals(4, requests.size)
                val simulation = send("如果吃两个鸡蛋，还剩多少热量？")
                assertTrue(simulation.reply.orEmpty().contains("增加 144 kcal"))
                assertFalse(thread.ready)
                assertFalse(thread.openReview(food))
                assertEquals(4, requests.size)
                thread.send("补记昨晚一杯牛奶，再看看今天还差多少蛋白质", settings, plan, stats = stats)
                while (thread.sendingMeal || thread.loading) delay(10)
                assertTrue(thread.ready)
                assertEquals("补记昨晚一杯牛奶，再看看今天还差多少蛋白质", thread.turns[thread.turns.lastIndex - 1].text)
                assertFalse(requests.last().contains("还差多少蛋白质"))
                assertTrue(thread.openReview(food))
                assertEquals(yesterday, food.uiState.value.targetDateEpochDay)
                assertEquals(MealType.DINNER, food.uiState.value.mealType)
                val review = food.uiState.value.step as com.click.lightmemo.viewmodel.AddStep.Review
                val key = requireNotNull(review.assistantReviewId)
                val count = thread.turns.size
                thread.reviewSaved("other", settings, stats)
                assertEquals(count, thread.turns.size)
                thread.reviewSaved(key, settings, stats)
                while (thread.loading) delay(10)
                val gapAfterSave = thread.turns.last().card?.query
                assertEquals(QueryKind.GAP, gapAfterSave?.kind)
                assertEquals("蛋白质", gapAfterSave?.metric)
                thread.reviewSaved(key, settings, stats)
                assertEquals(count + 2, thread.turns.size)
                assertEquals(5, requests.size)
                val before = thread.turns.size
                thread.send("查昨天，然后对比昨天和今天，最后查今天热量和蛋白质", settings, plan, stats = stats)
                assertEquals("昨天", thread.turns.last().scope)
                thread.send("明细", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                assertNotNull(thread.turns.last().comparison)
                thread.send("早餐", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                val queries = thread.turns.drop(before).mapNotNull { it.card?.query }
                assertEquals(listOf(QueryKind.HISTORY, QueryKind.COMPARE, QueryKind.REMAINING, QueryKind.GAP),
                    queries.map { it.kind })
                assertEquals(yesterday, queries[0].start)
                assertEquals(MealType.BREAKFAST, queries[1].meal)
                assertEquals(listOf(null, "蛋白质"), queries.takeLast(2).map { it.metric })
                assertEquals(5, requests.size)
                thread.send("今天吃了啥还剩多少热量", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                assertEquals(listOf(QueryKind.HISTORY, QueryKind.REMAINING),
                    thread.turns.takeLast(2).map { it.card?.query?.kind })
                assertEquals(6, requests.size)
                thread.send("查查饮食轨迹，再查今日热量", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                assertNotNull(thread.turns.last().retryTask)
                thread.send("重试", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                assertEquals(listOf(QueryKind.HISTORY, QueryKind.REMAINING),
                    thread.turns.takeLast(2).map { it.card?.query?.kind })
                thread.send("查查饮食轨迹，再查今日热量", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                assertEquals(QueryKind.REMAINING, send("跳过").card?.query?.kind)
                assertEquals(9, requests.size)
                assertEquals("昨天", send("查昨天").scope)
                val history = send("把我吃过的都列出来").card?.query
                assertEquals(QueryKind.HISTORY, history?.kind)
                assertEquals(yesterday, history?.start)
                assertEquals(10, requests.size)
                val nutrition = requireNotNull(send("今天营养素").card)
                assertEquals(QueryKind.GAP, nutrition.query.kind)
                assertNotNull(nutrition.report?.goals)
                val calories = requireNotNull(send("热量呢").card)
                assertEquals(QueryKind.REMAINING, calories.query.kind)
                assertNotNull(calories.intake?.target)
                assertNotNull(calories.intake?.balance)
                assertEquals(QueryKind.STATS, send("昨天晚餐热量").card?.query?.kind)
                assertEquals(QueryKind.STATS, send("近七天热量").card?.query?.kind)
                assertEquals(10, requests.size)
                thread.send("如果热量不够就再加一份加餐", settings, plan, stats = stats)
                while (thread.loading) delay(10)
                assertTrue(thread.turns.last().reply.orEmpty().contains("跳过加餐"))
                assertFalse(thread.ready)
            }
        } finally {
            food.viewModelScope.cancel()
            thread.viewModelScope.cancel()
            stats.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
