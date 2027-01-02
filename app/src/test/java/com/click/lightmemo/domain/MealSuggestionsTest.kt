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
        assertEquals(2, habitualMeals(history.shuffled(), 102).single().foods.size)
        assertTrue(habitualMeals(history.drop(1), 102).isEmpty())
        assertTrue(habitualMeals(history.drop(1) + history.first().copy(grams = 130.0), 102).isEmpty())
        assertTrue(habitualMeals(history.map { it.copy(mealType = MealType.LUNCH) }, 102).isEmpty())
        assertTrue(habitualMeals(history, 110).isEmpty())
        assertTrue(habitualMeals(history.map { it.copy(mealMinuteOfDay = null) }, 102).isEmpty())
        assertEquals(1, habitualMeals(history + List(50000) { egg.copy(dateEpochDay = 10) }, 102).size)
    }

    @Test fun breakfastOutlierDoesNotInvalidateFiveStableDays() {
        val unusual = listOf(egg.copy(grams = 180.0), milk).map { it.copy(dateEpochDay = 92) }
        val typical = habitualMeals(history + unusual, 102).single()
        assertEquals(450, typical.minute)
        assertTrue(typical.foods.all { it.grams == 100.0 })
        assertTrue(habitualMeals(history.drop(2) + unusual, 102).isEmpty())
    }

    @Test fun separateSnackOccasionsDoNotInflateFrequencyOrEraseAfternoonHabit() {
        val snacks = (95L..99L).flatMap { date ->
            listOf(egg.copy(name = "晨间$date", mealMinuteOfDay = 600), milk.copy(mealMinuteOfDay = 930))
                .map { it.copy(dateEpochDay = date, mealType = MealType.SNACK) }
        }
        val snack = habitualMeals(snacks, 102).single()
        assertEquals(930, snack.minute)
        assertEquals(listOf("牛奶"), snack.names)
        val repeated = snacks.drop(2).map { it.copy(name = "牛奶") }
        assertTrue(habitualMeals(repeated, 102).isEmpty())
    }

    @Test fun sameDayCreationCanRecoverMissingMealTime() {
        val logs = history.map {
            val created = java.time.LocalDate.ofEpochDay(it.dateEpochDay).atTime(8, 30)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            it.copy(mealMinuteOfDay = null, createdAtMillis = created)
        }
        assertEquals(510, habitualMeals(logs, 102).single().minute)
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

    @Test fun sameNameWrapperMatchesLegacyBreakfastOnlyWhenStable() {
        val component = FoodComponent("1", "鸡蛋", "egg", source = ComponentSource.USER_PROVIDED,
            estimatedWeightG = 100.0, weightMinG = 100.0, weightMaxG = 100.0, confidence = 1.0)
        val legacy = history.filter { it.name == egg.name }.dropLast(1)
        fun patterns(c: FoodComponent, kcal: Double = 150.0) = habitualMeals(legacy +
            egg.copy(dateEpochDay = 99, components = listOf(c), nutrition = Nutrition(kcal)), 102)
        assertEquals(component, patterns(component).single().foods.single().components.single())
        assertTrue(patterns(component.copy(name = "鸭蛋")).isEmpty())
        assertTrue(patterns(component.copy(needsConfirmation = true)).isEmpty())
        assertTrue(patterns(component, 250.0).isEmpty())
    }

    @Test fun snackFallbackCountsDistinctDaysAndPrefersCompleteMeals() {
        val snacks = history.map { it.copy(mealType = MealType.SNACK) }
        assertEquals(2, habitualMeals(snacks, 102).single().foods.size)
        val varied = snacks.map { if (it.name == milk.name) it.copy(name = "搭配${it.dateEpochDay}") else it }
        assertEquals(listOf(egg.name), habitualMeals(varied, 102).single().names)
        assertTrue(habitualMeals(varied + varied.first(), 102).isEmpty())
        assertTrue(habitualMeals(varied.drop(1) + varied.first().copy(grams = 150.0), 102).isEmpty())
        assertTrue(habitualMeals(varied.map { it.copy(mealType = MealType.BREAKFAST) }, 102).isEmpty())
    }

    @Test fun weekendUsesItsOwnBreakfast() {
        val weekends = listOf(86L, 93L, 94L).map { other.copy(dateEpochDay = it) }
        assertTrue(habitualMeals(history, 100).isEmpty())
        assertEquals(listOf("豆浆"), habitualMeals(history + weekends, 100).single().names)
        assertEquals(2, habitualMeals(history + weekends, 102).single().foods.size)
    }

    @Test fun snacksInDifferentPeriodsRemainAvailable() {
        val snacks = history.map { it.copy(mealType = MealType.SNACK,
            mealMinuteOfDay = if (it.name == egg.name) 900 else 1350) }
        val patterns = habitualMeals(snacks, 102)
        assertEquals(2, patterns.size)
        val evening = patterns.single { it.minute == 1350 }
        val afternoon = snacks.first().copy(dateEpochDay = 102)
        val shown = Exposure(102, MealType.SNACK, listOf("鸡蛋"), 900, 10, 900)
        val later = afternoon.copy(name = "牛奶", mealMinuteOfDay = 1350)
        assertEquals(0, MealFeedback(shown).settle(103, listOf(later)).trials)
        assertFalse(evening.conflicts(listOf(afternoon)))
        assertTrue(evening.conflicts(listOf(afternoon.copy(name = milk.name))))
        assertTrue(evening.conflicts(listOf(afternoon.copy(mealMinuteOfDay = 1300))))
        assertTrue(evening.conflicts(listOf(afternoon.copy(mealMinuteOfDay = null))))
    }

    @Test fun excludeOutliersBeforeSelectingTemplateAndCheckingRecency() {
        val normal = (88L..99L).filter { it !in 93L..94L }.map { egg.copy(dateEpochDay = it) }
        val unusual = egg.copy(grams = 200.0, nutrition = Nutrition(400.0))
        fun result(count: Int) = habitualMeals(normal.mapIndexed { i, row ->
            if (i < count - 1 || i == normal.lastIndex) unusual.copy(dateEpochDay = row.dateEpochDay) else row
        }, 102)
        val food = result(2).single().foods.single()
        assertEquals(150.0, food.nutrition.caloriesKcal, 0.0)
        assertEquals(100.0, food.grams, 0.0)
        assertTrue(result(3).isEmpty())
    }

    @Test fun weekdaySnacksCanConfirmAnExistingWeekendHabit() {
        // Day 101 is Sunday. Last Saturday is eight days ago.
        fun snack(day: Long, minute: Int) = milk.copy(mealType = MealType.SNACK,
            dateEpochDay = day, mealMinuteOfDay = minute)
        val weekends = listOf(86L, 87L, 93L).map { snack(it, 1320) }
        val weekdays = listOf(98L, 99L).map { snack(it, 1380) }
        assertEquals(1320, habitualMeals(weekends + weekdays, 101).single().minute)
        assertTrue(habitualMeals(weekends + weekdays.take(1), 101).isEmpty())
        assertTrue(habitualMeals(weekends + weekdays.map { it.copy(name = "苹果") }, 101).isEmpty())
        assertTrue(habitualMeals(weekdays, 101).isEmpty())
        assertTrue(habitualMeals(weekends.map { it.copy(dateEpochDay = it.dateEpochDay - 7) } +
            weekdays, 101).isEmpty())
    }
}
