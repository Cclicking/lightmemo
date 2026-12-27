package com.click.lightmemo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.data.SavedTargetDay
import com.click.lightmemo.data.TargetPlanDraft
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.components.GlassTabs
import com.click.lightmemo.ui.theme.toComposeColors
import com.click.lightmemo.viewmodel.SettingsViewModel
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import com.click.lightmemo.viewmodel.currentDateFlow
import java.time.LocalDate
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.os4.Add
import top.yukonga.miuix.kmp.icon.os4.Edit
import top.yukonga.miuix.kmp.icon.os4.File
import top.yukonga.miuix.kmp.icon.os4.Paste
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class PlanPage(val title: String) {
    ChatSetup("AI 制定计划"),
    Chat("计划助手"),
    TrainingDates("选择训练日"),
    External("外部 AI"),
    ExportSetup("导出计划资料"),
    Export("计划资料"),
    Paste("粘贴 AI 计划"),
    Preview("预览计划"),
    EditDay("当天目标"),
}

@Composable
internal fun TargetGoalTabs(advanced: Boolean, busy: Boolean, scroll: SharedScrollBehavior, onSelect: (Boolean) -> Unit) {
    val largeTitle = LocalConfiguration.current.screenWidthDp < 600
    val gap = if (largeTitle) 20.dp * (1f - scroll.state.collapsedFraction / 0.45f).coerceIn(0f, 1f) else 0.dp
    GlassTabs(
        tabs = listOf("一般目标", "进阶目标"),
        selectedTabIndex = if (advanced) 1 else 0,
        onTabSelected = { if (!busy) onSelect(it == 1) },
        segmented = true,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = gap, bottom = 12.dp).fillMaxWidth(),
    )
}

