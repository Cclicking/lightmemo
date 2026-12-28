package com.click.lightmemo.ui.screens

import com.click.lightmemo.network.FoodChatMessage
import com.click.lightmemo.network.FoodChatQuestion
import com.click.lightmemo.viewmodel.PlanChatMessage
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AssistantTest {
    @Test fun switchesBetweenTasksAndKeepsFollowUps() {
        assertTrue(wantsPlan("帮我制定七天减脂计划", false))
        assertTrue(wantsPlan("周三周五", true))
        assertFalse(wantsPlan("午餐吃了一个鸡蛋", true))
        assertFalse(wantsPlan("大概100克", false))
        assertTrue(wantsPlan("调整我的训练日", false))
    }

    @Test fun mixedThreadRoundTripPreservesOrderAndOptions() {
        val turns = listOf(
            Turn(food = FoodChatMessage("早餐\n牛奶", true)),
            Turn(food = FoodChatMessage("确认份量", false, FoodChatQuestion("多少？", listOf("一杯")))),
            Turn(plan = PlanChatMessage("下周计划", true)),
        )
        val record = Conversation(turns, 2, 1, "早餐", false, true)
        val result = Json.decodeFromString<Conversation>(Json.encodeToString(record))
        assertEquals(record, result)
        assertEquals("早餐 牛奶", result.title)
        assertEquals("一杯", result.turns[1].options.first())
    }

    @Test fun planRepliesUseCalendarDatesAndKeepTrainingFrequencySeparate() {
        val today = LocalDate.of(2026, 12, 26)
        val nextWeek = AssistantPlanDates(today.plusDays(2).toEpochDay(), 7)
        assertEquals(nextWeek, assistantPlanDates("下周", today))
        assertEquals(nextWeek, assistantPlanDates("12月28日至1月3日", today))
        assertEquals(nextWeek.copy(days = 14), assistantPlanDates("改为两周", today, nextWeek))
        assertEquals(nextWeek, assistantPlanDates("每周训练3天", today, nextWeek))
        assertEquals(today.plusDays(1), assistantPlanDates("明天开始，减脂一周", today)!!.range.start)
        assertNull(assistantPlanDates("2月30日", today))
        assertNull(assistantPlanDates("0天", today))
        assertTrue(changesPlanPeriod("改成两周"))
        assertTrue(changesPlanPeriod("从后天开始"))
        assertFalse(changesPlanPeriod("每周一、三、五训练"))
    }

    @Test fun mealCardOnlySeparatesExplicitQuantities() {
        assertEquals(listOf("鸡蛋" to "2 个", "牛奶" to "250 毫升", "无糖咖啡" to null),
            mealRows("鸡蛋 2 个、牛奶 250 毫升、无糖咖啡"))
        assertEquals(listOf("包子一个" to "约80克", "寿司一个" to "约20克"),
            mealRows("包子一个，约80克、寿司一个，约20克。"))
        val combined = "沙拉（鸡肉、蔬菜）"
        assertEquals(listOf(combined to null, "牛奶" to "250ml"), mealRows("$combined、牛奶250ml"))
    }
}
