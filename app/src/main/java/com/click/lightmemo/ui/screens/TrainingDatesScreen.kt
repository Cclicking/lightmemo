package com.click.lightmemo.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.theme.FoodPaletteColors
import com.click.lightmemo.viewmodel.PlanChatState

@Composable
internal fun TrainingDatesScreen(
    state: PlanChatState,
    palette: FoodPaletteColors,
    padding: PaddingValues,
    scroll: SharedScrollBehavior,
    list: LazyListState,
    onConfirm: (Set<Long>) -> Unit,
) {
    val range = state.context.range
    var selected by rememberSaveable { mutableStateOf(state.trainingDays.toLongArray()) }
    PlanPageContent(padding, scroll, list) {
        TargetCalendar(range.start, null, CalendarDayMarks(
            selected.associateWith { "训练日" }, selectableDates = range.days, selectMarkedDates = true,
            kinds = selected.associateWith { PlanCalendarDayKind.Training },
            palette = palette,
        ), showRange = true) {
            selected = if (it in selected) selected.filter { date -> date != it }.toLongArray() else selected + it
        }
        PlanButton(if (selected.isEmpty()) "没有训练日" else "确认训练日 · ${selected.size} 天",
            { onConfirm(selected.toSet()) }, primary = true)
    }
}
