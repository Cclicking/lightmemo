package com.click.lightmemo.ui.screens

import com.click.lightmemo.ui.components.AppSymbols
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.click.lightmemo.ui.basic.ContentPressIndication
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.click.lightmemo.R
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.FoodComponent
import com.click.lightmemo.domain.MealRecognition
import com.click.lightmemo.domain.RecognizedDish
import com.click.lightmemo.domain.RecognitionStage
import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import com.click.lightmemo.ui.components.TeachingBubble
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

private const val COMPONENT_EXPANSION_DURATION_MS = 200

@Composable
internal fun DishResultCard(
    dish: RecognizedDish,
    replacing: Boolean,
    selectedComponentId: String?,
    selected: Boolean,
    onWeightChange: (String, Double) -> Unit,
    onRemoveComponent: (String) -> Unit,
    onRemoveDish: (String) -> Unit,
    onReplaceComponent: (FoodComponent) -> Unit,
    onReplaceDish: (RecognizedDish) -> Unit,
    enabled: Boolean,
    showNameHint: Boolean,
    history: @Composable () -> Unit,
) {
    var showDelete by remember(dish.id) { mutableStateOf(false) }
    var expanded by remember(dish.id) { mutableStateOf(true) }
    // ArrowRight 默认向右；展开时逆时针 90°（向上），收起再转 180°（向下）
    val expandIconRotation by animateFloatAsState(
        targetValue = if (expanded) -90f else 90f,
        animationSpec = tween(durationMillis = COMPONENT_EXPANSION_DURATION_MS),
        label = "expandIconRotation",
    )

    AnimatedOverlayDialog(
        show = showDelete,
        title = dish.name,
        summary = "要删除这张食物卡片吗？",
        onDismissRequest = { showDelete = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { showDelete = false; onRemoveDish(dish.id) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(color = MiuixTheme.colorScheme.error),
            ) { Text("删除") }
            Button(onClick = { showDelete = false }, modifier = Modifier.fillMaxWidth()) { Text("取消") }
        }
    }

    Card(
        onLongPress = { if (enabled) showDelete = true },
        cornerRadius = 20.dp,
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            if (showNameHint) {
                TeachingBubble(
                    text = stringResource(R.string.teaching_replace_recognized_food),
                    pointsUp = false,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = if (showNameHint) 4.dp else 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        dish.name,
                        style = MiuixTheme.textStyles.title4,
                        color = if (selected) MiuixTheme.colorScheme.onSurfaceVariantSummary
                        else MiuixTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(
                            interactionSource = null,
                            indication = null,
                            enabled = enabled,
                            onClickLabel = "更换菜品",
                            onClick = { onReplaceDish(dish) },
                        ),
                    )
                    Text(
                        text = "约 ${dish.nutrition.caloriesKcal.toInt()} kcal · ${dish.grams.toInt()}g",
                        style = MiuixTheme.textStyles.subtitle,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        AppSymbols.Close,
                        contentDescription = "移除菜品",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(interactionSource = null, indication = ContentPressIndication, enabled = enabled) { onRemoveDish(dish.id) }
                            .padding(4.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(interactionSource = null, indication = ContentPressIndication) { expanded = !expanded },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            AppSymbols.ArrowRight,
                            contentDescription = if (expanded) "收起" else "展开",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(expandIconRotation),
                        )
                    }
                }
            }

            if (replacing) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LinearProgressIndicator(progress = null, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "正在更换菜品…",
                        style = MiuixTheme.textStyles.subtitle,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    expandFrom = Alignment.Top,
                    animationSpec = tween(durationMillis = COMPONENT_EXPANSION_DURATION_MS),
                ),
                exit = shrinkVertically(
                    shrinkTowards = Alignment.Top,
                    animationSpec = tween(durationMillis = COMPONENT_EXPANSION_DURATION_MS),
                ),
            ) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    if (!replacing) history()
                    dish.components.forEach { component ->
                        ComponentResultRow(
                            component = component,
                            onWeightChange = onWeightChange,
                            onRemove = onRemoveComponent,
                            onNameClick = onReplaceComponent,
                            selected = selectedComponentId == component.id,
                            enabled = enabled && expanded,
                        )
                    }
                    dish.children.forEach { child ->
                        if (dish.components.isNotEmpty() || child != dish.children.first()) {
                            Spacer(Modifier.height(6.dp))
                        }
                        Text(
                            child.name,
                            style = MiuixTheme.textStyles.subtitle,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        child.components.forEach { component ->
                            ComponentResultRow(
                                component = component,
                                onWeightChange = onWeightChange,
                                onRemove = onRemoveComponent,
                                onNameClick = onReplaceComponent,
                                selected = selectedComponentId == component.id,
                                enabled = enabled && expanded,
                            )
                        }
                    }
                    if (!dish.uncertaintyReason.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "主要误差：${dish.uncertaintyReason}",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
    }
}


@Composable
fun ComponentResultRow(
    component: FoodComponent,
    onWeightChange: (String, Double) -> Unit,
    onRemove: (String) -> Unit,
    onNameClick: ((FoodComponent) -> Unit)? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    var input by remember(component.id) { mutableStateOf(component.estimatedWeightG.formatInput()) }
    var showEdit by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                component.name,
                style = MiuixTheme.textStyles.body1,
                color = if (selected) MiuixTheme.colorScheme.onSurfaceVariantSummary
                else MiuixTheme.colorScheme.onSurface,
                modifier = onNameClick?.let {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        enabled = enabled,
                        onClickLabel = "更换食物",
                        onClick = { it(component) },
                    )
                } ?: Modifier,
            )
            val ref = component.nutritionReference
            val noCandidates = ref == null && component.hasNutritionCandidates == false
            val needsConfirmation = component.needsCalorieConfirmation
            Text(
                text = ref?.let {
                    val source = when {
                        it.sourceId == "personal-memory" -> "来自个人历史记录"
                        it.dataType.contains("AI估算") -> "来自 AI 估算 · 仅供参考"
                        it.isTfda -> "来自 TFDA #${it.sourceId}"
                        it.dataType.contains("中国") -> "来自 中国食物成分表 #${it.sourceId}"
                        else -> "来自 USDA #${it.sourceId}"
                    }
                    if (needsConfirmation) "需确认 · $source" else source
                } ?: if (noCandidates) "未匹配到营养数据" else "需确认",
                style = MiuixTheme.textStyles.footnote2,
                color = when {
                    noCandidates -> MiuixTheme.colorScheme.error
                    ref == null || needsConfirmation -> MiuixTheme.colorScheme.primary
                    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 克重
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.06f))
                .clickable(enabled = enabled) { showEdit = true }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text("${input}g", style = MiuixTheme.textStyles.footnote1)
        }

        Text(
            text = "${component.nutrition.caloriesKcal.toInt()} kcal",
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )

        Icon(
            AppSymbols.Close,
            contentDescription = "移除",
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .clickable(interactionSource = null, indication = ContentPressIndication, enabled = enabled) { onRemove(component.id) }
                .padding(2.dp),
        )
    }

    NumberInputDialog(
        show = showEdit,
        title = component.name,
        summary = "修改克重",
        initial = input,
        onDismiss = { showEdit = false },
        onConfirm = { draft ->
            input = draft
            draft.toDoubleOrNull()?.let { onWeightChange(component.id, it) }
            showEdit = false
        },
    )
}

