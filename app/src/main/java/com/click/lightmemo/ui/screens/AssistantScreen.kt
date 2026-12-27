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
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassIconButton
import com.click.lightmemo.ui.components.LocalGlassControlsBackdrop
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.ui.components.AiConfigurationBanner
import com.click.lightmemo.ui.secondary.CalorieTargetActivity
import com.click.lightmemo.viewmodel.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AssistantScreen(
    thread: AssistantThread, food: AddFoodViewModel, plan: TargetPlanViewModel,
    settings: AppSettings, padding: PaddingValues,
    list: LazyListState, covered: Boolean, onDishes: () -> Unit, onDetail: (PlanPage) -> Unit, onFood: () -> Unit,
    inputBackdrop: com.kyant.backdrop.Backdrop,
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
    val permission = rememberNotificationPermissionAction()
    val sending = thread.sendingMeal || current?.sending == true
    val locked = thread.loading || busy || sending
    val configured = settings.isRecognitionConfigured
    val planning = thread.planning
    val count = thread.turns.size
    val welcome = count == 0 && !sending
    val scope = rememberCoroutineScope()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    // History opens at the first message. Only a new send or reaching the end enables follow.
    var follow by remember(list) { mutableStateOf(welcome || (sending && !list.canScrollForward)) }
    val initialCount = remember(thread.id) { count }
    var enteredCount by remember(thread.id) { mutableIntStateOf(count) }
    val messageCount = count + if (sending) 1 else 0
    val tail = messageCount + 1
    val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val bottom = maxOf(padding.calculateBottomPadding(), ime)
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
    fun send(text: String, option: Boolean = false) {
        if (text.isBlank() || locked || !configured) return
        follow = true
        thread.send(text, settings, plan, option)
        if (thread.pendingDates != null && !plan.busy.value) focusInput() else dismissInput()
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
                    val animate = remember { index >= enteredCount }
                    SideEffect { if (index >= enteredCount) enteredCount = index + 1 }
                    val active = !planning && thread.mealError == null && turn?.food != null
                    AssistantMessage(
                        turn, previousPrompt = thread.turns.getOrNull(index - 1)?.prompt,
                        answered = index < count - 1,
                        preview = if (planning) plan.preview else thread.preview,
                        animate = animate, covered = covered,
                        optionsEnabled = active && index == count - 1 && !locked &&
                            configured && thread.input.isBlank(),
                        onOption = { send("${turn?.prompt}：$it", option = true) },
                        onCustomInput = ::focusInput,
                    )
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
                                PlanNote(it, error = true)
                                PlanTextButton("重试回复", { follow = true; plan.retry() })
                            }
                            if (!locked) ReplyEntrance(count > initialCount) {
                                val draft = current.messages.lastOrNull()?.draft
                                val training = { dismissInput(); onDetail(PlanPage.TrainingDates) }
                                if (draft != null) {
                                    AssistantPlanCard(draft, training, onPreview = {
                                        dismissInput()
                                        onDetail(PlanPage.Preview)
                                    })
                                } else if (current.messages.lastOrNull()?.question?.selectTrainingDays == true) {
                                    AssistantTrainingButton(training)
                                }
                            }
                        } else if (!planning && !sending) {
                            thread.mealError?.let {
                                PlanNote(it, error = true)
                                PlanTextButton("重试回复", { follow = true; thread.retryMeal(settings) }, enabled = configured && !locked)
                            }
                            if (thread.summary.isNotBlank() && thread.ready) ReplyEntrance(count > initialCount) {
                                AssistantMealCard(
                                    thread.summary,
                                    enabled = configured && !locked,
                                    canRecord = thread.input.isBlank(),
                                    onSupplement = { thread.supplement(); focusInput() },
                                    onRecord = { permission { thread.record(food); onFood() } },
                                )
                            }
                        }
                        if (planning) message?.let { PlanNote(it, error = true) }
                    }
                }
                item(key = "tail") { Spacer(Modifier.height(1.dp)) }
            }
            androidx.compose.animation.AnimatedVisibility(
                modifier = Modifier.padding(top = top + noticeHeight, bottom = footer),
                visible = welcome, enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 14 },
            ) {
                AssistantWelcome(configured && !locked) {
                    thread.input = it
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
            thread.warning?.let { PlanNote(it, error = true) }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom).onSizeChanged {
            composerHeight = with(density) { it.height.toDp() }
        }) {
            AssistantComposer(
                thread, configured && !locked, focus, inputBackdrop, imeVisible = ime > 0.dp,
                onDishes = { dismissInput(); onDishes() },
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
