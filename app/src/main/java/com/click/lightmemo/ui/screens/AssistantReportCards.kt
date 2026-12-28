package com.click.lightmemo.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.roundToInt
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
internal fun ReportCard(card: QueryCard, r: AssistantReport, range: String) {
    val q = card.query
    val colors = MiuixTheme.colorScheme
    when (q.kind) {
        QueryKind.GAP -> {
            val actual = r.consumed?.macrosList()
            val targets = requireNotNull(r.goals).macrosList()
            val selected = macroNames.indexOf(q.metric).takeIf { it >= 0 } ?: targets.indices.maxBy {
                if (targets[it] <= 0 || actual == null) -1.0 else 1 - actual[it] / targets[it]
            }
            AssistantCard(card.title, range) {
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
            AssistantCard(card.title, if (days.isEmpty()) range else "$range · 已过 ${days.size} 天") {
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
            AssistantCard("饮食周报", "$range · 记录 ${r.logged.size} 天") {
                val average = r.average
                if (average == null) CardNote("这周暂无饮食记录")
                else SummaryRow("日均摄入") { EnergyValue(average, "kcal") }
                WeeklyEnergyTrend(r.days)
            }
        }
        QueryKind.COMPARE -> {
            val seven = q.end - q.start == 7L
            val current = r.days.last().calories
            val older = r.days.dropLast(1).mapNotNull { it.calories }
            val ref = older.takeIf { it.isNotEmpty() }?.average()
            val label = if (seven) "前7天均值" else "前一天"
            AssistantCard("${q.meal?.label}对比", range) {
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
}

@Composable
private fun WeeklyEnergyTrend(days: List<ReportDay>) {
    val colors = MiuixTheme.colorScheme
    val values = days.map { it.calories }
    val logged = values.filterNotNull()
    val low = logged.minOrNull() ?: 0.0
    val high = logged.maxOrNull() ?: 0.0
    val center = (low + high) / 2
    val span = maxOf(high - low, center * .3, 100.0)
    val plotHeight = 80.dp
    val margin = 9.dp
    val positions = values.map { n ->
        n?.let { plotHeight / 2 - (plotHeight - margin * 2) * ((it - center) / span).toFloat() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.fillMaxWidth().height(plotHeight).align(Alignment.BottomCenter)) {
                val step = size.width / days.size.coerceAtLeast(1)
                val inset = margin.toPx()
                val accent = colors.primary
                val area = Brush.verticalGradient(listOf(accent.copy(alpha = .24f), accent.copy(alpha = 0f)))
                val points = positions.mapIndexed { i, value ->
                    value?.let {
                        Offset(step * (i + .5f), it.toPx())
                    }
                }
                for (y in listOf(inset, size.height / 2, size.height - inset)) {
                    drawLine(colors.onSurface.copy(alpha = .08f), Offset(step / 2, y), Offset(size.width - step / 2, y), 1.dp.toPx())
                }
                points.zipWithNext { a, b ->
                    if (a != null && b != null) {
                        drawPath(Path().apply {
                            moveTo(a.x, size.height)
                            lineTo(a.x, a.y)
                            lineTo(b.x, b.y)
                            lineTo(b.x, size.height)
                            close()
                        }, area)
                        drawLine(accent, a, b, 2.5.dp.toPx())
                    }
                }
                points.forEach { point ->
                    if (point != null) {
                        drawCircle(accent, 4.dp.toPx(), point)
                        drawCircle(colors.surface, 2.dp.toPx(), point)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = plotHeight), verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, n ->
                    val y = positions[i] ?: (plotHeight / 2)
                    Box(Modifier.weight(1f).offset(y = y - margin), contentAlignment = Alignment.Center) {
                        CardNote(n?.roundToInt()?.toString() ?: "—")
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            days.forEach { day ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    CardNote("周${"一二三四五六日"[LocalDate.ofEpochDay(day.date).dayOfWeek.value - 1]}")
                }
            }
        }
    }
}
