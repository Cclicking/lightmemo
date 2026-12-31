package com.click.lightmemo.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.scrollBy
import com.click.lightmemo.ui.components.AppSymbols
import com.click.lightmemo.ui.components.NavigationGap
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassIconButton
import com.click.lightmemo.ui.components.LocalGlassControlsBackdrop
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.domain.FoodLog
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import com.click.lightmemo.ui.components.AiConfigurationBanner
import com.click.lightmemo.ui.secondary.CalorieTargetActivity
import com.click.lightmemo.viewmodel.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class PendingLogChange(val text: String, val before: List<FoodLog>, val after: List<FoodLog>, val undo: Boolean)

@Composable
internal fun AssistantScreen(
    thread: AssistantThread, food: AddFoodViewModel, plan: TargetPlanViewModel,
    settings: AppSettings, padding: PaddingValues,
    list: LazyListState, covered: Boolean, onDishes: () -> Unit, onDetail: (PlanPage) -> Unit, onFood: () -> Unit,

    stats: StatsViewModel,
    onStats: (Long, Boolean) -> Unit,
    scene: Modifier = Modifier,
    headerScroll: NestedScrollConnection? = null,
) {
    val current = plan.chat.collectAsState().value
    val busy by plan.busy.collectAsState()
    val message by plan.message.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var exampleRevision by remember { mutableIntStateOf(0) }
    val permission = rememberNotificationPermissionAction()
    val sending = thread.sendingMeal || current?.sending == true
    val operation by stats.recommendationOperation.collectAsState()
    val recommendation by stats.recommendationSession.collectAsState()
    val preferences by stats.recommendationFeedback.collectAsState()
    var choice by remember(thread.id) { mutableStateOf<LogChoice?>(null) }
    var pending by remember(thread.id) { mutableStateOf<PendingLogChange?>(null) }
    val locked = thread.loading || busy || sending || operation.busy
    val configured = settings.isRecognitionConfigured
    val foodState by food.uiState.collectAsState()
    val presets = remember(foodState.presets) {
        (foodState.presets + com.click.lightmemo.data.DefaultPresetFoods).distinctBy { it.name }
    }
    val planning = thread.planning
    val count = thread.turns.size
    val welcome = count == 0 && !sending && thread.warning == null && (!planning || message == null)
    val scope = rememberCoroutineScope()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    // History opens at the first message. Only a new send or reaching the end enables follow.
    var follow by remember(list) { mutableStateOf(welcome || (sending && !list.canScrollForward)) }
    val initialCount = remember(thread.id) { count }
    var enteredCount by remember(thread.id) { mutableIntStateOf(count) }
    val messageCount = count + if (sending || thread.querying) 1 else 0
    val tail = messageCount + 1
    val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    // Follow the IME until the navigation bar takes over, including each gap before comparing.
    val bottom = maxOf(padding.calculateBottomPadding() + NavigationGap, ime + 16.dp)
    val density = LocalDensity.current
    var composerHeight by remember { mutableStateOf(0.dp) }
    var noticeHeight by remember { mutableStateOf(0.dp) }
    val top = padding.calculateTopPadding()
    val footer = bottom + composerHeight
    val returnBackdrop = LocalGlassControlsBackdrop.current

    fun dismissInput() {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    fun focusInput() {
        focus.requestFocus()
        keyboard?.show()
    }
    fun reviewMeal() {
        dismissInput()
        val open = { if (thread.openReview(food)) onFood() }
        if (thread.draft == null) permission { open() } else open()
    }
    fun recordDish(index: Int) {
        dismissInput()
        if (thread.openDish(index, food)) {
            thread.input = ""
            onFood()
        }
    }

    fun manage(text: String, command: LogCommand) {
        dismissInput()
        thread.loading = true
        scope.launch {
            try {
                val undo = command.action == LogAction.UNDO
                if (undo) {
                    val change = food.assistantUndo
                    if (change == null) thread.localReply(text, "暂无可撤销的助手操作。")
                    else pending = PendingLogChange(text, change.first, change.second, true)
                    return@launch
                }
                if (command.action == LogAction.CLARIFY) {
                    thread.localReply(text, "请指定日期、餐次或食物，比如“昨天午餐米饭改成150克”。")
                    return@launch
                }
                val logs = thread.findLogs(command)
                val copy = command.action == LogAction.COPY
                when {
                    copy && logs.isEmpty() -> {
                        val date = LocalDate.ofEpochDay(command.day)
                        thread.localReply(text, "没查到${date.monthValue}月${date.dayOfMonth}日的${command.meal?.label}记录。可以回复其他日期，例如“昨天”。")
                    }
                    logs.isEmpty() -> thread.localReply(text, "没有找到这条饮食记录，请核对日期、餐次和食物名称。")
                    logs.size > 1 && !copy && (command.name.isNotEmpty() || command.grams != null) -> {
                        val matches = LogChoice(command, logs)
                        choice = matches
                        thread.localReply(text, matches.prompt)
                    }
                    command.action == LogAction.DELETE -> pending = PendingLogChange(text, logs, emptyList(), false)
                    else -> {
                        val meal = command.target ?: logs.first().mealType
                        val key = (if (copy) "copy:" else "edit:") + thread.id + ":" + java.util.UUID.randomUUID()
                        if (food.openAssistantReview(key, text, meal, logsReview(logs, meal, command.grams),
                                if (copy) emptyList() else logs)) {
                            thread.localReply(text, if (copy) "请确认今天要记录的食物。" else "请核对修改，保存后将更新原记录。")
                            onFood()
                        } else thread.warning = "请先完成当前食物录入。"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                thread.warning = "无法读取饮食记录，请重试。"
            } finally {
                thread.loading = false
            }
        }
    }

    fun send(text: String, option: Boolean = false, skip: String? = null) {
        if (text.isBlank() || locked) return
        follow = true
        val command = text.trim()
        if (!option) {
            if (thread.handlesSimulation(command)) {
                thread.send(command, settings, plan, stats = stats)
                dismissInput()
                return
            }
            if (thread.mealError != null && command in listOf("确认记录", "生成记录", "详细录入")) {
                thread.input = ""
                dismissInput()
                thread.warning = "本餐还没识别成功，请先重试回复。"
                return
            }
            val dish = thread.turns.lastOrNull()?.card?.preset
            val selection = choice?.takeIf { it.prompt == thread.turns.lastOrNull()?.reply }
            choice = null
            if (selection != null && command in listOf("算了", "取消", "不用了")) {
                thread.localReply(command, "已取消，饮食记录未变更。")
                return
            }
            val today = LocalDate.now()
            val previousRequest = if (thread.turns.lastOrNull()?.reply != null)
                thread.turns.getOrNull(thread.turns.size - 2)?.request else null
            val action = selection?.resolve(command)
                ?: retryMealCopy(command, previousRequest, today)
                ?: logCommand(command, today, thread.turns.lastOrNull()?.card?.query)
            when {
                dish != null && Regex("^(就这个|就它|记录这个|帮我记上|记上|确认记录|记录)([，,]?(帮我)?(记上|记录|记一下))?[。！!]?$").matches(command) -> {
                    recordDish(thread.turns.lastIndex)
                    return
                }
                action != null && (action.selectedId != null || !thread.ready || action.action != LogAction.EDIT ||
                    Regex("记录|刚才|昨天|前天|今天").containsMatchIn(command)) -> { manage(command, action); return }
                thread.draftCommand(command, presets) -> { dismissInput(); return }
                !planning && thread.ready && command == "补充食物" -> {
                    thread.input = ""
                    thread.supplement()
                    focusInput()
                    return
                }
                !planning && thread.ready && thread.replacement == null &&
                    command in listOf("详细录入", "确认记录", "生成记录") -> {
                    thread.input = ""
                    reviewMeal()
                    return
                }
                planning && command == "选择训练日" -> {
                    thread.input = ""
                    dismissInput()
                    onDetail(PlanPage.TrainingDates)
                    return
                }
                command == "我的计划" -> {
                    thread.input = ""
                    dismissInput()
                    CalorieTargetActivity.browse(context)
                    return
                }
                dish != null && command == "换一个" -> {
                    thread.send(command, settings, plan, false, stats, dish.name)
                    dismissInput()
                    return
                }
            }
        }
        thread.send(text, settings, plan, option, stats, skip)
        if (thread.pendingDates != null && !plan.busy.value) focusInput() else dismissInput()
    }

    val change = pending
    AssistantConfirm(change != null, if (change?.undo == true) "撤销上次操作？" else "删除饮食记录？",
        if (change?.undo == true) "撤销" else "删除", { pending = null }) {
        if (change != null && !thread.loading) {
            pending = null
            thread.loading = true
            scope.launch {
                try {
                    val undoKey = food.undoReviewKey
                    food.applyAssistantChange(change.before, change.after, change.undo)
                    if (change.undo) thread.undoDish(undoKey)
                    thread.localReply(change.text, if (change.undo) "已撤销上次操作。" else "已删除，可说“撤销上次操作”。")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    thread.warning = "操作失败，请重新查询后再试。"
                } finally {
                    thread.loading = false
                }
            }
        }
    }
    LaunchedEffect(operation.message) {
        operation.message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            stats.clearRecommendationMessage()
        }
    }

    LaunchedEffect(list, dragged, list.canScrollForward, list.canScrollBackward) {
        if (dragged) follow = false
        else if (list.canScrollBackward && !list.canScrollForward) follow = true
    }
    // Follow layout changes, not tokens. A drag cancels follow until the reader returns.
    LaunchedEffect(thread.id, tail, follow, dragged, covered, welcome) {
        if (!follow || dragged || covered || welcome) return@LaunchedEffect
        snapshotFlow {
            val layout = list.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()
            Triple(layout.totalItemsCount, layout.viewportEndOffset - layout.afterContentPadding,
                last?.let { it.index to (it.offset + it.size) })
        }.collectLatest { (total, end, visible) ->
            if (total != tail + 1 || visible == null || !list.canScrollForward) return@collectLatest
            if (visible.first < tail) list.scrollToItem(tail)
            else if (visible.second > end) list.scrollBy((visible.second - end).toFloat())
        }
    }

    Box(Modifier.fillMaxSize()) {
        val scrolling = if (headerScroll != null) Modifier.nestedScroll(headerScroll) else Modifier
        Box(Modifier.fillMaxSize().then(scene).then(scrolling)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list, contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = top + noticeHeight + 10.dp, bottom = footer + 10.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // The temporary reply and its validated turn share the same slot and key.
                items(messageCount, key = { "${thread.id}:$it" }) { index ->
                    val turn = thread.turns.getOrNull(index)
                    // Pending slots already crossfade into the first line. Don't slide it a second time.
                    val animate = remember { index >= enteredCount && turn != null }
                    SideEffect { if (index >= enteredCount) enteredCount = index + 1 }
                    val active = !planning && thread.mealError == null && turn?.food != null
                    val card = turn?.card
                    val stream = if (planning && !thread.querying) plan.preview else thread.preview
                    ThinkingTransition(turn == null, stream, covered) {
                        if (card != null) {
                            val name = card.preset?.name
                            val saved = card.recorded || (name != null && name == recommendation.savedDishName)
                            val liked = name != null && preferences.any {
                                it.foodName == com.click.lightmemo.domain.normalizeFoodName(name) && it.likedCount > 0
                            }
                            AssistantQueryCard(card, !locked, liked, saved,
                                onSwap = {
                                    follow = true
                                    dismissInput()
                                    thread.swapRecommendation(card, saved, settings, stats)
                                },
                                browse = { dismissInput(); CalorieTargetActivity.browse(context) },
                                onLike = { name?.let(stats::likeRecommendation) },
                                onRecord = { recordDish(index) },
                                onDetail = {
                                    dismissInput()
                                    if (name != null) {
                                        if (recommendation.dishName != name) stats.saveRecommendationResult(name)
                                        onDishes()
                                    } else {
                                        onStats(card.query.start, card.query.end - card.query.start > 6)
                                    }
                                },
                            )
                        } else AssistantMessage(
                            turn, previousPrompt = thread.turns.getOrNull(index - 1)?.prompt,
                            answered = index < count - 1,
                            preview = stream,
                            animate = animate && turn?.user != true, covered = covered,
                            optionsEnabled = active && index == count - 1 && !locked &&
                                configured && thread.input.isBlank(),
                            onOption = { send("${turn?.prompt}：$it", option = true) },
                            onCustomInput = ::focusInput,
                        )
                    }
                }
                item(key = "actions-${thread.id}") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (planning && thread.pendingDates != null) {
                            Text(
                                "回复后，AI 将收到摄入摘要、目标和已有个人资料。",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        } else if (planning && current != null) {
                            current.error?.let {
                                ChatBubble(it, fromUser = false, spacedMessageText = true)
                                PlanTextButton("重试回复", { follow = true; plan.retry() })
                            }
                            if (!locked) ReplyEntrance(count > initialCount) {
                                val draft = current.messages.lastOrNull()?.draft
                                val training = { dismissInput(); onDetail(PlanPage.TrainingDates) }
                                if (draft != null) {
                                    AssistantPlanCard(draft, onPreview = {
                                        dismissInput()
                                        onDetail(PlanPage.Preview)
                                    })
                                } else if (current.messages.lastOrNull()?.question?.selectTrainingDays == true) {
                                    AssistantTrainingButton(training)
                                }
                            }
                        } else if (!planning && !sending) {
                            thread.mealError?.let {
                                ChatBubble(it, fromUser = false, spacedMessageText = true)
                                PlanTextButton("重试回复", { follow = true; thread.retryMeal(settings) }, enabled = configured && !locked)
                            }
                            if (thread.summary.isNotBlank() && thread.ready) ReplyEntrance(count > initialCount) {
                                val draft = thread.draft
                                val swap = thread.replacement
                                val actionable = !locked && thread.input.isBlank()
                                if (draft != null && swap != null) {
                                    ReplacementCard(draft.items[swap.first], swap.second, actionable, thread::applyReplacement)
                                } else if (draft != null) DraftCard(draft, actionable, ::reviewMeal)
                                else AssistantMealCard(
                                    thread.summary,
                                    enabled = configured && !locked,
                                    canRecord = thread.input.isBlank(),
                                    onRecord = ::reviewMeal,
                                )
                            }
                        }
                        thread.warning?.let { ChatBubble(it, fromUser = false, spacedMessageText = true) }
                        if (planning) message?.let { ChatBubble(it, fromUser = false, spacedMessageText = true) }
                    }
                }
                item(key = "tail") { Spacer(Modifier.height(1.dp)) }
            }
            androidx.compose.animation.AnimatedVisibility(
                modifier = Modifier.padding(top = top + noticeHeight, bottom = footer),
                visible = welcome, enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 14 },
            ) {
                AssistantWelcome(enabled = !locked, examples = thread.welcomeExamples(configured)) {
                    thread.input = it
                    exampleRevision++
                    focusInput()
                }
            }
        }
        if (!follow && list.canScrollForward && !welcome) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = footer + 8.dp)) {
                GlassIconButton(
                    inheritTopBarMaterial = false, backdrop = returnBackdrop,
                    onClick = { scope.launch { list.animateScrollToItem(tail); follow = true } },
                ) { Icon(AppSymbols.ArrowDown, "回到底部", Modifier.size(22.dp)) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = top).onSizeChanged {
            noticeHeight = with(density) { it.height.toDp() }
        }) {
            if (!configured) AiConfigurationBanner(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            if (thread.loading && !thread.querying) PlanNote("正在读取…")
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom).onSizeChanged {
            composerHeight = with(density) { it.height.toDp() }
        }) {
            AssistantComposer(
                thread, !locked, focus, imeVisible = ime > 0.dp, exampleRevision = exampleRevision,
                configured = configured, onDishes = { send("吃什么") }, onStats = { send("统计") },
                onBrowse = { dismissInput(); CalorieTargetActivity.browse(context) },
                onPlan = {
                    follow = true
                    thread.send("制定计划", settings, plan)
                    focusInput()
                },
                onSend = { send(thread.input) },
                onStop = when {
                    current?.sending == true -> plan::cancelReply
                    thread.sendingMeal -> thread::stopMeal
                    else -> null
                },
            )
        }
    }
}
