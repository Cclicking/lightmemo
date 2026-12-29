package com.click.lightmemo.ui.screens

import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.*
import com.click.lightmemo.viewmodel.StatsViewModel
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

internal enum class QueryKind { DISH, STATS, HISTORY, ANALYSIS, REMAINING, GAP, EXECUTION, WEEK, COMPARE }

@Serializable
internal data class AssistantQuery(
    val kind: QueryKind, val start: Long, val end: Long, val meal: MealType? = null,
    val metric: String? = null,
    val excludedFoods: List<String> = emptyList(),
    val historyFood: String? = null,
)

// Use the same daily cards for local, model and queued requests.
internal fun AssistantQuery.dailyCard(): AssistantQuery {
    if (kind != QueryKind.STATS || start != end || meal != null) return this
    return when (metric) {
        "热量" -> copy(kind = QueryKind.REMAINING, metric = null)
        in macroNames -> copy(kind = QueryKind.GAP)
        else -> this
    }
}

@Serializable
internal data class IntakeSummary(
    val nutrition: Nutrition,
    val target: Int? = null,
    val within: Int = 0,
    val over: Int = 0,
    val peakMeal: String? = null,
    val balance: Int? = null,
)

@Serializable
internal data class HistoryItem(val date: Long, val meal: String, val name: String, val grams: Int, val kcal: Int)

@Serializable
internal data class QueryCard(
    val query: AssistantQuery, val title: String, val lines: List<String>,
    val preset: PresetFood? = null, val recorded: Boolean = false,
    val intake: IntakeSummary? = null, val insight: String? = null,
    val mealAverage: Nutrition? = null, val mealDays: Int = 0, val observation: String? = null,
    val report: AssistantReport? = null,
    val historyItems: List<HistoryItem> = emptyList(),
    val historyCount: Int = 0,
    val calorieTotal: Nutrition? = null,
) {
    fun dish() = preset?.let { DishRecommendation(it, presetNutrition(it), 0, emptyList()) }
}

private val calendarDay = """(?:\d{4}[年/-])?\d{1,2}[月/-]\d{1,2}[日号]?"""
private val dateToken = Regex("""(?:(\d{4})[年/-])?(\d{1,2})[月/-](\d{1,2})[日号]?""")
private val periodWords = Regex(
    """$calendarDay(?:(?:到|至|~|～)($calendarDay|\d{1,2}[日号]))?|今天|今日|昨天|昨日|前天|本周|这周|上周|上星期|本星期|这星期|本月|这个月|上个月|上月|(?:最近|近期|近|过去|这)([0-9]+|[一二两三四五六七八九十]+)个?(天|日|周|星期|月)|最近|近期|这几天"""
)
private val shortMealTime = Regex("([今昨]|(?<![目提之以])前)(早|晚)(?:上|饭|餐)?")
private val mealWords = Regex("早[餐饭]|早上|午[餐饭]|中午|晚[餐饭]|晚上|加餐")
private val change = Regex("""那?(?:请)?(?:帮我)?(?:换成|改成|改为|换为|调整为|调整到|切换到|切换成|看看|看下|看一下|查一下|只看|看|查|统计|全部|所有)?(?:的)?(?:数据|统计|情况)?[呢啊吧吗？?。，,]*""")
private val swap = Regex("不吃|不要吃|不喜欢|不要.+|换一个|换一道|换个|再来一个|再推荐|换一份|换成|改成|不想吃|不要这个|再来一道|换换")
private val history = Regex("吃(了|过|的)(些|点|哪)?什么|喝了什么|吃了啥|吃了哪些|饮食记录|历史记录|查.{0,4}记录|吃过哪些|明细|具体吃了|吃的啥")
private val analysis = Regex("建议|怎么改|如何改|怎么调整|如何调整|怎么优化|如何优化|怎么搭配|分析|总结|复盘|吃得怎么样|吃得如何|吃的怎么样|饮食怎么样|为什么.*超|均衡|合理吗")
private val explicitWrite = Regex("^(?:请)?(?:帮我)?(?:记录一下|记一下|记一笔|记录这|补记|制定|创建|修改计划|调整计划)|制定.*计划|安排.*计划")
private val metricWords = Regex("蛋白质?|碳水(?:化合物)?|脂肪|总?热量|卡路里|大卡")
private val targetQuestion = Regex(
    "缺口|余量|余额|剩余|还剩|剩下?多少|差多少|缺多少|差几克|缺几克|差多远|还[差缺]|不足吗|够了没|达标了没|补足了吗|" +
        "(?:还(?:需要|要|需|能|可以|得)?(?:再)?(?:补充?|摄入|吃)?|(?:需要|得|要)补充?)多少|补多少|够不够|够了?[吗没]|达标了?[吗没]|超标了?[吗没]|超了多少"
)
// A daily macro overview shows intake alongside the goal and the difference.
private val macroOverview = Regex(
    "(?:蛋白质?|碳水(?:化合物)?|脂肪)(?:的)?(?:缺口?|缺乏|不足|达标|完成)?(?:的)?情况[呢啊吗？?。，,]*$"
)
private val nutritionQuestion = Regex("营养(?:素)?(?:的)?缺口|缺什么营养|营养(?:素)?还?缺什么|还缺哪些营养")
private val dailyOverview = Regex(
    """(?:那|请|帮我|查一下|查看|看看|看下|看一下|查|看|我|的|全天|总|摄入了?|多少|统计)*(三大营养素?|营养素?|热量|卡路里|蛋白质?|碳水(?:化合物)?|脂肪)(?:的|摄入量?|统计|情况|概览|怎么样|如何|是多少|多少|呢|啊|[？?。])*"""
)
private val fullDayWords = Regex("全天|整天|一整天|全体|全日|全部餐次|所有餐次")

