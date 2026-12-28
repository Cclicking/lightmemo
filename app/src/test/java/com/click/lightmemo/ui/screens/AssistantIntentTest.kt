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
        for (text in listOf("我今天还缺点啥", "昨晚是不是比今晚吃得多", "这星期吃得咋样", "今天还能放纵多少", "晚上吃点清淡的"))
            assertTrue(text, needsCardIntent(text, assistantQuery(text, today)))
    }

    @Test fun routesNaturalQuestionsWithoutSendingLocalQueriesToTheModel(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        val today = LocalDate.now()
        val answers = listOf("""{"kind":"GAP","metric":"脂肪"}""",
            """{"kind":"COMPARE","meal":"晚餐","start":"${today.minusDays(1)}","end":"$today"}""",
            """{"kind":"COMPARE"}""", "bad json", """{"kind":"WEEK"}""")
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
                assertEquals(MealType.DINNER, compare?.query?.meal)
                assertEquals(2, compare?.report?.days?.size)
                assertTrue(send("两天的差异呢").reply.orEmpty().contains("哪一餐"))
                assertNotNull(send("还有什么余地").reply)
                assertEquals(QueryKind.WEEK, send("这星期吃得咋样").card?.query?.kind)
                assertEquals(5, requests.size)
            }
        } finally {
            thread.viewModelScope.cancel()
            stats.viewModelScope.cancel()
            plan.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
