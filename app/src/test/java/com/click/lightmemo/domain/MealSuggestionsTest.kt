package com.click.lightmemo.domain

import org.junit.Assert.*
import org.junit.Test

class MealSuggestionsTest {
    private val egg = FoodLog(11, "鸡蛋", MealType.BREAKFAST, 100.0, Nutrition(150.0),
        dateEpochDay = 100, createdAtMillis = 1000, mealMinuteOfDay = 450)
    private val milk = egg.copy(name = "牛奶")
    private val history = (95L..99L).flatMap { day ->
        listOf(egg, milk).map { it.copy(dateEpochDay = day) }
    }
    private val seen = Exposure(100, MealType.BREAKFAST, listOf("鸡蛋", "牛奶"), 900, 10)
    private val feedback = MealFeedback(seen, misses = 4, lastDay = 99)
    private val other = egg.copy(name = "豆浆")

    @Test fun wholeStableMealsOnly() {
        assertEquals(2, habitualMeals(history.shuffled(), 100).single().foods.size)
        assertTrue(habitualMeals(history.drop(1), 100).isEmpty())
        assertTrue(habitualMeals(history.drop(1) + history.first().copy(grams = 130.0), 100).isEmpty())
        assertTrue(habitualMeals(history.map { it.copy(mealType = MealType.LUNCH) }, 100).isEmpty())
        assertTrue(habitualMeals(history, 110).isEmpty())
        assertTrue(habitualMeals(history.map { it.copy(mealMinuteOfDay = null) }, 100).isEmpty())
        assertEquals(1, habitualMeals(history + List(50000) { egg.copy(dateEpochDay = 10) }, 100).size)
    }

    @Test fun ignoreOtherMealsAndAmbiguousEvidence() {
        listOf(emptyList(), listOf(other.copy(mealType = MealType.DINNER)),
            listOf(other.copy(dateEpochDay = 99)), listOf(other.copy(id = 10)),
            listOf(other.copy(createdAtMillis = 899)), listOf(milk, other)).forEach {
            assertEquals(feedback.copy(exposure = null), feedback.settle(101, it))
        }
        assertEquals(feedback, feedback.settle(100, listOf(other)))
    }

    @Test fun fullMealWithExtrasResetsAndFiveMissesPause() {
        val hit = feedback.settle(101, listOf(other, milk, egg.copy(grams = 80.0)))
        assertEquals(0, hit.misses)
        assertEquals(1, hit.hits)
        val paused = feedback.settle(101, listOf(other))
        assertEquals(115L, paused.resumeDay)
        assertEquals(paused, paused.settle(102, listOf(other)))
        assertEquals(1, feedback.copy(lastDay = 60).settle(101, listOf(other)).misses)
    }
}