internal fun needsQueryClarification(text: String, previous: AssistantQuery?): Boolean {
    if (previous == null || explicitWrite.containsMatchIn(text) || wantsPlan(text, false)) return false
    if (Regex("吃了|喝了|记下|补记|记录这|[餐饭][:：]").containsMatchIn(text)) return false
    val compact = text.filterNot { it.isWhitespace() }
    return Regex("比较|对比|^(那|请|帮我)*(换|改|切换|调整|看|查|只要|只看|重新|再来|按)|呢[？?]?$").containsMatchIn(compact) ||
        periodWords.matches(compact) || compact in listOf("明天", "后天", "下周", "下个月")
}

private fun parseDay(token: String, reference: LocalDate): LocalDate? = try {
    val parts = dateToken.matchEntire(token)?.groupValues
    if (parts == null) reference.withDayOfMonth(token.dropLast(1).toInt())
    else LocalDate.of(parts[1].toIntOrNull() ?: reference.year, parts[2].toInt(), parts[3].toInt())
} catch (_: java.time.DateTimeException) {
    null
}

internal fun mealDate(text: String, today: LocalDate, fallback: Long? = null): Long? {
    val compact = expandMealTimes(text)
    if (Regex("明天|明早|明晚|后天|下周|下个月").containsMatchIn(compact)) return null
    val periods = periodWords.findAll(compact).toList()
    if (periods.isEmpty()) return fallback ?: today.toEpochDay()
    val dates = periods.map {
        val (a, b) = queryDates(it, today) ?: return null
        if (a != b) return null
        a.toEpochDay()
    }.distinct()
    return dates.singleOrNull()
}

internal fun expandMealTimes(text: String) = shortMealTime.replace(text) {
    "${it.groupValues[1]}天${it.groupValues[2]}餐"
}

