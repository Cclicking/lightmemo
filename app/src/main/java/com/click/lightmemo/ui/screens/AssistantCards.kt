package com.click.lightmemo.ui.screens

import com.click.lightmemo.ui.components.AppSymbols
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.click.lightmemo.ui.basic.ContentPressIndication
import com.click.lightmemo.ui.basic.fadeOnPress
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.click.lightmemo.domain.Nutrition
import com.click.lightmemo.domain.presetNutrition
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.TargetPlanDraft
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val quantity = Regex("""^(.*?)\s*((?:约\s*)?\d+(?:\.\d+)?\s*(?:毫升|克|千克|毫克|升|ml|kg|g|个|枚|杯|份|片|碗|勺|块|根|盒|袋|瓶|条|颗))$""", RegexOption.IGNORE_CASE)

// Keep compound descriptions and parenthesized estimates intact.
internal fun mealRows(summary: String): List<Pair<String, String?>> {
    val rows = buildList {
        var depth = 0
        var start = 0
        summary.forEachIndexed { index, char ->
            when (char) {
                '（', '(' -> depth++
                '）', ')' -> depth = (depth - 1).coerceAtLeast(0)
                '、', '，', '；', '\n' -> if (depth == 0) {
                    add(summary.substring(start, index))
                    start = index + 1
                }
            }
        }
        add(summary.substring(start))
    }
    val items = mutableListOf<Pair<String, String?>>()
    for (row in rows) {
        val line = row.trim().trimEnd('。').trimEnd()
        if (line.isEmpty()) continue
        val parts = quantity.matchEntire(line)?.groupValues
        val previous = items.lastOrNull()
        when {
            parts == null -> items.add(line to null)
            parts[1].isNotBlank() -> items.add(parts[1].trim() to parts[2])
            previous != null && previous.second == null ->
                items[items.lastIndex] = previous.first to parts[2]
            else -> items.add(line to null)
        }
    }
    return items
}


internal class CardAction(val label: String, val enabled: Boolean = true, val click: () -> Unit)

