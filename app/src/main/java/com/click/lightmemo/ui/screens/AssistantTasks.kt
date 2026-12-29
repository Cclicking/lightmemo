package com.click.lightmemo.ui.screens

import com.click.lightmemo.domain.MealType
import java.time.LocalDate

private val mealStart = Regex("^(?:请)?(?:帮我|给我)?(?:记(?:录|一下|下|一笔)?|补记|打卡)|^(?:我|刚刚?|今天|早餐|午餐|晚餐|加餐|早上|中午|晚上|早饭|午饭|晚饭)*(?:吃了|喝了)")
// Store only the validated parts of an unfinished comparison on its question turn.
internal fun comparisonPrompt(intent: CardIntent, today: LocalDate): Turn? {
    if (intent.kind != "COMPARE" || intent.metric !in listOf(null, "热量")) return null
    val slot = MealType.entries.find { it.name == intent.meal || it.label == intent.meal }
    val dates = intent.copy(meal = MealType.LUNCH.name).query(today)
    if (slot != null && dates != null) return null
    val pending = CardIntent("COMPARE", dates?.let { intent.start }, dates?.let { intent.end }, slot?.label)
    val question = when {
        dates != null -> "想对比哪一餐的热量？早餐、午餐、晚餐还是加餐？"
        slot != null -> "想对比哪两天的${slot.label}？可以说“昨天和今天”。"
        else -> "想对比哪两天的哪一餐？例如昨天和今天的晚餐。"
    }
    return Turn(reply = question, comparison = pending)
}

@kotlinx.serialization.Serializable
internal data class AssistantTask(val text: String, val record: Boolean = false, val query: AssistantQuery? = null)

internal data class ReadRoute(val known: AssistantQuery?, val infer: Boolean, val context: AssistantQuery?)

private val foodCount = Regex("""(吃|喝)(?:了|过)(?:几[个杯盒碗份克]|多少(?:克|个|杯|盒|碗|份)?)([一-龥]{1,16}?)(?:了|呢|啊)?[？?。]?$""")

internal fun readRoute(text: String, today: LocalDate, previous: AssistantQuery?, configured: Boolean,
                       resolved: AssistantQuery? = null): ReadRoute {
    if (conditionalSnack(text)) return ReadRoute(assistantQuery("推荐加餐", today), false, previous)
    if (resolved != null) return ReadRoute(resolved, false, previous)
    val count = foodCount.find(text)
    if (count != null && count.groupValues[2] !in listOf("热量", "蛋白", "蛋白质", "脂肪", "碳水", "碳水化合物", "大卡", "卡路里", "卡", "东西") &&
        !Regex("还能|还可以|需要|应该|建议|可以|要吃|要喝|能吃|能喝").containsMatchIn(text)) {
        val history = assistantQuery(text.substring(0, count.range.first) + "吃了什么", today)
        if (history?.kind == QueryKind.HISTORY)
            return ReadRoute(history.copy(historyFood = count.groupValues[2]), false, null)
    }
    val correction = Regex("^(?:不对[，,]?|不是这个[，,]?|我说的是|我是说|应该是|改看|换成|更正为)+")
    val value = text.replace(correction, "").removePrefix("那就")
    val fresh = Regex("^(?:重新查|另一个问题|换个问题|另外|重新开始)").containsMatchIn(value) ||
        Regex("^(?:请|帮我|看看|查一下)*(?:今天|昨天|前天|本周|上周)?(?:吃了什么|吃了啥|饮食记录|历史记录)[?？。]?$").matches(value) ||
        Regex("^(?:请|帮我|查一下|看看)*(?:今天|昨天|前天|昨晚|今晚|本周|上周).*(?:吃了什么|吃了啥|摄入多少|饮食分析|饮食记录)").containsMatchIn(value)
    val context = previous.takeUnless { fresh }
    val normalized = value.replace(Regex("^(?:重新查|另一个问题|换个问题|另外|重新开始)[，,：:]?"), "")
    val known = assistantQuery(normalized, today, context)
    return ReadRoute(known, configured && needsCardIntent(text, known), context)
}

private val taskBreak = Regex("""\s*(?:[，,；;。]\s*(?:然后|顺便|再|并且|接着|最后|并)?|然后|顺便|接着|最后|以及|同时|再(?=查|看|算|推荐|记|帮我)|和(?=查|看|推荐|分析|统计))\s*""")
private val readStart = Regex("^(?:请)?(?:帮我)?(?:查|看|算|分析|对比|比较|推荐|统计|总结|还差|还剩|还缺|还能吃)")
private val explicitRecord = Regex("^(?:请)?(?:帮我|给我)?(?:记(?:录|一下|下|一笔)?|补记|打卡)")
private val blockedAction = Regex("删除|删掉|撤销|修改|替换|改成|复制|制定|创建|调整计划|确认记录|生成记录|应用到本餐")
private val readOnlyFood = Regex("什么|哪些|啥|多少|几[个碗杯克份]|[?？]|记录[里中]|记录明细|记录情况|有没有|是不是")
private val metricList = Regex("""(.*?)(营养素|热量|蛋白质?|脂肪|碳水(?:化合物)?)((?:[、和及与](?:营养素|热量|蛋白质?|脂肪|碳水(?:化合物)?))+)((?:分别)?(?:是多少|多少|各多少|呢|的摄入量)?[?？]?)""")

