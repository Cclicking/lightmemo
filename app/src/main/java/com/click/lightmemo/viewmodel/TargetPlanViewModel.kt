package com.click.lightmemo.viewmodel

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.ApiPreset
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.data.PlanIntakeDays
import com.click.lightmemo.data.PlannedTargetDay
import com.click.lightmemo.data.SavedTargetDay
import com.click.lightmemo.data.TargetPlanContext
import com.click.lightmemo.data.TargetPlanDraft
import com.click.lightmemo.data.TargetPlanJson
import com.click.lightmemo.data.TargetPlanRange
import com.click.lightmemo.network.TargetPlanQuestion
import com.click.lightmemo.network.TargetPlanReplyFormatException
import com.click.lightmemo.network.encodeTargetPlanReply
import com.click.lightmemo.network.parseTargetPlanReply
import java.time.LocalDate
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@kotlinx.serialization.Serializable
internal data class PlanChatMessage(
    val text: String,
    val fromUser: Boolean,
    val question: TargetPlanQuestion? = null,
    val draft: TargetPlanDraft? = null,
) {
    fun modelText(includeDraft: Boolean): String =
        if (fromUser) text else encodeTargetPlanReply(text, question, draft.takeIf { includeDraft })
}

internal data class PlanChatState(
    val context: TargetPlanContext,
    val providerName: String,
    val messages: List<PlanChatMessage> = emptyList(),
    val input: String = "",
    val sending: Boolean = false,
    val error: String? = null,
    val draft: TargetPlanDraft? = null,
    val trainingDays: Set<Long> = context.trainingDates,
)

