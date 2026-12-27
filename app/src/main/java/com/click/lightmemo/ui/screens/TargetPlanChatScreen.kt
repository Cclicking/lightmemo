package com.click.lightmemo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.PlanIntakeDays
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.theme.FoodPaletteColors
import com.click.lightmemo.viewmodel.PlanChatState
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.os4.Months
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun TargetPlanChatScreen(
    state: PlanChatState,
    padding: PaddingValues,
    scroll: SharedScrollBehavior,
    viewModel: TargetPlanViewModel,
    onNew: () -> Unit,
    onTrainingDays: () -> Unit,
    onPreview: () -> Unit,
) {
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val dates = state.context.range
    val density = LocalDensity.current
    var footerHeight by remember { mutableIntStateOf(0) }
    val footerPadding = with(density) { footerHeight.toDp() }.coerceAtLeast(88.dp)
    val status = state.sending || state.error != null || state.draft != null
    val count = 1 + state.messages.size + if (status) 1 else 0
    LaunchedEffect(count, state.sending) {
        if (state.messages.isNotEmpty()) {
            snapshotFlow { list.layoutInfo.totalItemsCount }.first { it == count }
            val question = state.messages.last().question
            list.animateScrollToItem(if (question != null) state.messages.size else count - 1)
        }
    }
    Box(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().navigationBarsPadding().nestedScroll(scroll.nestedScrollConnection),
            state = list,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = footerPadding + 8.dp,
            ),
        ) {
            item {
                PlanCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(dates.start.shortRange(dates.end), style = MiuixTheme.textStyles.subtitle,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            PlanNote(state.providerName)
                        }
                        PlanIconButton(MiuixIcons.Os4.Months, "新计划范围", { keyboard?.hide(); onNew() },
                            enabled = !state.sending)
                    }
                }
            }
            if (state.messages.isEmpty()) item {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val coverage = state.context.coverage
                    PlanNote(if (coverage == null) "近 $PlanIntakeDays 天无记录"
                        else "${coverage.start.shortRange(coverage.endInclusive)} · ${state.context.recordedDays} 天有记录")
                    PlanNote(if (state.context.includesProfile) "资料含摄入摘要、目标和个人资料" else "资料含摄入摘要和目标")
                    if (state.context.trainingDates.isNotEmpty()) {
                        PlanNote("已有训练日 · ${state.context.trainingDates.dateList()}")
                    }
                }
            }
            itemsIndexed(state.messages) { index, message ->
                val question = message.question
                val available = index == state.messages.lastIndex && !state.sending && state.error == null
                ChatBubble(
                    text = message.text,
                    fromUser = message.fromUser,
                    question = question?.prompt,
                    answerOptions = question?.options.orEmpty(),
                    optionsEnabled = available && state.input.isBlank(),
                    onOption = { option ->
                        keyboard?.hide()
                        viewModel.send("${question?.prompt}：$option", freeInput = false)
                    },
                    onCustomInput = { focus.requestFocus(); keyboard?.show() },
                    spacedMessageText = true,
                )
                if (question?.selectTrainingDays == true && available) {
                    PlanActionGroup {
                        PlanAction("选择训练日", MiuixIcons.Os4.Months, { keyboard?.hide(); onTrainingDays() })
                    }
                }
            }
            if (status) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.sending) {
                        PlanNote("正在制定计划…")
                    }
                    state.error?.let {
                        PlanNote(it, error = true)
                        PlanTextButton("重试回复", viewModel::retry)
                    }
                    if (state.draft != null && !state.sending) {
                        val latest = state.messages.lastOrNull()?.draft != null
                        if (latest && state.trainingDays.isNotEmpty()) {
                            PlanNote("训练日 · ${state.trainingDays.dateList()}")
                            PlanTextButton("调整训练日", { keyboard?.hide(); onTrainingDays() })
                        }
                        PlanButton(if (latest) "预览计划" else "预览上一份有效草案",
                            { keyboard?.hide(); onPreview() }, primary = true)
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .chatFooterGradient()
                // The parent consumes the animated IME inset. This adds only the remaining navigation bar inset.
                .navigationBarsPadding()
                .onSizeChanged { footerHeight = it.height }
                .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp),
        ) {
            AssistantChatInput(
                input = state.input,
                label = "输入饮食目标或回复",
                enabled = !state.sending,
                onInputChange = viewModel::updateInput,
                onSend = { keyboard?.hide(); viewModel.send(state.input) },
                onStop = if (state.sending) viewModel::cancelReply else null,
                modifier = Modifier.focusRequester(focus),
                floating = true,
            )
        }
    }
}

@Composable
internal fun TrainingDatesScreen(
    state: PlanChatState,
    palette: FoodPaletteColors,
    padding: PaddingValues,
    scroll: SharedScrollBehavior,
    list: LazyListState,
    showRange: Boolean,
    onConfirm: (Set<Long>) -> Unit,
) {
    val range = state.context.range
    var selected by rememberSaveable { mutableStateOf(state.trainingDays.toLongArray()) }
    PlanPageContent(padding, scroll, list) {
        if (showRange) {
            Text(range.start.shortRange(range.end), modifier = Modifier.padding(start = 12.dp),
                style = MiuixTheme.textStyles.subtitle)
        }
        TargetCalendar(range.start, null, CalendarDayMarks(
            selected.associateWith { "训练日" }, selectableDates = range.days, selectMarkedDates = true,
            kinds = selected.associateWith { PlanCalendarDayKind.Training },
            palette = palette,
        ), showRange = showRange) {
            selected = if (it in selected) selected.filter { date -> date != it }.toLongArray() else selected + it
        }
        if (!showRange && selected.isNotEmpty()) {
            PlanNote(selected.asIterable().dateList())
        }
        PlanButton(if (selected.isEmpty()) "没有训练日" else "确认训练日 · ${selected.size} 天",
            { onConfirm(selected.toSet()) }, primary = true)
    }
}

private fun Iterable<Long>.dateList(): String =
    sorted().joinToString("、") { LocalDate.ofEpochDay(it).shortDate() }
