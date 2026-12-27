package com.click.lightmemo.ui.screens

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.network.FoodChatMessage
import com.click.lightmemo.network.FoodRecognitionClient
import com.click.lightmemo.network.userFacingRecognitionError
import com.click.lightmemo.viewmodel.*
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class Turn(val food: FoodChatMessage? = null, val plan: PlanChatMessage? = null) {
    val text get() = food?.text ?: requireNotNull(plan).text
    val user get() = food?.fromUser ?: requireNotNull(plan).fromUser
    val prompt get() = food?.question?.prompt ?: plan?.question?.prompt
    val options get() = food?.question?.answerOptions ?: plan?.question?.options.orEmpty()
}

@Serializable
internal data class Conversation(
    val turns: List<Turn>,
    val foodCount: Int,
    val planCount: Int,
    val summary: String,
    val ready: Boolean,
    val planning: Boolean,
    val pendingDates: AssistantPlanDates? = null,
    val confirmedDates: AssistantPlanDates? = null,
) {
    val title get() = (turns.firstOrNull { it.user && it.text != "制定计划" } ?: turns.firstOrNull { it.user })
        ?.text?.take(50)?.replace(Regex("\\s+"), " ") ?: "饮食对话"
}

private val historyIo = Dispatchers.IO.limitedParallelism(1)

