package com.click.lightmemo.ui.screens

import com.click.lightmemo.domain.*
import com.click.lightmemo.viewmodel.StatsViewModel
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

@Serializable
internal data class ReportDay(
    val date: Long, val calories: Double?, val target: Float, val planned: Boolean,
    val training: Boolean = false,
)

@Serializable
internal data class AssistantReport(
    val days: List<ReportDay> = emptyList(),
    val consumed: Nutrition? = null,
    val goals: Nutrition? = null,
    val ideas: List<List<String>> = emptyList(),
    val asOf: Long,
) {
    val logged get() = days.mapNotNull { it.calories }
    val average get() = logged.takeIf { it.isNotEmpty() }?.average()
    val elapsedPlan get() = days.filter { it.planned && it.date <= asOf }
    val within get() = elapsedPlan.count { it.calories != null && it.calories <= it.target }
    val over get() = elapsedPlan.count { it.calories != null && it.calories > it.target }
}

internal val reportKinds = setOf(QueryKind.GAP, QueryKind.EXECUTION, QueryKind.WEEK, QueryKind.COMPARE)

internal fun reportQuery(kind: QueryKind, anchor: Long, meal: MealType? = null, span: Int = 1): AssistantQuery {
    val monday = anchor - LocalDate.ofEpochDay(anchor).dayOfWeek.value + 1
    return when (kind) {
        QueryKind.COMPARE -> AssistantQuery(kind, anchor - span, anchor, meal ?: MealType.LUNCH)
        QueryKind.GAP -> AssistantQuery(kind, anchor, anchor)
        else -> AssistantQuery(kind, monday, monday + 6)
    }
}

internal fun reportCard(q: AssistantQuery, state: StatsViewModel.StatsUiState,
    logs: List<FoodLog>, today: Long): QueryCard {
    val settings = state.targetSettings
    val grouped = logs.filter { it.dateEpochDay <= today && (q.meal == null || it.mealType == q.meal) }.groupBy { it.dateEpochDay }
    val days = (q.start..q.end).map { date ->
        val plan = settings.targetPlan.activeDay(date)
        ReportDay(date, grouped[date]?.sumOf { it.nutrition.caloriesKcal },
            settings.targetsForDate(date).calories, plan != null, plan?.isTrainingDay == true)
    }
    val title = when (q.kind) {
        QueryKind.GAP -> "营养缺口"
        QueryKind.EXECUTION -> "计划执行"
        QueryKind.COMPARE -> "餐次对比"
        else -> "饮食周报"
    }
    var report = AssistantReport(days, asOf = today)
    if (q.kind == QueryKind.GAP) {
        val total = grouped[q.start]?.fold(Nutrition()) { sum, item -> sum + item.nutrition }
        val t = settings.targetsForDate(q.start)
        val goal = Nutrition(t.calories.toDouble(), t.proteinG.toDouble(), t.carbsG.toDouble(), t.fatG.toDouble())
        val ideas = if (total == null) emptyList() else {
            val gap = goal.macrosList().zip(total.macrosList()) { g, n -> (g - n).coerceAtLeast(0.0) }
            macroNames.indices.map { index ->
                (state.foodPresets + com.click.lightmemo.data.DefaultPresetFoods)
                    .distinctBy { it.name }.filter { it.defaultGrams > 0 && gap[index] > 0 }
                    .sortedByDescending { presetNutrition(it).macrosList()[index] }
                    .filter { presetNutrition(it).macrosList()[index] >= 1 }.take(3).map {
                        "${it.name} ${it.defaultGrams.roundToInt()} g · ${macroNames[index]} ${presetNutrition(it).macrosList()[index].roundToInt()} g"
                    }
            }
        }
        report = report.copy(consumed = total, goals = goal, ideas = ideas)
    }
    return QueryCard(q, title, emptyList(), report = report)
}

internal val macroNames = listOf("蛋白质", "碳水", "脂肪")
internal fun Nutrition.macrosList() = listOf(proteinG, carbsG, fatG)
