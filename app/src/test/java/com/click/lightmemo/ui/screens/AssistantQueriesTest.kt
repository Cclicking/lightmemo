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

    @Test fun simulationUsesOnlyValidatedLocalPortions() {
        val foods = com.click.lightmemo.data.DefaultPresetFoods
        val sample = "如果我吃两个鸡蛋，还剩多少热量？"
        assertTrue(isSimulation(sample))
        val eggs = requireNotNull(simulatedFoods(sample, foods))
        assertEquals(100.0, eggs.single().grams, 0.001)
        val result = simulationResult(eggs, Nutrition(900.0), Nutrition(1000.0))
        assertTrue(result.contains("超出目标 44 kcal"))
        assertEquals(2, simulatedFoods("假设吃鸡蛋100克，米饭150克", foods)?.size)
        assertNull(simulatedFoods("如果吃两个鸡蛋和一杯未知饮品", foods))
        assertNull(simulatedFoods("如果吃一杯米饭", foods))
        assertFalse(isSimulation("我吃了两个鸡蛋"))
    }

    @Test fun routesCorrectionsAndQuestionsWithoutStaleFilters() {
        val last = query("昨天晚餐热量")
        assertEquals(last.copy(meal = MealType.LUNCH), readRoute("不对，我说的是午餐", today, last, true).known)
        assertEquals(query("今天吃了什么"), readRoute("今天吃了什么", today, last, true).known)
        assertEquals("昨天吃了什么", fillQuery("昨天", "就看看我都吃了些啥"))
        assertEquals(today.minusDays(1).toEpochDay(), mealDate("补记昨晚的米饭", today))
        assertNull(mealDate("补记明天的米饭", today))
        assertNull(mealDate("补记2月30日的米饭", today))
    }

    @Test fun foodQuantityQuestionNeverBecomesEntry() {
        val route = readRoute("我今天吃了几个鸡蛋？", today, query("昨晚热量"), true)
        assertFalse(route.infer)
        val q = requireNotNull(route.known)
        assertEquals(QueryKind.HISTORY, q.kind)
        assertEquals("鸡蛋", q.historyFood)
        val egg = FoodLog(name = "鸡蛋", mealType = MealType.BREAKFAST, grams = 100.0,
            nutrition = Nutrition(144.0), dateEpochDay = today.toEpochDay())
        val card = statsCard(q, StatsViewModel.StatsUiState(), listOf(egg.copy(name = "水煮鸡蛋"),
            egg.copy(name = "鸡蛋炒饭"), egg.copy(name = "牛奶"), egg.copy(name = "鹌鹑蛋")))
        assertEquals(1, card.historyCount)
        assertTrue(card.title.contains("100 g"))
        assertNull(readRoute("今天吃了两个鸡蛋", today, null, true).known)
        assertNull(readRoute("今天吃了多少热量", today, null, true).known?.historyFood)
    }

    @Test fun gapGuidesRecommendationAndConditionalSnackIsReadOnly() {
        val report = AssistantReport(consumed = Nutrition(600.0, 15.0, 90.0, 30.0),
            goals = Nutrition(1800.0, 100.0, 200.0, 60.0), asOf = today.toEpochDay())
        assertEquals("蛋白质", report.priorityMacro())
        val request = "看看今天缺什么营养，然后根据缺口推荐晚餐，如果热量不够就再加一份加餐"
        assertFalse(isSimulation(request))
        val tasks = assistantTasks(request, today)
        assertEquals(3, tasks.size)
        assertTrue(conditionalSnack(tasks.last().text))
        assertEquals(MealType.SNACK, readRoute(tasks.last().text, today, null, true).known?.meal)
    }

    @Test fun followupOnlyChangesExplicitFilters() {
        val last = query("昨天晚餐吃了什么")
        val protein = CardIntent("FOLLOWUP", metric = "蛋白").resolve(today, last, null)?.query(today)
        assertEquals(last.copy(kind = QueryKind.STATS, metric = "蛋白质"), protein)
        assertEquals(protein!!.copy(meal = null),
            CardIntent("FOLLOWUP", meal = "全天").resolve(today, protein, null)?.query(today))
        assertNull(CardIntent("FOLLOWUP", start = "2027-01-02").resolve(today, last, null)?.query(today))
        assertNull(CardIntent("FOLLOWUP", meal = "晚餐").resolve(today, null, null))
    }

    @Test fun comparisonCanCollectMealBeforeDates() {
        val partial = requireNotNull(comparisonAnswer("比较午餐", today, null))
        val prompt = requireNotNull(comparisonPrompt(partial, today))
        assertTrue(prompt.reply.orEmpty().contains("哪两天"))
        val restored = Json.decodeFromString<Turn>(Json.encodeToString(prompt))
        val expected = query("对比昨天和今天午餐")
        assertEquals(expected, comparisonAnswer("昨天和今天", today, restored.comparison)?.query(today))
        assertEquals(expected, CardIntent("COMPARE", "2026-12-31", "2027-01-01")
            .resolve(today, null, restored.comparison)?.query(today))
        assertNull(comparisonAnswer("今天蛋白质多少", today, restored.comparison))
    }

    @Test fun splitTasksWithoutSplittingFoodLists() {
        assertEquals(listOf(AssistantTask("帮我记一杯牛奶", true), AssistantTask("看看今天还差多少蛋白质")),
            assistantTasks("帮我记一杯牛奶，再看看今天还差多少蛋白质", today))
        assertEquals(listOf(AssistantTask("我吃了鸡蛋，牛奶", true), AssistantTask("查今天热量")),
            assistantTasks("我吃了鸡蛋，牛奶，然后查今天热量", today))
        assertEquals(listOf(false, true, false, false), assistantTasks(
            "先查昨天热量，然后帮我记牛奶，再看看今天蛋白质，最后推荐晚餐", today).map { it.record })
        assertEquals(listOf(false, false), assistantTasks("昨天吃了什么，再查今天热量", today).map { it.record })
        for (text in listOf("我吃了鸡蛋，喝了牛奶", "帮我记牛奶，然后删除昨天早餐"))
            assertTrue(text, assistantTasks(text, today).isEmpty())
    }

    @Test fun batchesRejectInvalidReadsAndNeverCreateWrites() {
        for (bad in listOf("""{"kind":"CHAT"}""", """{"kind":"SWAP"}""",
            """{"kind":"STATS","start":"2027-01-02"}""", """{"kind":"GAP","calories":100}"""))
            assertNull(readBatch("""{"tasks":[{"kind":"HISTORY"},$bad]}""", today))
        assertFalse(assistantTasks("今天吃了啥，再查昨天热量", today).any { it.record })
        assertEquals(listOf("蛋白质", "脂肪"), assistantTasks("昨天晚餐蛋白质和脂肪分别多少", today)
            .map { query(it.text).metric })
    }

    @Test fun missingMetricKeepsDayAndQueue() {
        val scope = requireNotNull(missingQuery("昨天还差多少？", null))
        val turn = queryPrompt(scope).copy(remaining = listOf(AssistantTask("推荐晚餐")))
        val restored = Json.decodeFromString<Turn>(Json.encodeToString(turn))
        assertEquals(turn, restored)
        assertEquals(query("昨天还差多少蛋白质"), query(requireNotNull(fillQuery(scope, "蛋白质"))))
        assertNull(fillQuery(scope, "帮我记一个鸡蛋"))
    }

    @Test fun shortMealTimesOverridePreviousFilters() {
        val day = today.toEpochDay()
        val last = query("上周午餐吃了什么")
        val dinner = query("昨晚吃了什么", last)
        assertEquals(AssistantQuery(QueryKind.HISTORY, day - 1, day - 1, MealType.DINNER), dinner)
        assertEquals(dinner.copy(start = day, end = day, meal = MealType.BREAKFAST), query("今早呢", dinner))
        assertEquals(query("前天晚餐热量多少"), query("前晚热量多少"))
        assertEquals(query("昨天早餐蛋白质多少"), query("昨早蛋白质多少"))
        assertEquals(day, query("目前晚餐吃了什么").start)
        assertNull(assistantQuery("昨晚吃了一碗面", today))
    }

    @Test fun recentEndsTodayEvenOnMonday() {
        val monday = LocalDate.of(2026, 12, 28)
        val end = monday.toEpochDay()
        val analysis = requireNotNull(assistantQuery("分析一下最近的热量", monday))
        assertEquals(QueryKind.ANALYSIS, analysis.kind)
        assertEquals(end - 6, analysis.start)
        assertEquals(end, analysis.end)
        assertEquals(end, assistantQuery("有什么建议", monday, analysis)?.end)
        val gap = assistantQuery("昨天蛋白质情况", monday)
        assertEquals(AssistantQuery(QueryKind.EXECUTION, end - 6, end), assistantQuery("近期计划执行怎么样", monday, gap))
        assertEquals(end - 2, assistantQuery("最近3天的热量", monday)?.start)
        assertEquals(today.minusDays(6).toEpochDay(), query("最近情况").start)
    }

    @Test fun welcomeExamplesWorkWithoutAnApiKey() {
        val examples = localExamples.flatMap { listOf(it.record, it.report, it.suggestion) }
        assertEquals(examples.size, examples.distinct().size)
        for (text in examples) {
            val command = logCommand(text, today)
            if (command == null) assertNotNull(text, assistantQuery(text, today))
            else assertNotEquals(text, LogAction.CLARIFY, command.action)
        }
    }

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

    @Test fun nutrientTargetsTakePrecedenceOverAmountsAndCalorieBalance() {
        val day = today.toEpochDay()
        val gap = AssistantQuery(QueryKind.GAP, day, day, metric = "蛋白质")
        for (text in listOf("今天差多少蛋白质", "今天还差多少蛋白质", "蛋白质还差多少", "蛋白质缺口",
            "今天的蛋白还需要补多少？", "蛋白质达标了吗", "今天蛋白质还能吃多少", "蛋白质还差几克")) {
            assertEquals(text, gap, assistantQuery(text, today, query("昨天晚餐热量")))
        }
        assertEquals(gap.copy(metric = "碳水"), query("碳水化合物还剩多少"))
        assertEquals(gap.copy(metric = "脂肪"), query("脂肪够了吗"))
        val yesterday = gap.copy(start = day - 1, end = day - 1)
        assertEquals(yesterday, query("昨天缺多少蛋白质"))
        assertEquals(yesterday, query("昨天蛋白质情况", query("昨天晚餐热量")))
        assertEquals(yesterday, query("昨天蛋白质缺情况"))
        assertEquals(yesterday.copy(metric = "碳水"), query("看看昨天的碳水化合物情况？"))
        assertEquals(gap.copy(metric = "脂肪"), query("今天脂肪的情况"))
        assertEquals(QueryKind.STATS, query("昨天蛋白质摄入情况", gap).kind)
        assertEquals(QueryKind.STATS, query("昨天热量情况", gap).kind)
        assertNotEquals(QueryKind.GAP, query("近三天蛋白质情况").kind)
        assertNotEquals(QueryKind.GAP, query("昨天晚餐蛋白质情况").kind)
        assertEquals(yesterday, query("还差多少", query("昨天摄入了多少蛋白质")))
        assertEquals(QueryKind.REMAINING, query("还差多少", query("今天全天热量")).kind)
        assertEquals(yesterday, query("那昨天呢？", gap))
        assertEquals(yesterday.copy(metric = "碳水"), query("那碳水呢？", yesterday))
        assertEquals(gap.copy(metric = null), query("今天还缺什么营养", yesterday))
        assertEquals(QueryKind.REMAINING, query("今天差多少热量", gap).kind)
        assertEquals(QueryKind.REMAINING, query("热量余量").kind)
        assertEquals(QueryKind.STATS, query("今天摄入了多少蛋白质", gap).kind)
        assertEquals(QueryKind.STATS, query("今天吃了多少脂肪").kind)
        assertNotEquals(QueryKind.GAP, assistantQuery("近三天蛋白质还差多少", today)?.kind)
        assertNull(assistantQuery("帮我记录一下今天吃了多少蛋白质", today))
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

    @Test fun datedCaloriesUseAllMealsUnlessAMealIsNamed() {
        val day = today.minusDays(1).toEpochDay()
        val dinner = query("昨天晚餐怎么样")
        val logs = listOf(
            FoodLog(name = "晚餐", mealType = MealType.DINNER, grams = 420.0,
                nutrition = Nutrition(970.0, 64.0, 94.0, 38.0), dateEpochDay = day),
            FoodLog(name = "午餐", mealType = MealType.LUNCH, grams = 300.0,
                nutrition = Nutrition(520.0, 25.0, 60.0, 20.0), dateEpochDay = day),
            FoodLog(name = "今天", mealType = MealType.LUNCH, grams = 200.0,
                nutrition = Nutrition(300.0), dateEpochDay = day + 1),
        )
        val state = StatsViewModel.StatsUiState()
        for (text in listOf("昨天热量情况", "昨天全天热量", "昨天全体热量", "昨天晚上全天热量", "昨天总热量")) {
            for (last in listOf(null, dinner)) {
                val request = query(text, last)
                assertEquals(text, AssistantQuery(QueryKind.STATS, day, day, null, "热量"), request)
                val card = statsCard(request, state, logs)
                assertEquals(Nutrition(1490.0, 89.0, 154.0, 58.0), card.calorieTotal)
                assertEquals(card, Json.decodeFromString<QueryCard>(Json.encodeToString(card)))
                assertNull(statsCard(request, state, emptyList()).calorieTotal)
            }
        }
        val single = query("昨天晚餐热量", dinner)
        assertEquals(logs.first().nutrition, statsCard(single, state, logs).calorieTotal)
        assertEquals(MealType.DINNER, query("那热量呢", dinner).meal)
    }
}
