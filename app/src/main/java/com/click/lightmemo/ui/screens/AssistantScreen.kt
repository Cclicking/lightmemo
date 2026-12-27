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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.ui.basic.SharedScrollBehavior
import com.click.lightmemo.ui.components.AiConfigurationBanner
import com.click.lightmemo.ui.secondary.CalorieTargetActivity
import com.click.lightmemo.viewmodel.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AssistantScreen(
    thread: AssistantThread, food: AddFoodViewModel, plan: TargetPlanViewModel,
    settings: AppSettings, padding: PaddingValues, scroll: SharedScrollBehavior,
    list: LazyListState, covered: Boolean, onDishes: () -> Unit, onFood: () -> Unit,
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
    var follow by remember(thread.id) { mutableStateOf(true) }
    val initialCount = remember(thread.id) { count }
    var enteredCount by remember(thread.id) { mutableIntStateOf(count) }
    val messageCount = count + if (sending) 1 else 0
    val tail = messageCount + 1
    val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val bottom = maxOf(padding.calculateBottomPadding(), ime)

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

    LaunchedEffect(dragged, list.canScrollForward) {
        if (dragged) follow = false
        else if (!list.canScrollForward) follow = true
    }
    // Follow layout changes, not tokens. A drag cancels follow until the reader returns.
    LaunchedEffect(thread.id, tail, follow, dragged, covered, welcome) {
        if (!follow || dragged || covered || welcome) return@LaunchedEffect
        snapshotFlow {
            val layout = list.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()
            Triple(layout.totalItemsCount, layout.viewportEndOffset, last?.let { it.offset + it.size })
        }.collectLatest { (total, _, _) ->
            if (total == tail + 1 && list.canScrollForward) list.scrollToItem(tail)
        }
    }

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = bottom)) {
        if (!configured) AiConfigurationBanner(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        thread.warning?.let { PlanNote(it, error = true) }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
                state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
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
                                val training = { dismissInput(); thread.detail = PlanPage.TrainingDates }
                                if (draft != null) {
                                    AssistantPlanCard(draft, training, onPreview = {
                                        dismissInput()
                                        thread.detail = PlanPage.Preview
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
                visible = welcome, enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 14 },
            ) {
                AssistantWelcome(configured && !locked) {
                    thread.input = it
                    focusInput()
                }
            }
            if (!follow && list.canScrollForward && !welcome) {
                Button(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    onClick = { scope.launch { list.animateScrollToItem(tail); follow = true } },
                    minHeight = 40.dp, insideMargin = PaddingValues(16.dp, 8.dp),
                ) { Text("↓  回到底部") }
            }
        }
        AssistantComposer(
            thread, configured && !locked, focus,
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
