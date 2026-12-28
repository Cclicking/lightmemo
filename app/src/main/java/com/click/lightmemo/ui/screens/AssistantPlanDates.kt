package com.click.lightmemo.ui.screens

import com.click.lightmemo.data.TargetPlanRange
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.serialization.Serializable

@Serializable
internal data class AssistantPlanDates(val startDay: Long, val days: Int) {
    val range get() = LocalDate.ofEpochDay(startDay).let { TargetPlanRange(it, it.plusDays(days - 1L)) }
}

private val calendarDate = Regex("""(?:(\d{4})[年/-])?(\d{1,2})[月/-](\d{1,2})[日号]?""")
private val period = Regex("""(\d+|[一二两三四五六七八九十]+)个?(天|周|星期)""")
private val weekdays = "一二三四五六日"
private val nextWeek = Regex("""下(?:周|星期)([一二三四五六日天]?)""")

// Only an explicit change of period can replace an active plan's calendar.
// Weekday and frequency answers such as “每周一、三、五训练” belong to the model.
internal fun changesPlanPeriod(text: String): Boolean {
    val value = text.replace(" ", "")
    val edit = Regex("改成|改为|调整为|延长到|缩短到|换成|安排|计划|开始|起算|从").containsMatchIn(value)
    return edit && (calendarDate.containsMatchIn(value) || period.containsMatchIn(value) ||
        nextWeek.containsMatchIn(value) || Regex("今天|明天|后天").containsMatchIn(value))
}

internal fun naturalNumber(value: String): Int? {
    if (value.first().isDigit()) return value.toIntOrNull()
    val parts = value.replace('两', '二').split('十')
    fun digit(s: String) = "零一二三四五六七八九".indexOf(s).takeIf { it > 0 }
    if (parts.size == 1) return digit(value.replace('两', '二'))
    if (parts.size != 2) return null
    val tens = if (parts.first().isEmpty()) 1 else digit(parts.first()) ?: return null
    val ones = if (parts.last().isEmpty()) 0 else digit(parts.last()) ?: return null
    return tens * 10 + ones
}

/** Interpret the date answer locally before sharing the plan context with the selected provider. */
internal fun assistantPlanDates(
    text: String, today: LocalDate, proposed: AssistantPlanDates? = null,
): AssistantPlanDates? {
    val value = text.replace(Regex("\\s+"), "")
    val dates = calendarDate.findAll(value).toList()
    val week = nextWeek.find(value)
    val fallback = proposed?.range?.start ?: today.plusDays(1)
    val start = when {
        "后天" in value -> today.plusDays(2)
        "明天" in value || "明早" in value -> today.plusDays(1)
        "今天" in value || "今日" in value -> today
        week != null -> {
            val weekday = week.groupValues[1].replace('天', '日')
            today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(weekdays.indexOf(weekday).toLong())
        }
        else -> fallback
    }
    fun date(match: MatchResult, reference: LocalDate): LocalDate {
        val (year, month, day) = match.destructured
        val d = LocalDate.of(year.toIntOrNull() ?: reference.year, month.toInt(), day.toInt())
        return if (year.isBlank() && d < reference) d.plusYears(1) else d
    }
    return try {
        val from = dates.firstOrNull()?.let { date(it, today) } ?: start
        val duration = period.findAll(value).firstOrNull {
            val prefix = value.take(it.range.first)
            !prefix.endsWith("训练") && !prefix.endsWith("休息") && !prefix.endsWith("每周") &&
                !prefix.endsWith("每星期") && !prefix.endsWith("每")
        }
        val days = when {
            dates.size >= 2 -> date(dates[1], from).toEpochDay() - from.toEpochDay() + 1
            duration != null -> {
                val count = naturalNumber(duration.groupValues[1]) ?: return null
                count.toLong() * if (duration.groupValues[2] == "天") 1 else 7
            }
            week != null && week.groupValues[1].isEmpty() -> 7L
            value.all(Char::isDigit) && value.isNotEmpty() -> value.toLongOrNull() ?: return null
            else -> proposed?.days?.toLong() ?: 7L
        }
        if (days !in 1L..Int.MAX_VALUE.toLong() || from.year !in 1..9999 || from.plusDays(days - 1).year > 9999) null
        else AssistantPlanDates(from.toEpochDay(), days.toInt())
    } catch (_: DateTimeException) {
        null
    }
}
