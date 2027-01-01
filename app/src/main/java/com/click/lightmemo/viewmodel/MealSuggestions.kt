package com.click.lightmemo.viewmodel

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.click.lightmemo.domain.*
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.suggestionStore by preferencesDataStore("meal_suggestions")
private val historyKey = stringPreferencesKey("feedback")
private val json = Json { ignoreUnknownKeys = true }

internal class MealSuggestions(private val context: Context) {
    private val mutex = Mutex()
    private var previous: List<FoodLog>? = null
    @Volatile private var cached = emptyList<MealSuggestion>()

    fun cachedForToday(): List<MealSuggestion> {
        val minute = LocalTime.now().toSecondOfDay() / 60
        val today = LocalDate.now().toEpochDay()
        return cached.filter { it.day == today && it.distance(minute) <= 60 }
    }

    private var patterns = emptyList<MealSuggestion>()
    private var day = -1L
    private var feedback: Map<String, MealFeedback>? = null
    private val chosen = mutableMapOf<MealType, String>()

    private suspend fun update(transform: (String, MealFeedback) -> MealFeedback, key: String? = null) {
        val prefs = context.suggestionStore
        val result = prefs.edit { data ->
            val old = data[historyKey]?.let { json.decodeFromString<Map<String, MealFeedback>>(it) }.orEmpty()
            val next = old.toMutableMap()
            if (key != null) next.putIfAbsent(key, MealFeedback())
            next.replaceAll { k, v -> transform(k, v) }
            if (next != old) data[historyKey] = json.encodeToString(next)
        }
        feedback = result[historyKey]?.let { json.decodeFromString<Map<String, MealFeedback>>(it) }.orEmpty()
    }

    suspend fun expose(item: MealSuggestion, since: Long, lastId: Long) = mutex.withLock {
        update({ key, f ->
            if (key != item.key || f.exposure != null || f.blocked) f
            else f.copy(exposure = Exposure(item.day, item.meal, item.names, since, lastId))
        }, item.key)
    }

    suspend fun dismiss(item: MealSuggestion, forever: Boolean, next: String?) = mutex.withLock {
        update({ key, f ->
            if (key == item.key) f.copy(blocked = forever, exposure = null) else f
        }, item.key)
        cached = cached.filterNot { it.key == item.key }
        if (next != null) chosen[item.meal] = next else chosen.remove(item.meal)
    }

    suspend fun candidates(entries: Map<Long, List<FoodLog>>): List<MealSuggestion> = mutex.withLock {
        val today = LocalDate.now().toEpochDay()
        val now = LocalTime.now().toSecondOfDay() / 60
        val history = (today - 30 until today).flatMap { entries[it].orEmpty() }
        if (day != today || feedback == null) {
            update({ _, f -> f.settle(today, history) })
            chosen.clear()
        }
        if (today != day || previous != history) {
            patterns = habitualMeals(history, today)
            previous = history
            day = today
        }
        val taken = entries[today].orEmpty().map { it.mealType }.toSet()
        val scores = feedback.orEmpty()
        val active = patterns.groupBy { it.meal }.mapValues { (meal, options) ->
            options.find { it.key == chosen[meal] || scores[it.key]?.exposure?.day == today }
        }
        val ranked = patterns.filter {
            val f = scores[it.key] ?: MealFeedback()
            (active[it.meal]?.distance(now) ?: 0) <= 60 && !f.blocked && today >= f.resumeDay && it.meal !in taken && it.distance(now) <= 60
        }.sortedByDescending {
            val f = scores[it.key] ?: MealFeedback()
            it.baseScore + 15 * (1 - it.distance(now) / 60.0) + 10.0 * (f.hits + 1) / (f.trials + 2)
        }
        val meal = ranked.firstOrNull()?.meal
        if (meal == null) {
            cached = emptyList()
            return@withLock cached
        }
        val same = ranked.filter { it.meal == meal }
        val first = same.find { it.key == chosen[meal] || scores[it.key]?.exposure?.day == today } ?: same.first()
        chosen[meal] = first.key
        cached = listOf(first) + (same - first)
        cached
    }
}