@Composable
internal fun AssistantCard(
    title: String,
    caption: String,
    primary: CardAction? = null,
    secondary: CardAction? = null,
    detail: CardAction? = null,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    PlanCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val headerPress = remember { MutableInteractionSource() }
                val open = if (detail == null) Modifier else Modifier.fadeOnPress(headerPress).clickable(
                    interactionSource = headerPress, indication = null,
                    enabled = detail.enabled, onClickLabel = detail.label, onClick = detail.click,
                )
                Column(Modifier.weight(1f).heightIn(min = 44.dp).then(open),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    CardNote(caption)
                }
                trailing()
                if (detail != null) {
                    Box(Modifier.size(32.dp, 44.dp).then(open), contentAlignment = Alignment.CenterEnd) {
                        Icon(AppSymbols.ArrowRight, detail.label, Modifier.size(16.dp).offset(x = 4.dp),
                            tint = colors.onSurfaceVariantSummary)
                    }
                }
            }
            Column(Modifier.fillMaxWidth()
                .background(colors.onSurface.copy(alpha = 0.045f), RoundedCornerShape(14.dp))
                .padding(14.dp, 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            if (primary != null || secondary != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOfNotNull(secondary, primary).forEach { action ->
                        val press = remember { MutableInteractionSource() }
                        Button(onClick = action.click, enabled = action.enabled,
                            modifier = Modifier.weight(1f).fadeOnPress(press), interactionSource = press, indication = null,
                            colors = if (action === primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors(),
                            minHeight = 44.dp, insideMargin = PaddingValues(8.dp)) {
                            Text(action.label, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SummaryRow(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        value()
    }
}

@Composable
internal fun AssistantCardDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.09f)))
}

@Composable
internal fun Metrics(vararg items: Pair<String, Int>, unit: String = "", units: List<String> = emptyList()) {
    AssistantCardDivider()
    Row(Modifier.fillMaxWidth()) {
        items.forEachIndexed { index, (label, value) ->
            val align = when (index) {
                0 -> Alignment.Start
                items.lastIndex -> Alignment.End
                else -> Alignment.CenterHorizontally
            }
            Column(Modifier.weight(1f).wrapContentWidth(align), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(value.toString(), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    units.getOrElse(index) { unit }.takeIf { it.isNotEmpty() }?.let { CardNote(" $it") }
                }
                CardNote(label)
            }
        }
    }
}

@Composable
internal fun AssistantMealCard(
    summary: String, enabled: Boolean, canRecord: Boolean,
    onRecord: () -> Unit,
) {
    val rows = remember(summary) { mealRows(summary) }
    AssistantCard(
        "本餐食物", "共 ${rows.size} 项",
        primary = CardAction("确认记录", enabled && canRecord, onRecord),
    ) {
        rows.forEach { (name, amount) ->
            SummaryRow(name) { if (amount != null) CardNote(amount) }
        }
    }
}

@Composable
internal fun AssistantTrainingButton(onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Button(onClick = onClick, interactionSource = press, indication = null,
        modifier = Modifier.fadeOnPress(press), minHeight = 42.dp, insideMargin = PaddingValues(14.dp, 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(AppSymbols.Months, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("选择训练日", style = MiuixTheme.textStyles.body2)
        }
    }
}

@Composable
internal fun AssistantPlanCard(draft: TargetPlanDraft, onPreview: () -> Unit) {
    val range = draft.range
    val days = draft.days
    if (days.isEmpty()) return
    val trained = days.count { it.isTrainingDay }
    val average = (days.sumOf { it.caloriesKcal.toDouble() } / days.size).roundToInt()
    AssistantCard(
        "饮食计划", range.start.shortRange(range.end),
        detail = CardAction("预览计划", click = onPreview),
    ) {
        SummaryRow("日均目标") { EnergyValue(average.toDouble(), "kcal") }
        Metrics("计划天数" to days.size, "训练日" to trained, "休息日" to days.size - trained)
    }
}

@Composable
internal fun CardNote(value: String) {
    Text(value, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

@Composable
private fun NutritionRow(nutrition: Nutrition) {
    Metrics("蛋白质" to nutrition.proteinG.roundToInt(), "碳水" to nutrition.carbsG.roundToInt(),
        "脂肪" to nutrition.fatG.roundToInt(), unit = "g")
}

@Composable
internal fun EnergyValue(kcal: Double, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(kcal.roundToInt().toString(), modifier = Modifier.alignByBaseline(),
            fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        Text(label, modifier = Modifier.alignByBaseline(), fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun BalanceContent(summary: IntakeSummary, target: Int) {
    val colors = MiuixTheme.colorScheme
    val used = summary.nutrition.caloriesKcal.roundToInt().coerceAtLeast(0)
    val left = target - used
    val extra = left < 0
    val right = if (extra) Color(0xFFE49136) else Color(0xFF34B99B)
    val fraction = if (extra) target.coerceAtLeast(0).toFloat() / used.coerceAtLeast(1)
        else used.toFloat() / target.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            CardNote(if (extra) "目标内" else "已摄入")
            EnergyValue(minOf(target, used).toDouble(), "kcal")
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            CardNote(if (extra) "超出目标" else "剩余")
            EnergyValue(kotlin.math.abs(left.toDouble()), "kcal")
        }
    }
    Box(Modifier.fillMaxWidth().height(9.dp).clip(CircleShape).background(right)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(colors.primary))
    }
    if (extra) CardNote("已摄入 $used kcal · 目标 $target kcal")
}

@Composable
private fun HistoryContent(card: QueryCard) {
    if (card.historyItems.isEmpty()) {
        // Older conversations only stored formatted lines.
        val legacy = remember { Regex("""^(.+) [0-9.]+ g(?: · (\d+ kcal))?$""") }
        card.lines.take(4).forEach { line ->
            val match = legacy.matchEntire(line)
            if (match == null) CardNote(line)
            else SummaryRow(match.groupValues[1]) {
                Text(match.groupValues[2], fontSize = 14.sp)
            }
        }
        if (card.lines.size > 4) CardNote("另有 ${card.lines.size - 4} 条记录")
        return
    }
    val colors = MiuixTheme.colorScheme
    var last: HistoryItem? = null
    card.historyItems.forEach { item ->
        val first = last?.date != item.date || last?.meal != item.meal
        if (first && last != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.onSurface.copy(alpha = 0.08f)))
        }
        if (last?.date != item.date && card.query.start != card.query.end) {
            val date = java.time.LocalDate.ofEpochDay(item.date)
            CardNote("${date.monthValue}月${date.dayOfMonth}日")
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(40.dp)) {
                if (first) Text(item.meal, fontSize = 13.sp, color = colors.onSurfaceVariantSummary, fontWeight = FontWeight.Medium)
            }
            Text(item.name, modifier = Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("${item.kcal} kcal", fontSize = 14.sp)
        }
        last = item
    }
    if (card.historyCount > card.historyItems.size) CardNote("另有 ${card.historyCount - card.historyItems.size} 条记录")
}

@Composable
private fun IntakeContent(title: String, summary: IntakeSummary, balance: Boolean) {
    val colors = MiuixTheme.colorScheme
    val logged = summary.within + summary.over
    val target = summary.target
    if (balance && target != null && target > 0) {
        BalanceContent(summary, target)
        if (logged > 0) NutritionRow(summary.nutrition) else CardNote("当天暂无饮食记录")
        return
    }
    SummaryRow(title) {
        EnergyValue(summary.nutrition.caloriesKcal, if (target == null) "kcal / 天" else "/ $target kcal")
    }
    val ratio = if (target == null) summary.within.toFloat() / logged.coerceAtLeast(1)
        else (summary.nutrition.caloriesKcal / target.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
    val overColor = if (colors.onSurface.luminance() > 0.5f)
        androidx.compose.ui.graphics.Color(0xFFFFB66B) else androidx.compose.ui.graphics.Color(0xFFE49136)
    val exceeded = target != null && summary.over > 0
    val track = if (target == null && summary.over > 0) overColor else colors.onSurface.copy(alpha = 0.09f)
    Box(Modifier.fillMaxWidth().height(7.dp).background(track, CircleShape)) {
        Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(if (exceeded) overColor else colors.primary, CircleShape))
    }
    if (target == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CardNote("目标内 ${summary.within} 天")
            CardNote("超出 ${summary.over} 天")
        }
    }
    summary.balance?.let {
        val prefix = if (target == null) "记录日合计" else ""
        Text(prefix + if (it >= 0) "剩余 $it kcal" else "超出目标 ${-it} kcal",
            fontSize = 14.sp)
    }
    if (logged > 0) NutritionRow(summary.nutrition) else CardNote("当天暂无饮食记录")
}

@Composable
internal fun AssistantQueryCard(
    card: QueryCard, enabled: Boolean, liked: Boolean, saved: Boolean,
    onSwap: () -> Unit, browse: () -> Unit, onLike: () -> Unit, onRecord: () -> Unit, onDetail: () -> Unit,
) {
    val query = card.query
    val start = java.time.LocalDate.ofEpochDay(query.start)
    val end = java.time.LocalDate.ofEpochDay(query.end)
    val range = if (start.year == end.year && start.year != java.time.LocalDate.now().year)
        "${start.year}年${start.shortRange(end)}" else start.shortRange(end)
    card.report?.let {
        ReportCard(card, it, range)
        return
    }
    val preset = card.preset
    val colors = MiuixTheme.colorScheme
    val detail = if (preset != null) "查看详情" else "查看完整统计"
    val hasDetail = preset != null || query.kind != QueryKind.DISH
    val caption = when {
        query.kind == QueryKind.REMAINING && card.intake?.target != null -> "$range · 目标 ${card.intake.target} kcal"
        card.historyCount > 0 -> "$range · ${card.historyCount} 条"
        preset != null -> "${query.meal?.label ?: "推荐"} · ${preset.defaultGrams.roundToInt()} g" + if (saved) " · 已记录" else ""
        card.mealAverage != null && start != end -> "$range · 记录 ${card.mealDays} 天"
        card.intake != null && start != end -> "$range · 记录 ${card.intake.within + card.intake.over} 天"
        else -> range
    }
    val explanation = listOfNotNull(
        if (preset != null) card.lines.getOrNull(2) else null,
        card.intake?.peakMeal?.let { "${it}的热量占比最高。" },
        card.observation,
        card.insight,
    ).filter { it.isNotBlank() }.joinToString("\n")
    if (explanation.isNotEmpty()) {
        ChatBubble(explanation, fromUser = false, spacedMessageText = true)
        Spacer(Modifier.height(6.dp))
    }

    val dish = query.kind == QueryKind.DISH
    val open = if (hasDetail) CardAction(detail, enabled, onDetail) else null
    val heading = when {
        dish -> "饮食建议"
        query.kind == QueryKind.HISTORY -> card.title
        query.kind == QueryKind.REMAINING -> "热量余量"
        else -> "饮食统计"
    }
    AssistantCard(
        heading, caption,
        primary = if (preset != null && !saved) CardAction("记录", enabled, onRecord) else null,
        secondary = if (preset != null) CardAction("换一个", enabled, onSwap) else null,
        detail = open,
        trailing = {
            if (preset != null) {
                Box(Modifier.size(44.dp).clickable(interactionSource = null,
                    indication = ContentPressIndication, enabled = enabled, onClick = onLike),
                    contentAlignment = Alignment.CenterEnd) {
                    Icon(AppSymbols.FavoritesFill, if (liked) "已喜欢" else "喜欢",
                        Modifier.size(20.dp), tint = if (liked) colors.primary else colors.onSurface.copy(alpha = 0.42f))
                }
            }
        },
    ) {
        when {
            preset != null -> {
                val nutrition = presetNutrition(preset)
                SummaryRow(card.title) { EnergyValue(nutrition.caloriesKcal, "kcal / 份") }
                NutritionRow(nutrition)
            }
            card.calorieTotal != null -> {
                val scope = query.meal?.label ?: if (start == end) "全天" else "累计"
                SummaryRow("${scope}摄入") { EnergyValue(card.calorieTotal.caloriesKcal, "kcal") }
                NutritionRow(card.calorieTotal)
            }
            card.mealAverage != null -> {
                SummaryRow(card.title) {
                    EnergyValue(card.mealAverage.caloriesKcal, if (start == end) "kcal" else "kcal / 天")
                }
                NutritionRow(card.mealAverage)
            }
            query.kind == QueryKind.HISTORY -> HistoryContent(card)
            card.intake != null -> IntakeContent(
                if (card.title == "饮食统计") "已摄入" else card.title, card.intake, query.kind == QueryKind.REMAINING,
            )
            else -> {
                if (heading != card.title) Text(card.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                card.lines.forEachIndexed { index, line ->
                    if (index == 0) Text(line, fontSize = 16.sp, fontWeight = FontWeight.Medium) else CardNote(line)
                }
            }
        }
    }
}