internal class AssistantThread(
    app: Application,
    private val client: FoodRecognitionClient,
    private val directory: File,
) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, (app as FoodApp).recognitionClient,
        File(app.noBackupFilesDir, "assistant"))

    var id by mutableStateOf(UUID.randomUUID().toString())
        private set
    val turns = mutableStateListOf<Turn>()
    var input by mutableStateOf("")
    var planning by mutableStateOf(false)
    var pendingDates by mutableStateOf<AssistantPlanDates?>(null)
        private set
    var detail by mutableStateOf<PlanPage?>(null)
    var recent by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var loading by mutableStateOf(false)
    var warning by mutableStateOf<String?>(null)
    private var confirmedDates: AssistantPlanDates? = null
    private var restoredPlan = emptyList<PlanChatMessage>()
    private var meals = emptyList<FoodChatMessage>()
    private var planCount = 0
    private var lastPlan: PlanChatMessage? = null
    var summary by mutableStateOf("")
        private set
    var ready by mutableStateOf(false)
        private set
    var mealError by mutableStateOf<String?>(null)
        private set
    var sendingMeal by mutableStateOf(false)
        private set
    private val mealPreview = MutableStateFlow("")
    val preview = mealPreview.asStateFlow()
    private var mealJob: Job? = null

    private fun file(key: String) = File(directory, "$key.json")

    fun refresh() {
        viewModelScope.launch {
            recent = withContext(historyIo) {
                directory.listFiles().orEmpty().filter { it.extension == "json" }
                    .sortedByDescending { it.lastModified() }.mapNotNull { entry ->
                        runCatching {
                            entry.nameWithoutExtension to entry.bufferedReader().use { it.readLine() ?: "饮食对话" }
                        }.getOrNull()
                    }
            }
        }
    }

    private fun save() {
        if (turns.isEmpty()) return
        val record = Conversation(turns.toList(), meals.size, planCount, summary, ready, planning, pendingDates, confirmedDates)
        val savedId = id
        val target = file(savedId)
        getApplication<FoodApp>().appScope.launch(historyIo) {
            runCatching {
                val bytes = (record.title + "\n" + Json.encodeToString(record)).toByteArray()
                directory.mkdirs()
                val pending = File(directory, "$savedId.json.new")
                FileOutputStream(pending).use {
                    it.write(bytes)
                    it.fd.sync()
                }
                // AtomicFile.finishWrite can silently fail to replace an existing history file.
                Files.move(pending.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            }.onFailure { withContext(Dispatchers.Main) { if (savedId == id) warning = "对话记录未能保存" } }
        }
    }

    fun canSwitch(plan: TargetPlanViewModel) =
        !loading && !sendingMeal && !plan.busy.value && plan.chat.value?.sending != true

    fun select(key: String?, plan: TargetPlanViewModel) {
        if (key == id || !canSwitch(plan)) return
        syncPlan(plan.chat.value)
        loading = true
        viewModelScope.launch {
            try {
                val record = key?.let {
                    withContext(historyIo) {
                        Json.decodeFromString<Conversation>(file(it).readText().substringAfter('\n'))
                    }
                }
                meals = record?.turns?.mapNotNull { it.food }?.takeLast(record.foodCount).orEmpty()
                restoredPlan = record?.turns?.mapNotNull { it.plan }?.takeLast(record.planCount).orEmpty()
                id = key ?: UUID.randomUUID().toString()
                turns.clear()
                if (record != null) turns.addAll(record.turns)
                planning = record?.planning == true
                input = ""
                detail = null
                pendingDates = record?.pendingDates
                warning = null
                lastPlan = null
                planCount = restoredPlan.size
                summary = record?.summary.orEmpty()
                ready = record?.ready == true
                mealError = if (meals.lastOrNull()?.fromUser == true) "上次回复未完成" else null
                plan.resetConversation()
                confirmedDates = record?.confirmedDates ?: if (pendingDates == null) {
                    // Older files only stored the period inside a completed draft.
                    restoredPlan.lastOrNull { it.draft != null }?.draft?.let { draft ->
                        runCatching {
                            val days = draft.validate().range.days
                            AssistantPlanDates(days.first, (days.last - days.first + 1).toInt())
                        }.getOrNull()
                    }
                } else null
                // Rebuild the local calendar and card without sending a new request.
                confirmedDates?.let { dates ->
                    plan.startChat(dates.range, streaming = true) { plan.resumeMessages(resumePlan()) }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                warning = "无法打开这条对话记录"
            } finally {
                loading = false
            }
        }
    }

    suspend fun observe(plan: TargetPlanViewModel) {
        plan.chat.collect { syncPlan(it) }
    }

    private fun syncPlan(state: PlanChatState?) {
        val messages = state?.messages?.takeIf { it.isNotEmpty() } ?: return
        if (messages.lastOrNull() === lastPlan) return
        messages.drop(messages.indexOfLast { it === lastPlan } + 1).forEach { turns.add(Turn(plan = it)) }
        lastPlan = messages.lastOrNull()
        planCount = messages.size
        save()
    }

    fun resumePlan(): List<PlanChatMessage> = restoredPlan.also {
        lastPlan = it.lastOrNull()
        planCount = it.size
        restoredPlan = emptyList()
    }

    private fun addPlanExchange(request: String, question: String, cancelled: Boolean = false) {
        val exchange = listOf(PlanChatMessage(request, true), PlanChatMessage(question, false))
        restoredPlan = if (cancelled) emptyList() else restoredPlan + exchange
        planCount = restoredPlan.size
        turns.addAll(exchange.map { Turn(plan = it) })
        save()
    }

    fun send(text: String, settings: AppSettings, plan: TargetPlanViewModel, option: Boolean = false) {
        val value = text.trim()
        if (value.isEmpty() || !canSwitch(plan) || !settings.isRecognitionConfigured) return
        syncPlan(plan.chat.value)
        val pending = pendingDates
        val answer = value.trimEnd('。', '！', '!', '，')
        if (pending != null && answer in setOf("取消", "取消计划", "算了", "先不做了", "不用", "不用了", "不要", "不需要")) {
            planning = false
            pendingDates = null
            addPlanExchange(value, "好的，已取消这次计划。", cancelled = true)
            input = ""
            return
        }
        if (pending != null && answer in setOf("不", "否", "不行", "不可以", "不是", "改一下", "换个时间")) {
            addPlanExchange(value, "那你想从哪天开始，安排几天？")
            input = ""
            return
        }
        if (!option) planning = wantsPlan(value, planning)
        val current = plan.chat.value
        val today = LocalDate.now()
        if (!planning) {
            pendingDates = null
            appendMeal(FoodChatMessage(value, true))
            retryMeal(settings)
        } else if (current != null) {
            val changingDates = changesPlanPeriod(value)
            val dates = if (changingDates) assistantPlanDates(value, today, confirmedDates) else null
            if (changingDates && dates == null) {
                warning = "请检查开始日期和计划天数"
                return
            }
            warning = null
            if (dates != null && dates.range != current.context.range) {
                plan.startChat(dates.range, streaming = true) {
                    confirmedDates = dates
                    input = ""
                    plan.resumeMessages(current.messages)
                    plan.send(value)
                }
                return
            }
            plan.send(value)
        } else {
            val dates = assistantPlanDates(value, today, pending)
            if (pending == null || dates == null) {
                val suggestion = dates ?: pending ?: AssistantPlanDates(today.plusDays(1).toEpochDay(), 7)
                pendingDates = suggestion
                val question = when {
                    dates == null -> "想从哪天开始，安排几天？例如「明天开始，7 天」。请填写有效日期和天数。"
                    value == "制定计划" -> "你的饮食目标是什么？\n从明天开始安排一周，可以吗？"
                    else -> "从${dates.range.start.shortDate()}开始，安排 ${dates.days} 天，可以吗？也可以告诉我其他日期或训练安排。"
                }
                addPlanExchange(value, question)
            } else {
                // Keep the draft and previous turns available if loading the plan context fails.
                plan.startChat(dates.range, streaming = true) {
                    pendingDates = null
                    confirmedDates = dates
                    input = ""
                    plan.resumeMessages(resumePlan())
                    plan.send(value)
                }
                return
            }
        }
        if (input.trim() == value) input = ""
    }

    private fun appendMeal(message: FoodChatMessage, complete: Boolean = false) {
        meals = meals + message
        turns.add(Turn(food = message))
        ready = complete
        save()
    }

    fun supplement() {
        if (ready) appendMeal(FoodChatMessage("继续告诉我还吃了什么、大概多少，我会合并到这餐。", false))
    }

    fun retryMeal(settings: AppSettings) {
        if (sendingMeal || loading || meals.lastOrNull()?.fromUser != true) return
        sendingMeal = true
        mealError = null
        mealPreview.value = ""
        mealJob = viewModelScope.launch {
            try {
                val job = coroutineContext[Job]!!
                val result = client.continueFoodChat(
                    settings.baseUrl, settings.apiKey, settings.model, meals, defaultMealType().label,
                ) { if (job.isActive) mealPreview.value = it }
                ensureActive()
                summary = result.summary
                val reply = FoodChatMessage(result.reply, false, result.question)
                appendMeal(reply, complete = result.ready)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                mealError = userFacingRecognitionError(error)
            } finally {
                if (isActive) {
                    sendingMeal = false
                    mealPreview.value = ""
                }
            }
        }
    }

    fun stopMeal() {
        if (!sendingMeal) return
        mealJob?.cancel()
        sendingMeal = false
        mealError = "已取消生成，可重试回复"
        mealPreview.value = ""
    }

    // Keep the global add sheet independent until the user explicitly requests a record.
    fun record(food: AddFoodViewModel) {
        val state = food.uiState.value
        if (state.recognizing || state.saving || state.step != AddStep.PickSource) {
            warning = "请先完成当前食物录入，再生成记录"
            return
        }
        if (!ready || summary.isBlank()) return
        warning = null
        food.restoreAssistantMeal(meals, summary, true)
        food.recognizeChatMeal()
        meals = emptyList()
        summary = ""
        ready = false
        save()
    }
}

internal fun wantsPlan(text: String, planning: Boolean): Boolean = when {
    Regex("吃了|喝了|今天吃的|[早午晚]饭吃|[早午晚]餐吃|加餐吃|打卡|记一[下笔]|记录.{0,6}(餐|食物)|识别.{0,6}(餐|食物)|[早午晚]餐[是：:]").containsMatchIn(text) -> false
    Regex("计划|规划|安排.{0,6}(饮食|餐)|减脂|减重|减肥|增肌|热量目标|训练日|食谱|饮食目标|碳循环").containsMatchIn(text) -> true
    else -> planning
}