private fun queryDates(match: MatchResult, today: LocalDate): Pair<LocalDate, LocalDate>? {
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val month = today.withDayOfMonth(1)
    val (from, to) = when (match.value) {
        "今天", "今日" -> today to today
        "昨天", "昨日" -> today.minusDays(1) to today.minusDays(1)
        "最近", "近期", "这几天" -> today.minusDays(6) to today
        "前天" -> today.minusDays(2) to today.minusDays(2)
        "上周", "上星期" -> monday.minusWeeks(1) to monday.minusDays(1)
        "本周", "这周", "本星期", "这星期" -> monday to monday.plusDays(6)
        "本月", "这个月" -> month to month.plusMonths(1).minusDays(1)
        "上月", "上个月" -> month.minusMonths(1) to month.minusDays(1)
        else -> if (match.groups[2] != null) {
            val count = naturalNumber(match.groupValues[2])?.takeIf { it in 1..366 } ?: return null
            val start = when (match.groupValues[3]) {
                "周", "星期" -> today.minusWeeks(count.toLong())
                "月" -> today.minusMonths(count.toLong())
                else -> today.minusDays(count.toLong())
            }
            start.plusDays(1) to today
        } else {
            val start = parseDay(dateToken.find(match.value)?.value ?: return null, today) ?: return null
            val end = match.groups[1]?.let { parseDay(it.value, start) ?: return null } ?: start
            start to end
        }
    }
    if (from > today || match.groups[1] != null && to > today || to.toEpochDay() - from.toEpochDay() !in 0L..365L) return null
    return from to to
}

private val planEdit = Regex("制定|创建|新建|生成|安排|修改|调整|更改|改成|改为|延长|缩短|删除|取消|重新|开始执行|如何执行|怎么执行|如何完成|怎么完成|明天|后天|下周|下个月")
private val executionStatus = Regex("执行|完成|进度|达标|落实|达成|遵守|坚持|超标|做得|做的怎么样|怎么样|情况如何|进行得|进行到|跟上|偏离")
private val executionSummary = Regex("执行情况|执行进度|完成情况|计划情况|热量达标率|达标天数|(?:几|多少)天达标|达标了?(?:几|多少)天|按计划吃")
private val comparisonWords = Regex("对比|比较|比一?比|比一下|相比|相差|差多少|哪个.*高|哪天.*多")

private fun executionQuery(text: String, today: LocalDate, previous: AssistantQuery?): AssistantQuery? {
    val period = periodWords.find(text)
    val rest = period?.let { text.removeRange(it.range) } ?: text
    if (planEdit.containsMatchIn(text) || periodWords.containsMatchIn(rest) ||
        Regex("对比|比较|怎么做|怎么吃|吃什么|建议").containsMatchIn(text)) return null
    val follow = previous?.kind == QueryKind.EXECUTION && period != null && change.matches(rest)
    val named = "计划" in rest && executionStatus.containsMatchIn(rest)
    if (!follow && !named && !executionSummary.containsMatchIn(rest)) return null
    if (period == null) return reportQuery(QueryKind.EXECUTION, today.toEpochDay())
    val (from, to) = queryDates(period, today) ?: return null
    return AssistantQuery(QueryKind.EXECUTION, from.toEpochDay(), to.toEpochDay())
}

private fun mealFor(word: String): MealType = when (word.first()) {
    '早' -> MealType.BREAKFAST
    '午', '中' -> MealType.LUNCH
    '晚' -> MealType.DINNER
    else -> MealType.SNACK
}

// Parse both days before the ordinary single-period filter. The later day is always the subject.
private fun mealComparison(text: String, today: LocalDate, previous: AssistantQuery?): AssistantQuery? {
    if ("计划" in text || Regex("比较好|比较合适|比较适合|记录一下|记下|补记").containsMatchIn(text)) return null
    val periods = periodWords.findAll(text).toList()
    val pair = periods.size == 2
    if (!comparisonWords.containsMatchIn(text) && !(pair && "比" in text)) return null
    if (!pair && "差多少" in text) return null
    val meals = mealWords.findAll(text).map { mealFor(it.value) }.distinct().toList()
    if (meals.size > 1) return null
    val meal = meals.singleOrNull() ?: previous?.meal ?: if ("餐次" in text) MealType.LUNCH else return null
    val anchor = today.toEpochDay()
    if (periods.isEmpty()) return reportQuery(QueryKind.COMPARE, anchor, meal)
    if (periods.size > 2) return null
    val week = periods.firstOrNull { it.value in listOf("近7天", "近七天", "最近7天", "最近七天") }
    if (week != null && periods.all { it == week || it.value in listOf("今天", "今日") })
        return reportQuery(QueryKind.COMPARE, anchor, meal, 7)
    val days = periods.map {
        val (from, to) = queryDates(it, today) ?: return null
        if (from != to) return null
        from.toEpochDay()
    }
    if (days.size == 1 && days.single() in (anchor - 1)..anchor)
        return reportQuery(QueryKind.COMPARE, anchor, meal)
    if (days.max() - days.min() != 1L) return null
    return reportQuery(QueryKind.COMPARE, days.max(), meal)
}

