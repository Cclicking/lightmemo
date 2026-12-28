package com.click.lightmemo.ui.screens

import com.click.lightmemo.domain.*
import com.click.lightmemo.viewmodel.StatsViewModel
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AssistantQueriesTest {
    private val today = LocalDate.of(2027, 1, 1)
    private fun query(text: String, last: AssistantQuery? = null) =
        requireNotNull(assistantQuery(text, today, last))

    @Test fun changingTheStatsWindowIncludesTodayAndDoesNotStartMealLogging() {
        val date = LocalDate.of(2026, 12, 27)
        val week = assistantQuery("统计", date)
        val expected = AssistantQuery(QueryKind.STATS, date.minusDays(2).toEpochDay(), date.toEpochDay())
        for (text in listOf("换成近三天", "改成最近 3 天", "调整为过去三天", "那近三日呢？", "统计近三天")) {
            assertEquals(text, expected, assistantQuery(text, date, week))
        }
        assertEquals(today.minusDays(13).toEpochDay(), query("近两周", week).start)
        assertEquals(MealType.DINNER, query("换成近三天", query("昨天晚餐吃了什么")).meal)
        assertNull(assistantQuery("最近三天吃了两次面条", date, week))
        assertNull(assistantQuery("制定近三天的计划", date, week))
    }

    @Test fun dinnerEvaluationAggregatesFoodsByDateBeforeComparing() {
        val end = LocalDate.of(2026, 12, 27)
        val previous = assistantQuery("统计", end)
        val query = requireNotNull(assistantQuery("最近五天晚餐怎么样", end, previous))
        assertEquals(AssistantQuery(QueryKind.ANALYSIS, end.minusDays(4).toEpochDay(),
            end.toEpochDay(), MealType.DINNER), query)
        assertEquals(query, assistantQuery("近5天晚饭如何", end))
        assertEquals(query.copy(kind = QueryKind.HISTORY), assistantQuery("具体吃了什么", end, query))
        assertEquals(query.copy(meal = MealType.LUNCH), assistantQuery("那午餐呢", end, query))
        val logs = listOf(listOf(486, 234), listOf(674), listOf(217, 222, 237),
            listOf(234, 437, 50, 228, 378), listOf(234, 340, 147, 165, 84))
            .flatMapIndexed { index, foods -> foods.map {
                FoodLog(name = "食物", mealType = MealType.DINNER, grams = 100.0,
                    nutrition = Nutrition(it.toDouble()), dateEpochDay = query.start + index)
            } }
        val state = StatsViewModel.StatsUiState(elapsedDays = 5)
        val card = statsCard(query, state, logs + logs.first().copy(mealType = MealType.LUNCH))
        assertEquals(5, card.mealDays)
        assertEquals(873.4, requireNotNull(card.mealAverage).caloriesKcal, 0.001)
        assertEquals("12月26日晚餐热量最高，达到 1327 kcal，比12月24日多 653 kcal。", card.observation)
        assertEquals(1, statsCard(query, state, logs.take(2)).mealDays)
        assertNull(statsCard(query, state, emptyList()).mealAverage)
    }

    @Test fun dinnerAdviceUsesOnlyTheRequestedMealAndDay() {
        val dinner = query("昨天晚餐多少热量")
        assertEquals(AssistantQuery(QueryKind.STATS, today.toEpochDay() - 1, today.toEpochDay() - 1,
            MealType.DINNER, "热量"), dinner)
        val log = FoodLog(name = "面条", mealType = MealType.DINNER, grams = 200.0,
            nutrition = Nutrition(300.0), dateEpochDay = dinner.start)
        val logs = listOf(log, log.copy(name = "鸡蛋", nutrition = Nutrition(70.0)),
            log.copy(mealType = MealType.LUNCH), log.copy(dateEpochDay = today.toEpochDay()))
        val state = StatsViewModel.StatsUiState()
        assertEquals("合计 370 kcal", statsCard(dinner, state, logs).lines.single())
        val advice = query("有什么建议吗", dinner)
        assertEquals(dinner.copy(kind = QueryKind.ANALYSIS, metric = null), advice)
        assertTrue(statsCard(advice, state, logs).insight.orEmpty().contains("面条"))
        assertNull(statsCard(advice, state, emptyList()).insight)
    }

    @Test fun filtersComposeAcrossSeveralTurns() {
        val range = query("换成近三天", query("统计"))
        val dinner = query("只看晚餐", range)
        val protein = query("那蛋白质呢？", dinner)
        assertEquals(range.copy(meal = MealType.DINNER, metric = "蛋白质"), protein)
        assertEquals(protein.copy(meal = MealType.LUNCH), query("换成午餐", protein))
        assertEquals(protein.copy(meal = null), query("全天", protein))
        assertEquals(protein.copy(metric = "脂肪"), query("脂肪呢", protein))
        val log = FoodLog(name = "牛奶", mealType = MealType.DINNER, grams = 200.0,
            nutrition = Nutrition(120.0, 6.0), dateEpochDay = range.start)
        val result = statsCard(protein, StatsViewModel.StatsUiState(),
            listOf(log, log.copy(mealType = MealType.LUNCH), log.copy(dateEpochDay = range.end)))
        assertEquals(listOf("合计 12 g", "记录 2 天 · 日均 6 g"), result.lines)
    }

    @Test fun calendarRangesAndUnsupportedChangesDoNotBecomeFood() {
        val week = query("统计")
        val dates = query("换成2026年12月29日到2027年1月1日", week)
        assertEquals(today.minusDays(3).toEpochDay(), dates.start)
        assertEquals(today.toEpochDay(), dates.end)
        assertEquals(dates, query("2026-12-29至2027-01-01", week))
        for (text in listOf("换成近0天", "改成2月30日", "比较昨天和今天", "换个范围", "看看下周")) {
            assertNull(text, assistantQuery(text, today, week))
            assertTrue(text, needsQueryClarification(text, week))
        }
        assertFalse(needsQueryClarification("晚餐吃了一个鸡蛋", week))
        assertFalse(needsQueryClarification("今天早餐一碗粥", week))
        assertNull(assistantQuery("帮我记录今天午餐吃了一个鸡蛋", today, week))
        assertFalse(needsQueryClarification("帮我制定计划", week))
        val dish = query("午餐吃什么")
        assertEquals(dish, query("再来一个", dish))
        assertEquals(MealType.DINNER, query("换成晚餐", dish).meal)
    }

    @Test fun periodsAndFollowUpsCrossYearBoundaries() {
        val week = query("统计")
        assertEquals(LocalDate.of(2026, 12, 28).toEpochDay(), week.start)
        assertEquals(week.start + 6, week.end)
        assertEquals(week.start - 7, query("那上周呢？", week).start)
        assertEquals(today.plusDays(30).toEpochDay(), query("本月呢", week).end)
        assertEquals(today.toEpochDay(), query("今天还能吃多少").end)
        val dinner = query("昨天晚上吃了什么")
        assertEquals(today.minusDays(1).toEpochDay(), dinner.start)
        assertEquals(MealType.DINNER, dinner.meal)
        assertEquals(MealType.LUNCH, query("那午餐呢", dinner).meal)
        assertEquals(dinner.start, query("分析一下", dinner).start)
        assertEquals(QueryKind.DISH, query("换一个", query("晚餐吃什么")).kind)
    }

    @Test fun dailyBalanceUsesTheSelectedDaysTarget() {
        val query = query("昨天还剩多少热量")
        val settings = com.click.lightmemo.data.AppSettings()
        val target = settings.targetsForDate(query.start).calories.toDouble()
        fun card(kcal: Double) = statsCard(query, StatsViewModel.StatsUiState(
            daily = listOf(DayNutritionSummary(query.start, Nutrition(kcal))), loggedDays = 1,
            targetSettings = settings,
        ), emptyList())
        assertTrue("剩余 250 kcal" in card(target - 250).lines)
        assertTrue("超出目标 100 kcal" in card(target + 100).lines)
        assertEquals(query.start, query("晚餐呢", query).start)
    }

    @Test fun mealAndPlanMessagesStayInTheirOriginalFlows() {
        listOf("今天午餐吃了一碗面", "帮我记录今天的早餐", "制定计划", "制定合理的饮食计划", "记一下今天吃的什么", "下周开始，7天", "换一个").forEach {
            assertNull(it, assistantQuery(it, today))
        }
    }

    @Test fun historyFiltersMealsAndSurvivesSerialization() {
        val request = "昨天晚上吃了什么"
        val query = query(request)
        val dinner = FoodLog(name = "鸡蛋", mealType = MealType.DINNER, grams = 50.0,
            nutrition = Nutrition(80.0), dateEpochDay = query.start)
        val card = statsCard(query, StatsViewModel.StatsUiState(), listOf(dinner, dinner.copy(mealType = MealType.LUNCH)))
        assertEquals("晚餐 · 鸡蛋 50 g · 80 kcal", card.lines.single())
        val record = Conversation(listOf(Turn(request = request), Turn(card = card)), 0, 0, "", false, false)
        assertEquals(request, record.title)
        assertEquals(record, Json.decodeFromString<Conversation>(Json.encodeToString(record)))
    }
}
