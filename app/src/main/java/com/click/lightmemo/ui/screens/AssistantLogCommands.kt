package com.click.lightmemo.ui.screens

import com.click.lightmemo.domain.*
import com.click.lightmemo.viewmodel.buildManualMealRecognition
import java.time.LocalDate

internal enum class LogAction { EDIT, DELETE, COPY, UNDO, CLARIFY }
internal data class LogCommand(
    val action: LogAction, val day: Long = 0, val meal: MealType? = null,
    val name: String = "", val grams: Double? = null, val target: MealType? = null,
    val latest: Boolean = false,
    val selectedId: Long? = null,
)

private val slots = "早餐|午餐|晚餐|加餐"
private fun slot(value: String) = MealType.entries.find { it.label == value }

private val copyDate = Regex("昨天|前天|[0-9]{1,2}[号日]")

private fun sourceDay(value: String, today: LocalDate): Long? = when (value) {
    "昨天" -> today.minusDays(1)
    "前天" -> today.minusDays(2)
    else -> {
        val day = value.dropLast(1).toInt()
        val month = if (day > today.dayOfMonth) today.minusMonths(1) else today
        if (day !in 1..month.lengthOfMonth()) null else month.withDayOfMonth(day)
    }
}?.toEpochDay()

internal fun retryMealCopy(text: String, previousRequest: String?, today: LocalDate): LogCommand? {
    if (previousRequest == null || !copyDate.matches(text)) return null
    val previous = logCommand(previousRequest, today)?.takeIf { it.action == LogAction.COPY } ?: return null
    val day = sourceDay(text, today) ?: return LogCommand(LogAction.CLARIFY)
    return previous.copy(day = day)
}

internal fun logCommand(text: String, today: LocalDate, previous: AssistantQuery? = null): LogCommand? {
    val s = text.filterNot(Char::isWhitespace).trimEnd('。', '！', '!').removePrefix("请").removePrefix("帮我")
        .removePrefix("把").replace("早上", "早餐").replace("中午", "午餐").replace("晚上", "晚餐")
    if (Regex("撤销(上一次|上次|刚才的|刚才)?(记录|操作|修改|删除)?").matches(s)) return LogCommand(LogAction.UNDO)
    Regex("(?:今天)?($slots)(?:和|跟|照搬|照抄)(${copyDate.pattern})(?:的)?($slots)?(?:一样|相同)?").matchEntire(s)?.let {
        val target = slot(it.groupValues[1])
        val day = sourceDay(it.groupValues[2], today) ?: return LogCommand(LogAction.CLARIFY)
        return LogCommand(LogAction.COPY, day, slot(it.groupValues[3]) ?: target, target = target)
    }
    val delete = Regex("^(删除|删掉|删了|移除)|(?:删除|删掉)$")
    val change = Regex("(?:改为|改成|调整为|改到|算作|算|挪到|移到)($slots|[0-9.]+(?:克|[gG]))$")
    val match = change.find(s)
    if (match?.range?.first == 0 && slot(match.groupValues[1]) != null) return null
    val deleting = delete.containsMatchIn(s)
    if (!deleting && match == null) return null
    val bad = LogCommand(LogAction.CLARIFY)
    if (s.contains("计划")) return null
    if (deleting && match != null) return bad
    val dest = match?.groupValues?.get(1).orEmpty()
    val grams = if (dest.endsWith("克") || dest.endsWith("g", true))
        dest.dropLast(1).toDoubleOrNull()?.takeIf { it > 0 && it <= 10000 } ?: return bad else null
    val subject = s.replace(delete, "").replace(change, "").removePrefix("修改")
    val parts = Regex("(今天|昨天|前天|刚才|上一条|上一次)?(?:那顿|这顿|的)?($slots)?(?:记录的|的|吃的)?(.*)").matchEntire(subject) ?: return bad
    val (date, meal, raw) = parts.destructured
    val latest = date in listOf("刚才", "上一条", "上一次")
    val history = previous?.takeIf { it.kind == QueryKind.HISTORY && it.start == it.end }
    val day = when (date) {
        "昨天" -> today.minusDays(1).toEpochDay()
        "前天" -> today.minusDays(2).toEpochDay()
        "" -> history?.start ?: today.toEpochDay()
        else -> today.toEpochDay()
    }
    val name = raw.removePrefix("的").removeSuffix("的记录").removeSuffix("这条记录").let { if (it == "记录") "" else it }
    if (name.isBlank() && !latest && meal.isEmpty()) return bad
    return LogCommand(if (deleting) LogAction.DELETE else LogAction.EDIT, day,
        slot(meal) ?: history?.meal?.takeIf { date.isEmpty() }, name, grams, slot(dest), latest)
}

internal fun LogCommand.matches(logs: List<FoodLog>): List<FoodLog> {
    if (selectedId != null) return logs.filter { it.id == selectedId && it.dateEpochDay == day }
    val candidates = logs.filter { it.dateEpochDay == day && (meal == null || it.mealType == meal) }
    val named = if (name.isBlank()) candidates else candidates.filter { it.name == name }
        .ifEmpty { candidates.filter { name in it.name } }
    if (!latest) return named
    val last = named.maxByOrNull { it.id } ?: return emptyList()
    return if (name.isNotBlank()) listOf(last) else named.filter {
        it.mealType == last.mealType && it.mealMinuteOfDay == last.mealMinuteOfDay
    }
}

internal data class LogChoice(val command: LogCommand, val options: List<FoodLog>) {
    val prompt get() = "要操作哪一条？可回复序号或餐次。\n" + options.mapIndexed { i, log ->
        val time = log.mealMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()
        "${i + 1}. ${log.mealType.label} $time ${log.name} ${log.grams} 克"
    }.joinToString("\n")

    fun resolve(text: String): LogCommand? {
        val index = text.removePrefix("第").removeSuffix("条").removeSuffix("个").toIntOrNull()
        val chosen = if (index != null) options.getOrNull(index - 1)
            else options.singleOrNull { text == it.mealType.label || text == it.name }
        return chosen?.let { command.copy(selectedId = it.id) }
    }
}

internal fun logsReview(logs: List<FoodLog>, meal: MealType, grams: Double?): MealRecognition {
    val dishes = logs.map { log ->
        val weight = grams ?: log.grams
        val base = buildManualMealRecognition(log.name, weight, log.nutrition * (weight / log.grams)).dishes.single()
        val total = log.components.sumOf { it.estimatedWeightG }
        if (total <= 0 || log.components.any { it.nutritionReference == null }) base else {
            val ratio = weight / total
            base.copy(components = log.components.map {
                it.copy(id = java.util.UUID.randomUUID().toString(), estimatedWeightG = it.estimatedWeightG * ratio,
                    weightMinG = it.weightMinG * ratio, weightMaxG = it.weightMaxG * ratio)
            })
        }
    }
    return MealRecognition(false, meal.label, dishes, 1.0, emptyList())
}