internal class TargetPlanViewModel(
    app: Application,
    private val complete: (suspend (ApiPreset, String, List<Pair<Boolean, String>>, Long) -> String)?,
) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, null)

    // Only the assistant opts in. Standalone plan screens keep their existing request path.
    private var streamReplies = false
    private val _preview = MutableStateFlow("")
    val preview = _preview.asStateFlow()

    private val foodApp = app as FoodApp
    private val repository = foodApp.settingsRepository
    private val _chat = MutableStateFlow<PlanChatState?>(null)
    val chat = _chat.asStateFlow()
    private var provider: ApiPreset? = null
    private var replyJob: Job? = null
    private var confirmedTraining: Set<Long>? = null
    private var requiredForReply: Set<Long>? = null
    var pastedPlan = ""
    var importedDraft: TargetPlanDraft? = null
        private set
    var exportedMarkdown: String? = null
        private set

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun clearMessage() { _message.value = null }

    fun startChat(range: TargetPlanRange, onReady: () -> Unit) = startChat(range, false, onReady)

    fun startChat(range: TargetPlanRange, streaming: Boolean, onReady: () -> Unit) = perform {
        val settings = repository.settings.first()
        require(settings.isRecognitionConfigured) { "请先配置识别 API" }
        val context = loadContext(range, includeProfile = true, settings = settings)
        replyJob?.cancel()
        streamReplies = streaming
        provider = settings.activePreset
        confirmedTraining = null
        requiredForReply = null
        _chat.value = PlanChatState(context, settings.activePreset.name)
        onReady()
    }

    fun resetConversation() {
        replyJob?.cancel()
        _preview.value = ""
        _chat.value = null
        clearMessage()
        provider = null
        confirmedTraining = null
        requiredForReply = null
    }

    fun resumeMessages(messages: List<PlanChatMessage>) {
        val current = _chat.value ?: return
        val draft = messages.lastOrNull { it.draft != null }?.draft
            ?.takeIf { it.range == current.context.range }
        _chat.value = current.copy(
            messages = messages, draft = draft,
            trainingDays = draft?.days?.filter { it.isTrainingDay }?.mapTo(mutableSetOf()) { it.epochDay }
                ?: current.trainingDays,
            error = if (messages.lastOrNull()?.fromUser == true) "上次回复未完成" else null,
        )
    }

    fun updateInput(text: String) {
        _chat.update { it?.copy(input = text) }
    }

    fun send(text: String, freeInput: Boolean = true) {
        val state = _chat.value ?: return
        if (state.sending || text.isBlank()) return
        // Free-form revisions can change a previous date selection. Quick replies retain it.
        requiredForReply = confirmedTraining.takeUnless { freeInput && state.draft != null }
        queueMessage(state, text)
    }

    fun selectTrainingDays(dates: Set<Long>) {
        val state = _chat.value ?: return
        if (state.sending || dates.any { it !in state.context.range.days }) return
        confirmedTraining = dates.toSet()
        requiredForReply = confirmedTraining
        val updated = state.copy(trainingDays = dates.toSet())
        val list = dates.sorted().joinToString("、") { LocalDate.ofEpochDay(it).toString() }
        queueMessage(updated, if (list.isEmpty()) "这段时间没有训练日。" else "我选定的训练日为 $list。")
    }

    private fun queueMessage(state: PlanChatState, text: String) {
        _chat.value = state.copy(
            messages = state.messages + PlanChatMessage(text.trim(), fromUser = true),
            input = if (text == state.input) "" else state.input,
            error = null,
        )
        retry()
    }

    fun retry() {
        val state = _chat.value ?: return
        val activeProvider = provider ?: return
        if (state.sending || state.messages.lastOrNull()?.fromUser != true) return
        val trainingConstraint = requiredForReply
        _preview.value = ""
        _chat.value = state.copy(sending = true, error = null)
        replyJob = viewModelScope.launch {
            try {
                val settings = repository.settings.first()
                require(settings.isRecognitionConfigured) { "请先配置识别 API，再重试回复" }
                val preset = settings.activePreset
                require(preset.id == activeProvider.id && preset.baseUrl == activeProvider.baseUrl) {
                    "识别服务已切换，请为当前服务开启新对话"
                }
                val range = state.context.range
                val lastDraftIndex = state.messages.indexOfLast { it.draft != null }
                val history = state.messages.mapIndexed { index, message ->
                    message.fromUser to message.modelText(includeDraft = index == lastDraftIndex)
                }
                val summary = state.context.summary()
                val dayCount = range.days.last - range.days.first + 1
                val job = coroutineContext[Job]!!
                suspend fun request(messages: List<Pair<Boolean, String>>): String {
                    _preview.value = ""
                    return complete?.invoke(preset, summary, messages, dayCount)
                        ?: foodApp.recognitionClient.completeTargetPlanChat(preset, summary, messages, dayCount,
                            onPreview = if (streamReplies) { value ->
                                if (job.isActive) _preview.value = value
                            } else null)
                }
                val reply = try {
                    parseTargetPlanReply(request(history), range, trainingConstraint)
                } catch (_: TargetPlanReplyFormatException) {
                    ensureActive()
                    val retryMessage = history.last().second +
                        "\n\n请重新回答上面的请求。直接返回一个完整的 JSON 对象，说明写在 reply 字段中。"
                    val retryHistory = history.dropLast(1) + (true to retryMessage)
                    parseTargetPlanReply(request(retryHistory), range, trainingConstraint)
                }
                ensureActive()
                val previous = state.draft
                val updated = reply.draft
                if (previous != null && updated != null) {
                    checkCalorieRevision(state.messages.last().text, previous, updated)
                }
                val training = reply.draft?.days?.filter { it.isTrainingDay }?.mapTo(mutableSetOf()) { it.epochDay }
                if (confirmedTraining != null && training != null) confirmedTraining = training
                _chat.update {
                    it?.copy(sending = false, draft = if (reply.question != null) previous else updated,
                        trainingDays = training ?: it.trainingDays,
                        messages = it.messages + PlanChatMessage(reply.text, false, reply.question, reply.draft))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                _chat.update { it?.copy(sending = false, error = error.message ?: "生成失败，请重试") }
            } finally {
                if (replyJob == coroutineContext[Job]) _preview.value = ""
            }
        }
    }

    fun cancelReply() {
        replyJob?.cancel()
        _preview.value = ""
        _chat.update { state ->
            state?.takeIf { it.sending }?.copy(sending = false, error = "已取消生成，可重试回复") ?: state
        }
    }

    fun parsePastedPlan(text: String) {
        pastedPlan = text
        importedDraft = TargetPlanJson.parse(text)
    }

    fun prepareExport(range: TargetPlanRange, includeProfile: Boolean, onReady: () -> Unit) = perform {
        exportedMarkdown = loadContext(range, includeProfile, repository.settings.first()).markdown()
        onReady()
    }

    fun saveExport(uri: Uri, text: String) = perform {
        withContext(Dispatchers.IO) {
            foodApp.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(text)
            } ?: error("无法写入所选文件")
        }
        _message.value = "计划资料已保存"
    }

    fun shareExport(text: String, onReady: (Uri) -> Unit) = perform {
        val uri = withContext(Dispatchers.IO) {
            val directory = File(foodApp.cacheDir, "target-plan").apply { mkdirs() }
            val file = File.createTempFile("饮食计划资料-", ".md", directory)
            file.writeText(text, Charsets.UTF_8)
            FileProvider.getUriForFile(foodApp, "${foodApp.packageName}.fileprovider", file)
        }
        onReady(uri)
    }

    fun apply(draft: TargetPlanDraft, overwrite: Map<Long, SavedTargetDay>, enable: Boolean, onSaved: () -> Unit) =
        perform {
            repository.applyTargetPlan(draft, overwrite, enable)
            onSaved()
        }

    fun saveDay(day: PlannedTargetDay, onSaved: () -> Unit) = perform {
        repository.saveTargetPlanDay(day)
        onSaved()
    }

    fun removeDay(epochDay: Long, onRemoved: () -> Unit) = perform {
        repository.removeTargetPlanDay(epochDay)
        onRemoved()
    }

    fun setEnabled(enabled: Boolean) = perform {
        repository.setTargetPlanEnabled(enabled)
    }

    private suspend fun loadContext(range: TargetPlanRange, includeProfile: Boolean, settings: AppSettings): TargetPlanContext {
        val today = LocalDate.now()
        val logs = foodApp.foodLogRepository.readRange(today.minusDays(PlanIntakeDays - 1L).toEpochDay(), today.toEpochDay())
        return TargetPlanContext(range, today, settings, logs, includeProfile)
    }

    private fun perform(block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        clearMessage()
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _message.value = error.message ?: "操作失败，请重试"
            } finally {
                _busy.value = false
            }
        }
    }
}

// A follow-up question keeps the prior draft as context, never as a new result.
internal fun checkCalorieRevision(text: String, before: TargetPlanDraft, after: TargetPlanDraft) {
    val request = text.replace(" ", "")
    if (!Regex("热量|卡路里|大卡|千卡|kcal", RegexOption.IGNORE_CASE).containsMatchIn(request)) return
    if (!Regex("改|调整|设为|降到|升到|增加|减少|提高|降低").containsMatchIn(request)) return
    val target = Regex("""(?:改成|改为|改到|调整到|调整为|设为|降到|升到)([0-9]{3,4})(?![0-9])""")
        .find(request)?.groupValues?.get(1)?.toFloat()
    val old = before.days.associate { it.epochDay to it.caloriesKcal }
    val changed = after.days.any { old[it.epochDay] != it.caloriesKcal }
    val matches = when {
        target == null -> changed
        Regex("每天|每日|全部|所有").containsMatchIn(request) -> after.days.all { it.caloriesKcal == target }
        else -> after.days.any { it.caloriesKcal == target && old[it.epochDay] != target } ||
            old.values.all { it == target } && after.days.all { it.caloriesKcal == target }
    }
    require(matches) {
        "助手未按要求更新热量，上一份草案已保留，请重试"
    }
}
