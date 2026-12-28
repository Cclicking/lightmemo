package com.click.lightmemo.ui.screens

import android.app.Application
import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.MealType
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

    private fun save() {
        if (turns.isEmpty()) return
        val record = Conversation(turns.toList(), meals.size, planCount, summary, ready, planning, pendingDates, confirmedDates, draft)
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
                pendingDates = record?.pendingDates
                warning = null
                lastPlan = null
                planCount = restoredPlan.size
                summary = record?.summary.orEmpty()
                ready = record?.ready == true
                replacement = null
                draft = record?.draft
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
        draft = value
        summary = value.summary
        save()
    }

    fun generateDraft(settings: AppSettings) {
        if (!ready || loading || sendingMeal || draft != null) return
        val meal = meals.statedMeal() ?: defaultMealType()
        loading = true
        warning = null
        viewModelScope.launch {
            try {
                val result = client.recognizeFromText(settings.baseUrl, settings.apiKey, settings.model,
                    summary, mealType = meal.label)
                val enriched = getApplication<FoodApp>().nutritionDatabase.enrich(result, settings.foodDataCentralApiKey)
                require(enriched.isFoodImage && enriched.dishes.isNotEmpty())
                val items = enriched.dishes.map { dish ->
                    require(dish.grams > 0 && dish.grams.isFinite() && dish.nutritionLabel == null &&
                        dish.allComponents.isNotEmpty() && dish.allComponents.all { it.nutritionReference != null })
                    DraftItem(PresetFood(name = dish.name, defaultGrams = dish.grams, portionLabel = "1 份",
                        nutrition = dish.nutrition, components = dish.allComponents), dish.grams)
                }
                draft = AssistantDraft(items, meal)
                save()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                warning = "暂时无法生成完整的营养数据，可重试或打开详细录入核对"
            } finally {
                loading = false
            }
        }
    }

    fun confirmDraft(expected: AssistantDraft) {
        if (!ready || loading || sendingMeal || input.isNotBlank() || expected !== draft) return
        loading = true
        warning = null
        val app = getApplication<FoodApp>()
        val time = java.time.LocalDateTime.now()
        val now = System.currentTimeMillis()
        val logs = expected.items.map {
            it.log(expected.meal, time.toLocalDate().toEpochDay(), time.hour * 60 + time.minute, now)
        }
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    app.foodLogRepository.insertAll(logs)
                    draft = null
                    ready = false
                    summary = ""
                    meals = emptyList()
                    turns.add(Turn(food = FoodChatMessage("已记录今日${expected.meal.label} · " + expected.summary, false)))
                    save()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                warning = "记录失败，草稿已保留，请重试"
            } finally {
                loading = false
            }
        }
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
    ) {
        replacement = null
        val recent = turns.mapNotNull { it.card?.preset?.name }.takeLast(3)
        loading = true
        warning = null
        if (input.trim() == value) input = ""
        viewModelScope.launch {
            try {
                val query = known ?: run {
                    val label = ask(settings,
                        "只返回一个意图标签。DISH 推荐菜品，STATS 摄入统计，HISTORY 查询饮食记录，" +
                            "ANALYSIS 分析饮食，REMAINING 剩余热量，其他返回 UNKNOWN。上次查询为 ${previous?.kind}。",
                        value)
                    val kind = QueryKind.entries.find { it.name == label }
                        ?: error("Unknown intent")
                    requireNotNull(assistantQuery(value, today, previous, kind))
                }
                var card = withTimeoutOrNull(15_000) {
                    withContext(Dispatchers.Default) { stats.queryCard(query, today, recent + listOfNotNull(exclude)) }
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
                turns.addAll(listOf(Turn(request = value), Turn(card = card)))
                save()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (input.isBlank()) input = value
                warning = if (known == null) "请说明想查的日期、饮食记录或热量" else "查询失败，请重试"
            } finally {
                loading = false
            }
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
            val lastReport = turns.lastOrNull { it.card != null }?.card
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
            val known = if (planning && changesPlanPeriod(value)) null
                else if (value == "换一个" && skip != null) assistantQuery("吃什么", today)
                else assistantQuery(value, today, lastReport?.query)
            if (known == null && needsQueryClarification(value, last?.query)) {
                warning = if (last?.preset != null) "可以说“换一个”或“推荐晚餐”"
                    else "请说明想查的时间或指标，例如“近三天”“上周晚餐”或“蛋白质呢”"
                return
            }
            val ambiguous = settings.isRecognitionConfigured && !planning && !wantsPlan(value, false) &&
                meals.lastOrNull()?.question == null &&
                Regex("怎么|如何|多少|哪些|[？?]|呢$|建议|查一下").containsMatchIn(value) &&
                (last != null || Regex("饮食|摄入|热量|吃|餐").containsMatchIn(value))
            if (known != null || ambiguous) {
                query(value, settings, stats, today, known, last?.query,
                    skip ?: last?.preset?.name?.takeIf { "换" in value && !last.recorded })
                return
            }
        }
        if (!settings.isRecognitionConfigured) {
            warning = "可直接查询统计或推荐，记餐和制定计划请先配置 AI"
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
        replacement = null
        ready = complete
        save()
    }

    fun supplement() {
        if (ready) appendMeal(FoodChatMessage(SUPPLEMENT_PROMPT, false))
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
                    settings.baseUrl, settings.apiKey, settings.model, meals, previousSummary = summary,
                ) { if (job.isActive) mealPreview.value = it }
                ensureActive()
                summary = result.summary
                draft = if (result.ready) {
                    val foods = getApplication<FoodApp>().settingsRepository.foodPresets.first()
                    presetDraft(summary, foods + com.click.lightmemo.data.DefaultPresetFoods,
                        draft?.meal ?: meals.statedMeal() ?: defaultMealType())
                } else null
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
        draft = null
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
