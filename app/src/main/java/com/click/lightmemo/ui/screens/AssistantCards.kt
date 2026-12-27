package com.click.lightmemo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.TargetPlanDraft
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.os4.Months
import top.yukonga.miuix.kmp.icon.os4.Notes
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val quantity = Regex("""^(.+?)\s*((?:约\s*)?\d+(?:\.\d+)?\s*(?:毫升|克|千克|毫克|升|ml|kg|g|个|枚|杯|份|片|碗|勺|块|根|盒|袋|瓶|条|颗))$""", RegexOption.IGNORE_CASE)

// Presentation only. Keep compound descriptions and parenthesized estimates intact.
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
    return rows.map(String::trim).filter(String::isNotBlank).map { line ->
        val parts = quantity.matchEntire(line)?.groupValues
        if (parts == null) line to null else parts[1].trim() to parts[2]
    }
}

@Composable
private fun CardHeading(icon: ImageVector, title: String, caption: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val primary = MiuixTheme.colorScheme.primary
        Box(Modifier.size(36.dp).background(primary.copy(alpha = 0.11f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = primary, modifier = Modifier.size(21.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MiuixTheme.textStyles.headline2)
            if (caption != null) PlanNote(caption)
        }
    }
}

@Composable
private fun CardContent(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.045f), RoundedCornerShape(14.dp))
            .padding(14.dp, 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
internal fun AssistantMealCard(
    summary: String, enabled: Boolean, canRecord: Boolean,
    onSupplement: () -> Unit, onRecord: () -> Unit,
) {
    val rows = remember(summary) { mealRows(summary) }
    val colors = MiuixTheme.colorScheme
    val amountColor = if (colors.onSurface.luminance() > 0.5f) lerp(colors.primary, colors.onSurface, 0.32f)
        else colors.primary
    PlanCard {
        CardHeading(MiuixIcons.Os4.Notes, "本餐食物")
        CardContent {
            rows.forEach { (name, amount) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(name, style = MiuixTheme.textStyles.body1, modifier = Modifier.weight(1f))
                    if (amount != null) Text(amount, style = MiuixTheme.textStyles.subtitle,
                        color = amountColor)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlanButton("补充食物", onSupplement, enabled = enabled, modifier = Modifier.weight(1f))
            PlanButton("生成记录", onRecord, primary = true, enabled = enabled && canRecord,
                modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun AssistantTrainingButton(onClick: () -> Unit) {
    Button(onClick = onClick, minHeight = 42.dp, insideMargin = PaddingValues(14.dp, 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(MiuixIcons.Os4.Months, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("选择训练日", style = MiuixTheme.textStyles.body2)
        }
    }
}

@Composable
internal fun AssistantPlanCard(draft: TargetPlanDraft, onTraining: () -> Unit, onPreview: () -> Unit) {
    val range = draft.range
    val days = draft.days
    if (days.isEmpty()) return
    val trained = days.count { it.isTrainingDay }
    val average = (days.sumOf { it.caloriesKcal.toDouble() } / days.size).roundToInt()
    PlanCard {
        CardHeading(MiuixIcons.Os4.Months, "饮食计划", range.start.shortRange(range.end))
        CardContent {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                @Composable
                fun RowScope.metric(value: String, label: String) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(value, style = MiuixTheme.textStyles.title4)
                        PlanNote(label)
                    }
                }
                metric(days.size.toString(), "已安排天数")
                metric(trained.toString(), "训练天数")
                metric(average.toString(), "日均千卡")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlanButton("选择训练日", onTraining, modifier = Modifier.weight(1f))
            PlanButton("预览计划", onPreview, primary = true, modifier = Modifier.weight(1f))
        }
    }
}
