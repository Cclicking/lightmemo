package com.click.lightmemo.ui.screens

import com.click.lightmemo.data.*
import com.click.lightmemo.domain.*
import com.click.lightmemo.viewmodel.StatsViewModel
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AssistantReportTest {
    private val today = LocalDate.of(2027, 1, 1)
    private val day = today.toEpochDay()
    private val state = StatsViewModel.StatsUiState()
    private fun log(date: Long, kcal: Double, meal: MealType = MealType.LUNCH) =
        FoodLog(name = "米饭", grams = 100.0, mealType = meal, nutrition = Nutrition(kcal, 5.0), dateEpochDay = date)

    @Test fun routesDoNotHijackPlanCreation() {
        assertNull(assistantQuery("制定计划", today))
        assertEquals(QueryKind.EXECUTION, assistantQuery("查看本周计划执行情况", today)?.kind)
        assertEquals(QueryKind.GAP, assistantQuery("营养缺口", today)?.kind)
        assertEquals(day - 5, assistantQuery("上周饮食周报", today)?.end)
        assertEquals(MealType.DINNER, assistantQuery("晚餐对比近7天", today)?.meal)
    }

    @Test fun executionQuestionsRespectDatesAndLeavePlanEditsAlone() {
        val week = reportQuery(QueryKind.EXECUTION, day)
        for (text in listOf("我的饮食计划执行得怎么样？", "计划进度", "看看这周计划完成情况", "计划完成了多少",
            "这周有几天达标", "本周热量达标率", "本周计划执行")) {
            assertEquals(text, week, assistantQuery(text, today))
        }
        assertEquals(reportQuery(QueryKind.EXECUTION, day - 7), assistantQuery("那上周呢", today, week))
        assertEquals(AssistantQuery(QueryKind.EXECUTION, day, day), assistantQuery("今天计划执行如何", today))
        assertEquals(AssistantQuery(QueryKind.EXECUTION, day - 6, day), assistantQuery("最近七天计划达标情况", today))
        for (text in listOf("制定计划", "帮我调整饮食计划", "怎么执行计划", "下周计划怎么安排", "修改计划进度"))
            assertNull(text, assistantQuery(text, today))
    }

    @Test fun dinnerComparisonParsesBothDateOrdersAndFiltersOtherMeals() {
        val expected = reportQuery(QueryKind.COMPARE, day, MealType.DINNER)
        for (text in listOf("昨天今天晚餐对比", "今天和昨天的晚餐比一下", "对比昨天晚饭和今天晚餐",
            "昨日、今日晚餐热量相差多少", "晚餐对比昨天", "今天晚餐和昨天晚餐比较一下"))
            assertEquals(text, expected, assistantQuery(text, today))
        assertEquals(reportQuery(QueryKind.COMPARE, day - 1, MealType.BREAKFAST),
            assistantQuery("前天和昨天早餐对比", today))
        assertNull(assistantQuery("昨天早餐和今天晚餐对比", today))
        val logs = listOf(log(day, 300.0, MealType.DINNER), log(day, 100.0, MealType.DINNER),
            log(day - 1, 500.0, MealType.DINNER), log(day, 900.0))
        assertEquals(listOf(500.0, 400.0), reportCard(expected, state, logs, day).report!!.logged)
        assertNull(reportCard(expected, state, logs.take(1), day).report!!.days.first().calories)
    }

    @Test fun weeklyAverageExcludesMissingAndFutureDays() {
        val query = reportQuery(QueryKind.WEEK, day)
        val card = reportCard(query, state, listOf(log(day, 200.0), log(day, 100.0), log(day - 2, 500.0)), day)
        assertEquals(400.0, card.report!!.average!!, 0.001)
        assertEquals(7, card.report.days.size)
        assertEquals(card, Json.decodeFromString<QueryCard>(Json.encodeToString(card)))
        assertNull(reportCard(query, state, emptyList(), day).report!!.average)
    }

    @Test fun comparisonDoesNotMixMealsOrCountMissingDays() {
        val query = reportQuery(QueryKind.COMPARE, day, MealType.LUNCH, 7)
        val r = reportCard(query, state, listOf(log(day, 200.0), log(day, 500.0, MealType.DINNER),
            log(day - 5, 100.0)), day).report!!
        assertEquals(listOf(100.0, 200.0), r.logged)
        assertEquals(8, r.days.size)
    }

    @Test fun executionOnlyCountsActiveElapsedDays() {
        val days = (day - 2..day + 1).associateWith {
            SavedTargetDay(PlannedTargetDay(LocalDate.ofEpochDay(it).toString(), "训练日", 1800f, 120f, 60f, 200f), false)
        }
        val settings = AppSettings(targetPlan = TargetPlanSchedule(days, mapOf(day - 2 to true)))
        val r = reportCard(reportQuery(QueryKind.EXECUTION, day), state.copy(targetSettings = settings),
            listOf(log(day, 1800.0), log(day - 1, 1801.0), log(day - 3, 100.0)), day).report!!
        assertEquals(3, r.elapsedPlan.size)
        assertEquals(1, r.within)
        assertEquals(1, r.over)
    }

    @Test fun gapUsesActualTargetsAndDistinguishesMissingData() {
        val q = reportQuery(QueryKind.GAP, day)
        assertNull(reportCard(q, state, emptyList(), day).report!!.consumed)
        val r = reportCard(q, state.copy(targetSettings = AppSettings(proteinTargetG = 101f)),
            listOf(log(day, 100.0)), day).report!!
        assertEquals(101.0, r.goals!!.proteinG, 0.01)
        assertEquals(5.0, r.consumed!!.proteinG, 0.01)
    }

    @Test fun draftAndReplacementScaleOnceAndSurviveHistory() {
        assertNull(presetDraft("鸡蛋2个", DefaultPresetFoods, MealType.LUNCH))
        val draft = presetDraft("米饭150克，鸡胸肉120g", DefaultPresetFoods, MealType.LUNCH)!!
        assertEquals(372.0, draft.calories, 0.01)
        val rice = draft.items.first()
        val edited = draft.update(0, rice.copy(grams = 75.0))
        assertEquals(285.0, edited.calories, 0.01)
        val replacement = replacements(edited.items.first(), DefaultPresetFoods).first()
        assertNotEquals("米饭", replacement.food.name)
        val next = edited.update(0, replacement)
        assertEquals(285.0, next.calories, 3.0)
        assertEquals(next, Json.decodeFromString<AssistantDraft>(Json.encodeToString(next)))
        assertEquals(next.calories, next.items.sumOf { it.log(next.meal, day, 720, 1).nutrition.caloriesKcal }, 0.001)
    }
}