internal fun assistantQuery(
    text: String, today: LocalDate, previous: AssistantQuery? = null,
): AssistantQuery? {
    val compact = expandMealTimes(text.filterNot { it.isWhitespace() })
    if (explicitWrite.containsMatchIn(compact)) return null
    val intent = compact.removePrefix("请").removePrefix("帮我").removePrefix("查看").removePrefix("看看").trimEnd('？', '?', '。')
    val anchor = today.toEpochDay()
    if (previous?.kind == QueryKind.WEEK && intent in listOf("上周", "上一周", "下周", "下一周", "再上一周")) {
        val next = previous.start + if ("上" in intent) -7L else 7L
        return if (next > anchor) null else reportQuery(QueryKind.WEEK, next)
    }
    if (previous?.kind == QueryKind.COMPARE && intent in listOf("对比前7天", "对比近7天", "对比前一天", "对比昨天"))
        return reportQuery(QueryKind.COMPARE, previous.end, previous.meal, if ("7" in intent) 7 else 1)
    if (intent == "摄入概览") return AssistantQuery(QueryKind.STATS, anchor, anchor)
    val period = intent.removePrefix("上周").removePrefix("本周").removePrefix("这周").removePrefix("的")
    val weekAnchor = if (intent.startsWith("上周")) anchor - 7 else anchor
    executionQuery(intent, today, previous)?.let { return it }
    if (period in listOf("饮食周报", "周报")) return reportQuery(QueryKind.WEEK, weekAnchor)
    mealComparison(intent, today, previous)?.let { return it }
    if ("计划" in compact) return null
    if (Regex("^(请)?(帮我)?(记录|记下|补记)").containsMatchIn(compact) && !history.containsMatchIn(compact)) return null
    if (Regex("比较|对比|明天|后天|下周|下个月").containsMatchIn(compact) && !Regex("吃什么|推荐").containsMatchIn(compact)) return null
    val match = periodWords.find(compact)
    val dates = match?.let { queryDates(it, today) ?: return null }
    val rest = match?.let { compact.removeRange(it.range) } ?: compact
    if (periodWords.containsMatchIn(rest)) return null
    val meal = mealWords.find(rest)?.let { mealFor(it.value) }
    val overview = dailyOverview.matchEntire(rest)?.groupValues?.get(1)
    if (overview != null && dates?.first == dates?.second) {
        val general = "营养" in overview
        val day = dates?.first?.toEpochDay() ?: previous?.takeIf { it.start == it.end }?.start ?: anchor
        if (general) return reportQuery(QueryKind.GAP, day)
        if (previous == null && dates == null) {
            val name = when (overview.first()) {
                '蛋' -> "蛋白质"
                '碳' -> "碳水"
                '脂' -> "脂肪"
                else -> "热量"
            }
            return AssistantQuery(QueryKind.STATS, day, day, metric = name).dailyCard()
        }
    }
    val metric = when (metricWords.find(rest)?.value?.first()) {
        '蛋' -> "蛋白质"
        '碳' -> "碳水"
        '脂' -> "脂肪"
        null -> null
        else -> "热量"
    }
    val allMeals = fullDayWords.containsMatchIn(rest) || rest.matches(Regex("(?:换成|改成|看|查看)?(?:全天|全部餐次|所有餐次|全部)[呢？?]?"))
    val filterOnly = change.matches(fullDayWords.replace(metricWords.replace(mealWords.replace(rest, ""), ""), "").replace("的", ""))
    val follow = previous != null && (allMeals || filterOnly && (dates != null || meal != null || metric != null))
    // A gap compares one day's intake against that day's goal, never a single meal or a date range.
    val lastGap = previous?.takeIf { it.kind == QueryKind.GAP }
    val gapFollow = lastGap != null && filterOnly && (metric != null || dates != null || allMeals) &&
        !Regex("统计|摄入|总量|情况").containsMatchIn(rest)
    val asksTarget = targetQuestion.containsMatchIn(rest) ||
        (metric in macroNames && macroOverview.containsMatchIn(rest) &&
            !Regex("摄入|统计|总量|平均|日均").containsMatchIn(rest))
    if (meal == null && dates?.first == dates?.second && !history.containsMatchIn(rest) &&
        !Regex("蛋白粉|蛋白棒|蛋白饮|推荐|吃什么|怎么补").containsMatchIn(rest)) {
        val context = previous?.takeIf {
            it.start == it.end && it.meal == null && (it.kind == QueryKind.GAP ||
                it.kind == QueryKind.STATS && it.metric != null && metric == null && asksTarget)
        }
        val day = dates?.first?.toEpochDay() ?: context?.start ?: anchor
        val general = nutritionQuestion.containsMatchIn(rest)
        val nutrient = metric ?: context?.metric
        if (general || (asksTarget || gapFollow) && (nutrient in macroNames || nutrient == null && lastGap != null)) {
            return reportQuery(QueryKind.GAP, day).copy(metric = if (general) null else nutrient)
        }
        if (nutrient == "热量" && (asksTarget || gapFollow)) {
            return AssistantQuery(QueryKind.REMAINING, day, day)
        }
    }
    val evaluation = Regex("怎么样|咋样|如何|好不好|好[吗么]|多不多|多吗|偏高|高不高|合适吗|合理不|有何问题|表现|趋势|变化|波动")
    val kind = when {
        (meal != null || dates != null || previous != null || "饮食" in rest) &&
            evaluation.containsMatchIn(rest) && !rest.contains("怎么做") -> QueryKind.ANALYSIS
        history.containsMatchIn(rest) -> QueryKind.HISTORY
        Regex("还能吃多少|还可以吃多少|剩余热量|还剩|剩多少|热量余额|热量剩余").containsMatchIn(rest) -> QueryKind.REMAINING
        analysis.containsMatchIn(rest) -> QueryKind.ANALYSIS
        Regex("统计|摄入了?多少|多少(大卡|卡路里|热量)|热量(情况|摄入)|超标了?吗|吃了多少|目标进度").containsMatchIn(rest) ||
            metric != null && (filterOnly || Regex("多少|摄入|总量|日均|平均|怎么样").containsMatchIn(rest)) -> QueryKind.STATS
        follow && previous.kind == QueryKind.ANALYSIS -> QueryKind.ANALYSIS
        follow && meal != null && previous.kind != QueryKind.DISH ->
            if (previous.metric != null || previous.kind == QueryKind.STATS) QueryKind.STATS else QueryKind.HISTORY
        follow && previous.kind in reportKinds -> QueryKind.STATS
        follow && previous.kind != QueryKind.DISH -> previous.kind
        dates != null && filterOnly && (previous != null || match?.groups?.get(2) != null || match?.value in listOf("最近", "近期", "这几天") || meal != null) -> QueryKind.STATS
        Regex("吃什么|吃点啥|吃啥|吃点什么|推荐.*(吃|菜|餐|饭|食物)").containsMatchIn(rest) ||
            previous?.kind == QueryKind.DISH && (swap.containsMatchIn(rest) || follow && meal != null) -> QueryKind.DISH
        else -> return null
    }
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val (from, to) = when {
        kind == QueryKind.DISH -> today to today
        dates != null -> dates
        allMeals && previous == null -> today to today
        previous != null && (follow || metric != null || meal != null || kind == QueryKind.ANALYSIS ||
            kind == QueryKind.HISTORY || kind == QueryKind.REMAINING && previous.start == previous.end) ->
            LocalDate.ofEpochDay(previous.start) to LocalDate.ofEpochDay(previous.end)
        kind == QueryKind.REMAINING || kind == QueryKind.HISTORY -> today to today
        else -> monday to monday.plusDays(6)
    }
    // A new date and metric specify a fresh scope. Date-only follow-ups keep the meal.
    val dailyMetric = dates != null && metric != null && meal == null
    val selectedMeal = if (allMeals || dailyMetric || kind == QueryKind.REMAINING) null else meal ?: previous?.meal.takeIf {
        val keepsFilter = follow || metric != null || kind == QueryKind.DISH || kind == QueryKind.ANALYSIS ||
            (kind == QueryKind.HISTORY && dates == null && "全天" !in rest)
        keepsFilter && (previous?.kind == QueryKind.DISH) == (kind == QueryKind.DISH)
    }
    if (kind == QueryKind.DISH) {
        val prior = previous?.takeIf { it.kind == QueryKind.DISH }
        val avoid = Regex("(?:不想吃|不喜欢|不吃|不要吃|不要)([^，。！？,、]+)").find(rest)
            ?.groupValues?.get(1)?.trimEnd('了', '吧')?.takeUnless { it in listOf("这个", "这道", "它", "") }
        val excluded = if ("都可以" in rest || "不限" in rest) emptyList()
            else (prior?.excludedFoods.orEmpty() + listOfNotNull(avoid)).distinct()
        val focus = metric ?: previous?.takeIf { it.kind == QueryKind.GAP || it.kind == QueryKind.DISH }?.metric
        return AssistantQuery(kind, anchor, anchor, selectedMeal, focus, excluded)
    }
    val selectedMetric = if (kind == QueryKind.STATS) metric ?: previous?.metric.takeIf { follow } else null
    return AssistantQuery(kind, from.toEpochDay(), to.toEpochDay(), selectedMeal, selectedMetric)
}

