package com.click.lightmemo.data

import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.Nutrition
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TargetPlanTest {
    private val start = LocalDate.of(2026, 11, 30)
    private val example = planFormatExample(start)
    private val day = example.days.single()

    @Test fun rawAndFencedPlansUseTheSameExactDateValidation() {
        val raw = TargetPlanJson.encode(example)
        assertEquals(example, TargetPlanJson.parse("\uFEFF$raw"))
        assertEquals(example, TargetPlanJson.parse("这里是计划。\n\n```json\n$raw\n```\n\n请预览。"))
        assertEquals(example, TargetPlanJson.parse("```JSON\r\n$raw\r\n```"))
        assertInvalid(raw.replace("2026-11-30", "2026-11-31"), "startDate")
        assertInvalid(raw.replace("\"endDate\": \"2026-11-30\"", "\"endDate\": \"2026-11-29\""), "endDate")
        assertInvalid(raw.replace("\"date\": \"2026-11-30\"", "\"date\": \"2026-12-01\""), "2026-12-01 超出计划范围")
        assertInvalid(raw.replace("\"schemaVersion\": 1", "\"schemaVersion\": 9"), "schemaVersion 9")
        assertInvalid(raw.replace("\"fatG\": 68.0,", ""), "2026-11-30 的 fatG")
        assertInvalid(raw.replace("\"fatG\": 68.0", "\"fatG\": \"68\""), "2026-11-30 的 fatG")
        assertInvalid(raw.replace("\"fatG\": 68.0", "\"fatG\": 0.0"), "2026-11-30 脂肪")
        assertInvalid(raw.dropLast(3), "JSON")
        assertInvalid("```json\n$raw\n```\n```json\n$raw\n```", "一个 JSON 代码块")
        val row = raw.substringAfter("\"days\": [").substringBeforeLast(']').trim()
        assertInvalid(raw.replace(row, "$row,$row"), "2026-11-30 重复")
        val warning = raw.replace("2100.0", "4000.0")
        assertTrue(TargetPlanJson.parse(warning).days.single().targets.warnings().isNotEmpty())
    }

    @Test fun markdownContainsOnlySelectedDataAndItsExampleCanBeImported() {
        val cutoff = start.minusDays(1)
        val log = FoodLog(name = "不应导出的食物名称", mealType = MealType.LUNCH, grams = 100.0,
            nutrition = Nutrition(222.0, 10.0, 20.0, 4.0), dateEpochDay = cutoff.toEpochDay(),
            note = "private-note", imageUri = "private-photo.png")
        val settings = AppSettings(
            apiPresets = listOf(ApiPreset(baseUrl = "https://private.example", apiKey = "private-key")),
            systemBackground = "private-setting", heightCm = 177f, weightKg = 71f, ageYears = 33,
            targetPlan = TargetPlanSchedule(mapOf(day.epochDay to SavedTargetDay(day, true))),
        )
        val range = TargetPlanRange(start, start.plusDays(13))
        val context = TargetPlanContext(range, cutoff, settings, listOf(log, log.copy(dateEpochDay = cutoff.toEpochDay() - 28)), false)
        assertEquals(cutoff..cutoff, context.coverage)
        assertEquals(1, context.recordedDays)
        val text = context.markdown()
        assertEquals(example, TargetPlanJson.parse(text))
        assertTrue(text.contains("1/28"))
        assertTrue(text.contains("$cutoff | 1 | 222 | 10 | 4 | 20"))
        assertTrue(text.contains("无记录 | 未知"))
        assertTrue(text.contains("有记录也不代表全天记录完整"))
        assertTrue(text.contains("训练日（已手动修改）"))
        assertEquals(setOf(day.epochDay), context.trainingDates)
        listOf(log.name, "private-", "private.example", "177.0 cm").forEach { assertFalse(text.contains(it)) }
        assertTrue(TargetPlanContext(range, cutoff, settings, emptyList(), true).summary().contains("177.0 cm"))
    }

    @Test fun localDateActivationPreservesHistoryAndStopsOnUnscheduledDays() {
        val epochs = start.toEpochDay()
        val days = List(7) { day.copy(date = start.plusDays(it.toLong()).toString()) }
        val draft = example.copy(endDate = days.last().date, days = days)
        val schedule = TargetPlanSchedule().apply(draft, emptyMap(), true, epochs)
            .setEnabled(false, epochs + 3).setEnabled(true, epochs + 5)
        val settings = AppSettings(dailyCalorieTarget = 1950f, targetPlan = schedule,
            targetHistory = listOf(TargetHistoryEntry(epochs + 4, DailyTargets(1800f, 120f, 60f, 250f))))
        assertEquals(listOf(1800f, 2100f, 2100f, 2100f, 1800f, 1800f, 2100f, 2100f, 1950f),
            (-1L..7L).map { settings.targetsForDate(epochs + it).calories })
        assertEquals(1800f, settings.generalTargetsForDate(epochs).calories)
        assertEquals(1950f, settings.targetsForDate(epochs + 7, useDefaultMacros = false).calories)
        assertEquals(0f, settings.targetsForDate(epochs + 7, useDefaultMacros = false).proteinG)
        assertEquals(130f, settings.targetsForDate(epochs, useDefaultMacros = false).proteinG)
    }

    @Test fun pausingOnActivationDayKeepsLaterApplicationsPaused() {
        val epoch = day.epochDay
        val paused = TargetPlanSchedule().apply(example, emptyMap(), true, epoch).setEnabled(false, epoch)
        assertEquals(false, paused.activationForDate(epoch)?.value)
        assertNull(paused.apply(example, emptyMap(), true, epoch + 1).activeDay(epoch))
        assertNull(paused.apply(example, emptyMap(), true, epoch + 1).activeDay(epoch + 1))
    }

    @Test fun overlappingPlansProtectManualDaysAndKeepUnlistedDates() {
        val nextDay = day.copy(date = start.plusDays(7).toString())
        val previous = SavedTargetDay(day.copy(caloriesKcal = 2200f), manuallyEdited = true)
        val original = TargetPlanSchedule(mapOf(day.epochDay to previous, nextDay.epochDay to SavedTargetDay(nextDay, false)))
        val applied = original.apply(example, emptyMap(), true, day.epochDay)
        assertEquals(previous, applied.days[day.epochDay])
        assertEquals(nextDay, applied.activeDay(nextDay.epochDay))
        val replaced = applied.apply(example, mapOf(day.epochDay to previous), false, day.epochDay)
        assertEquals(SavedTargetDay(day, false), replaced.days[day.epochDay])
        assertEquals(replaced, replaced.apply(example, emptyMap(), false, day.epochDay))
        val concurrentEdit = previous.copy(day = previous.day.copy(caloriesKcal = 2500f))
        val changed = applied.copy(days = applied.days + (day.epochDay to concurrentEdit))
        assertEquals(concurrentEdit, changed.apply(example, mapOf(day.epochDay to previous), false, day.epochDay).days[day.epochDay])
    }

    private fun assertInvalid(input: String, message: String) {
        val failure = assertThrows(IllegalArgumentException::class.java) { TargetPlanJson.parse(input) }
        assertTrue(failure.message, failure.message.orEmpty().contains(message))
    }
}
