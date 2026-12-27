package com.click.lightmemo.ui.screens

import com.click.lightmemo.ui.components.AppSymbols
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.click.lightmemo.R
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.data.DailyTargets
import com.click.lightmemo.data.ExternalPlanOpening
import com.click.lightmemo.data.PlanIntakeDays
import com.click.lightmemo.data.PlannedTargetDay
import com.click.lightmemo.data.TargetPlanRange
import com.click.lightmemo.data.TargetPlanSchedule
import com.click.lightmemo.ui.basic.ContentPressIndication
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.basic.fadeOnPress
import com.click.lightmemo.ui.components.AiConfigurationBanner
import com.click.lightmemo.ui.components.AnimatedOverlayDialog
import com.click.lightmemo.viewmodel.TargetPlanViewModel
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PlanPageContent(
    padding: PaddingValues,
    scroll: SharedScrollBehavior,
    list: LazyListState,
    message: String? = null,
    content: @Composable () -> Unit,
) {
    AiSettingsList(padding, scroll, list) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                if (message != null) PlanNote(message)
            }
        }
    }
}

@Composable
internal fun PlanDataSetup(
    settings: AppSettings,
    today: LocalDate,
    busy: Boolean,
    forChat: Boolean,
    onExternal: () -> Unit = {},
    onManual: () -> Unit = {},
    onContinue: (TargetPlanRange, Boolean) -> Unit,
) {
    var start by rememberSaveable { mutableStateOf(today.plusDays(1).toEpochDay()) }
    var end by rememberSaveable { mutableStateOf(start + 13) }
    var selecting by rememberSaveable { mutableStateOf("") }
    var includeProfile by rememberSaveable { mutableStateOf(false) }
    if (forChat && !settings.isRecognitionConfigured) {
        AiConfigurationBanner()
        PlanActionGroup {
            PlanAction("使用外部 AI", AppSymbols.File, onExternal)
            ArrowPreference(title = "手动设置目标", onClick = onManual)
        }
        return
    }
    val from = LocalDate.ofEpochDay(start)
    val through = LocalDate.ofEpochDay(end)
    val intakeStart = today.minusDays(PlanIntakeDays - 1L)
    PlanActionGroup {
        ArrowPreference(title = "开始日期", endActions = { PlanNote(from.shortDate(true)) },
            onClick = { selecting = if (selecting == "start") "" else "start" }, enabled = !busy)
        ArrowPreference(title = "结束日期", endActions = { PlanNote(through.shortDate(true)) },
            onClick = { selecting = if (selecting == "end") "" else "end" }, enabled = !busy)
    }
    if (selecting.isNotEmpty()) key(selecting) {
        val current = if (selecting == "start") start else end
        TargetCalendar(LocalDate.ofEpochDay(current), current, CalendarDayMarks(emptyMap())) { date ->
            if (selecting == "start") {
                start = date
                end = maxOf(end, start)
            } else {
                end = date
                start = minOf(start, end)
            }
            selecting = ""
        }
    }
    val nextTwoWeeksStart = today.plusDays(1).toEpochDay()
    if (start != nextTwoWeeksStart || end != nextTwoWeeksStart + 13) {
        PlanTextButton("接下来两周", {
            start = today.plusDays(1).toEpochDay()
            end = start + 13
            selecting = ""
        }, enabled = !busy)
    }
    if (!forChat) PlanActionGroup {
        BasicComponent(
            title = "导出资料",
            summary = "${intakeStart.shortRange(today)}摄入与记录覆盖、一般目标、期间安排",
        )
        if (settings.hasPersonalProfile) {
            SwitchPreference(
                title = "包含个人资料",
                summary = "年龄、性别、身高、体重、活动强度和健身目标",
                checked = includeProfile,
                onCheckedChange = { includeProfile = it },
                enabled = !busy,
            )
        }
    }
    PlanButton(
        if (busy) "正在整理资料…" else if (forChat) "进入计划对话" else "生成 Markdown 资料",
        { onContinue(TargetPlanRange(from, through), includeProfile && settings.hasPersonalProfile) },
        primary = true, enabled = !busy,
    )
}

