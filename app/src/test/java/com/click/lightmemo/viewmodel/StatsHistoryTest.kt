package com.click.lightmemo.viewmodel

import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.Nutrition
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsHistoryTest {
    private val today = LocalDate.of(2026, 5, 20)
    private val rice = FoodLog(
        name = "米饭", mealType = MealType.LUNCH, grams = 150.0, nutrition = Nutrition(),
        dateEpochDay = today.minusDays(14).toEpochDay(), createdAtMillis = 2L,
    )

    @Test fun historyKeepsLatestServingAndCountsAllMeals() {
        val earlier = rice.copy(
            name = " 米饭 ", mealType = MealType.DINNER, grams = 100.0,
            dateEpochDay = today.minusDays(60).toEpochDay(), createdAtMillis = 1L,
        )
        val history = summarizeHistory(listOf(rice, earlier), today)
        assertEquals(mapOf("米饭" to 2), history.foodFrequency)
        assertEquals(150.0, history.recordedFoods.single().defaultGrams, 0.0)
        assertEquals(mapOf("米饭" to 1), history.foodMealFrequency[MealType.DINNER])
    }

    @Test fun midnightExpiresRecentFoodWithoutLosingHistory() {
        val logs = listOf(rice)
        val before = summarizeHistory(logs, today)
        val after = summarizeHistory(logs, today.plusDays(1))
        assertEquals(setOf("米饭"), before.recentFoodNames)
        assertEquals(before.copy(recentFoodNames = emptySet()), after)
    }
}
