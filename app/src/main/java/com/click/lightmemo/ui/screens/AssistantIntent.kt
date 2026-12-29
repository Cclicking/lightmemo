package com.click.lightmemo.ui.screens

import com.click.lightmemo.domain.MealType
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Only read-only queries cross this boundary. No model-provided food quantities or totals.
@Serializable
internal data class CardIntent(
    val kind: String,
    val start: String? = null,
    val end: String? = null,
    val meal: String? = null,
    val metric: String? = null,
    val food: String? = null,
) {
    fun resolve(today: LocalDate, previous: AssistantQuery?, pending: CardIntent?): CardIntent? {
        if (kind == "COMPARE" && pending != null) {
            return if (start == null && end == null)
                copy(start = pending.start, end = pending.end, meal = meal ?: pending.meal)
            else copy(meal = meal ?: pending.meal)
        }
        if (kind != "FOLLOWUP") return this
        val last = previous ?: return null
        if (last.kind !in setOf(QueryKind.STATS, QueryKind.HISTORY, QueryKind.ANALYSIS, QueryKind.GAP, QueryKind.COMPARE)) return null
        if (start == null && end == null && meal == null && metric == null) return null
        if (start == null && end != null) return null
        val type = if (last.kind == QueryKind.HISTORY && metric != null) QueryKind.STATS else last.kind
        return copy(
            kind = type.name,
            start = start ?: LocalDate.ofEpochDay(last.start).toString(),
            end = if (start == null) LocalDate.ofEpochDay(last.end.coerceAtMost(today.toEpochDay())).toString() else end,
            meal = if (meal == "全天") null else meal ?: last.meal?.label,
            metric = metric ?: last.metric,
        )
    }

    fun query(today: LocalDate): AssistantQuery? {
        val type = QueryKind.entries.find { it.name == kind } ?: return null
        val slot = meal?.let { name -> MealType.entries.find { it.label == name || it.name == name } ?: return null }
        val nutrient = when (metric) {
            "蛋白" -> "蛋白质"
            "碳水化合物" -> "碳水"
            null, "蛋白质", "脂肪", "碳水", "热量" -> metric
            else -> return null
        }
        if (start == null && end != null) return null
        val from = start?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return null } ?: today
        val to = end?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return null } ?: from
        val span = to.toEpochDay() - from.toEpochDay()
        if (span !in 0L..365L || to > today || from.year !in 1..9999) return null
        val a = from.toEpochDay()
        val b = to.toEpochDay()
        return when (type) {
            QueryKind.COMPARE -> if (slot != null && span in listOf(1L, 7L) && nutrient in listOf(null, "热量"))
                AssistantQuery(type, a, b, slot) else null
            QueryKind.WEEK -> reportQuery(type, a).takeIf { end == null || b <= it.end }
            QueryKind.EXECUTION -> if (start == null) reportQuery(type, a) else AssistantQuery(type, a, b)
            QueryKind.GAP -> if (span == 0L && slot == null && nutrient != "热量")
                AssistantQuery(type, a, b, metric = nutrient) else null
            QueryKind.REMAINING -> if (span == 0L && slot == null && nutrient in listOf(null, "热量"))
                AssistantQuery(type, a, b) else null
            QueryKind.DISH -> AssistantQuery(type, today.toEpochDay(), today.toEpochDay(), slot)
            QueryKind.HISTORY -> AssistantQuery(type, a, b, slot)
            QueryKind.STATS, QueryKind.ANALYSIS -> AssistantQuery(type, a, b, slot, nutrient)
        }
    }
}

private fun intentJson(raw: String?) =
    raw?.trim()?.removePrefix("```json")?.removePrefix("```")?.removeSuffix("```")?.trim()

internal fun readCardIntent(raw: String?): CardIntent? {
    val json = intentJson(raw) ?: return null
    return runCatching { Json.decodeFromString<CardIntent>(json) }.getOrNull()
}

@Serializable
private data class ReadBatch(val tasks: List<CardIntent>)

internal fun readBatch(raw: String?, today: LocalDate): List<AssistantQuery>? {
    val json = intentJson(raw) ?: return null
    val tasks = runCatching { Json.decodeFromString<ReadBatch>(json).tasks }.getOrNull() ?: return null
    if (tasks.size !in 2..8) return null
    return tasks.map { it.query(today) ?: return null }.distinct()
}

