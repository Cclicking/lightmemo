package com.click.lightmemo.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.AppSettings
import com.click.lightmemo.data.TargetPlanDraft
import com.click.lightmemo.data.TargetPlanJson
import com.click.lightmemo.data.TargetPlanRange
import com.click.lightmemo.data.TargetPlanSchedule
import com.click.lightmemo.data.planFormatExample
import com.click.lightmemo.network.parseTargetPlanReply
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = FoodApp::class)
class TargetPlanWorkflowTest {
    @Test fun calorieChangeMustReachTheDraft() {
        val sample = planFormatExample(LocalDate.now())
        fun at(kcal: Float) = sample.copy(days = sample.days.map { it.copy(caloriesKcal = kcal) })
        val input = "把热量从2000改为1800大卡"
        assertTrue(runCatching { checkCalorieRevision(input, at(2000f), at(2000f)) }.isFailure)
        checkCalorieRevision(input, at(2000f), at(1800f))
        assertEquals(1800f, TargetPlanJson.parse(TargetPlanJson.encode(at(1800f))).days.first().caloriesKcal)
    }

    @Test fun malformedPlanRepliesRetryOnceAndKeepThePreviousDraftUntilAValidReply() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        val repo = app.settingsRepository
        repo.updateActiveApiKey("test-key")
        val savedPlan = repo.settings.first().targetPlan
        val date = LocalDate.now().plusDays(1)
        val range = TargetPlanRange(date, date)
        val original = planFormatExample(date)
        val revised = original.copy(days = listOf(original.days.single().copy(caloriesKcal = 2200f)))
        val option = "增肌速度？：温和增肌"
        fun reply(draft: TargetPlanDraft) = """{"reply":"已制定计划","draft":${TargetPlanJson.encode(draft)}}"""
        val requests = mutableListOf<List<Pair<Boolean, String>>>()
        Dispatchers.setMain(Dispatchers.Unconfined)
        val vm = TargetPlanViewModel(app) { _, _, history, _ ->
            requests += history
            when (requests.size) {
                1 -> reply(original)
                2 -> """{"reply":"确认目标","question":{"prompt":"增肌速度？","options":"温和增肌"}}"""
                3 -> """{"reply":"确认目标","question":{"prompt":"增肌速度？","options":["温和增肌"]}}"""
                4 -> """{"reply":"已调整","draft":{"""
                5 -> reply(revised)
                6 -> "   "
                7 -> """{"reply":"已调整","draft":[]}"""
                8 -> reply(original)
                else -> error("意外的模型请求")
            }
        }
        try {
            withTimeout(15_000) {
                vm.startChat(range) {}
                vm.busy.first { !it }
                vm.send("制定增肌计划")
                assertEquals(original, vm.chat.first { it?.sending == false }!!.draft)
                vm.send("问我几个问题")
                val questionState = vm.chat.first { it?.sending == false }!!
                assertEquals(3, requests.size)
                assertNull(questionState.error)
                assertEquals(original, questionState.draft)
                assertEquals(listOf("温和增肌"), questionState.messages.last().question?.options)
                assertEquals(1, questionState.messages.count { it.question != null })
                vm.send(option, freeInput = false)
                val recovered = vm.chat.first { it?.sending == false }!!
                assertNull(recovered.error)
                assertEquals(revised, recovered.draft)
                assertEquals(1, recovered.messages.count { it.fromUser && it.text == option })
                assertEquals(option, requests[3].last().second)
                val retryHistory = requests[4]
                assertEquals(requests[3].dropLast(1), retryHistory.dropLast(1))
                assertTrue(retryHistory.last().second.startsWith(option) && retryHistory.last().second.contains("JSON"))
                val assistantHistory = retryHistory.filterNot { it.first }.map { parseTargetPlanReply(it.second, range, null) }
                assertEquals(original, assistantHistory.first().draft)
                assertEquals(listOf("温和增肌"), assistantHistory.last().question?.options)

                vm.send("重新生成")
                val failed = vm.chat.first { it?.sending == false }!!
                assertEquals(7, requests.size)
                assertTrue(failed.error.orEmpty().contains("请重试"))
                assertEquals(revised, failed.draft)
                assertEquals("重新生成", failed.messages.last().text)
                vm.retry()
                val retried = vm.chat.first { it?.sending == false }!!
                assertEquals(8, requests.size)
                assertEquals("重新生成", requests.last().last().second)
                assertEquals(original, retried.draft)
                assertNull(retried.error)
                assertEquals(savedPlan, repo.settings.first().targetPlan)
            }
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun calendarAnswersRevisionsAndCancellationStayInDraftUntilConfirmation() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<FoodApp>()
        val repo = app.settingsRepository
        repo.updateActiveApiKey("test-key")
        repo.savePersonalProfile(AppSettings(heightCm = 172f, weightKg = 67f, ageYears = 31))
        val first = LocalDate.now().plusDays(1)
        val range = TargetPlanRange(first, first.plusDays(13))
        val training = first.plusDays(2)
        val example = planFormatExample(first)
        val generated = example.copy(endDate = range.end.toString(), days = List(14) { index ->
            val date = first.plusDays(index.toLong())
            example.days.single().copy(date = date.toString(), label = if (date == training) "训练日" else "休息日")
        })
        val secondWednesday = training.plusWeeks(1)
        val revised = generated.copy(days = generated.days.map {
            if (it.date == training.toString()) it.copy(label = "休息日")
            else if (it.date == secondWednesday.toString()) it.copy(label = "训练日")
            else it
        })
        val wrong = generated.copy(days = generated.days.map { it.copy(label = "休息日") })
        fun reply(draft: TargetPlanDraft) = """{"reply":"已给出逐日方案","draft":${TargetPlanJson.encode(draft)}}"""
        var calls = 0
        val startedRevision = CompletableDeferred<Unit>()
        Dispatchers.setMain(Dispatchers.Unconfined)
        val vm = TargetPlanViewModel(app) { preset, summary, messages, dayCount ->
            assertEquals("test-key", preset.apiKey)
            assertEquals(14L, dayCount)
            assertFalse(summary.contains("test-key"))
            assertTrue(summary.contains("172.0 cm"))
            assertTrue(summary.contains("空白") || summary.contains("摄入未知"))
            assertEquals(true, messages.last().first)
            when (++calls) {
                1 -> """{"reply":"训练日可以多安排一些热量。","question":{"prompt":"哪些日期训练？","selectTrainingDays":true}}"""
                2 -> {
                    assertTrue(messages.last().second.contains(training.toString()))
                    reply(wrong)
                }
                3 -> reply(generated)
                4 -> {
                    startedRevision.complete(Unit)
                    awaitCancellation()
                }
                5 -> {
                    assertTrue(messages.any { (_, text) -> text.contains("\"caloriesKcal\"") })
                    reply(revised)
                }
                else -> error("意外的模型请求")
            }
        }
        try {
            withTimeout(15_000) {
                vm.startChat(range) {}
                vm.busy.first { !it }
                assertTrue(vm.chat.value!!.context.includesProfile)
                vm.updateInput("训练日想多吃一点")
                vm.send("训练日想多吃一点")
                assertTrue(vm.chat.first { it?.sending == false }!!.messages.last().question!!.selectTrainingDays)
                vm.selectTrainingDays(setOf(training.toEpochDay()))
                assertTrue(vm.chat.first { it?.sending == false }!!.error.orEmpty().contains("训练日与已选日期不一致"))
                assertNull(vm.chat.value!!.draft)
                vm.retry()
                assertEquals(generated, vm.chat.first { it?.sending == false }!!.draft)
                assertEquals(setOf(training.toEpochDay()), vm.chat.value!!.trainingDays)
                assertEquals(TargetPlanSchedule(), repo.settings.first().targetPlan)
                vm.updateInput("改到第二周，第一周那天休息")
                vm.send("改到第二周，第一周那天休息")
                startedRevision.await()
                assertTrue(vm.chat.value!!.sending)
                vm.cancelReply()
                assertFalse(vm.chat.value!!.sending)
                assertTrue(vm.chat.value!!.messages.last().text.contains("第二周"))
                assertEquals(generated, vm.chat.value!!.draft)
                vm.retry()
                assertEquals(revised, vm.chat.first { it?.sending == false }!!.draft)
                assertEquals(TargetPlanSchedule(), repo.settings.first().targetPlan)
                val pasted = TargetPlanJson.parse("修订后的计划\n```json\n${TargetPlanJson.encode(revised)}\n```")
                assertEquals(revised, pasted)
                vm.apply(pasted, emptyMap(), enable = true) {}
                vm.busy.first { !it }
                val saved = repo.settings.first().targetPlan
                assertEquals(14, saved.days.size)
                assertEquals("休息日", saved.activeDay(training.toEpochDay())?.label)
                assertEquals("训练日", saved.activeDay(secondWednesday.toEpochDay())?.label)
                assertTrue(app.foodLogRepository.readRange(first.toEpochDay(), range.end.toEpochDay()).isEmpty())
            }
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
