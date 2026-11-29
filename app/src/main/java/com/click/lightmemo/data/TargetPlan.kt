package com.click.lightmemo.data

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.abs

/** Product presets; recommendations remain editable before applying. */
enum class FitnessGoal(val label: String, val calorieFactor: Float, val proteinPerKg: Float, val summary: String) {
    MAINTAIN("维持体重", 1f, 1.2f, "以估算的每日消耗为热量参考"),
    FAT_LOSS("减脂", 0.85f, 1.6f, "热量参考为每日消耗的 85%，蛋白质参考为 1.6 g/kg"),
    MUSCLE_GAIN("增肌", 1.1f, 1.6f, "热量参考为每日消耗的 110%，蛋白质参考为 1.6 g/kg"),
}

@Serializable
data class DailyTargets(val calories: Float, val proteinG: Float, val fatG: Float, val carbsG: Float) {
    fun errors(): List<String> = buildList {
        if (!calories.isFinite() || calories !in 500f..10000f) add("热量需为 500–10000 kcal")
        if (!proteinG.isFinite() || proteinG !in 1f..500f) add("蛋白质需为 1–500 g")
        if (!fatG.isFinite() || fatG !in 1f..300f) add("脂肪需为 1–300 g")
        if (!carbsG.isFinite() || carbsG !in 1f..800f) add("碳水需为 1–800 g")
    }

    fun warnings(): List<String> = buildList {
        if (errors().isEmpty()) {
            val macroCalories = proteinG * 4f + fatG * 9f + carbsG * 4f
            if (abs(macroCalories - calories) / calories > 0.1f) {
                add("营养素折算热量约为 ${macroCalories.toInt()} kcal，与热量目标相差超过 10%；如为有意调整，仍可保存。")
            }
        }
    }
}

/** Each entry preserves targets through this inclusive epoch day. */
@Serializable
data class TargetHistoryEntry(val throughEpochDay: Long, val targets: DailyTargets)

@Serializable
data class PlannedTargetDay(
    val date: String,
    val label: String,
    val caloriesKcal: Float,
    val proteinG: Float,
    val fatG: Float,
    val carbsG: Float,
) {
    val epochDay: Long get() = planDate(date, "date").toEpochDay()
    val targets: DailyTargets get() = DailyTargets(caloriesKcal, proteinG, fatG, carbsG)
    val isTrainingDay: Boolean get() = "训练日" in label && "非训练日" !in label
}

@Serializable
data class TargetPlanDraft(
    val schemaVersion: Int,
    val startDate: String,
    val endDate: String,
    val days: List<PlannedTargetDay>,
) {
    val range: TargetPlanRange get() = TargetPlanRange(planDate(startDate, "startDate"), planDate(endDate, "endDate"))

    fun validate(): TargetPlanDraft {
        require(schemaVersion == 1) { "不支持 schemaVersion $schemaVersion，目前仅支持版本 1" }
        val covered = range
        require(days.isNotEmpty()) { "days 至少需要一条日期安排" }
        val seen = mutableSetOf<String>()
        for (day in days) {
            val date = planDate(day.date, "days.date")
            require(date in covered) { "${day.date} 超出计划范围 ${covered.start} 至 ${covered.end}" }
            require(seen.add(day.date)) { "${day.date} 重复出现" }
            validatePlannedDay(day)
        }
        return this
    }
}

data class TargetPlanRange(val start: LocalDate, val end: LocalDate) {
    init { require(end >= start) { "endDate 不能早于 startDate" } }
    operator fun contains(date: LocalDate): Boolean = date in start..end
    val days: LongRange get() = start.toEpochDay()..end.toEpochDay()
}

private val isoPlanDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

internal fun planDate(text: String, field: String): LocalDate {
    val date = if (isoPlanDate.matches(text)) runCatching { LocalDate.parse(text) }.getOrNull() else null
    require(date != null && date.year >= 1) { "$field 的日期「$text」无效，请使用 YYYY-MM-DD" }
    return date
}

internal fun validatePlannedDay(day: PlannedTargetDay) {
    require(day.label.isNotBlank()) { "${day.date} 缺少 label（日期标签）" }
    val errors = day.targets.errors()
    require(errors.isEmpty()) { "${day.date} ${errors.joinToString("；")}" }
}

@Serializable
data class SavedTargetDay(val day: PlannedTargetDay, val manuallyEdited: Boolean)

@Serializable
data class TargetPlanSchedule(
    val days: Map<Long, SavedTargetDay> = emptyMap(),
    val activation: Map<Long, Boolean> = emptyMap(),
) {
    fun activationForDate(epochDay: Long): Map.Entry<Long, Boolean>? =
        activation.entries.filter { it.key <= epochDay }.maxByOrNull { it.key }

    fun activeDay(epochDay: Long): PlannedTargetDay? =
        days[epochDay]?.day?.takeIf { activationForDate(epochDay)?.value == true }

    fun setEnabled(enabled: Boolean, from: Long): TargetPlanSchedule {
        if ((activationForDate(from)?.value == true) == enabled) return this
        return copy(activation = activation + (from to enabled))
    }

    internal fun apply(
        draft: TargetPlanDraft,
        overwriteManual: Map<Long, SavedTargetDay>,
        enable: Boolean,
        today: Long,
    ): TargetPlanSchedule {
        val updated = days.toMutableMap()
        for (day in draft.validate().days) {
            val epoch = day.epochDay
            val existing = updated[epoch]
            if (existing?.manuallyEdited == true && overwriteManual[epoch] != existing) continue
            updated[epoch] = SavedTargetDay(day, manuallyEdited = false)
        }
        val schedule = copy(days = updated)
        return if (enable && activation.isEmpty()) schedule.setEnabled(true, today) else schedule
    }
}
