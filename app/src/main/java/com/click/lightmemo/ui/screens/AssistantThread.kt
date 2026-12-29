package com.click.lightmemo.ui.screens

import android.app.Application
import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.network.statedMeal
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.network.FoodChatMessage
import com.click.lightmemo.network.SUPPLEMENT_PROMPT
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
internal data class Turn(
    val food: FoodChatMessage? = null, val plan: PlanChatMessage? = null,
    val request: String? = null, val card: QueryCard? = null, val reply: String? = null,
    val comparison: CardIntent? = null,
    val scope: String? = null,
    val remaining: List<AssistantTask> = emptyList(),
    val retryTask: AssistantTask? = null,
    val simulation: Boolean = false,
) {
    val text get() = request ?: reply ?: card?.title ?: food?.text ?: requireNotNull(plan).text
    val user get() = request != null || food?.fromUser == true || plan?.fromUser == true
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
    val draft: AssistantDraft? = null,
    val afterMeal: String? = null,
    val queued: List<AssistantTask> = emptyList(),
    val checkpoint: List<AssistantTask> = emptyList(),
    val mealDay: Long? = null,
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

    // Keep the welcome prompts stable across tab switches, new chats and rotation.
    private val welcomeGroup = allExamples.random()
    private val offlineGroup = localExamples.random()
    fun welcomeExamples(configured: Boolean) = if (configured) welcomeGroup else offlineGroup

    var id by mutableStateOf(UUID.randomUUID().toString())
        private set
    val turns = mutableStateListOf<Turn>()
    var input by mutableStateOf("")
    var planning by mutableStateOf(false)
    var pendingDates by mutableStateOf<AssistantPlanDates?>(null)
        private set
    var recent by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var loading by mutableStateOf(false)
    var querying by mutableStateOf(false)
        private set
    var warning by mutableStateOf<String?>(null)
    private var confirmedDates: AssistantPlanDates? = null
    private var restoredPlan = emptyList<PlanChatMessage>()
    private var meals = emptyList<FoodChatMessage>()
    private var queued = emptyList<AssistantTask>()
    private var mealDay: Long? = null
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

    suspend fun refresh() {
        recent = withContext(historyIo) {
            directory.listFiles().orEmpty().filter { it.extension == "json" }
                .sortedByDescending { it.lastModified() }.mapNotNull { entry ->
                    runCatching {
                        entry.nameWithoutExtension to entry.bufferedReader().use { it.readLine() ?: "饮食对话" }
                    }.getOrNull()
                }
        }
    }

    private fun save(checkpoint: List<AssistantTask> = emptyList()) {
        if (turns.isEmpty()) return
        val record = Conversation(turns.toList(), meals.size, planCount, summary, ready, planning, pendingDates, confirmedDates, draft,
            queued = queued, checkpoint = checkpoint, mealDay = mealDay)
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

    fun clearHistory(plan: TargetPlanViewModel) {
        if (recent.size > 3) select(null, plan, clear = true)
    }

    fun select(key: String?, plan: TargetPlanViewModel, clear: Boolean = false) {
        if (key == id || !canSwitch(plan)) return
        syncPlan(plan.chat.value)
        loading = true
        viewModelScope.launch {
            try {
                if (clear) {
                    withContext(historyIo) {
                        val files = checkNotNull(directory.listFiles())
                        files.filter { it.isFile && (it.extension == "json" || it.name.endsWith(".json.new")) }
                            .forEach { check(it.delete()) }
                    }
                    recent = emptyList()
                }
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
                pendingDates = record?.pendingDates
                warning = null
                lastPlan = null
                planCount = restoredPlan.size
                summary = record?.summary.orEmpty()
                ready = record?.ready == true
                replacement = null
                reviewKey = null
                draft = record?.draft
                queued = record?.afterMeal?.let { listOf(AssistantTask(it)) } ?: record?.queued.orEmpty()
                mealDay = record?.mealDay
                record?.checkpoint?.takeIf { it.isNotEmpty() }?.let { tasks ->
                    turns.add(Turn(reply = "上次还有 ${tasks.size} 项任务未完成。说“继续任务”或“取消后续任务”。",
                        retryTask = tasks.first(), remaining = tasks.drop(1)))
                }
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
                warning = if (clear) "未能清空全部对话，请重试" else "无法打开这条对话记录"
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

    var draft by mutableStateOf<AssistantDraft?>(null)
        private set

    var replacement by mutableStateOf<Pair<Int, DraftItem>?>(null)
        private set

    fun applyReplacement() {
        val (index, item) = replacement ?: return
        val current = draft ?: return
        if (!ready || loading || sendingMeal) return
        editDraft(current.update(index, item))
        replacement = null
    }

    fun localReply(request: String, response: String) {
        input = ""
        warning = null
        turns.addAll(listOf(Turn(request = request), Turn(reply = response)))
        save()
    }

    fun draftCommand(text: String, presets: List<PresetFood>): Boolean {
        val current = draft ?: return false
        if (!ready || planning || sendingMeal || loading) return false
        val command = text.filterNot(Char::isWhitespace).removePrefix("请").removePrefix("帮我").removePrefix("把")
            .trimEnd('。', '？', '?')
        fun answer(message: String): Boolean {
            localReply(text, message)
            return true
        }
        val pending = replacement
        if (pending != null && command in listOf("取消", "取消替换", "不换了", "返回")) {
            replacement = null
            return answer("保留原来的食物。")
        }
        if (pending != null && command in listOf("应用到本餐", "确认替换", "就这个")) {
            applyReplacement()
            return answer("已更新本餐草稿。")
        }
        val meal = MealType.entries.find { command in listOf("改成${it.label}", "切换到${it.label}", "改为${it.label}", "这餐是${it.label}") }
        if (meal != null) {
            editDraft(current.copy(meal = meal))
            return answer("已改为${meal.label}。")
        }
        if (command in listOf("调整份量", "修改份量", "调整分量"))
            return answer("可以说“${current.items.first().food.name}改成100克”。")
        val weight = Regex("""(.+?)(?:的份量)?(?:改到|改成|改为|调整为|调到|换成|减到|加到)(\d+(?:\.\d+)?)(?:克|[gG])""").matchEntire(command)
        val swap = Regex("""(.+?)(?:换成|替换成|换为|换一个|换一下|可以换什么)(.*)""").matchEntire(command)
        val again = command == "换一个" && pending != null
        val name = when {
            weight != null -> weight.groupValues[1]
            again -> current.items[pending!!.first].food.name
            swap != null -> swap.groupValues[1]
            command.startsWith("替换") -> command.removePrefix("替换")
            command.startsWith("换掉") -> command.removePrefix("换掉")
            command == "食物替换" -> ""
            else -> return false
        }
        val index = current.items.indices.singleOrNull { name.isEmpty() || current.items[it].food.name == name }
            ?: return answer("请指定本餐中的一种食物，例如“替换${current.items.first().food.name}”。")
        val item = current.items[index]
        if (weight != null) {
            val grams = weight.groupValues[2].toDoubleOrNull()
            if (grams == null || grams <= 0 || grams > 10000) return answer("请输入大于 0 且不超过 10000 的克数。")
            editDraft(current.update(index, item.copy(grams = grams)))
            return answer("已更新${item.food.name}的份量。")
        }
        val options = replacements(item, presets)
        val target = swap?.groupValues?.get(2).orEmpty()
        val next = when {
            target.isNotBlank() -> options.find { it.food.name == target }
            again && options.size > 1 -> options[(options.indexOf(pending!!.second) + 1) % options.size]
            again -> null
            else -> options.firstOrNull()
        } ?: return answer("没有找到合适的替换食物，草稿未变。")
        replacement = index to next
        return answer("可以用${next.food.name}替换${item.food.name}。")
    }



    fun editDraft(value: AssistantDraft) {
        if (!ready || loading || sendingMeal) return
        replacement = null
        reviewKey = null
        draft = value
        summary = value.summary
        save()
    }

    private var reviewKey: String? = null

    fun openDish(index: Int, food: AddFoodViewModel): Boolean {
        val card = turns.getOrNull(index)?.card ?: return false
        val item = card.preset ?: return false
        if (card.recorded) {
            warning = "这条推荐已记录。"
            return false
        }
        val meal = card.query.meal ?: defaultMealType()
        val result = AssistantDraft(listOf(DraftItem(item, item.defaultGrams)), meal).reviewResult()
        return food.openAssistantReview("dish:$id:$index", item.name, meal, result).also {
            warning = if (it) null else "请先完成当前食物录入。"
        }
    }

    suspend fun findLogs(command: LogCommand): List<FoodLog> =
        command.matches(getApplication<FoodApp>().foodLogRepository.readRange(command.day, command.day))

    fun openReview(food: AddFoodViewModel): Boolean {
        if (!ready || summary.isBlank() || input.isNotBlank() || loading || sendingMeal || replacement != null) return false
        val key = reviewKey ?: UUID.randomUUID().toString()
        val meal = draft?.meal ?: meals.statedMeal() ?: defaultMealType()
        if (!food.openAssistantReview(key, summary, meal, draft?.reviewResult(), day = mealDay)) {
            warning = "请先完成当前食物录入，再确认本餐。"
            return false
        }
        reviewKey = key
        warning = null
        return true
    }

    fun reviewSaved(key: String, settings: AppSettings, stats: StatsViewModel) {
        if (key.startsWith("dish:$id:")) {
            val index = key.substringAfterLast(':').toIntOrNull() ?: return
            markRecorded(id, index)
            turns.getOrNull(index)?.card?.preset?.name?.let { name ->
                viewModelScope.launch {
                    runCatching { getApplication<FoodApp>().recommendationRepository.record(name,
                        com.click.lightmemo.data.RecommendationFeedback.ACCEPTED) }
                }
            }
            return
        }
        if (key.startsWith("edit:$id:") || key.startsWith("copy:$id:")) {
            turns.add(Turn(reply = if (key.startsWith("edit:")) "已更新饮食记录。" else "已保存到今天。"))
            save()
            return
        }
        if (reviewKey != key) return
        reviewKey = null
        replacement = null
        draft = null
        meals = emptyList()
        mealDay = null
        summary = ""
        ready = false
        turns.add(Turn(reply = "本餐已保存。"))
        val tasks = queued
        queued = emptyList()
        save(tasks)
        if (tasks.isNotEmpty()) runTasks(tasks, settings, stats, null)
    }

    private fun runTasks(tasks: List<AssistantTask>, settings: AppSettings, stats: StatsViewModel,
                         previous: AssistantQuery?, display: String? = null) {
        val task = tasks.first()
        val tail = tasks.drop(1)
        val today = LocalDate.now()
        if (task.record) {
            if (!settings.isRecognitionConfigured) {
                turns.add(Turn(reply = "记餐需要先配置 AI，后续任务已暂停。"))
                save()
                return
            }
            beginMeal(task.text, settings, display, tail)
            return
        }
        if (display != null) turns.add(Turn(request = display))
        val scope = missingQuery(task.text, previous)
        val comparison = comparisonAnswer(task.text, today, null)
        val prompt = when {
            scope != null -> queryPrompt(scope)
            comparison != null -> comparisonPrompt(comparison, today)
            else -> null
        }
        if (prompt != null) {
            turns.add(prompt.copy(remaining = tail))
            save()
            return
        }
        val route = readRoute(task.text, today, previous, settings.isRecognitionConfigured, task.query)
        query(task.text, settings, stats, today, route.known, route.context, null,
            infer = route.infer, showRequest = false, remaining = tail)
    }

    fun undoDish(key: String?) {
        if (key == null || !key.startsWith("dish:$id:")) return
        val index = key.substringAfterLast(':').toIntOrNull() ?: return
        val turn = turns.getOrNull(index) ?: return
        turns[index] = turn.copy(card = turn.card?.copy(recorded = false))
        save()
    }

    fun markRecorded(session: String, index: Int) {
        if (session != id) return
        val turn = turns.getOrNull(index) ?: return
        turns[index] = turn.copy(card = turn.card?.copy(recorded = true))
        save()
    }

    private suspend fun ask(settings: AppSettings, instruction: String, text: String): String? =
        try {
            withTimeoutOrNull(12_000) { client.assistantQuery(settings, instruction, text) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    fun swapRecommendation(card: QueryCard, saved: Boolean, settings: AppSettings, stats: StatsViewModel) {
        val name = card.preset?.name ?: return
        if (loading || sendingMeal) return
        val today = LocalDate.now()
        val next = card.query.copy(start = today.toEpochDay(), end = today.toEpochDay())
        query("换一个", settings, stats, today, next, card.query, name.takeUnless { saved }, exclude = name)
    }

    private fun query(
        value: String, settings: AppSettings, stats: StatsViewModel, today: LocalDate,
        known: AssistantQuery?, previous: AssistantQuery?, skip: String?, exclude: String? = skip,
        infer: Boolean = false, continueChat: (() -> Unit)? = null,
        showRequest: Boolean = true,
        remaining: List<AssistantTask> = emptyList(),
    ) {
        replacement = null
        val recent = turns.mapNotNull { it.card?.preset?.name }.takeLast(3)
        val pending = turns.lastOrNull()?.comparison
        loading = true
        querying = true
        if (showRequest) turns.add(Turn(request = value))
        if (!showRequest || remaining.isNotEmpty()) save(listOf(AssistantTask(value, query = known)) + remaining)
        warning = null
        if (input.trim() == value) input = ""
        viewModelScope.launch {
            var completed: AssistantQuery? = null
            var skipped = false
            var next = remaining
            var current = AssistantTask(value, query = known)
            try {
                val raw = if (infer) ask(settings,
                    cardInstructions(today, previous, ready && draft != null, pending), value) else null
                val intent = readCardIntent(raw)?.resolve(today, previous, pending)
                val batch = if (intent == null) readBatch(raw, today) else null
                if (batch != null) next = batch.drop(1).map { AssistantTask(value, query = it) } + remaining
                if (known == null && intent?.kind == "CHAT" && continueChat != null) {
                    turns.removeAt(turns.lastIndex)
                    querying = false
                    loading = false
                    continueChat()
                    return@launch
                }
                if (showRequest && known == null && intent?.kind == "SWAP") {
                    val item = draft?.items?.singleOrNull { it.food.name == intent.food && it.food.name in value }
                    val presets = getApplication<FoodApp>().settingsRepository.foodPresets.first()
                    val alternative = item?.let { replacements(it, presets + com.click.lightmemo.data.DefaultPresetFoods).firstOrNull() }
                    val reply = if (ready && item != null && alternative != null) {
                        replacement = requireNotNull(draft).items.indexOf(item) to alternative
                        "可以用${alternative.food.name}替换${item.food.name}。"
                    } else "请指定本餐草稿中要替换的食物。"
                    turns.add(Turn(reply = reply))
                    save()
                    return@launch
                }
                val query = (batch?.first() ?: intent?.query(today) ?: known)?.dailyCard()
                if (query == null) {
                    val clarification = intent?.let { comparisonPrompt(it, today) }
                    val question = when {
                        intent?.kind == "COMPARE" -> "想对比哪两天的哪一餐？例如昨天和今天的晚餐。"
                        intent == null -> "暂时没能识别这个问题，请重试，或直接说“今天热量”“本周计划执行”。"
                        else -> "想查哪段时间的什么数据？例如“昨天全天热量”或“今天还差多少蛋白质”。"
                    }
                    val failed = if (remaining.isEmpty()) Turn(reply = question)
                        else Turn(reply = "「$value」未能识别。可以说“重试”“跳过”或“取消后续任务”。", retryTask = current)
                    turns.add((clarification ?: failed).copy(remaining = remaining))
                    save()
                    return@launch
                }
                current = current.copy(query = query)
                if (conditionalSnack(value)) {
                    val day = today.toEpochDay()
                    val gap = stats.queryCard(AssistantQuery(QueryKind.GAP, day, day), today, emptyList()).report
                    val calories = gap?.consumed?.caloriesKcal
                    val target = gap?.goals?.caloriesKcal
                    if (calories == null || target == null || calories >= target) {
                        turns.add(Turn(reply = if (calories == null || target == null) "今天的数据不足，已跳过加餐建议。"
                            else "今天已达到热量目标，已跳过加餐建议。"))
                        save(next)
                        skipped = true
                        return@launch
                    }
                }
                val focus = if (query.kind == QueryKind.DISH && query.metric == null && previous?.kind == QueryKind.GAP)
                    turns.asReversed().firstOrNull { it.card?.query == previous }?.card?.report?.priorityMacro() else null
                val effective = if (focus == null) query else query.copy(metric = focus)
                var card = withTimeoutOrNull(15_000) {
                    withContext(Dispatchers.Default) { stats.queryCard(effective, today, recent + listOfNotNull(exclude)) }
                } ?: error("Query timed out")
                if (query.kind == QueryKind.ANALYSIS && settings.isRecognitionConfigured &&
                    card.lines.none { "暂无" in it }) {
                    val note = ask(settings,
                        "仅根据给定记录，用一两句中文提出一条具体可行的饮食建议。区分单餐和全天，不推测缺失食物，不把单餐对比全天目标，不提供医疗建议。",
                        listOf(value, "${LocalDate.ofEpochDay(query.start)} 至 ${LocalDate.ofEpochDay(query.end)}",
                            query.meal?.label ?: "全天", card.observation.orEmpty(), card.lines.joinToString("\n")).joinToString("\n"))
                    if (!note.isNullOrBlank()) card = card.copy(insight = note.take(300))
                }
                card.preset?.let { stats.completeRecommendationPick(it.name, skip) }
                planning = false
                pendingDates = null
                turns.add(Turn(card = card))
                save(next)
                completed = effective
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                turns.add(Turn(reply = if (next.isEmpty()) "查询失败，请重试"
                    else "查询失败，可以说“重试”“跳过”或“取消后续任务”。", retryTask = current, remaining = next))
                save()
            } finally {
                querying = false
                loading = false
                if (isActive && (completed != null || skipped) && next.isNotEmpty())
                    runTasks(next, settings, stats, completed ?: previous)
            }
        }
    }

    // Context loading can take time. Replace this bubble with the real plan message once ready.
    private fun startPlanRequest(value: String, plan: TargetPlanViewModel, dates: AssistantPlanDates,
                                 history: () -> List<PlanChatMessage>) {
        val request = Turn(request = value)
        turns.add(request)
        input = ""
        plan.startChat(dates.range, streaming = true) {
            pendingDates = null
            confirmedDates = dates
            plan.resumeMessages(history())
            if (turns.lastOrNull() === request) turns.removeAt(turns.lastIndex)
            plan.send(value)
            syncPlan(plan.chat.value)
        }
    }

    fun send(
        text: String, settings: AppSettings, plan: TargetPlanViewModel, option: Boolean = false,
        stats: StatsViewModel? = null, skip: String? = null,
    ) {
        val value = text.trim()
        if (value.isEmpty() || !canSwitch(plan)) return
        if (stats != null && !option) {
            val today = LocalDate.now()
            val last = turns.lastOrNull()?.card
            val prompt = turns.lastOrNull()
            if (handlesSimulation(value)) {
                simulate(value, stats, today)
                return
            }
            val pendingComparison = prompt?.comparison
            if ((pendingComparison != null || prompt?.scope != null || prompt?.retryTask != null || !prompt?.remaining.isNullOrEmpty()) &&
                value in listOf("算了", "取消", "不用了", "取消后续任务")) {
                localReply(value, "已取消本次请求。")
                return
            }
            if (queued.isNotEmpty() && value in listOf("取消查询", "不用查了", "取消后续任务")) {
                queued = emptyList()
                localReply(value, "已取消后续任务，保留本餐草稿。")
                return
            }
            val lastReport = turns.asReversed().takeWhile { it.food == null && it.plan == null }
                .firstOrNull { it.card != null }?.card
            if (prompt != null && (value in listOf("重试", "重新查询", "继续任务") && prompt.retryTask != null ||
                    value in listOf("跳过", "跳过这项") && prompt.remaining.isNotEmpty())) {
                input = ""
                val retry = if (value.startsWith("跳过")) emptyList() else listOfNotNull(prompt.retryTask)
                runTasks(retry + prompt.remaining, settings, stats, lastReport?.query, value)
                return
            }
            if (!planning && meals.lastOrNull()?.question == null) {
                val filled = prompt?.scope?.let { fillQuery(it, value) }
                val tasks = assistantTasks(value, today)
                val scope = missingQuery(value, lastReport?.query)
                if (prompt?.scope != null && filled == null && tasks.isEmpty() && scope == null && needsChoice(value)) {
                    input = ""
                    loading = true
                    querying = true
                    turns.add(Turn(request = value))
                    viewModelScope.launch {
                        val choice = try {
                            if (settings.isRecognitionConfigured)
                                ask(settings, choiceInstructions(prompt.scope), value)?.trim() else null
                        } finally {
                            loading = false
                            querying = false
                        }
                        val question = choice?.let { fillQuery(prompt.scope, it) }
                        if (question == null) {
                            turns.add(prompt)
                            save()
                        } else runTasks(listOf(AssistantTask(question)) + prompt.remaining, settings, stats, null)
                    }
                    return
                }
                if (filled != null || tasks.isNotEmpty() || scope != null) {
                    input = ""
                    val work = when {
                        filled != null -> listOf(AssistantTask(filled)) + prompt.remaining
                        tasks.isNotEmpty() -> tasks
                        else -> listOf(AssistantTask(value))
                    }
                    if (work.any { it.record } && (queued.isNotEmpty() || !settings.isRecognitionConfigured)) {
                        localReply(value, if (queued.isNotEmpty()) "请先保存本餐或取消后续任务。" else "记餐需要先配置 AI。")
                        return
                    }
                    runTasks(work, settings, stats, if (filled == null) lastReport?.query else null, value)
                    return
                }
            }
            val report = lastReport?.report
            if (report != null && lastReport.query.kind == QueryKind.GAP && value in listOf("怎么补", "看看怎么补", "怎么补？", "查看明细", "营养明细")) {
                val total = report.consumed
                val goal = report.goals
                val rows = if (total == null || goal == null) emptyList() else macroNames.indices.map { i ->
                    "${macroNames[i]}  ${total.macrosList()[i].toInt()} / ${goal.macrosList()[i].toInt()} g"
                }
                val index = macroNames.indexOf(lastReport.query.metric)
                val lines = if ("补" !in value) rows else if (index >= 0) report.ideas.getOrNull(index).orEmpty()
                    else report.ideas.mapNotNull { it.firstOrNull() }
                localReply(value, lines.joinToString("\n").ifBlank { "暂无可用数据或需要补充的项目。" })
                return
            }
            if (lastReport != null && value in listOf("展开明细", "查看每日执行", "查看对比", "查看周报")) {
                val lines = report?.days?.map { it.label(report.asOf, lastReport.query.kind == QueryKind.COMPARE) } ?: lastReport.lines
                localReply(value, lines.joinToString("\n").ifBlank { "暂无明细" })
                return
            }
            val comparison = if (!planning && meals.lastOrNull()?.question == null)
                comparisonAnswer(value, today, pendingComparison) else null
            if (comparison != null && (pendingComparison != null || lastReport?.query?.meal == null)) {
                comparisonPrompt(comparison, today)?.let {
                    input = ""
                    turns.addAll(listOf(Turn(request = value), it.copy(remaining = prompt?.remaining.orEmpty())))
                    save()
                    return
                }
            }
            val resolved = comparison?.query(today) ?: if (value == "换一个" && skip != null) last?.query?.takeIf { it.kind == QueryKind.DISH }
                    ?.copy(start = today.toEpochDay(), end = today.toEpochDay()) ?: assistantQuery("吃什么", today)
                else null
            val route = readRoute(value, today, lastReport?.query, settings.isRecognitionConfigured, resolved)
            val known = route.known?.takeUnless {
                planning && it.kind != QueryKind.EXECUTION && it.kind != QueryKind.COMPARE && changesPlanPeriod(value)
            }
            val previous = route.context
            val infer = route.infer && !planning && pendingDates == null && meals.lastOrNull()?.question == null
            if (known != null || infer) {
                query(value, settings, stats, today, known, previous,
                    skip ?: last?.preset?.name?.takeIf { "换" in value && !last.recorded },
                    infer = infer, continueChat = { send(value, settings, plan) },
                    remaining = if (comparison != null || pendingComparison != null && infer) prompt?.remaining.orEmpty() else emptyList())
                return
            }
            if (needsQueryClarification(value, previous)) {
                localReply(value, if (last?.preset != null) "可以说“换一个”或“推荐晚餐”"
                    else "请说明想查的时间或指标，例如“近三天”“上周晚餐”或“蛋白质呢”")
                return
            }
        }
        if (!settings.isRecognitionConfigured) {
            localReply(value, "可直接查询统计或推荐，记餐和制定计划请先配置 AI")
            return
        }
        warning = null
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
            beginMeal(value, settings)
        } else if (current != null) {
            val changingDates = changesPlanPeriod(value)
            val dates = if (changingDates) assistantPlanDates(value, today, confirmedDates) else null
            if (changingDates && dates == null) {
                localReply(value, "请检查开始日期和计划天数")
                return
            }
            warning = null
            if (dates != null && dates.range != current.context.range) {
                startPlanRequest(value, plan, dates, { current.messages })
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
                startPlanRequest(value, plan, dates, ::resumePlan)
                return
            }
        }
        if (input.trim() == value) input = ""
    }

    private fun beginMeal(value: String, settings: AppSettings, display: String? = null, tail: List<AssistantTask>? = null) {
        val day = mealDate(value, LocalDate.now(), mealDay)
        if (day == null) {
            localReply(display ?: value, "请指定一个有效的记餐日期，不能晚于今天。")
            return
        }
        mealDay = day
        if (tail != null) queued = tail
        appendMeal(FoodChatMessage(expandMealTimes(value), true), display = display ?: value)
        retryMeal(settings)
    }

    fun handlesSimulation(value: String): Boolean = isSimulation(value) ||
        turns.lastOrNull()?.simulation == true && !Regex("^(帮我|请)?(记|补记|查|删除|制定)|吃了|喝了").containsMatchIn(value)

    private fun simulate(value: String, stats: StatsViewModel, today: LocalDate) {
        if (value in listOf("取消", "算了", "不用了")) {
            localReply(value, "已取消试算。")
            return
        }
        input = ""
        turns.add(Turn(request = value))
        loading = true
        querying = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) { stats.simulate(value, today) }
                turns.add(Turn(reply = result ?: "仅试算，不会保存。请用预设食物名和明确份量，例如“鸡蛋 100 克和米饭 150 克”。",
                    simulation = result == null))
                save()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                turns.add(Turn(reply = "试算失败，未更改饮食记录。"))
                save()
            } finally {
                loading = false
                querying = false
            }
        }
    }

    private fun appendMeal(message: FoodChatMessage, complete: Boolean = false, display: String? = null) {
        meals = meals + message
        // Keep the full exchange visible without feeding queued queries back into food recognition.
        turns.add(Turn(food = message, request = display?.takeIf { message.fromUser },
            reply = display?.takeUnless { message.fromUser }))
        replacement = null
        reviewKey = null
        ready = complete
        save()
    }

    fun supplement() {
        if (ready) appendMeal(FoodChatMessage(SUPPLEMENT_PROMPT, false))
    }

    fun retryMeal(settings: AppSettings) {
        if (sendingMeal || loading || meals.lastOrNull()?.fromUser != true) return
        sendingMeal = true
        warning = null
        mealError = null
        mealPreview.value = ""
        mealJob = viewModelScope.launch {
            try {
                val job = coroutineContext[Job]!!
                val result = client.continueFoodChat(
                    settings.baseUrl, settings.apiKey, settings.model, meals, previousSummary = summary,
                ) { if (job.isActive) mealPreview.value = it.replaceFirst(Regex("^已记录"), "已整理") }
                ensureActive()
                summary = result.summary
                draft = if (result.ready) {
                    val foods = getApplication<FoodApp>().settingsRepository.foodPresets.first()
                    presetDraft(summary, foods + com.click.lightmemo.data.DefaultPresetFoods,
                        draft?.meal ?: meals.statedMeal() ?: defaultMealType())
                } else null
                val reply = FoodChatMessage(result.reply.replaceFirst(Regex("^已记录"), "已整理"), false, result.question)
                val display = queued.takeIf { result.ready && it.isNotEmpty() }?.let { tasks ->
                    "${reply.text}\n确认保存后，我会继续处理「${tasks.joinToString("、") { it.text }}」。说“取消后续任务”可跳过。"
                }
                appendMeal(reply, complete = result.ready, display = display)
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

}

internal fun wantsPlan(text: String, planning: Boolean): Boolean = when {
    Regex("吃了|喝了|今天吃的|[早午晚]饭吃|[早午晚]餐吃|加餐吃|打卡|记一[下笔]|记录.{0,6}(餐|食物)|识别.{0,6}(餐|食物)|[早午晚]餐[是：:]").containsMatchIn(text) -> false
    Regex("计划|规划|安排.{0,6}(饮食|餐)|减脂|减重|减肥|增肌|热量目标|训练日|食谱|饮食目标|碳循环").containsMatchIn(text) -> true
    else -> planning
}
