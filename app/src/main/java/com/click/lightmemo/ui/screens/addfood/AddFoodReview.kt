package com.click.lightmemo.ui.screens

import androidx.compose.foundation.text.input.TextFieldLineLimits
import com.click.lightmemo.ui.components.rememberBoundTextFieldState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.unit.sp
import com.click.lightmemo.ui.basic.fadeOnPress
import com.click.lightmemo.domain.PersonalFoodSuggestion
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.FoodComponent
import com.click.lightmemo.domain.MealRecognition
import com.click.lightmemo.domain.RecognizedDish
import com.click.lightmemo.domain.RecognitionStage
import com.click.lightmemo.data.TeachingTip
import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import com.click.lightmemo.ui.components.shouldShow
import com.click.lightmemo.ui.components.teachingTips
import com.click.lightmemo.ui.theme.FoodPaletteColors
import com.click.lightmemo.ui.utils.overScrollVertical
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme


@Composable
internal fun ReviewContent(
    padding: PaddingValues,
    result: MealRecognition,
    targets: com.click.lightmemo.data.DailyTargets,
    recognizing: Boolean,
    recognitionStage: RecognitionStage?,
    replacingDishId: String?,
    selectedComponentId: String?,
    mealType: MealType,
    onMealType: (MealType) -> Unit,
    onWeightChange: (String, Double) -> Unit,
    onRemoveComponent: (String) -> Unit,
    onRemoveDish: (String) -> Unit,
    onReplaceComponent: (FoodComponent) -> Unit,
    onReplaceDish: (String, String) -> Unit,
    error: String?,
    onSave: () -> Unit,
    listState: LazyListState,
    palette: FoodPaletteColors,
    canRetryRecognition: Boolean = false,
    onRetryRecognition: () -> Unit = {},
    onCancelRecognition: (() -> Unit)? = null,
    memorySuggestions: List<com.click.lightmemo.domain.PersonalFoodSuggestion> = emptyList(),
    onAcceptMemory: (String) -> Unit = {},
    onIgnoreMemory: (String) -> Unit = {},
) {
    val total = result.nutrition
    val calorieColor = if (total.caloriesKcal > targets.calories) palette.overTarget else palette.calorie
    var replacingDish by remember { mutableStateOf<RecognizedDish?>(null) }
    var replacementName by remember { mutableStateOf("") }
    val tips = teachingTips()
    val tip = TeachingTip.REPLACE_RECOGNIZED_FOOD
    val showNameHint = tips.shouldShow(tip) && !recognizing
    val editableDishes = result.dishes.filter { it.nutritionLabel == null }
    val nameHintDishId = if (showNameHint) editableDishes.firstOrNull()?.id else null
    AnimatedOverlayDialog(
        show = replacingDish != null,
        title = "更换菜品",
        summary = "输入正确的菜品名称，按当前重量重新识别组成和营养",
        onDismissRequest = { replacingDish = null },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                state = rememberBoundTextFieldState(replacementName, { replacementName = it }),
                label = "菜品名称",
                lineLimits = TextFieldLineLimits.SingleLine,
                colors = dialogFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    replacingDish?.let { onReplaceDish(it.id, replacementName) }
                    replacingDish = null
                },
                enabled = replacementName.isNotBlank() && !recognizing,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("确认更换") }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .height(AddFoodSheetHeight)
            .navigationBarsPadding()
            .overScrollVertical(),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding(),
            bottom = padding.calculateBottomPadding() + 40.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { MealTypeSelector(mealType, onMealType) }

        if (recognizing) {
            item { RecognitionStatusCard(recognitionStage, onCancelRecognition) }
        }

        if (result.dishes.isEmpty() && (recognizing || error != null)) {
            if (!recognizing && error != null) item {
                RecognitionErrorRow(error = error, canRetry = canRetryRecognition, onRetry = onRetryRecognition)
            }
            return@LazyColumn
        }

        items(result.dishes.filter { it.nutritionLabel != null }, key = { "label-${it.id}" }) { dish ->
            NutritionLabelResultCard(dish, !recognizing, onWeightChange)
        }

        // 总览卡片：热量 + 宏量环（进度条与圆环间距 27dp，圆环高度对齐文字）
        item {
            Card(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(27.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("热量", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${total.caloriesKcal.toInt()} kcal",
                                style = MiuixTheme.textStyles.title4,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        LinearProgressIndicator(
                            progress = (total.caloriesKcal / targets.calories.coerceAtLeast(1f)).toFloat().coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth(),
                            height = 8.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = calorieColor),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        MacroRing("蛋白质", total.proteinG, targets.proteinG, palette.protein, Modifier.weight(1f))
                        MacroRing("碳水", total.carbsG, targets.carbsG, palette.carbs, Modifier.weight(1f))
                        MacroRing("脂肪", total.fatG, targets.fatG, palette.fat, Modifier.weight(1f))
                    }
                }
            }
        }

        if (result.imageQualityIssues.isNotEmpty()) {
            item {
                Text(
                    text = "图片质量：${result.imageQualityIssues.joinToString("；")}",
                    style = MiuixTheme.textStyles.subtitle,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        // 每道菜一张可折叠卡片
        items(editableDishes, key = { it.id }) { dish ->
            DishResultCard(
                dish = dish,
                replacing = dish.id == replacingDishId,
                selectedComponentId = selectedComponentId,
                selected = replacingDish?.id == dish.id,
                onWeightChange = onWeightChange,
                onRemoveComponent = onRemoveComponent,
                onRemoveDish = onRemoveDish,
                onReplaceComponent = {
                    tips.complete(tip)
                    onReplaceComponent(it)
                },
                onReplaceDish = {
                    tips.complete(tip)
                    replacingDish = it
                    replacementName = it.name
                },
                enabled = !recognizing,
                showNameHint = dish.id == nameHintDishId,
                history = {
                    memorySuggestions.find { it.dishId == dish.id }?.let { suggestion ->
                        HistorySuggestionSection(suggestion, enabled = !recognizing,
                            onIgnore = { onIgnoreMemory(dish.id) }, onAccept = { onAcceptMemory(dish.id) })
                    }
                },
            )
        }

        if (result.confirmationQuestions.isNotEmpty()) {
            item {
                Card(
                    cornerRadius = 20.dp,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("建议确认", style = MiuixTheme.textStyles.title4)
                        result.confirmationQuestions.forEach { question ->
                            Text(
                                text = "• $question",
                                style = MiuixTheme.textStyles.subtitle,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RecognitionErrorRow(
                    error = error,
                    canRetry = canRetryRecognition,
                    onRetry = onRetryRecognition,
                )
                Button(
                    onClick = onSave,
                    enabled = !recognizing && result.dishes.isNotEmpty() && result.dishes.all { dish ->
                        dish.nutritionLabel?.let { dish.grams.isFinite() && dish.grams > 0.0 }
                            ?: dish.allComponents.isNotEmpty()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(if (result.isNutritionLabel) "保存记录" else "保存 ${result.dishes.size} 道菜")
                }
            }
        }
    }
}

@Composable
private fun MacroRing(label: String, value: Double, target: Float, color: Color, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var ringSize by remember { mutableStateOf(32.dp) }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            progress = (value / target).toFloat().coerceIn(0f, 1f),
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = color),
            size = ringSize,
            strokeWidth = (ringSize.value * 4f / 36f).dp.coerceAtLeast(3.dp),
        )
        Spacer(Modifier.width(6.dp))
        Column(
            Modifier.onSizeChanged { coords ->
                val textHeight = with(density) { coords.height.toDp() }
                if (textHeight > 0.dp && abs(textHeight.value - ringSize.value) > 0.5f) {
                    ringSize = textHeight
                }
            },
        ) {
            Text(label, style = MiuixTheme.textStyles.footnote2, maxLines = 1)
            Text("${value.formatInput()}g", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun HistorySuggestionSection(
    suggestion: PersonalFoodSuggestion, enabled: Boolean,
    onIgnore: () -> Unit, onAccept: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val memory = suggestion.match.memory
    val similar = suggestion.match.kind == com.click.lightmemo.domain.MemoryMatchKind.SIMILAR
    val min = memory.minGrams.roundToInt()
    val max = memory.maxGrams.roundToInt()
    val range = if (min == max) "$min g" else "$min–$max g"
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.onSurface.copy(alpha = 0.08f)))
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (suggestion.accepted) "已采用历史建议" else "历史建议",
                modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (!similar && suggestion.match.canApply && !suggestion.accepted) {
                Text("${memory.typicalGrams.roundToInt()} g", fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariantSummary)
            }
        }
        val description = when {
            suggestion.accepted -> "已按历史记录更新份量和组成，请核对。"
            similar -> "与历史记录「${memory.canonicalName}」相近，常见份量为 $range，仅供参考。"
            else -> "过去 ${memory.useCount} 次记录，常见份量 $range"
        }
        Text(description, fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
        if (!suggestion.accepted) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val canApply = suggestion.match.canApply
                listOf(false, true).forEach { accept ->
                    if (!accept || canApply) {
                        val press = remember { MutableInteractionSource() }
                        val tint = colors.onSurface
                        Button(onClick = if (accept) onAccept else onIgnore, enabled = enabled,
                            modifier = Modifier.weight(1f).fadeOnPress(press),
                            interactionSource = press, indication = null,
                            minHeight = 40.dp, insideMargin = PaddingValues(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                color = tint.copy(alpha = 0.055f), contentColor = tint,
                            )) {
                            Text(if (accept) "采用建议" else "忽略", fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.onSurface.copy(alpha = 0.08f)))
}
