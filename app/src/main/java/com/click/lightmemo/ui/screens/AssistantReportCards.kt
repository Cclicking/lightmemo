package com.click.lightmemo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import java.time.LocalDate
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun ReportDay.label(asOf: Long, meal: Boolean = false): String {
    val d = LocalDate.ofEpochDay(date)
    val value = when {
        date > asOf -> "未到期"
        calories == null -> "未记录"
        meal -> "${calories.roundToInt()} kcal"
        else -> "${calories.roundToInt()} / ${target.roundToInt()} kcal"
    }
    return "${d.monthValue}月${d.dayOfMonth}日  $value"
}

@Composable
internal fun ReportCard(card: QueryCard, r: AssistantReport, range: String, enabled: Boolean,
    open: () -> Unit, browse: () -> Unit) {
    val q = card.query
    val colors = MiuixTheme.colorScheme
    var info by remember(card) { mutableStateOf<Pair<String, List<String>>?>(null) }
    fun details(label: String, lines: List<String>) = CardAction(label, enabled) { info = label to lines }
    val full = CardAction("查看完整统计", enabled, open)
    when (q.kind) {
        QueryKind.GAP -> {
            val actual = r.consumed?.macrosList()
            val targets = requireNotNull(r.goals).macrosList()
            val selected = macroNames.indexOf(q.metric).takeIf { it >= 0 } ?: targets.indices.maxBy {
                if (targets[it] <= 0 || actual == null) -1.0 else 1 - actual[it] / targets[it]
            }
            val lines = macroNames.mapIndexed { i, name ->
                "$name  ${actual?.get(i)?.roundToInt() ?: "未记录"} / ${targets[i].roundToInt()} g"
            }
            AssistantCard(card.title, range, detail = if (actual == null) full else
                details("营养明细", lines + r.ideas.getOrNull(selected).orEmpty())) {
                if (actual == null) CardNote("当天暂无饮食记录，无法计算缺口")
                else {
                    val goal = targets[selected]
                    val n = actual[selected]
                    SummaryRow(macroNames[selected] + if (n <= goal) "还差" else "超出目标") {
                        EnergyValue(kotlin.math.abs(goal - n), "g")
                    }
                    Metrics("已摄入" to n.roundToInt(), "目标" to goal.roundToInt(),
                        "完成度" to if (goal > 0) (100 * n / goal).roundToInt() else 0, units = listOf("g", "g", "%"))
                }
            }
        }
        QueryKind.EXECUTION -> {
            val days = r.elapsedPlan
            val plans = r.days.filter { it.planned }
            val rate = r.within.toFloat() / days.size.coerceAtLeast(1)
            AssistantCard(card.title, if (days.isEmpty()) range else "$range · 已过 ${days.size} 天",
                detail = if (plans.isEmpty()) CardAction("我的计划", enabled, browse)
                    else details("每日执行", plans.map { it.label(r.asOf) + if (it.training) " · 训练日" else "" })) {
                if (days.isEmpty()) CardNote(if (plans.isEmpty()) "这段时间没有生效的计划" else "计划尚未开始")
                else {
                    SummaryRow("热量达标率") { EnergyValue(rate * 100.0, "%") }
                    Box(Modifier.fillMaxWidth().height(7.dp).background(colors.onSurface.copy(alpha = .09f), CircleShape)) {
                        Box(Modifier.fillMaxWidth(rate).fillMaxHeight().background(colors.primary, CircleShape))
                    }
                    Metrics("目标内" to r.within, "超出目标" to r.over, "未记录" to days.size - r.within - r.over, unit = "天")
                }
            }
        }
        QueryKind.WEEK -> {
            AssistantCard("饮食周报", "$range · 记录 ${r.logged.size} 天",
                detail = details("每日摄入", r.days.map { it.label(r.asOf) })) {
                val average = r.average
                if (average == null) CardNote("这周暂无饮食记录")
                else SummaryRow("日均摄入") { EnergyValue(average, "kcal") }
                val peak = (r.logged.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    r.days.forEachIndexed { i, day ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            val n = day.calories
                            CardNote(n?.roundToInt()?.toString() ?: "—")
                            Box(Modifier.width(14.dp).height((48 * (n ?: 0.0) / peak).dp)
                                .background(colors.primary.copy(alpha = if (n != null && n > day.target) 1f else .55f), CircleShape))
                            CardNote("周${"一二三四五六日"[i]}")
                        }
                    }
                }
            }
        }
        QueryKind.COMPARE -> {
            val seven = q.end - q.start == 7L
            val current = r.days.last().calories
            val older = r.days.dropLast(1).mapNotNull { it.calories }
            val ref = older.takeIf { it.isNotEmpty() }?.average()
            val label = if (seven) "前7天均值" else "前一天"
            AssistantCard("${q.meal?.label}对比", range,
                detail = details("餐次明细", r.days.map {
                    "${LocalDate.ofEpochDay(it.date)}  ${it.calories?.let { v -> "${v.roundToInt()} kcal" } ?: "未记录"}"
                })) {
                if (current == null || ref == null) CardNote("缺少该餐次记录，暂时无法比较")
                else {
                    SummaryRow("比$label" + if (current >= ref) "多" else "少") {
                        EnergyValue(kotlin.math.abs(current - ref), "kcal")
                    }
                    if (ref > 0) Metrics("当日 kcal" to current.roundToInt(), label to ref.roundToInt(),
                        "变化 (%)" to ((current / ref - 1) * 100).roundToInt())
                    else CardNote("当日 ${current.roundToInt()} kcal · $label 0 kcal")
                    if (seven) CardNote("均值按前 7 天中有记录的 ${older.size} 天计算")
                }
            }
        }
        else -> Unit
    }
    info?.let { (title, lines) ->
        AnimatedOverlayDialog(true, title, onDismissRequest = { info = null }) {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                lines.forEach { Text(it) }
                PlanButton("关闭", { info = null })
            }
        }
    }
}