private fun Nutrition.macros() =
    "蛋白质 ${proteinG.roundToInt()} g · 碳水 ${carbsG.roundToInt()} g · 脂肪 ${fatG.roundToInt()} g"

// Only group standalone eggs for a generic count. Mixed dishes have no reliable egg weight.
private val eggNames = setOf("鸡蛋", "水煮鸡蛋", "水煮蛋", "白煮鸡蛋", "白煮蛋", "煮鸡蛋", "煮蛋", "熟鸡蛋", "茶叶蛋", "荷包蛋", "煎鸡蛋", "煎蛋")

internal fun statsCard(query: AssistantQuery, state: StatsViewModel.StatsUiState, logs: List<FoodLog>): QueryCard {
    val day = query.start == query.end
    val names = query.historyFood?.let { if (it == "鸡蛋") eggNames else setOf(normalizeFoodName(it)) }
    val entries = logs.filter {
        it.dateEpochDay in query.start..query.end && (query.meal == null || it.mealType == query.meal) &&
            (names == null || normalizeFoodName(it.name) in names)
    }
    val mealTotals = if (query.kind == QueryKind.ANALYSIS && query.meal != null)
        entries.groupBy { it.dateEpochDay }.mapValues { (_, foods) ->
            foods.fold(Nutrition()) { sum, entry -> sum + entry.nutrition }
        } else emptyMap()
    val mealAverage = if (mealTotals.isEmpty()) null else
        mealTotals.values.fold(Nutrition()) { sum, item -> sum + item }.times(1.0 / mealTotals.size)
    val observation = if (mealAverage != null && !day) {
        val low = mealTotals.minBy { it.value.caloriesKcal }
        val high = mealTotals.maxBy { it.value.caloriesKcal }
        val min = low.value.caloriesKcal.roundToInt()
        val max = high.value.caloriesKcal.roundToInt()
        val meal = query.meal!!.label
        fun date(epoch: Long) = LocalDate.ofEpochDay(epoch).let { "${it.monthValue}月${it.dayOfMonth}日" }
        when {
            mealTotals.size == 1 -> "只有${date(high.key)}记录了$meal，暂时无法比较。"
            min == max -> "有记录的 ${mealTotals.size} 天里，${meal}热量基本相同。"
            else -> "${date(high.key)}${meal}热量最高，达到 $max kcal，比${date(low.key)}多 ${max - min} kcal。"
        }
    } else null
    var intake: IntakeSummary? = null
    var calorieTotal: Nutrition? = null
    var preview = emptyList<HistoryItem>()
    val lines = buildList {
        if (query.kind == QueryKind.HISTORY) {
            val ordered = entries.sortedWith(compareByDescending<FoodLog> { it.dateEpochDay }.thenBy { it.mealType.ordinal })
            preview = ordered.take(4).map {
                HistoryItem(it.dateEpochDay, it.mealType.label, it.name, it.grams.roundToInt(), it.nutrition.caloriesKcal.roundToInt())
            }
            if (entries.isEmpty()) add("没有找到对应的饮食记录")
            ordered.take(20).forEach {
                val date = if (day) "" else "${LocalDate.ofEpochDay(it.dateEpochDay)} "
                add("$date${it.mealType.label} · ${it.name} ${it.grams.roundToInt()} g · ${it.nutrition.caloriesKcal.roundToInt()} kcal")
            }
            if (entries.size > 20) add("共 ${entries.size} 条，显示最近 20 条")
        } else if (query.metric != null || query.meal != null) {
            val days = entries.distinctBy { it.dateEpochDay }.size
            if (days == 0) {
                add("这段时间暂无对应记录")
            } else {
                val total = entries.fold(Nutrition()) { sum, entry -> sum + entry.nutrition }
                if (query.metric == "热量" || (query.metric == null && query.kind == QueryKind.STATS)) {
                    calorieTotal = total
                }
                val value = when (query.metric) {
                    "蛋白质" -> total.proteinG
                    "碳水" -> total.carbsG
                    "脂肪" -> total.fatG
                    else -> total.caloriesKcal
                }
                val unit = if (query.metric == null || query.metric == "热量") "kcal" else "g"
                add("合计 ${value.roundToInt()} $unit")
                if (!day) add("记录 $days 天 · 日均 ${(value / days).roundToInt()} $unit")
                if (mealAverage != null && !day) add("日均 " + mealAverage.macros())
                else if (query.metric == null) add(total.macros())
            }
        } else if (day) {
            val total = state.daily.single().total
            val target = state.targetSettings.targetsForDate(query.start).calories
            val left = (target - total.caloriesKcal).roundToInt()
            intake = IntakeSummary(total, target = target.roundToInt(), balance = left,
                within = state.daysHitTarget, over = state.daysOverTarget)
            if (!state.hasData) add("当天暂无饮食记录")
            add("已记录 ${total.caloriesKcal.roundToInt()} / ${target.roundToInt()} kcal")
            add(if (left >= 0) "剩余 $left kcal" else "超出目标 ${-left} kcal")
            if (state.hasData) add(total.macros())
        } else if (!state.hasData) {
            add("这段时间暂无饮食记录")
        } else {
            val peak = state.mealCalories.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key?.label
            intake = IntakeSummary(state.averageNutrition, within = state.daysHitTarget,
                over = state.daysOverTarget, peakMeal = peak)
            add("记录 ${state.loggedDays} 天 · 日均 ${state.averageKcal.roundToInt()} kcal")
            if (query.kind == QueryKind.REMAINING) {
                val balance = state.daily.filter { it.dateEpochDay in state.loggedEpochDays }.sumOf {
                    state.targetSettings.targetsForDate(it.dateEpochDay).calories - it.total.caloriesKcal
                }.roundToInt()
                intake = intake?.copy(balance = balance)
                add(if (balance >= 0) "记录日合计剩余 $balance kcal" else "记录日合计超出目标 ${-balance} kcal")
            }
            add("目标内 ${state.daysHitTarget} 天 · 超出 ${state.daysOverTarget} 天")
            add("日均 " + state.averageNutrition.macros())
            if (peak != null) add("摄入热量最多的餐次为$peak")
        }
    }
    val title = query.meal?.label.orEmpty() + when {
        query.historyFood != null -> {
            val name = query.historyFood
            val grams = entries.sumOf { it.grams }
            val preset = (state.foodPresets + com.click.lightmemo.data.DefaultPresetFoods)
                .firstOrNull { it.name == name && it.defaultGrams > 0 }
            val count = if (preset?.portionLabel?.replace(" ", "") == "1个" && grams > 0)
                "（约 ${(grams / preset.defaultGrams * 10).roundToInt() / 10.0} 个）" else ""
            if (entries.isEmpty()) "$name · 暂无记录" else "$name · ${grams.roundToInt()} g$count"
        }
        query.kind == QueryKind.HISTORY -> "饮食记录"
        query.meal != null && query.kind == QueryKind.ANALYSIS -> "分析"
        query.metric != null -> query.metric + "统计"
        else -> "饮食统计"
    }
    val insight = if (query.kind == QueryKind.ANALYSIS && entries.isNotEmpty()) {
        val top = entries.groupBy { it.name }.maxByOrNull { (_, foods) ->
            foods.sumOf { it.nutrition.caloriesKcal }
        }?.key
        when {
            !day && entries.distinctBy { it.dateEpochDay }.size < state.elapsedDays ->
                "有些天没有对应记录。建议先补齐记录，再比较每天的摄入量。"
            observation != null -> null
            entries.size == 1 -> "只记录了「$top」。如果还有饮料、酱料或配菜，可以补记，方便核对总热量。"
            else -> "「$top」在这些记录中贡献的热量最多。建议先核对它的份量，再决定下次是否调整。"
        }
    } else null
    return QueryCard(query, title, lines, intake = intake, insight = insight,
        calorieTotal = calorieTotal, historyItems = preview, historyCount = if (query.kind == QueryKind.HISTORY) entries.size else 0,
        mealAverage = mealAverage, mealDays = mealTotals.size, observation = observation)
}

