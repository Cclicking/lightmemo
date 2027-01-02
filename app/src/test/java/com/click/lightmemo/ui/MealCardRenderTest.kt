package com.click.lightmemo.ui

import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import top.yukonga.miuix.kmp.basic.Scaffold
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.click.lightmemo.FoodApp
import com.click.lightmemo.domain.*
import com.click.lightmemo.ui.screens.*
import com.click.lightmemo.ui.theme.FoodTheme
import com.click.lightmemo.viewmodel.*
import java.io.File
import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.*
import java.time.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [32], qualifiers = "zh-rCN-w412dp-h820dp-xhdpi", application = FoodApp::class)
class MealCardRenderTest {
    @Test fun render() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val activity = controller.get()
        val app = activity.application as FoodApp
        val today = LocalDate.now().toEpochDay()
        val vm = TodayViewModel(app)
        val minute = LocalTime.now().toSecondOfDay() / 60
        val foods = listOf("鸡蛋" to Nutrition(150.0, 13.0, 1.0, 10.0), "纯牛奶" to Nutrition(125.0, 7.0, 10.0, 6.0), "全麦面包" to Nutrition(140.0, 5.0, 27.0, 2.0))
        runBlocking {
            val weekend = LocalDate.ofEpochDay(today).dayOfWeek.value >= 6
            val offsets = (1..30).filter { (LocalDate.ofEpochDay(today - it).dayOfWeek.value >= 6) == weekend }
                .take(if (weekend) 8 else 11)
            app.foodLogRepository.insertAll(offsets.flatMapIndexed { index, n ->
                if (index % 2 == 1) return@flatMapIndexed listOf(FoodLog(name = "燕麦粥", mealType = MealType.BREAKFAST,
                    grams = 250.0, nutrition = Nutrition(210.0, 7.0, 36.0, 4.0), dateEpochDay = today - n, mealMinuteOfDay = (minute + 45) % 1440))

                foods.map { (name, kcal) -> FoodLog(name = name, mealType = MealType.BREAKFAST, grams = when (name) { "鸡蛋" -> 100.0; "纯牛奶" -> 250.0; else -> 60.0 },
                    nutrition = kcal, dateEpochDay = today - n, mealMinuteOfDay = minute) }
            })
        }
        val settings = SettingsViewModel(app)
        val showSettings = mutableStateOf(false)
        var held = false
        val haptics = object : androidx.compose.ui.hapticfeedback.HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) {
                held = true
            }
        }
        activity.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
                androidx.compose.ui.platform.LocalHapticFeedback provides haptics,
            ) {
                FoodTheme {
                    Scaffold(modifier = Modifier.fillMaxSize()) {
                        if (showSettings.value) {
                            AppearanceSettingsScreen(settings, PaddingValues(0.dp), null, rememberLazyListState())
                        } else TodayScreen(vm, PaddingValues(0.dp), null, rememberLazyListState(), AddFoodUiState(),
                            false, false, onShowDatePicker = {}, onDismissDatePicker = {}, onAddClick = {})
                    }
                }
            }
        }
        val view = activity.window.decorView
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(160))
        controller.windowFocusChanged(true)
        fun capture(name: String) {
            repeat(70) {
                Thread.sleep(12)
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            }
            fun invalidate(v: android.view.View) {
                v.invalidate()
                v.requestLayout()
                if (v is android.view.ViewGroup) repeat(v.childCount) { invalidate(v.getChildAt(it)) }
            }
            invalidate(view)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        capture("suggestion")
        val choice = vm.suggestions.cachedForToday().first()
        assertEquals(415.0, choice.foods.sumOf { it.nutrition.caloriesKcal }, .01)
        runBlocking {
            app.foodLogRepository.insertAll(listOf(FoodLog(name = "拿铁", mealType = MealType.SNACK, grams = 240.0,
                nutrition = Nutrition(120.0, 6.0, 12.0, 5.0), dateEpochDay = today, mealMinuteOfDay = minute)))
        }
        capture("with-record")
        assertEquals(choice, vm.suggestions.cachedForToday().first())
        val clock = LocalDate.ofEpochDay(today).atStartOfDay().plusMinutes(minute.toLong())
        vm.refreshClock(clock.withHour((clock.hour + 6) % 24))
        capture("outside-window")
        assertTrue(vm.suggestions.cachedForToday().isEmpty())
        vm.refreshClock(clock)
        capture("back-in-window")
        assertEquals(choice, vm.suggestions.cachedForToday().first())
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        fun press(x: Float, y: Float, duration: Long) {
            val start = SystemClock.uptimeMillis()
            fun send(action: Int) {
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
                view.dispatchTouchEvent(event)
                event.recycle()
            }
            send(MotionEvent.ACTION_DOWN)
            repeat((duration / 20).toInt()) { Thread.sleep(20); looper.idleFor(Duration.ofMillis(20)) }
            send(MotionEvent.ACTION_UP)
        }
        press(210f, 820f, 800)
        assertTrue(held)
        capture("menu")
        val directory = File("build/screenshots")
        assertFalse(File(directory, "menu.png").readBytes().contentEquals(File(directory, "with-record.png").readBytes()))
        activity.onBackPressedDispatcher.onBackPressed()
        looper.idleFor(Duration.ofMillis(650))
        press(620f, 846f, 60)
        press(620f, 846f, 60)
        capture("undo")
        assertEquals(3, vm.undo.value!!.after.size)
        assertEquals(4, vm.uiState.value.entries.size)
        val saved = vm.uiState.value.entries
        val addition = vm.undo.value!!
        vm.deleteSelected(addition.after.map { it.id })
        capture("delete")
        assertEquals(1, vm.uiState.value.entries.size)
        vm.undoAction(addition)
        assertEquals(3, vm.undo.value!!.before.size)
        press(536f, 1556f, 60)
        capture("restored-meal")
        assertNull(vm.undo.value)
        assertEquals(saved.toSet(), vm.uiState.value.entries.toSet())
        vm.importSelected(listOf(saved.first().id))
        capture("repeat")
        assertEquals(5, vm.uiState.value.entries.size)
        vm.undoAction(vm.undo.value!!)
        capture("restored-copy")
        assertEquals(saved.toSet(), vm.uiState.value.entries.toSet())
        vm.deleteSelected(addition.after.map { it.id })
        capture("restored")
        assertEquals("拿铁", vm.uiState.value.entries.single().name)
        val snack = vm.uiState.value.entries.single()
        vm.delete(snack.id)
        capture("single-delete")
        assertEquals(listOf(snack), vm.undo.value!!.before)
        looper.idleFor(Duration.ofMillis(6800))
        assertNotNull(vm.undo.value)
        looper.idleFor(Duration.ofMillis(1500))
        assertNull(vm.undo.value)
        showSettings.value = true
        capture("settings")
        controller.pause().stop().destroy()
    }
}
