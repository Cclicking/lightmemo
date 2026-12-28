package com.click.lightmemo.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.click.lightmemo.data.*
import com.click.lightmemo.domain.*
import com.click.lightmemo.ui.screens.*
import com.click.lightmemo.ui.secondary.CalorieTargetActivity
import com.click.lightmemo.ui.theme.FoodTheme
import com.click.lightmemo.viewmodel.StatsViewModel
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(AndroidJUnit4::class)
class AssistantGalleryTest {
    @Test fun captureAssistantCards() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(app, CalorieTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalorieTargetActivity
        val start = LocalDate.of(2026, 12, 21)
        val day = start.plusDays(6).toEpochDay()
        val plan = TargetPlanDraft(1, start.toString(), start.plusDays(6).toString(), (0..6).map {
            PlannedTargetDay(start.plusDays(it.toLong()).toString(), if (it in listOf(0,2,4)) "训练日" else "休息日",
                1850f, 100f, 60f, 227f)
        })
        val settings = AppSettings(targetPlan = TargetPlanSchedule(
            plan.days.associate { it.epochDay to SavedTargetDay(it, false) }, mapOf(day - 6 to true)))
        val state = StatsViewModel.StatsUiState(targetSettings = settings)
        val food = DefaultPresetFoods
        val draft = requireNotNull(presetDraft("米饭150克，鸡胸肉120克", food, MealType.LUNCH))
        val dish = PresetFood(name = "鸡肉蔬菜饭", defaultGrams = 350.0, portionLabel = "一份",
            nutrition = Nutrition(486.0, 33.0, 57.0, 14.0))
        val logs = listOf(1720, 1840, 1760, 1910, 1790, 1870, 1710).flatMapIndexed { i, total ->
            val lunch = when (i) { 6 -> 568.0; 5 -> 652.0; else -> 600.0 }
            listOf(FoodLog(name = "鸡肉饭", mealType = MealType.LUNCH, grams = 350.0,
                nutrition = Nutrition(lunch, 36.0, 70.0, 16.0), dateEpochDay = day - 6 + i),
                FoodLog(name = "晚餐", mealType = MealType.DINNER, grams = 600.0,
                    nutrition = Nutrition(total - lunch, 42.0, 150.0, 41.0), dateEpochDay = day - 6 + i))
        }
        val q = AssistantQuery(QueryKind.STATS, day, day)
        val date = LocalDate.ofEpochDay(day + 1)
        val dinner = requireNotNull(assistantQuery("昨天晚餐怎么样", date))
        val whole = requireNotNull(assistantQuery("昨天全天热量", date, dinner))
        val cards = linkedMapOf(
            "03-suggestion" to QueryCard(q.copy(kind = QueryKind.DISH, meal = MealType.LUNCH), dish.name, emptyList(), dish),
            "04-stats" to statsCard(whole, state, logs),
            "05-gap" to reportCard(reportQuery(QueryKind.GAP, day), state, logs, day),
            "06-plan-progress" to reportCard(reportQuery(QueryKind.EXECUTION, day), state, logs, day),
            "08-compare" to reportCard(reportQuery(QueryKind.COMPARE, day), state, logs, day),
            "09-week" to reportCard(reportQuery(QueryKind.WEEK, day), state, logs, day),
            "10-balance" to QueryCard(q.copy(kind = QueryKind.REMAINING), "饮食统计", emptyList(),
                intake = IntakeSummary(Nutrition(1710.0,78.0,220.0,57.0), target = 1850, within = 1, balance = 140)),
            "11-history" to statsCard(q.copy(kind = QueryKind.HISTORY), state, listOf(
                FoodLog(name = "鸡蛋", grams = 50.0, nutrition = Nutrition(72.0), mealType = MealType.BREAKFAST, dateEpochDay = day),
                FoodLog(name = "鸡肉蔬菜饭", grams = 350.0, nutrition = Nutrition(486.0), mealType = MealType.LUNCH, dateEpochDay = day),
                FoodLog(name = "米饭", grams = 150.0, nutrition = Nutrition(174.0), mealType = MealType.DINNER, dateEpochDay = day),
                FoodLog(name = "三文鱼", grams = 120.0, nutrition = Nutrition(250.0), mealType = MealType.DINNER, dateEpochDay = day),
            ))
        )
        try {
            val selection = mutableStateOf("")
            val position = AtomicReference<Rect>()
            val layout = AtomicReference(CountDownLatch(1))
            instrumentation.runOnMainSync {
                activity.setContent {
                    FoodTheme {
                        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background),
                            contentAlignment = Alignment.Center) {
                            val name = selection.value
                            if (name.isNotEmpty()) key(name) {
                                Column(Modifier.fillMaxWidth().onGloballyPositioned {
                                    val pos = it.positionOnScreen()
                                    val x = pos.x.roundToInt()
                                    val y = pos.y.roundToInt()
                                    position.set(Rect(x, y, x + it.size.width, y + it.size.height))
                                    layout.get().countDown()
                                }.padding(16.dp)) {
                                    when (name) {
                                        "01-meal" -> DraftCard(draft, true, {})
                                        "02-plan" -> AssistantPlanCard(plan, {})
                                        "07-swap" -> ReplacementCard(draft.items.first(), replacements(draft.items.first(), food).first(), true, {})
                                        "12-before" -> AssistantMealCard("鸡蛋2个，牛奶250毫升", true, true, {})
                                        else -> AssistantQueryCard(cards.getValue(name), true, false, false,
                                            {}, {}, {}, {}, {})
                                    }
                                }
                            }
                        }
                    }
                }
            }
            for (name in listOf("01-meal", "02-plan", "07-swap", "12-before") + cards.keys) {
                val latch = CountDownLatch(1)
                instrumentation.runOnMainSync { layout.set(latch); selection.value = name }
                check(latch.await(8, TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
                instrumentation.uiAutomation.waitForIdle(350, 4000)
                android.os.SystemClock.sleep(1250)
                val screen = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                val rect = position.get()
                val image = Bitmap.createBitmap(screen, rect.left, rect.top, rect.width(), rect.height())
                File(app.cacheDir, "$name.png").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                image.recycle()
                screen.recycle()
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
