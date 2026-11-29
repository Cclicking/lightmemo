package com.click.lightmemo.data

import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.Nutrition
import java.time.LocalDate
import java.util.Locale

internal const val PlanIntakeDays = 28
internal const val ExternalPlanOpening = "请阅读附件。我接下来两周想……，请先问我会影响计划安排的问题。"

internal val PlanConversationGuidance = """
    你是轻食记的饮食目标助手。任务是按具体日期制定热量、蛋白质、脂肪和碳水目标。
    先阅读计划资料和用户需求。只追问会改变安排的信息，一轮优先问一个最重要的问题。
    资料足够就直接给方案。近期摘要只反映已记录摄入，空白日期的摄入未知，有记录也不代表完整的一天。
    避免把记录偏少直接解释为实际吃得少。个人资料未提供时，只有确实影响安排才询问。
    用户希望按训练日安排时，优先沿用资料里明确给出的训练日期，告诉用户用了哪些具体日期并接受纠正。
    用户后续调整日期时，以最近一次明确要求为准，其余安排沿用最近一次草案。
""".trimIndent()

internal val PlanJsonGuidance = """
    计划使用 schemaVersion 1、startDate、endDate、days。日期均为 YYYY-MM-DD，并按实际日期逐日列出。
    startDate 和 endDate 使用所选范围。每个 date 仅写一次。days 每项有 date、label、caloriesKcal、proteinG、fatG、carbsG。
    蛋白质、脂肪、碳水用克，热量用 kcal，四个值都写数字。热量范围 500–10000、蛋白质 1–500、脂肪 1–300、碳水 1–800。
    留空的日期表示保持原样。如果明确区分训练日，训练日用标签「训练日」，休息日用「休息日」。
""".trimIndent()

internal class TargetPlanContext(
    val range: TargetPlanRange,
    val cutoff: LocalDate,
    settings: AppSettings,
    logs: List<FoodLog>,
    includeProfile: Boolean,
) {
    private val firstDay = cutoff.minusDays(PlanIntakeDays - 1L)
    private val loggedDays = logs.filter { it.dateEpochDay in firstDay.toEpochDay()..cutoff.toEpochDay() }
        .groupBy { it.dateEpochDay }
    val recordedDays: Int get() = loggedDays.size
    val coverage: ClosedRange<LocalDate>? = if (loggedDays.isEmpty()) null else
        LocalDate.ofEpochDay(loggedDays.keys.min())..LocalDate.ofEpochDay(loggedDays.keys.max())
    private val existing = settings.targetPlan.days.filterKeys { it in range.days }.toSortedMap()
    val trainingDates: Set<Long> = existing.filterValues { it.day.isTrainingDay }.keys

    private val generalTargets = settings.currentTargets
    private val generalTargetChanges = (listOf(range.start.toEpochDay()) +
        settings.targetHistory.map { it.throughEpochDay + 1 }.filter { it in range.days })
        .distinct().sorted().map { LocalDate.ofEpochDay(it) to settings.generalTargetsForDate(it) }
    private val profile = if (includeProfile && settings.hasPersonalProfile) {
        "${settings.ageYears} 岁，${settings.gender.label}，${settings.heightCm} cm，" +
            "${settings.weightKg} kg，活动强度 ${settings.activityLevel.label}，目标 ${settings.fitnessGoal.label}"
    } else null
    val includesProfile: Boolean get() = profile != null

    fun summary(): String = buildString {
        appendLine("# 饮食目标计划资料")
        appendLine("计划范围 ${range.start} 至 ${range.end}（含首尾）")
        appendLine("数据截止 $cutoff（本地日期，今天的记录可能仍在增加）")
        appendLine()
        appendLine("## 近期逐日摄入")
        appendLine("查看范围 $firstDay 至 $cutoff，有记录 ${loggedDays.size}/$PlanIntakeDays 天。")
        coverage?.let {
            appendLine("记录覆盖 ${it.start} 至 ${it.endInclusive}，具体日期见下表。")
        }
        appendLine("无记录表示摄入未知，有记录也不代表全天记录完整。")
        appendLine("| 日期 | 记录数 | 热量 kcal | 蛋白质 g | 脂肪 g | 碳水 g |")
        appendLine("| --- | ---: | ---: | ---: | ---: | ---: |")
        for (epoch in firstDay.toEpochDay()..cutoff.toEpochDay()) {
            val entries = loggedDays[epoch]
            val date = LocalDate.ofEpochDay(epoch)
            if (entries == null) {
                appendLine("| $date | 无记录 | 未知 | 未知 | 未知 | 未知 |")
            } else {
                val total = entries.fold(Nutrition()) { sum, log -> sum + log.nutrition }
                appendLine("| $date | ${entries.size} | ${number(total.caloriesKcal)} | " +
                    "${number(total.proteinG)} | ${number(total.fatG)} | ${number(total.carbsG)} |")
            }
        }
        appendLine()
        appendLine("## 一般目标")
        appendLine("当前 ${generalTargets.display()}")
        generalTargetChanges.forEach { (start, targets) ->
            appendLine("- 所选期间从 $start 起 ${targets.display()}")
        }
        appendLine()
        appendLine("## 期间已有安排")
        if (existing.isEmpty()) appendLine("无")
        for ((_, saved) in existing) {
            val label = saved.day.label.replace(Regex("\\s+"), " ")
            val source = if (saved.manuallyEdited) "（已手动修改）" else ""
            appendLine("- ${saved.day.date} $label$source ${saved.day.targets.display()}")
        }
        if (trainingDates.isNotEmpty()) {
            appendLine("明确标为训练日的日期 ${trainingDates.sorted().joinToString("、") { LocalDate.ofEpochDay(it).toString() }}。")
        }
        if (profile != null) {
            appendLine()
            appendLine("## 用户选择提供的个人资料")
            appendLine(profile)
        }
    }

    fun markdown(): String = buildString {
        append(summary())
        appendLine()
        appendLine("## 给 AI 的对话指引")
        appendLine(PlanConversationGuidance)
        appendLine("先给出一份易读的方案供用户讨论。等用户确认后，再输出一个完整的 JSON 代码块。")
        appendLine(PlanJsonGuidance)
        appendLine()
        appendLine("以下是可导入的单日格式示例，请根据本次范围及需求替换示例数据。")
        appendLine("```json")
        appendLine(TargetPlanJson.encode(planFormatExample(range.start)))
        appendLine("```")
        appendLine()
        appendLine("## 可复制的开场白")
        appendLine(ExternalPlanOpening)
    }

    private fun DailyTargets.display() =
        "${number(calories)} kcal，蛋白质 ${number(proteinG)} g，脂肪 ${number(fatG)} g，碳水 ${number(carbsG)} g"

    private fun number(value: Number): String = String.format(Locale.ROOT, "%.1f", value.toDouble()).removeSuffix(".0")
}

internal fun planFormatExample(day: LocalDate): TargetPlanDraft {
    val date = day.toString()
    return TargetPlanDraft(1, date, date, listOf(PlannedTargetDay(date, "训练日", 2100f, 130f, 68f, 242f)))
}