@Composable
internal fun TargetCalendar(
    initial: LocalDate,
    selected: Long?,
    marks: CalendarDayMarks,
    showRange: Boolean = false,
    onSelect: (Long) -> Unit,
) {
    var anchorDay by rememberSaveable { mutableStateOf(initial.toEpochDay()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val anchor = LocalDate.ofEpochDay(anchorDay)
    val weekStart = anchor.minusDays(anchor.dayOfWeek.value - 1L)
    val start = if (expanded) YearMonth.from(anchor).atDay(1) else weekStart
    val end = if (expanded) YearMonth.from(anchor).atEndOfMonth() else weekStart.plusDays(6)
    val bounds = marks.selectableDates ?: (LocalDate.of(1, 1, 1).toEpochDay()..LocalDate.of(9999, 12, 31).toEpochDay())
    val canMovePrevious = start.toEpochDay() > bounds.first
    val canMoveNext = end.toEpochDay() < bounds.last
    fun move(direction: Int) {
        val moved = if (expanded) anchor.plusMonths(direction.toLong()) else anchor.plusWeeks(direction.toLong())
        anchorDay = moved.toEpochDay().coerceIn(bounds)
    }
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(top = 6.dp, bottom = 8.dp)) {
        if (marks.selectableDates != null) {
            Text(
                LocalDate.ofEpochDay(bounds.first).shortRange(LocalDate.ofEpochDay(bounds.last)),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MiuixTheme.textStyles.subtitle,
            )
        }
        @Composable
        fun Weekdays() {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { day ->
                    Text(day, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        if (showRange && bounds.last - bounds.first in 0L..30L) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Weekdays()
                PlanRangeRows(bounds, selected, marks, onSelect)
            }
        } else DateCalendar(
            days = emptyList(), target = 1f, selectedEpochDay = selected,
            expanded = expanded, anchor = anchor, onMove = ::move,
            onSelect = onSelect, canMovePrevious = canMovePrevious, canMoveNext = canMoveNext,
            title = {}, dayMarks = marks.copy(selectableDates = bounds),
            header = { slide, expansion ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (expanded) "${anchor.year}年${anchor.monthValue}月" else start.shortRange(end),
                        modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.subtitle,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    PlanIconButton(AppSymbols.ChevronBackward, if (expanded) "上月" else "上周",
                        { slide(-1) }, enabled = canMovePrevious)
                    PlanIconButton(AppSymbols.ChevronForward, if (expanded) "下月" else "下周",
                        { slide(1) }, enabled = canMoveNext)
                    PlanIconButton(
                        AppSymbols.ChevronForward,
                        if (expanded) "周视图" else "月视图",
                        onClick = {
                            if (selected != null && selected in start.toEpochDay()..end.toEpochDay()) anchorDay = selected
                            expanded = !expanded
                        },
                        iconModifier = Modifier.graphicsLayer { rotationZ = 90f - 180f * expansion.value },
                    )
                }
                Weekdays()
            },
        )
        if (!marks.selectMarkedDates && marks.kinds.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val kinds = marks.kinds.values.toSet()
                PlanCalendarDayKind.entries.filter { it in kinds }.forEach { kind ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val color = kind.color(marks.palette)
                        Canvas(Modifier.size(6.dp)) { drawCircle(color) }
                        PlanNote(kind.label)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlanPasteField(text: String, error: String?, onChange: (String) -> Unit, onPreview: () -> Unit) {
    TextField(value = text, onValueChange = onChange, label = "JSON 或 Markdown 代码块",
        useLabelAsPlaceholder = true, singleLine = false, minLines = 6, maxLines = 12,
        modifier = Modifier.fillMaxWidth())
    error?.let { PlanNote(it, error = true) }
    PlanButton("预览计划", onPreview, primary = true, enabled = text.isNotBlank())
}

@Composable
internal fun PlanExportActions(text: String, busy: Boolean, viewModel: TargetPlanViewModel) {
    val context = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) viewModel.saveExport(uri, text)
    }
    fun copy(label: String, value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
    }
    PlanActionGroup {
        PlanAction("保存 Markdown 文件", AppSymbols.Save, { save.launch("饮食计划资料.md") }, enabled = !busy)
        PlanAction("分享 Markdown 文件", AppSymbols.Share, {
            viewModel.shareExport(text) { uri ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/markdown"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(context.contentResolver, "饮食计划资料", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "分享饮食计划资料"))
            }
        }, enabled = !busy)
        PlanAction("复制资料文本", AppSymbols.Copy, { copy("饮食计划资料", text) }, enabled = !busy)
    }
    PlanCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("开场白", style = MiuixTheme.textStyles.subtitle, modifier = Modifier.weight(1f))
            IconButton(
                onClick = { copy("饮食计划开场白", ExternalPlanOpening) },
                minWidth = 44.dp,
                minHeight = 44.dp,
                cornerRadius = 22.dp,
                modifier = Modifier.semantics { contentDescription = "复制开场白" },
            ) {
                Icon(AppSymbols.Copy, contentDescription = null, modifier = Modifier.size(20.dp),
                    tint = MiuixTheme.colorScheme.onSurface)
            }
        }
        PlanNote(ExternalPlanOpening)
    }
}

private enum class TargetDayDialog { Reuse, Remove }
private const val GeneralTargetsOption = "general"

@Composable
internal fun EditTargetPlanDay(
    date: LocalDate,
    today: LocalDate,
    schedule: TargetPlanSchedule,
    generalTargets: DailyTargets,
    busy: Boolean,
    onRemove: () -> Unit,
    onSave: (PlannedTargetDay) -> Unit,
) {
    val epochDay = date.toEpochDay()
    val saved = schedule.days[epochDay]
    val active = schedule.activationForDate(epochDay)?.value == true
    val targets = saved?.day?.targets ?: generalTargets
    val focusManager = LocalFocusManager.current
    var label by rememberSaveable(date) { mutableStateOf(saved?.day?.label ?: "手动安排") }
    var calories by rememberSaveable(date) { mutableStateOf(targets.calories) }
    var protein by rememberSaveable(date) { mutableStateOf(targets.proteinG) }
    var fat by rememberSaveable(date) { mutableStateOf(targets.fatG) }
    var carbs by rememberSaveable(date) { mutableStateOf(targets.carbsG) }
    var dialog by rememberSaveable(date) { mutableStateOf<TargetDayDialog?>(null) }
    var reuseSelection by rememberSaveable(date) { mutableStateOf<String?>(null) }
    val draft = DailyTargets(calories, protein, fat, carbs)
    val reuseOptions = remember(epochDay, schedule.days) {
        schedule.days.entries.asSequence()
            .filter { it.key != epochDay }
            .sortedBy { abs(it.key - epochDay) }
            .map { it.value.day }
            .distinctBy { it.label to it.targets }
            .toList()
    }
    fun updateTargets(targets: DailyTargets) {
        calories = targets.calories
        protein = targets.proteinG
        fat = targets.fatG
        carbs = targets.carbsG
    }
    PlanCard {
        Text(date.shortDate(true), style = MiuixTheme.textStyles.subtitle)
        DailyTargetFields(draft, enabled = !busy, allowDecimals = true, onChange = ::updateTargets)
    }
    TextField(value = label, onValueChange = { label = it }, label = "标签",
        singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
    val reuseTitle = stringResource(R.string.target_plan_reuse)
    PlanTextButton(reuseTitle, {
        focusManager.clearFocus()
        reuseSelection = reuseOptions.firstOrNull { it.label == label && it.targets == draft }?.date
            ?: GeneralTargetsOption.takeIf { draft == generalTargets }
        dialog = TargetDayDialog.Reuse
    }, enabled = !busy)
    if (date < today) PlanNote(if (active) "保存会更新该日统计" else "该日统计沿用一般目标")
    val errors = draft.errors()
    errors.forEach { PlanNote(it, error = true) }
    draft.warnings().forEach { PlanNote(it) }
    PlanButton("保存当天", {
        onSave(PlannedTargetDay(date.toString(), label.trim(), draft.calories, draft.proteinG, draft.fatG, draft.carbsG))
    }, enabled = !busy && label.isNotBlank() && errors.isEmpty(), primary = true)
    if (saved != null) {
        PlanTextButton("移除当天安排", { dialog = TargetDayDialog.Remove }, enabled = !busy)
        AnimatedOverlayDialog(
            show = dialog == TargetDayDialog.Remove, title = "移除当天安排？",
            summary = if (date < today && active) "该日统计将改用一般目标。" else null,
            onDismissRequest = { if (!busy) dialog = null },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanButton("取消", { dialog = null }, enabled = !busy, modifier = Modifier.weight(1f))
                PlanButton("移除", onRemove, enabled = !busy, primary = true, modifier = Modifier.weight(1f))
            }
        }
    }
    AnimatedOverlayDialog(
        show = dialog == TargetDayDialog.Reuse,
        title = reuseTitle,
        onDismissRequest = { dialog = null },
    ) {
        val useGeneral = reuseSelection == GeneralTargetsOption
        val selectedDay = reuseOptions.firstOrNull { it.date == reuseSelection }
        LazyColumn(
            Modifier.fillMaxWidth()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.45f).dp)
                .selectableGroup(),
        ) {
            item(key = GeneralTargetsOption) {
                TargetReuseOption(
                    title = stringResource(R.string.target_plan_reuse_general),
                    summary = generalTargets.reuseSummary(),
                    isSelected = useGeneral,
                    onClick = { reuseSelection = GeneralTargetsOption },
                )
            }
            items(reuseOptions, key = { it.date }) { day ->
                TargetReuseOption(
                    title = day.label,
                    summary = "${LocalDate.parse(day.date).shortDate(true)}\n${day.targets.reuseSummary()}",
                    isSelected = reuseSelection == day.date,
                    onClick = { reuseSelection = day.date },
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TextButton("取消", onClick = { dialog = null }, modifier = Modifier.weight(1f))
            val selectedTargets = if (useGeneral) generalTargets else selectedDay?.targets
            TextButton(
                text = "确定",
                onClick = {
                    selectedTargets?.let(::updateTargets)
                    selectedDay?.let { label = it.label }
                    dialog = null
                },
                enabled = selectedTargets != null,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun TargetReuseOption(title: String, summary: String, isSelected: Boolean, onClick: () -> Unit) {
    CompositionLocalProvider(LocalIndication provides ContentPressIndication) {
        RadioButtonPreference(
            title = title,
            summary = summary,
            insideMargin = PaddingValues(vertical = 10.dp),
            selected = isSelected,
            modifier = Modifier.semantics { selected = isSelected },
            onClick = onClick,
        )
    }
}

@Composable
private fun DailyTargets.reuseSummary(): String = stringResource(
    R.string.target_plan_reuse_summary,
    calories.display(), proteinG.display(), fatG.display(), carbsG.display(),
)

@Composable
internal fun PlanTextButton(title: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(text = title, onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth())
}

@Composable
internal fun PlanIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    iconModifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp).then(iconModifier).fadeOnPress(interactionSource),
            tint = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
        )
    }
}

@Composable
internal fun PlanActionGroup(content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) { content() }
}

@Composable
internal fun PlanAction(title: String, icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true) {
    ArrowPreference(title = title, enabled = enabled, onClick = onClick, startAction = {
        Icon(icon, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
    })
}
