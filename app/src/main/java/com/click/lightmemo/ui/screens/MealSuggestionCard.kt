package com.click.lightmemo.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.click.lightmemo.domain.*
import com.click.lightmemo.ui.components.*
import com.click.lightmemo.viewmodel.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup

@Composable
internal fun EmptyMealCard() {
    Card(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(24.dp)) {
        Text("还没有记录", style = MiuixTheme.textStyles.title4)
        Spacer(Modifier.height(6.dp))
        Text("拍照识别或手动添加一餐，开始统计热量", style = MiuixTheme.textStyles.subtitle,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
internal fun MealSuggestionSlot(
    vm: TodayViewModel, state: TodayUiState, list: LazyListState, empty: Boolean,
    pending: MealType?, active: Boolean, padding: PaddingValues,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val focused = active && lifecycle == Lifecycle.State.RESUMED && LocalWindowInfo.current.isWindowFocused
    val clock by vm.currentMinute.collectAsState()
    val enabled = state.targetSettings.mealSuggestions && state.historyReady && state.date == clock.toLocalDate()
    var choices by remember(vm, enabled, state.date) { mutableStateOf(if (enabled) vm.suggestions.cachedForToday() else emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val undo by vm.undo.collectAsState()
    val busy by vm.busy.collectAsState()
    LaunchedEffect(enabled, focused, state.entriesByDate, refresh, clock) {
        if (!enabled || !focused) return@LaunchedEffect
        val result = try {
            withContext(Dispatchers.Default) { vm.suggestions.candidates(state.entriesByDate, clock) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("MealSuggestions", "Unable to load meal suggestions", e)
            emptyList()
        }
        snapshotFlow { list.isScrollInProgress }.first { !it }
        choices = result
    }
    val current = choices.firstOrNull()?.takeIf { item ->
        item.meal != pending && state.entries.none { it.mealType == item.meal } &&
            undo?.after.orEmpty().none { it.mealType == item.meal && it.dateEpochDay == item.day }
    }
    val density = LocalDensity.current
    val top = with(density) { padding.calculateTopPadding().toPx() }
    val bottom = with(density) { padding.calculateBottomPadding().toPx() }
    var visible by remember(current?.key) { mutableStateOf(false) }
    LaunchedEffect(current, visible, focused) {
        if (current != null && visible && focused) {
            val since = System.currentTimeMillis()
            delay(3000)
            try {
                vm.suggestions.expose(current, since, state.entries.maxOfOrNull { it.id } ?: 0)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }
    val showEmpty = empty && current == null
    val glass = state.targetSettings.glassEffectsEnabled && android.os.Build.VERSION.SDK_INT >= 31
    val showing = remember { MutableTransitionState(showEmpty || current != null) }
    showing.targetState = showEmpty || current != null
    AnimatedVisibility(showing, enter = expandVertically(tween(350), Alignment.Top) + fadeIn(tween(300)),
        exit = shrinkVertically(tween(300), Alignment.Top) + fadeOut(tween(200)) + scaleOut(targetScale = .92f)) {
        val outerBlur by transition.animateFloat(transitionSpec = { tween(260) }, label = "revealMeal") {
            if (it == EnterExitState.Visible) 0f else 12f
        }
        var last by remember { mutableStateOf(current) }
        if (current != null || showEmpty) SideEffect { last = current }
        val target = if (showEmpty) null else current ?: last
        AnimatedContent(target, contentKey = { it?.key }, transitionSpec = {
            val swap = initialState != null && targetState != null
            if (swap) fadeIn(tween(220)) togetherWith fadeOut(tween(180))
            else (fadeIn(tween(300, 100)) + scaleIn(tween(300, 100), .96f)) togetherWith
                (fadeOut(tween(200)) + scaleOut(tween(200), .92f))
        }, label = "mealSuggestion") { item ->
            val blur by transition.animateFloat(transitionSpec = { tween(220) }, label = "mealBlur") {
                if (it == EnterExitState.Visible) 0f else 12f
            }
            Box(Modifier.graphicsLayer {
                val radius = maxOf(blur, outerBlur)
                renderEffect = if (glass && radius > .1f) BlurEffect(radius.dp.toPx(), radius.dp.toPx(), TileMode.Decal) else null
            }) {
                if (item == null) EmptyMealCard()
                else SuggestionCard(item, choices.size > 1, focused && current == item && !busy,
                    Modifier.onGloballyPositioned {
                        if (item == current) {
                            val bounds = it.boundsInRoot()
                            visible = bounds.top >= top && bounds.bottom <= it.findRootCoordinates().size.height - bottom &&
                                bounds.height >= it.size.height * .95f && bounds.width >= it.size.width * .95f
                        }
                    }, { vm.recordMeal(item) }) { action ->
                    if (action == "关闭猜你想记") vm.disableSuggestions()
                    else scope.launch {
                        try {
                            vm.suggestions.dismiss(item, action == "不再推荐", choices.getOrNull(1)?.key)
                            choices = choices.drop(1)
                            refresh++
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            vm.operationError.value = "推荐偏好保存失败"
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SuggestionCard(
    item: MealSuggestion, more: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
    record: () -> Unit, select: (String) -> Unit,
) {
    val actions = listOfNotNull(if (more) "换一个" else null, "不再推荐", "关闭猜你想记")
    val anchor = rememberGlassPopupAnchor()
    val haptic = LocalHapticFeedback.current
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var menu by remember { mutableStateOf(false) }
    fun open() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        menu = true
    }
    BackHandler(menu) { menu = false }
    val glass = glassControlsEnabled()
    val interaction = if (!enabled) Modifier else Modifier.pointerInput(item.key) {
        detectTapGestures(onLongPress = { open() })
    }.semantics { onLongClick("推荐选项") { open(); true } }
    Card(cornerRadius = 20.dp, insideMargin = PaddingValues(0.dp), modifier = modifier.fillMaxWidth()
        .onGloballyPositioned { bounds = it.boundsInRoot() }.then(interaction)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("猜你想记 · ${item.meal.label}", style = MiuixTheme.textStyles.title4)
                Spacer(Modifier.height(6.dp))
                Text(item.foods.joinToString("、") { it.name }, style = MiuixTheme.textStyles.subtitle,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            val accent = MiuixTheme.colorScheme.primary
            Row(
                Modifier.then(if (glass) Modifier.glassPopupAnchorValue(anchor) else Modifier)
                    .clip(CircleShape).background(accent.copy(alpha = .11f))
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "记录${item.meal.label}", onClick = record)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("${item.foods.sumOf { it.nutrition.caloriesKcal }.roundToInt()} kcal",
                    style = MiuixTheme.textStyles.subtitle, color = accent, maxLines = 1)
                Canvas(Modifier.size(16.dp)) {
                    val stroke = 1.8.dp.toPx()
                    val arm = 5.dp.toPx()
                    val x = Offset(arm, 0f)
                    val y = Offset(0f, arm)
                    drawLine(accent, center - x, center + x, stroke, StrokeCap.Round)
                    drawLine(accent, center - y, center + y, stroke, StrokeCap.Round)
                }
            }
            if (!glass) {
                OverlayDropdownPopup(
                    entry = DropdownEntry(items = actions.map { label ->
                        DropdownItem(text = label, selected = false, onClick = { menu = false; select(label) })
                    }),
                    show = menu, onDismiss = { menu = false }, onDismissFinished = {},
                    maxHeight = null, dropdownColors = DropdownDefaults.dropdownColors(),
                    renderInRootScaffold = true, collapseOnSelection = true,
                )
            }
        }
    }
    if (glass) TextGlassMenu(anchor, bounds, menu, { menu = false }, actions) { select(actions[it]) }
}