private fun metricTasks(text: String, today: LocalDate): List<AssistantTask>? {
    val (prefix, first, rest, suffix) = metricList.matchEntire(text)?.destructured ?: return null
    if (mealStart.containsMatchIn(prefix) || "计划" in prefix) return null
    val questions = (first + rest).split('、', '和', '及', '与').distinct().map {
        AssistantTask(prefix + it + suffix.removePrefix("分别").removePrefix("各"))
    }
    return questions.takeIf { list -> list.all {
        assistantQuery(it.text, today)?.kind in setOf(QueryKind.STATS, QueryKind.GAP, QueryKind.REMAINING)
    } }
}

internal fun assistantTasks(value: String, today: LocalDate): List<AssistantTask> {
    if (blockedAction.containsMatchIn(value)) return emptyList()
    if (!taskBreak.containsMatchIn(value)) return metricTasks(value, today).orEmpty()
    val tasks = mutableListOf<AssistantTask>()
    for (part in taskBreak.split(value).filter { it.isNotBlank() }) {
        val text = part.removePrefix("先").trim()
        val record = mealStart.containsMatchIn(text) && !readOnlyFood.containsMatchIn(text)
        val last = tasks.lastOrNull()
        val read = !record && (readStart.containsMatchIn(text) || readRoute(text, today, null, false).known != null ||
            last != null && !last.record && Regex("^(蛋白质?|碳水|脂肪|热量)(呢)?[?？]?$").matches(text))
        when {
            last?.record == true && !read && !explicitRecord.containsMatchIn(text) ->
                tasks[tasks.lastIndex] = last.copy(text = last.text + "，" + text)
            record -> tasks.add(AssistantTask(text, true))
            read -> tasks.addAll(metricTasks(text, today) ?: listOf(AssistantTask(text)))
            else -> return emptyList()
        }
    }
    return tasks.takeIf { it.size > 1 }.orEmpty()
}

internal fun missingQuery(text: String, previous: AssistantQuery?): String? {
    val s = text.filterNot(Char::isWhitespace).trimEnd('？', '?', '。')
    return when {
        Regex("^(?:请)?(?:帮我)?(?:查一下|查查|查看|看看|查|看)(今天|昨天|前天|本周|上周|近七天)(的)?$").matches(s) ->
            s.replace(Regex("^.*?(?=今天|昨天|前天|本周|上周|近七天)"), "").removeSuffix("的")
        (previous?.metric == null || previous.meal != null || previous.start != previous.end) &&
            Regex("^(今天|昨天|前天)?还(差|缺|剩)多少(呢)?$").matches(s) -> s.removeSuffix("呢")
        else -> null
    }
}

internal fun fillQuery(scope: String, answer: String): String? {
    val s = answer.filterNot(Char::isWhitespace).trimEnd('？', '?', '。', '吧', '呢')
        .replace(Regex("^(?:就|我想|想|请|帮我|看看|看一下|看|查查|查一下|查|我|都|要)+"), "")
    if (s in listOf("营养素", "三大营养素", "营养")) return scope + "营养素"
    if (s in listOf("热量", "卡路里", "蛋白质", "蛋白", "碳水", "脂肪")) return scope + s
    if ("多少" in scope) return null
    return when (s) {
        "明细", "饮食明细", "饮食记录", "吃了什么", "吃了些啥", "吃了啥", "吃过什么", "历史" -> scope + "吃了什么"
        "分析", "分析一下", "饮食分析" -> scope + "饮食分析"
        "摄入", "统计", "摄入量" -> scope + "摄入统计"
        else -> null
    }
}

internal fun queryPrompt(scope: String) = Turn(scope = scope, reply =
    if ("多少" in scope) "想看热量、蛋白质、碳水还是脂肪？"
    else "想看${scope}的饮食明细、摄入统计还是饮食分析？也可以直接说营养指标。")

// Resolve a vague clarification against its original scope. Only a whitelisted choice
// can change the pending read, never a model-generated date, amount or write command.
internal fun needsChoice(text: String): Boolean =
    !Regex("今天|昨天|前天|今[早晚]|昨[早晚]|上周|本周|近[0-9一二三四五六七八九十]|[月日号]|计划|记一|补记|记录.+|吃了[一二两0-9]|喝了|修改|删除|推荐|对比").containsMatchIn(text) &&
        Regex("看看|看下|想看|想知道|吃过|吃的|情况|摄入|油脂|能量|营养|宏量|总共|总数|清单|列出来|第一|第二|第三").containsMatchIn(text)

internal fun choiceInstructions(scope: String): String {
    val choices = if ("多少" in scope) "热量、蛋白质、碳水、脂肪" else "明细、统计、分析、热量、蛋白质、碳水、脂肪"
    return "用户正在补充“$scope”的查询条件。从$choices 中只返回一个选项的原文。信息不足或其他任务只返回 UNKNOWN。"
}
