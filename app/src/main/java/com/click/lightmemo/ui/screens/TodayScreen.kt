package com.click.lightmemo.ui.screens

import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import com.click.lightmemo.ui.components.glassControlsMaterialEnabled
import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.Nutrition
import com.click.lightmemo.domain.RecognitionStage
import com.click.lightmemo.ui.basic.SharedScrollBehavior as ScrollBehavior
import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import com.click.lightmemo.ui.theme.FoodPaletteColors
import com.click.lightmemo.ui.utils.overScrollVertical
import com.click.lightmemo.viewmodel.AddFoodUiState
import com.click.lightmemo.viewmodel.AddStep
import com.click.lightmemo.viewmodel.TodayViewModel
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

private val dateFormatter = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)
private const val ProteinTarget = 120f
private const val CarbsTarget = 250f
private const val FatTarget = 60f

@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior?,
    listState: LazyListState,
    addState: AddFoodUiState,
    managementMode: Boolean,
    showDatePicker: Boolean,
    calendarExpanded: Boolean = false,
    palette: FoodPaletteColors = FoodPaletteColors.Default,
    onShowDatePicker: () -> Unit,
    onDismissDatePicker: () -> Unit,
    onAddClick: () -> Unit,
    selectionMode: Boolean = false,
    selectedEntryIds: Set<Long> = emptySet(),
    onSelectionChange: (Set<Long>) -> Unit = {},
    showDeleteSelectionConfirm: Boolean = false,
    onDismissDeleteSelectionConfirm: () -> Unit = {},
    onConfirmDeleteSelection: () -> Unit = {},
    managementDrafts: Map<Long, FoodLog> = emptyMap(),
    onManagementDraftChange: (FoodLog) -> Unit = {},
    cardCacheVersion: Int = 0,
    onCancelRecognition: () -> Unit = {},
    pageActive: Boolean = true,
    onRemovePendingDish: (String) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val date by viewModel.date.collectAsState()
    val busy by viewModel.busy.collectAsState()
    val operationError by viewModel.operationError.collectAsState()
    val readError by viewModel.readError.collectAsState()
    val context = LocalContext.current
    LifecycleResumeEffect(viewModel, context) {
        viewModel.refreshClock()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = viewModel.refreshClock()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
    var selectedEntry by remember { mutableStateOf<FoodLog?>(null) }
    var deleteEntry by remember { mutableStateOf<FoodLog?>(null) }
    var showDetail by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    fun toggleSelection(entry: FoodLog) {
        onSelectionChange(
            if (entry.id in selectedEntryIds) selectedEntryIds - entry.id
            else selectedEntryIds + entry.id,
        )
    }

    DatePickerOverlay(
        show = showDatePicker,
        date = date,
        onDismiss = onDismissDatePicker,
        onConfirm = {
            viewModel.selectDate(it)
            onDismissDatePicker()
        },
    )
    selectedEntry?.let { entry ->
        FoodDetailOverlay(
            entry = entry,
            show = showDetail,
            onDismiss = { showDetail = false },
            onDismissFinished = { selectedEntry = null },
            targets = state,
            palette = palette,
            onEdit = {
                showDetail = false
                selectedEntry = null
                viewModel.operationError.value = null
                context.startActivity(
                    Intent(context, com.click.lightmemo.ui.secondary.EditFoodActivity::class.java)
                        .putExtra(com.click.lightmemo.ui.secondary.EditFoodActivity.EXTRA_ENTRY_ID, entry.id),
                )
            },
        )
    }
    deleteEntry?.let { entry ->
        DeleteFoodOverlay(
            entry = entry,
            show = showDelete,
            onDismiss = { showDelete = false },
            onDismissFinished = { deleteEntry = null },
            onDelete = {
                viewModel.delete(entry.id)
                showDelete = false
            },
        )
    }
    DeleteSelectedFoodOverlay(
        count = selectedEntryIds.size,
        show = showDeleteSelectionConfirm,
        onDismiss = onDismissDeleteSelectionConfirm,
        onDelete = onConfirmDeleteSelection,
    )

    val swipe = rememberDaySwipeState(date to calendarExpanded)
    val progress = swipe.progress
    val previewDate = when {
        progress > 0f -> date.plusDays(1)
        progress < 0f -> date.minusDays(1)
        else -> null
    }
    val calendarDays = remember(state.entriesByDate) {
        state.entriesByDate.map { (epoch, entries) ->
            com.click.lightmemo.domain.DayNutritionSummary(
                epoch, entries.fold(Nutrition()) { total, entry -> total + entry.nutrition },
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Fill only the visible content area (below the date, above the bottom bar).
        // Extending under the bottom bar would steal presses from the liquid add button.
        var dateHeightPx by remember { mutableIntStateOf(0) }
        val swipeMinHeight = (
            maxHeight -
                contentPadding.calculateTopPadding() -
                contentPadding.calculateBottomPadding() -
                with(LocalDensity.current) { dateHeightPx.toDp() }
            ).coerceAtLeast(0.dp)
        // Only sample the list, never the floating notification itself.
        val pendingUndo by viewModel.undo.collectAsState()
        val toastBackdrop = if (pendingUndo != null && state.targetSettings.glassEffectsEnabled && glassControlsMaterialEnabled()) {
            rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
        } else null
        LazyColumn(
            modifier = Modifier.fillMaxSize()
                .then(if (toastBackdrop != null) Modifier.layerBackdrop(toastBackdrop) else Modifier)
                .overScrollVertical()
            .then(if (scrollBehavior != null) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier),
        state = listState,
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        operationError?.let { message -> item { Text(message, modifier = Modifier.padding(horizontal = 16.dp)) } }
        readError?.let { message -> item { Text(message, modifier = Modifier.padding(horizontal = 16.dp)) } }
        item(key = "date") {
            if (managementMode) {
                Text(
                    text = date.format(dateFormatter),
                    style = MiuixTheme.textStyles.subtitle,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 28.dp, top = 4.dp),
                )
            } else {
                DateCalendar(
                    days = calendarDays,
                    target = state.target,
                    targetForDate = { state.targetSettings.targetsForDate(it).calories },
                    selectedEpochDay = date.toEpochDay(),
                    expanded = calendarExpanded,
                    anchor = date,
                    daySwipeProgress = progress,
                    animateSelection = true,
                    previewEpochDay = previewDate?.toEpochDay(),
                    canMoveNext = if (calendarExpanded) YearMonth.from(date) < YearMonth.now()
                        else date.plusDays(7 - date.dayOfWeek.value.toLong()) < LocalDate.now(),
                    onMove = { direction ->
                        val next = if (calendarExpanded) date.plusMonths(direction.toLong())
                            else date.plusWeeks(direction.toLong())
                        viewModel.selectDate(minOf(next, LocalDate.now()))
                    },
                    onSelect = { viewModel.selectDate(LocalDate.ofEpochDay(it)) },
                    modifier = Modifier.onSizeChanged { dateHeightPx = it.height },
                    title = { pageDate ->
                        Text(
                            text = (if (previewDate != null && pageDate != date) previewDate else pageDate).format(dateFormatter),
                            style = MiuixTheme.textStyles.subtitle,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.clickable(role = Role.Button, onClick = onShowDatePicker)
                                .padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 10.dp),
                        )
                    },
                )
            }
        }
        item(key = "dayCards") {
            DaySwipePages(
                state = swipe,
                enabled = !managementMode && !selectionMode,
                canMoveNext = date < LocalDate.now(),
                onMove = { viewModel.selectDate(date.plusDays(it.toLong())) },
                modifier = Modifier.heightIn(min = swipeMinHeight),
            ) { direction ->
                val displayedDate = date.plusDays(direction.toLong())
                val pageTargets = state.targetSettings.targetsForDate(displayedDate.toEpochDay())
                val pageEntries = state.entriesByDate[displayedDate.toEpochDay()].orEmpty()
                val pageTotal = remember(pageEntries) {
                    pageEntries.fold(Nutrition()) { total, entry -> total + entry.nutrition }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!managementMode) {
                        NutritionSummaryCard(
                            total = pageTotal,
                            calorieTarget = pageTargets.calories,
                            proteinTarget = pageTargets.proteinG,
                            carbsTarget = pageTargets.carbsG,
                            fatTarget = pageTargets.fatG,
                            palette = palette,
                        )
                        Button(onClick = onAddClick, modifier = Modifier.fillMaxWidth()) { Text("记录食物") }
                    }

                    val pendingForDate = addState.targetDateEpochDay == displayedDate.toEpochDay()
                    val pendingStep = addState.step as? AddStep.Review
                    val pending = pendingForDate && (addState.recognizing || pendingStep != null)
                    if (direction == 0 && displayedDate == LocalDate.now() && !managementMode) {
                        // Do not mount an empty card until Room has answered for this day.
                        if (state.historyReady && state.date == displayedDate) MealSuggestionSlot(
                            viewModel, state, listState, pageEntries.isEmpty() && !pending,
                            if (pending) addState.mealType else null,
                            pageActive && !selectionMode && !showDatePicker && !addState.saving,
                            contentPadding,
                        )
                    } else if (pageEntries.isEmpty() && !pending) {
                        EmptyMealCard()
                    }
                    MealType.entries.forEach { meal ->
                        val saved = pageEntries.filter { it.mealType == meal }
                        val recognizingHere = pendingForDate && addState.recognizing && addState.mealType == meal
                        val pendingDishes = if (pendingForDate && addState.mealType == meal) pendingStep?.result?.dishes.orEmpty() else emptyList()
                        if (saved.isNotEmpty() || recognizingHere || pendingDishes.isNotEmpty()) {
                            val mealCalories = saved.sumOf { entry ->
                                (managementDrafts[entry.id] ?: entry).nutrition.caloriesKcal
                            } + pendingDishes.sumOf { it.nutrition.caloriesKcal }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SmallTitle(
                                    text = meal.label,
                                    modifier = Modifier.weight(1f).alignByBaseline(),
                                    insideMargin = PaddingValues(0.dp),
                                )
                                if (state.targetSettings.showMealCalories) {
                                    Text(
                                        text = "${mealCalories.toInt()} kcal",
                                        modifier = Modifier.alignByBaseline(),
                                        style = MiuixTheme.textStyles.subtitle,
                                        color = MiuixTheme.colorScheme.onBackgroundVariant,
                                    )
                                }
                            }
                            if (recognizingHere) FoodCardRow(left = { RecognitionCard(addState.recognitionStage, onCancelRecognition) })
                            pendingDishes.chunked(2).forEach { row ->
                                androidx.compose.runtime.key("pending-${meal.name}-${row.first().id}") {
                                    FoodCardRow(
                                        left = { PendingFoodCard(row[0].name, row[0].grams, row[0].nutrition, onAddClick, !addState.recognizing && !addState.saving) { onRemovePendingDish(row[0].id) } },
                                        right = row.getOrNull(1)?.let { dish ->
                                            { PendingFoodCard(dish.name, dish.grams, dish.nutrition, onAddClick, !addState.recognizing && !addState.saving) { onRemovePendingDish(dish.id) } }
                                        },
                                    )
                                }
                            }
                            saved.chunked(2).forEach { row ->
                                androidx.compose.runtime.key("saved-${meal.name}-${row.first().id}") {
                                    FoodCardRow(
                                        left = {
                                            FoodCard(
                                                entry = row[0],
                                                managementMode = managementMode,
                                                portionChangeEnabled = !busy,
                                                draftEntry = managementDrafts[row[0].id],
                                                cardCacheVersion = cardCacheVersion,
                                                selectionMode = selectionMode,
                                                selected = row[0].id in selectedEntryIds,
                                                onClick = {
                                                    if (selectionMode) {
                                                        toggleSelection(row[0])
                                                    } else {
                                                        selectedEntry = row[0]
                                                        showDetail = true
                                                    }
                                                },
                                                onDelete = {
                                                    deleteEntry = row[0]
                                                    showDelete = true
                                                },
                                                onPortionChange = onManagementDraftChange,
                                                onLongPress = {
                                                    if (managementMode) {
                                                        deleteEntry = row[0]
                                                        showDelete = true
                                                    } else {
                                                        onSelectionChange(selectedEntryIds + row[0].id)
                                                    }
                                                },
                                                onToggleSelection = { toggleSelection(row[0]) },
                                            )
                                        },
                                        right = row.getOrNull(1)?.let { entry ->
                                            {
                                                FoodCard(
                                                    entry = entry,
                                                    managementMode = managementMode,
                                                    portionChangeEnabled = !busy,
                                                    draftEntry = managementDrafts[entry.id],
                                                    cardCacheVersion = cardCacheVersion,
                                                    selectionMode = selectionMode,
                                                    selected = entry.id in selectedEntryIds,
                                                    onClick = {
                                                        if (selectionMode) {
                                                            toggleSelection(entry)
                                                        } else {
                                                            selectedEntry = entry
                                                            showDetail = true
                                                        }
                                                    },
                                                    onDelete = {
                                                        deleteEntry = entry
                                                        showDelete = true
                                                    },
                                                    onPortionChange = onManagementDraftChange,
                                                    onLongPress = {
                                                        if (managementMode) {
                                                            deleteEntry = entry
                                                            showDelete = true
                                                        } else {
                                                            onSelectionChange(selectedEntryIds + entry.id)
                                                        }
                                                    },
                                                    onToggleSelection = { toggleSelection(entry) },
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        TodayUndoToast(
            viewModel, toastBackdrop,
            Modifier.align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding() + 16.dp)
                .padding(horizontal = 24.dp),
        )
    }
}

@Composable
private fun NutritionSummaryCard(
    total: Nutrition,
    calorieTarget: Float,
    proteinTarget: Float,
    carbsTarget: Float,
    fatTarget: Float,
    palette: FoodPaletteColors = FoodPaletteColors.Default,
) {
    val calorieColor = if (total.caloriesKcal > calorieTarget) palette.overTarget else palette.calorie
    val progress = if (calorieTarget <= 0f) 0f else (total.caloriesKcal / calorieTarget).toFloat().coerceIn(0f, 1f)
    Card(cornerRadius = 20.dp, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
        Text("热量", style = MiuixTheme.textStyles.subtitle)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(total.caloriesKcal.toInt().toString(), fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text(
                " / ${calorieTarget.toInt()} kcal",
                style = MiuixTheme.textStyles.subtitle,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = progress,
            modifier = Modifier.fillMaxWidth(),
            height = 10.dp,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = calorieColor),
        )
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MacroRing("蛋白质", total.proteinG, proteinTarget, palette.protein, Modifier.weight(1f))
            MacroRing("碳水", total.carbsG, carbsTarget, palette.carbs, Modifier.weight(1f))
            MacroRing("脂肪", total.fatG, fatTarget, palette.fat, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MacroRing(label: String, value: Double, target: Float, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            progress = (value / target).toFloat().coerceIn(0f, 1f),
            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = color),
            size = 50.dp,
            strokeWidth = 6.dp,
        )
        Spacer(Modifier.width(7.dp))
        Column {
            Text(label, style = MiuixTheme.textStyles.footnote1, maxLines = 1)
            Text("${value.toInt()}g", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
            Text("/${target.toInt()}g", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/** 与识别结果页总览一致的紧凑宏量环（仅两行文案，圆环随文字高度） */
@Composable
private fun CompactMacroRing(label: String, value: Double, target: Float, color: Color, modifier: Modifier = Modifier) {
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
            Text("${value.formatMacro()}g", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
        }
    }
}

private fun Double.formatMacro(): String =
    if (this % 1.0 == 0.0) toInt().toString() else "%.1f".format(this)

@Composable
private fun FoodCardRow(left: @Composable () -> Unit, right: (@Composable () -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { left() }
        Box(Modifier.weight(1f)) { right?.invoke() }
    }
}

@Composable
private fun FoodCard(
    entry: FoodLog,
    managementMode: Boolean,
    portionChangeEnabled: Boolean,
    draftEntry: FoodLog?,
    cardCacheVersion: Int,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onPortionChange: (FoodLog) -> Unit,
    onLongPress: () -> Unit,
    onToggleSelection: () -> Unit,
) {
    // Edits keep the same ID, so refresh the portion baseline when record content changes.
    val portionBaseEntry = remember(entry, cardCacheVersion) { entry }
    val portionScaleState = remember(entry, cardCacheVersion) {
        mutableFloatStateOf(draftEntry?.portionScaleFrom(entry) ?: 1f)
    }
    val displayedEntry = portionBaseEntry.scaledForPortion(portionScaleState.floatValue)

    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(14.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        onClick = onClick,
        onLongPress = onLongPress,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    entry.name,
                    style = MiuixTheme.textStyles.title4,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${displayedEntry.grams.toInt()}g",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (selectionMode) {
                Checkbox(
                    modifier = Modifier.align(Alignment.TopEnd),
                    state = if (selected) ToggleableState.On else ToggleableState.Off,
                    onClick = onToggleSelection,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text("${displayedEntry.nutrition.caloriesKcal.toInt()} kcal", style = MiuixTheme.textStyles.title4)
        Text(
            "蛋白 ${displayedEntry.nutrition.proteinG.toInt()}g · 碳水 ${displayedEntry.nutrition.carbsG.toInt()}g · 脂肪 ${displayedEntry.nutrition.fatG.toInt()}g",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (managementMode) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Slider(
                    value = portionScaleState.floatValue,
                    onValueChange = {
                        if (portionChangeEnabled) portionScaleState.floatValue = it
                    },
                    onValueChangeFinished = {
                        if (portionChangeEnabled) {
                            val finalScale = portionScaleState.floatValue
                            if (finalScale != 1f || draftEntry != null) {
                                onPortionChange(portionBaseEntry.scaledForPortion(finalScale))
                            }
                        }
                    },
                    // Keep the track rendered during the save transition. Changes are
                    // ignored while saving, so the captured save batch remains stable.
                    enabled = true,
                    valueRange = PortionScaleRange,
                    steps = PortionScaleSteps,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onDelete,
                    minWidth = 48.dp,
                    minHeight = 30.dp,
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 3.dp),
                    colors = ButtonDefaults.buttonColorsPrimary(color = MiuixTheme.colorScheme.error),
                ) { Text("删除", style = MiuixTheme.textStyles.footnote1) }
            }
        }
    }
}

@Composable
private fun RecognitionCard(stage: RecognitionStage?, onCancel: () -> Unit) {
    val currentStage = stage ?: RecognitionStage.PREPARING
    Card(modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp), cornerRadius = 20.dp, insideMargin = PaddingValues(14.dp)) {
        RecognitionCardHeader(currentStage.title, onCancel)
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = currentStage.progress / 100f,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Text(currentStage.detail, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

private const val PortionScaleSteps = 9
// Keep the default 1.0x portion at 90% of this fixed range.
private val PortionScaleRange = 0.1f..1.1f

private fun FoodLog.scaledForPortion(scale: Float): FoodLog {
    val factor = scale.toDouble()
    return copy(
        grams = grams * factor,
        nutrition = nutrition * factor,
        components = components.map { component ->
            component.withEditWeight(component.estimatedWeightG * factor)
        },
    )
}

private fun FoodLog.portionScaleFrom(base: FoodLog): Float =
    if (base.grams > 0.0) {
        (grams / base.grams).toFloat().coerceIn(PortionScaleRange)
    } else {
        1f
    }

@Composable
private fun PendingFoodCard(
    name: String,
    grams: Double,
    nutrition: Nutrition,
    onClick: () -> Unit,
    enabled: Boolean,
    onDelete: () -> Unit,
) {
    var showDelete by remember { mutableStateOf(false) }
    AnimatedOverlayDialog(
        show = showDelete,
        title = name,
        summary = "要删除这张待确认的食物卡片吗？",
        onDismissRequest = { showDelete = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { showDelete = false; onDelete() },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(color = MiuixTheme.colorScheme.error),
            ) { Text("删除") }
            Button(onClick = { showDelete = false }, modifier = Modifier.fillMaxWidth()) { Text("取消") }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = 132.dp),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(14.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        onClick = onClick,
        onLongPress = { if (enabled) showDelete = true },
    ) {
        Text("待确认", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
        Text(name, style = MiuixTheme.textStyles.title4, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${grams.toInt()}g", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.weight(1f))
        Text("${nutrition.caloriesKcal.toInt()} kcal", style = MiuixTheme.textStyles.title4)
        Text("点击检查并确认", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun FoodDetailOverlay(
    entry: FoodLog,
    targets: com.click.lightmemo.viewmodel.TodayUiState,
    palette: FoodPaletteColors,
    show: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onEdit: () -> Unit,
) {
    val calorieColor = if (entry.nutrition.caloriesKcal > targets.target) palette.overTarget else palette.calorie
    val timeText = entry.mealMinuteOfDay?.let { minute ->
        String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
    }
    val summaryParts = buildList {
        add("${entry.grams.toInt()}g")
        add(entry.mealType.label)
        timeText?.let { add(it) }
    }
    AnimatedOverlayDialog(
        show = show,
        title = entry.name,
        summary = summaryParts.joinToString(" · "),
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!entry.note.isNullOrBlank() || entry.mealTags.isNotEmpty()) {
                Card(cornerRadius = 14.dp, modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (entry.mealTags.isNotEmpty()) {
                            Text(
                                "本餐说明：${entry.mealTags.joinToString("、")}",
                                style = MiuixTheme.textStyles.subtitle,
                            )
                        }
                        if (!entry.note.isNullOrBlank()) {
                            Text(
                                "备注：${entry.note}",
                                style = MiuixTheme.textStyles.subtitle,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        timeText?.let {
                            Text(
                                "时间：$it",
                                style = MiuixTheme.textStyles.subtitle,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
            // 与识别结果页总览卡片保持一致
            Column(verticalArrangement = Arrangement.spacedBy(27.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("热量", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${entry.nutrition.caloriesKcal.toInt()} kcal",
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    LinearProgressIndicator(
                        progress = (entry.nutrition.caloriesKcal / targets.target.coerceAtLeast(1f)).toFloat().coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth(),
                        height = 8.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = calorieColor),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    CompactMacroRing("蛋白质", entry.nutrition.proteinG, targets.proteinTarget, palette.protein, Modifier.weight(1f))
                    CompactMacroRing("碳水", entry.nutrition.carbsG, targets.carbsTarget, palette.carbs, Modifier.weight(1f))
                    CompactMacroRing("脂肪", entry.nutrition.fatG, targets.fatTarget, palette.fat, Modifier.weight(1f))
                }
            }
            SmallTitle(
                text = "组成部分",
                insideMargin = PaddingValues(start = 0.dp, top = 8.dp, end = 0.dp, bottom = 0.dp),
            )
            if (entry.components.isEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(entry.name, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text("${entry.grams.toInt()}g · ${entry.nutrition.caloriesKcal.toInt()} kcal")
                }
            } else {
                entry.components.forEach { component ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(component.name)
                            component.nutritionReference?.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("${component.estimatedWeightG.toInt()}g · ${component.nutrition.caloriesKcal.toInt()} kcal")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f),
                ) { Text("编辑") }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("完成") }
            }
        }
    }
}

@Composable
private fun DeleteFoodOverlay(
    entry: FoodLog,
    show: Boolean,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onDelete: () -> Unit,
) {
    AnimatedOverlayDialog(
        show = show,
        title = entry.name,
        summary = "要删除这张食物卡片吗？",
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onDelete,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(color = MiuixTheme.colorScheme.error),
            ) { Text("删除") }
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("取消") }
        }
    }
}

@Composable
private fun DeleteSelectedFoodOverlay(
    count: Int,
    show: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    AnimatedOverlayDialog(
        show = show,
        title = "删除选中食物？",
        summary = "将删除 $count 张食物卡片，删除后可通过底部提示撤回。",
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            ) { Text("取消") }
            Button(
                onClick = onDelete,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(color = MiuixTheme.colorScheme.error),
            ) { Text("删除") }
        }
    }
}

@Composable
private fun DatePickerOverlay(show: Boolean, date: LocalDate, onDismiss: () -> Unit, onConfirm: (LocalDate) -> Unit) {
    var year by remember(date, show) { mutableIntStateOf(date.year) }
    var month by remember(date, show) { mutableIntStateOf(date.monthValue) }
    var day by remember(date, show) { mutableIntStateOf(date.dayOfMonth) }
    val maxDay = YearMonth.of(year, month).lengthOfMonth()
    LaunchedEffect(maxDay) {
        if (day > maxDay) day = maxDay
    }

    AnimatedOverlayDialog(show = show, title = "选择日期", onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                NumberPicker(value = year, onValueChange = { year = it }, range = 2020..LocalDate.now().year, label = { "${it}年" }, visibleItemCount = 3, modifier = Modifier.weight(1.25f))
                NumberPicker(value = month, onValueChange = { month = it }, range = 1..12, label = { "${it}月" }, visibleItemCount = 3, wrapAround = true, modifier = Modifier.weight(1f))
                NumberPicker(value = day, onValueChange = { day = it }, range = 1..maxDay, label = { "${it}日" }, visibleItemCount = 3, wrapAround = true, modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(
                    onClick = { onConfirm(LocalDate.of(year, month, day).coerceAtMost(LocalDate.now())) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("确定") }
            }
        }
    }
}
