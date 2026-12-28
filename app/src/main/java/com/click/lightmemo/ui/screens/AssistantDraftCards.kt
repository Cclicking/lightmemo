package com.click.lightmemo.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private fun Double.displayGrams() = if (this == toInt().toDouble()) toInt().toString() else toString()

@Composable
internal fun DraftCard(draft: AssistantDraft, enabled: Boolean, save: () -> Unit) {
    AssistantCard("本餐食物", "今日${draft.meal.label} · 待确认",
        primary = CardAction("确认记录", enabled, save)) {
        draft.items.forEach { item ->
            SummaryRow(item.food.name) { CardNote("${item.grams.displayGrams()} g") }
        }
        AssistantCardDivider()
        SummaryRow("合计") { EnergyValue(draft.calories, "kcal") }
    }
}

@Composable
internal fun ReplacementCard(item: DraftItem, next: DraftItem, enabled: Boolean, apply: () -> Unit) {
    AssistantCard("食物替换", "按相近热量换算",
        primary = CardAction("应用到本餐", enabled, apply)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                @Composable
                fun RowScope.side(value: DraftItem) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(value.food.name)
                        CardNote("${value.grams.displayGrams()} g · ${value.nutrition.caloriesKcal.roundToInt()} kcal")
                    }
                }
                side(item)
                Text("→", color = MiuixTheme.colorScheme.primary)
                side(next)
            }
    }
}