internal suspend fun StatsViewModel.queryCard(
    query: AssistantQuery, today: LocalDate, recent: List<String>,
): QueryCard {
    val (state, logs) = assistantSnapshot(LocalDate.ofEpochDay(query.start), LocalDate.ofEpochDay(query.end), today)
    if (query.kind in reportKinds) return reportCard(query, state, logs, today.toEpochDay())
    if (query.kind != QueryKind.DISH) return statsCard(query, state, logs)
    val context = assistantRecommendationContext(state)
    val ranked = RecommendationEngine.rank(query.meal?.let {
        context.copy(mealFrequency = state.foodMealFrequency[it].orEmpty())
    } ?: context)
    val allowed = ranked.filterNot { candidate ->
        query.excludedFoods.any { food ->
            food in candidate.preset.name || candidate.preset.components.any { food in it.name }
        }
    }
    val choices = when (query.metric) {
        "蛋白质" -> allowed.sortedByDescending { it.nutrition.proteinG }
        "碳水" -> allowed.sortedByDescending { it.nutrition.carbsG }
        "脂肪" -> allowed.sortedByDescending { it.nutrition.fatG }
        else -> allowed
    }
    val dish = RecommendationEngine.pick(choices, recent)
        ?: return QueryCard(query, "吃什么", listOf("暂无可推荐的菜品"))
    return QueryCard(query, dish.preset.name, listOf(
        "${dish.preset.defaultGrams.roundToInt()} g · ${dish.nutrition.caloriesKcal.roundToInt()} kcal",
        dish.nutrition.macros(),
    ) + dish.reasons, dish.preset)
}

internal fun comparisonAnswer(text: String, today: LocalDate, pending: CardIntent?): CardIntent? {
    val compact = text.filterNot(Char::isWhitespace).trimEnd('？', '?', '。')
    if (pending == null && !Regex("对比|比较|比一下").containsMatchIn(compact)) return null
    val rest = mealWords.replace(periodWords.replace(compact, ""), "")
    if (!Regex("(?:请|帮我|对比|比较|比一下|一下|看看|和|跟|与|的|那|就|吧|呢|热量|两天|，|,)*").matches(rest)) return null
    val slots = mealWords.findAll(compact).map { mealFor(it.value) }.distinct().toList()
    if (slots.size > 1) return null
    val meal = slots.singleOrNull()?.label ?: pending?.meal
    val periods = periodWords.findAll(compact).toList()
    if (periods.isEmpty()) return pending?.copy(meal = meal) ?: CardIntent("COMPARE", meal = meal)
    if (periods.size != 2) return null
    val days = periods.map {
        val (a, b) = queryDates(it, today) ?: return null
        if (a != b) return null
        a
    }.sorted()
    if (days[0].plusDays(1) != days[1]) return null
    return CardIntent("COMPARE", days.first().toString(), days.last().toString(), meal)
}