@Composable
internal fun DailyGoalsScreen(
    settingsVm: SettingsViewModel,
    plan: TargetPlanViewModel,
    padding: PaddingValues,
    scroll: SharedScrollBehavior,
    advanced: Boolean,
    selected: Long,
    calendarRevision: Int,
    onSelect: (Long) -> Unit,
    onOpen: (PlanPage) -> Unit,
) {
    val settings by settingsVm.settings.collectAsState()
    val ready by settingsVm.settingsReady.collectAsState()
    val saveable = rememberSaveableStateHolder()
    if (!advanced) {
        saveable.SaveableStateProvider("general") {
            CalorieTargetScreen(settingsVm, padding, scroll, rememberLazyListState())
        }
    } else if (ready) {
        saveable.SaveableStateProvider("advanced") {
            val busy by plan.busy.collectAsState()
            val message by plan.message.collectAsState()
            val chat by plan.chat.collectAsState()
            val dates = remember { currentDateFlow() }
            val today by dates.collectAsState(LocalDate.now())
            key(calendarRevision) {
                PlanPageContent(padding, scroll, rememberLazyListState(), message) {
                    TargetPlanOverview(
                        settings, today, selected, onSelect, busy, plan,
                        openChat = {
                            onOpen(if (chat != null && settings.isRecognitionConfigured) PlanPage.Chat else PlanPage.ChatSetup)
                        },
                        openExternal = { onOpen(PlanPage.External) },
                        openEdit = { onOpen(PlanPage.EditDay) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun TargetPlanDetailsScreen(
    page: PlanPage,
    settings: AppSettings,
    viewModel: TargetPlanViewModel,
    padding: PaddingValues,
    scroll: SharedScrollBehavior,
    selected: Long,
    fromChat: Boolean,
    onOpen: (PlanPage) -> Unit,
    onBack: () -> Unit,
    onChatReady: () -> Unit,
    onDayEdited: () -> Unit,
    onApplied: (Long) -> Unit,
    showRange: Boolean = false,
) {
    val busy by viewModel.busy.collectAsState()
    val message by viewModel.message.collectAsState()
    val chat by viewModel.chat.collectAsState()
    val dates = remember { currentDateFlow() }
    val today by dates.collectAsState(LocalDate.now())
    val list = rememberLazyListState()
    when (page) {
        PlanPage.Chat -> {
            val state = chat
            if (state == null) PlanPageContent(padding, scroll, list) {
                PlanButton("开始新对话", { onOpen(PlanPage.ChatSetup) }, primary = true)
            } else TargetPlanChatScreen(
                state, padding, scroll, viewModel,
                onNew = { onOpen(PlanPage.ChatSetup) },
                onTrainingDays = { onOpen(PlanPage.TrainingDates) },
                onPreview = { onOpen(PlanPage.Preview) },
            )
        }
        PlanPage.TrainingDates -> {
            val state = chat
            if (state == null) PlanPageContent(padding, scroll, list) {
                PlanButton("返回计划对话", onBack)
            } else TrainingDatesScreen(state, settings.colorPalette.toComposeColors(), padding, scroll, list, showRange) {
                viewModel.selectTrainingDays(it)
                onBack()
            }
        }
        else -> PlanPageContent(padding, scroll, list, message = message) {
            when (page) {
                PlanPage.ChatSetup -> PlanDataSetup(settings, today, busy, forChat = true,
                    onExternal = { onOpen(PlanPage.External) }, onManual = { onOpen(PlanPage.EditDay) }) { range, _ ->
                    viewModel.startChat(range, onChatReady)
                }
                PlanPage.External -> {
                    PlanCard {
                        Text("用自己的 AI 制定计划", style = MiuixTheme.textStyles.subtitle)
                        Text(
                            "先导出资料并上传给常用的 AI。讨论好安排后，把 AI 返回的计划粘贴回来，预览后应用。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    PlanActionGroup {
                        PlanAction("导出计划资料", MiuixIcons.Os4.File, { onOpen(PlanPage.ExportSetup) })
                        PlanAction("粘贴 AI 计划", MiuixIcons.Os4.Paste, { onOpen(PlanPage.Paste) })
                    }
                }
                PlanPage.ExportSetup -> PlanDataSetup(settings, today, busy, forChat = false) { range, include ->
                    viewModel.prepareExport(range, include) { onOpen(PlanPage.Export) }
                }
                PlanPage.Export -> {
                    val markdown = viewModel.exportedMarkdown
                    if (markdown == null) PlanButton("返回重新导出", onBack)
                    else PlanExportActions(markdown, busy, viewModel)
                }
                PlanPage.Paste -> {
                    var paste by rememberSaveable { mutableStateOf(viewModel.pastedPlan) }
                    var pasteError by rememberSaveable { mutableStateOf<String?>(null) }
                    PlanPasteField(paste, pasteError,
                        onChange = { paste = it; viewModel.pastedPlan = it; pasteError = null },
                        onPreview = {
                            runCatching { viewModel.parsePastedPlan(paste) }
                                .onSuccess { onOpen(PlanPage.Preview) }
                                .onFailure { pasteError = it.message }
                        })
                }
                PlanPage.Preview -> {
                    val draft = if (fromChat) chat?.draft else viewModel.importedDraft
                    if (draft == null) {
                        PlanButton("返回修改", onBack)
                    } else {
                        TargetPlanPreview(settings, draft, today, busy, onBack, showRange) { overwrite, enable ->
                            viewModel.apply(draft, overwrite, enable) { onApplied(draft.days.minOf { it.epochDay }) }
                        }
                    }
                }
                PlanPage.EditDay -> EditTargetPlanDay(
                    date = LocalDate.ofEpochDay(selected), today = today,
                    schedule = settings.targetPlan,
                    generalTargets = settings.generalTargetsForDate(selected),
                    busy = busy,
                    onRemove = { viewModel.removeDay(selected, onDayEdited) },
                    onSave = { viewModel.saveDay(it, onDayEdited) },
                )
                PlanPage.Chat, PlanPage.TrainingDates -> Unit
            }
        }
    }
}

@Composable
private fun TargetPlanOverview(
    settings: AppSettings,
    today: LocalDate,
    selected: Long,
    onSelect: (Long) -> Unit,
    busy: Boolean,
    viewModel: TargetPlanViewModel,
    openChat: () -> Unit,
    openExternal: () -> Unit,
    openEdit: () -> Unit,
) {
    val schedule = settings.targetPlan
    val saved = schedule.days[selected]
    val active = schedule.activeDay(selected)
    val now = today.toEpochDay()
    val activation = schedule.activationForDate(now)
    val next = remember(schedule.days, now) { schedule.days.keys.filter { it >= now }.minOrNull() }
    val latest = remember(schedule.days) { schedule.days.keys.maxOrNull() }
    val status = when {
        schedule.days.isEmpty() -> null
        activation == null -> "计划未启用"
        latest != null && latest < now -> "已到期 · ${LocalDate.ofEpochDay(latest).shortDate()}"
        activation.value == false -> "已暂停 · ${LocalDate.ofEpochDay(activation.key).shortDate()}起"
        schedule.activeDay(now) != null -> "已启用 · ${LocalDate.ofEpochDay(activation.key).shortDate()}起"
        else -> "已启用 · 下次 ${LocalDate.ofEpochDay(requireNotNull(next)).shortDate()}"
    }
    TargetCalendar(
        initial = LocalDate.ofEpochDay(selected), selected = selected,
        marks = remember(schedule.days, settings.colorPalette) {
            CalendarDayMarks(
                schedule.days.mapValues { "有安排 · ${it.value.day.label}" },
                kinds = schedule.days.mapNotNull { (epoch, saved) ->
                    saved.day.calendarDayKind()?.let { epoch to it }
                }.toMap(),
                palette = settings.colorPalette.toComposeColors(),
            )
        },
        onSelect = onSelect,
    )
    PlanCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val date = LocalDate.ofEpochDay(selected)
                Text(if (date == today) "今天 · ${date.shortDate()}" else date.shortDate(),
                    style = MiuixTheme.textStyles.subtitle)
                val label = saved?.day?.label?.let { it + if (saved.manuallyEdited) " · 手动" else "" }
                PlanNote(if (active == null) listOfNotNull("沿用一般目标", label).joinToString(" · ")
                    else requireNotNull(label))
            }
            PlanIconButton(
                if (saved == null) MiuixIcons.Os4.Add else MiuixIcons.Os4.Edit,
                if (saved == null) "为当天设置" else "编辑当天",
                openEdit, enabled = !busy,
            )
        }
        DailyTargetFields(settings.targetsForDate(selected))
    }
    if (status != null) PlanCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(status, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
            if (next != null) {
                val action = when (activation?.value) {
                    true -> "暂停计划"
                    false -> "继续计划"
                    null -> "启用计划"
                }
                TextButton(text = action, onClick = { viewModel.setEnabled(activation?.value != true) },
                    enabled = !busy)
            }
        }
    }
    PlanButton("AI 制定计划", openChat, primary = true, enabled = !busy)
    PlanActionGroup { PlanAction("使用外部 AI", MiuixIcons.Os4.File, openExternal, enabled = !busy) }
}

@Composable
private fun TargetPlanPreview(
    settings: AppSettings,
    draft: TargetPlanDraft,
    today: LocalDate,
    busy: Boolean,
    onCancel: () -> Unit,
    showRange: Boolean,
    onApply: (Map<Long, SavedTargetDay>, Boolean) -> Unit,
) {
    val schedule = settings.targetPlan
    val proposed = remember(draft) { draft.days.associateBy { it.epochDay } }
    val existing = schedule.days
    var selected by rememberSaveable { mutableStateOf(proposed.keys.min()) }
    var approvedOverwrites by remember { mutableStateOf(emptyMap<Long, SavedTargetDay>()) }
    val manualOverrides = approvedOverwrites.filter { (epoch, saved) -> epoch in proposed && existing[epoch] == saved }
    val manualDates = proposed.keys.filterTo(mutableSetOf()) { existing[it]?.manuallyEdited == true }
    val enable = schedule.activation.isEmpty()
    val paused = schedule.activationForDate(today.toEpochDay())?.value == false
    val newCount = proposed.keys.count { it !in existing }
    val retained = proposed.keys.count { existing[it]?.manuallyEdited == true && it !in manualOverrides }
    val overwriteCount = proposed.size - newCount - retained
    fun changeLabel(epoch: Long): String = when {
        existing[epoch] == null -> "新增"
        existing[epoch]?.manuallyEdited != true -> "覆盖"
        epoch in manualOverrides -> "覆盖手动安排"
        else -> "保留手动安排"
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (showRange) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(draft.range.start.shortRange(draft.range.end), style = MiuixTheme.textStyles.subtitle,
            modifier = Modifier.weight(1f))
        if (!showRange || overwriteCount > 0 || retained > 0) {
            PlanNote(listOfNotNull(
                "新增 $newCount".takeIf { newCount > 0 },
                "覆盖 $overwriteCount".takeIf { overwriteCount > 0 },
                "保留手动 $retained".takeIf { retained > 0 },
            ).joinToString(" · "))
        }
    }
    TargetCalendar(LocalDate.ofEpochDay(proposed.keys.min()), selected, CalendarDayMarks(
        marks = proposed.mapValues { (epoch, day) ->
            val preserved = existing[epoch]?.takeIf { it.manuallyEdited && epoch !in manualOverrides }
            "${changeLabel(epoch)} · ${preserved?.day?.label ?: day.label}"
        },
        selectableDates = draft.range.days,
        outlinedDates = manualDates,
        kinds = proposed.mapNotNull { (epoch, day) ->
            val preserved = existing[epoch]?.takeIf { it.manuallyEdited && epoch !in manualOverrides }
            (preserved?.day ?: day).calendarDayKind()?.let { epoch to it }
        }.toMap(),
        palette = settings.colorPalette.toComposeColors(),
    ), showRange = showRange) { selected = it }
    val proposedDay = proposed[selected]
    val previous = existing[selected]
    val conflict = proposedDay != null && previous?.manuallyEdited == true
    val keepManual = conflict && selected !in manualOverrides
    val shown = if (keepManual) previous.day else proposedDay
    PlanCard {
        Text(LocalDate.ofEpochDay(selected).shortDate(), style = MiuixTheme.textStyles.subtitle)
        PlanNote(when {
            proposedDay == null -> "保留原有安排"
            showRange && previous == null -> proposedDay.label
            else -> "${shown?.label} · ${changeLabel(selected)}"
        })
        DailyTargetFields(shown?.targets ?: settings.targetsForDate(selected))
        if (conflict) {
            val alternative = if (keepManual) proposedDay else previous.day
            if (shown?.targets != alternative.targets) {
                PlanNote(if (keepManual) "草案" else "手动安排")
                DailyTargetFields(alternative.targets)
            }
            SwitchPreference(title = "保留手动安排", checked = keepManual, enabled = !busy,
                insideMargin = PaddingValues(vertical = 6.dp),
                onCheckedChange = { keep ->
                    approvedOverwrites = if (keep) approvedOverwrites - selected else approvedOverwrites + (selected to previous)
                })
        }
        shown?.targets?.warnings()?.forEach { PlanNote(it) }
    }
    val keptManual = manualDates - manualOverrides.keys
    val warningCount = proposed.values.count { it.epochDay !in keptManual && it.targets.warnings().isNotEmpty() }
    if (warningCount > 0 && (warningCount > 1 || shown?.targets?.warnings().isNullOrEmpty())) {
        PlanNote("$warningCount 天的热量与营养素折算相差超过 10%")
    }
    val pastChanges = proposed.keys.filter { it < today.toEpochDay() && it !in keptManual }
    if (enable && pastChanges.isNotEmpty()) {
        PlanNote("计划从今天启用")
    } else if (pastChanges.any { schedule.activationForDate(it)?.value == true }) {
        PlanNote("修改过去的生效目标会更新历史统计")
    }
    PlanButton(when {
        busy -> "正在应用…"
        enable -> "应用并启用计划"
        paused -> "保存安排并保持暂停"
        else -> "应用计划"
    }, { onApply(manualOverrides, enable) }, enabled = !busy, primary = true)
    PlanTextButton("返回修改", onCancel, enabled = !busy)
}

@Composable
internal fun PlanButton(
    title: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled,
        colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
        Text(title)
    }
}

@Composable
internal fun PlanCard(content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
internal fun PlanNote(text: String, error: Boolean = false) {
    Text(text, style = MiuixTheme.textStyles.footnote1,
        color = if (error) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

internal fun Float.display(): String = toString().removeSuffix(".0")

internal fun LocalDate.shortDate(includeYear: Boolean = false): String =
    (if (includeYear) "${year}年" else "") + "${monthValue}月${dayOfMonth}日"

internal fun LocalDate.shortRange(end: LocalDate): String = when {
    this == end -> shortDate()
    year != end.year -> "${shortDate(true)} – ${end.shortDate(true)}"
    month == end.month -> "${monthValue}月${dayOfMonth}–${end.dayOfMonth}日"
    else -> "${shortDate()} – ${end.shortDate()}"
}