private val combinedRead = Regex("吃了什么|吃了啥|吃过哪些|饮食明细|还剩|还能吃|还缺|还差|推荐|执行情况|饮食分析|摄入多少")
internal fun multipleReadCues(text: String) = combinedRead.findAll(text).map { it.value }.distinct().take(2).count() == 2

internal fun cardInstructions(today: LocalDate, last: AssistantQuery?, hasDraft: Boolean, pending: CardIntent? = null): String {
    val context = last?.let {
        "${it.kind} ${LocalDate.ofEpochDay(it.start)}至${LocalDate.ofEpochDay(it.end)} ${it.meal?.label.orEmpty()} ${it.metric.orEmpty()}"
    } ?: "无"
    return """
        仅识别饮食助手意图。今天 $today，星期${today.dayOfWeek.value}，上次查询：$context，有本餐草稿：$hasDraft。
        只返回一个 JSON 对象，示例 {"kind":"GAP","start":"$today","metric":"蛋白质"}。不输出解释、建议或营养数值。
        多个独立只读问题请按原顺序返回 {"tasks":[{"kind":"HISTORY"},{"kind":"REMAINING"}]}，每项写全日期和筛选条件。禁止把 CHAT、SWAP、FOLLOWUP 或写操作放进 tasks。
        “吃了什么”查历史，“吃了两个鸡蛋”是记餐，“吃什么”是推荐。询问已吃食物、剩余额度、营养缺口时不得返回 CHAT。
        可选 start、end 是包含首尾的 YYYY-MM-DD，单日只填 start，默认今天。仅追问才继承上次的时间和指标。不得查询未来。
        meal 仅早餐、午餐、晚餐、加餐；metric 仅热量、蛋白质、碳水、脂肪。无关字段省略。
        kind 只能是：
        FOLLOWUP 仅用于继续上次统计、历史、分析、缺口或对比，只输出有变化的字段，取消餐次限制填 meal 为“全天”。新问题不要继承。
        STATS 摄入总量或统计；HISTORY 吃过哪些；ANALYSIS 饮食分析；DISH 推荐吃什么、想吃清淡点；
        GAP 单日营养缺口、还缺点啥；REMAINING 单日还能吃多少热量、还能放纵多少；
        EXECUTION 计划执行或达标情况，默认本周不写日期；WEEK 饮食周报、这星期吃得咋样，只填该周一个日期；
        COMPARE 同一餐次热量对比，必须填 meal，start 较早日，end 较晚日，仅相邻两日或当日与此前七日均值（相差七天）。昨晚和今晚是昨天和今天晚餐。
        对比缺少信息时仍返回 COMPARE，只填已明确的字段，不猜日期或餐次。待补充的对比：${pending?.let { "日期 ${it.start} 至 ${it.end}，餐次 ${it.meal}" } ?: "无"}。
        SWAP 草稿替换建议，food 填用户明确提及的原食物名。CHAT 记录食物、补充份量、制定或修改计划。UNKNOWN 意图不明。
    """.trimIndent()
}

private val readCue = Regex("怎么|如何|多少|哪些|哪天|[？?]|呢$|有没有|比.+[多少]|吃了啥|吃了什么|查一下|看看")
private val foodEntry = Regex("吃了|喝了|刚吃|刚喝|[餐饭][:：]|[0-9一二三四五六七八九十半两]+(?:克|毫升|杯|个|碗|片|份|斤|块|g|ml)")
private val writeCue = Regex("^(请)?(帮我)?(记录|记下|补记|记一|添加|删除|修改|调整|制定|创建|安排|打卡)|改成|改为|开始计划|明天开始|确认记录|生成记录|应用到本餐|确认替换")

internal fun needsCardIntent(text: String, local: AssistantQuery?): Boolean {
    if (writeCue.containsMatchIn(text)) return false
    if (local != null) {
        if (multipleReadCues(text)) return true
        // Generic evaluation words can otherwise swallow a comparison or a weekly review.
        return local.kind == QueryKind.ANALYSIS && Regex("这周|本周|上周|星期|昨晚|今晚|对比|相比").containsMatchIn(text)
    }
    if (readCue.containsMatchIn(text)) return true
    if (foodEntry.containsMatchIn(text)) return false
    if (wantsPlan(text, false) && !Regex("执行|进展|达标|完成|回顾|表现|进度|坚持|复盘").containsMatchIn(text)) return false
    return true
}
