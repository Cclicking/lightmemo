package com.click.lightmemo.ui.components

import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import com.click.lightmemo.ui.theme.FoodPaletteColors
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.click.lightmemo.domain.NutritionReference
import com.click.lightmemo.ui.screens.formatInput
import com.click.lightmemo.viewmodel.NewComponentId
import com.click.lightmemo.viewmodel.DatabaseSearchState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared database picker used by both the recognition result and food-log editors. */
@Composable
fun ComponentDatabaseOverlay(
    searchState: DatabaseSearchState?,
    adding: Boolean,
    palette: FoodPaletteColors,
    showAdd: Boolean = true,
    onDismiss: () -> Unit,
    onSearch: (String, String) -> Unit,
    onSelect: (String, String, String, NutritionReference) -> Unit,
    onEstimateNutrition: ((String, String, Double, (NutritionReference) -> Unit) -> Unit)? = null,
    onEstimateResolved: ((String, String, Double, NutritionReference) -> Unit)? = null,
    estimatingComponentId: String? = null,
) {
    var displayedState by remember { mutableStateOf<DatabaseSearchState?>(null) }
    LaunchedEffect(searchState) {
        if (searchState != null) displayedState = searchState
    }

    val current = displayedState ?: return
    val show = searchState != null && (!adding || showAdd)
    val input = remember(current.componentId) {
        TextFieldState(current.query)
    }
    var selectOnFocus by remember(current.componentId) { mutableStateOf(true) }
    val query = input.text.toString().trim()
    val pending = query != current.query.trim()
    LaunchedEffect(show, current.componentId, query, pending) {
        if (show && pending && query.isNotEmpty()) {
            delay(400)
            onSearch(current.componentId, query)
        }
    }
    var grams by remember(current.componentId) { mutableStateOf("100") }

    AnimatedOverlayDialog(
        show = show,
        defaultWindowInsetsPadding = false,
        modifier = Modifier.pickerInsets(),
        title = when {
            adding -> "添加食物成分"
            current.replaceComponentName -> "更换食物"
            else -> "匹配食物成分"
        },
        onDismissRequest = onDismiss,
        onDismissFinished = {
            displayedState = null
            onDismiss()
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val colors = MiuixTheme.colorScheme
            val focus = LocalFocusManager.current
            Row(
                Modifier.fillMaxWidth().background(colors.onSurface.copy(alpha = 0.06f), CircleShape)
                    .padding(start = 16.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val iconColor = colors.onSurfaceVariantSummary
                Canvas(Modifier.size(18.dp)) {
                    val stroke = 1.6.dp.toPx()
                    drawCircle(iconColor, size.width * 0.32f, center * 0.84f, style = Stroke(stroke))
                    drawLine(iconColor, center * 1.3f, center * 1.86f, stroke)
                }
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    state = input,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).onFocusChanged {
                        if (it.isFocused && selectOnFocus) {
                            selectOnFocus = false
                            input.edit { selection = TextRange(0, length) }
                        }
                    },
                    textStyle = MiuixTheme.textStyles.main.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(palette.calorie),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = {
                        focus.clearFocus()
                        if (query.isNotEmpty() && (pending || !current.loading)) onSearch(current.componentId, query)
                    },
                    decorator = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (input.text.isEmpty()) Text("搜索食物名称", color = colors.onSurfaceVariantSummary)
                            field()
                        }
                    },
                )
                if (input.text.isNotEmpty()) {
                    Box(Modifier.size(48.dp).clickable(onClickLabel = "清空搜索") {
                        input.clearText()
                    }, contentAlignment = Alignment.Center) {
                        Text("×", fontSize = 22.sp, color = colors.onSurfaceVariantSummary)
                    }
                }
            }
            if (adding) {
                TextField(
                    state = rememberBoundTextFieldState(grams, { grams = it }),
                    label = "重量 g",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    enabled = !current.loading,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            Column(
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth().animateContentSize(
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val results = if (pending || query.isEmpty()) emptyList() else current.results
                val secondary = colors.onSurfaceVariantSummary
                if (query.isNotEmpty()) {
                    if (pending || current.loading) {
                        LinearProgressIndicator(progress = null, modifier = Modifier.fillMaxWidth())
                    } else if (results.isEmpty() || current.error != null) {
                        Text(current.error ?: "未找到匹配的食物", color = secondary, style = MiuixTheme.textStyles.body2)
                    } else {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("搜索结果", color = secondary, style = MiuixTheme.textStyles.footnote1)
                            Text("每 100 g", color = secondary, style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 356.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(results, key = { "${it.dataType}:${it.sourceId}" }) { reference ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            insideMargin = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                            onClick = { onSelect(current.componentId, query, grams, reference) },
                        ) {
                            DatabaseResultContent(reference, palette, reference == current.pinnedReference)
                        }
                    }
                }
            }
            val canEstimate = onEstimateNutrition != null &&
                (current.allowAiEstimate || current.replaceComponentName ||
                    (adding && current.componentId == NewComponentId))
            AnimatedVisibility(visible = canEstimate && query.isNotEmpty()) {
                val estimateWeightG = if (adding) {
                    grams.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
                } else {
                    current.estimatedWeightG?.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
                }
                Button(
                    onClick = {
                        onEstimateNutrition?.invoke(
                            current.componentId,
                            query,
                            estimateWeightG,
                        ) { reference ->
                            onEstimateResolved?.invoke(
                                current.componentId,
                                query,
                                estimateWeightG,
                                reference,
                            )
                        }
                        onDismiss()
                    },
                    enabled = estimatingComponentId != current.componentId,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(color = colors.onSurface.copy(alpha = 0.06f)),
                ) {
                    Text(
                        if (estimatingComponentId == current.componentId) {
                            "AI 估算中…"
                        } else {
                            "AI 估算营养（仅供参考）"
                        },
                        maxLines = 1,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
        }
    }
}

private val riceName = Regex("Rice, white, (long|medium|short)-grain, (?:regular, )?(enriched|unenriched), cooked", RegexOption.IGNORE_CASE)

private fun foodTitle(description: String): String {
    riceName.matchEntire(description)?.let {
        val grain = when (it.groupValues[1].lowercase()) {
            "long" -> "长粒"
            "medium" -> "中粒"
            else -> "短粒"
        }
        val type = if (it.groupValues[2].equals("enriched", true)) "强化" else "未强化"
        return "熟白米饭（$grain · $type）"
    }
    return when (description.lowercase()) {
        "rice, white, cooked" -> "熟白米饭"
        "egg, whole, cooked, hard-boiled" -> "水煮全蛋"
        "bananas, raw" -> "香蕉（生）"
        "apples, raw, with skin" -> "苹果（带皮，生）"
        "chicken, broilers or fryers, breast, meat only, cooked, roasted" -> "烤鸡胸肉（去皮）"
        else -> description
    }
}

@Composable
private fun DatabaseResultContent(reference: NutritionReference, palette: FoodPaletteColors, pinned: Boolean) {
    val source = when {
        reference.isTfda -> "TFDA"
        reference.dataType.startsWith("中国食物成分表") -> "中国食物成分表"
        else -> reference.dataType.substringBefore(" (offline")
    }
    val nutrition = reference.per100g
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val title = foodTitle(reference.description)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Spacer(Modifier.width(6.dp))
            Text("${nutrition.caloriesKcal.toInt()} kcal", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            if (pinned) "当前 · $source" else source,
            style = MiuixTheme.textStyles.footnote2, color = secondary,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Nutrient("蛋白质", nutrition.proteinG, palette.protein)
            Nutrient("碳水", nutrition.carbsG, palette.carbs)
            Nutrient("脂肪", nutrition.fatG, palette.fat)
        }
    }
}

@Composable
private fun Nutrient(name: String, grams: Double, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text("$name ${grams.formatInput()}g", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

// Animate the outer constraints and bottom position together, including on IMEs
// that report their final inset in a single frame.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Modifier.pickerInsets(): Modifier {
    val density = LocalDensity.current
    val bars = WindowInsets.navigationBars.union(WindowInsets.captionBar)
    val bottom by animateIntAsState(
        targetValue = maxOf(bars.getBottom(density), WindowInsets.imeAnimationTarget.getBottom(density)),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 600f),
        label = "Food picker keyboard inset",
    )
    return windowInsetsPadding(bars.union(WindowInsets(bottom = bottom)))
}
