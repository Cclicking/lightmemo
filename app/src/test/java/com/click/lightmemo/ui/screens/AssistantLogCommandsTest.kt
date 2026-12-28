package com.click.lightmemo.ui.screens

import com.click.lightmemo.domain.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AssistantLogCommandsTest {
    private val today = LocalDate.of(2026, 12, 28)
    private val day = today.toEpochDay()
    private val rice = FoodLog(1, "米饭", MealType.LUNCH, 100.0, Nutrition(116.0), dateEpochDay = day)
    private fun command(text: String) = requireNotNull(logCommand(text, today))

    @Test fun copiesOnlyTheRequestedSnackAndAcceptsDateCorrection() {
        val request = "今天加餐跟前天一样"
        val copy = command(request)
        val snack = rice.copy(dateEpochDay = day - 2, mealType = MealType.SNACK)
        val milk = snack.copy(id = 2, name = "牛奶")
        assertEquals(LogCommand(LogAction.COPY, day - 2, MealType.SNACK, target = MealType.SNACK), copy)
        assertEquals(listOf(snack, milk), copy.matches(listOf(snack, milk, rice.copy(dateEpochDay = day - 2), snack.copy(dateEpochDay = day - 1))))
        assertEquals(copy, command("今天加餐跟26号一样"))
        assertEquals(copy, retryMealCopy("26号", "今天加餐跟昨天一样", today))
        assertNull(retryMealCopy("26号", "昨天吃了什么", today))
        assertEquals(day - 1, retryMealCopy("昨天", request, today)?.day)
        assertEquals(LocalDate.of(2025,12,31).toEpochDay(), retryMealCopy("31号", request, LocalDate.of(2026,1,1))?.day)
        assertEquals(LogAction.CLARIFY, command("今天加餐跟32号一样").action)
    }

    @Test fun editsScaleAndKeepReviewSeparate() {
        val edit = command("把刚才记录的米饭改成150克")
        assertEquals(listOf(rice), edit.matches(listOf(rice)))
        val dish = logsReview(listOf(rice), rice.mealType, edit.grams).dishes.single()
        assertEquals(174.0, dish.nutrition.caloriesKcal, 0.001)
        assertEquals(150.0, dish.grams, 0.001)
        assertEquals(MealType.LUNCH, command("刚才那顿算午餐").target)
        assertNull(logCommand("改成晚餐", today))
        assertEquals(LogAction.CLARIFY, command("米饭改成0克").action)
    }

    @Test fun restrictsToRequestedDayAndMeal() {
        val delete = command("删除今天早上的牛奶")
        val milk = rice.copy(name = "牛奶", mealType = MealType.BREAKFAST)
        assertEquals(listOf(milk), delete.matches(listOf(milk, milk.copy(dateEpochDay = day-1), rice)))
        val copy = command("今天早餐和昨天一样")
        assertEquals(LogAction.COPY, copy.action)
        assertEquals(day-1, copy.day)
        assertEquals(MealType.BREAKFAST, copy.target)
        assertEquals(LogAction.UNDO, command("撤销上一次记录").action)
        val previous = AssistantQuery(QueryKind.HISTORY, day-1, day-1, MealType.LUNCH)
        assertEquals(day-1, logCommand("删除米饭", today, previous)?.day)
        assertNull(logCommand("今天吃了100克米饭", today))
    }

    @Test fun ambiguousRecordsRequireAnExplicitChoice() {
        val dinner = rice.copy(id = 2, mealType = MealType.DINNER)
        val logs = listOf(rice, dinner)
        val choice = LogChoice(command("删除米饭"), logs)
        assertEquals(listOf(dinner), choice.resolve("晚餐")?.matches(logs))
        assertEquals(listOf(rice), choice.resolve("第1条")?.matches(logs))
        assertNull(choice.resolve("3"))
        assertNull(choice.resolve("米饭"))
    }

    @Test fun recommendationsKeepConstraints() {
        val gap = requireNotNull(assistantQuery("我今天还差多少蛋白质", today))
        val dinner = requireNotNull(assistantQuery("那晚上吃什么好", today, gap))
        val avoid = requireNotNull(assistantQuery("不想吃鸡胸肉", today, dinner))
        val next = requireNotNull(assistantQuery("换一个", today, avoid))
        assertEquals(MealType.DINNER, next.meal)
        assertEquals("蛋白质", next.metric)
        assertEquals(listOf("鸡胸肉"), next.excludedFoods)
    }
}
