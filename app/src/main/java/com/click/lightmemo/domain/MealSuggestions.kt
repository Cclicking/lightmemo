package com.click.lightmemo.domain

import java.time.LocalDate
import kotlin.math.abs
import kotlinx.serialization.Serializable

internal data class MealSuggestion(
    val key: String, val day: Long, val foods: List<FoodLog>, val minute: Int, val baseScore: Double,
) {
    val meal = foods.first().mealType
    val names = foods.map { normalizeFoodName(it.name) }
    fun distance(now: Int) = abs(now - minute).let { minOf(it, 1440 - it) }
}

@Serializable
internal data class Exposure(
    val day: Long, val meal: MealType, val names: List<String>, val since: Long, val lastId: Long,
)

@Serializable
internal data class MealFeedback(
    val exposure: Exposure? = null,
    val blocked: Boolean = false,
    val misses: Int = 0,
    val lastDay: Long = 0,
    val resumeDay: Long = 0,
    val hits: Int = 0,
    val trials: Int = 0,
) {
    fun settle(today: Long, logs: List<FoodLog>): MealFeedback {
        val seen = exposure ?: return this
        if (seen.day >= today) return this
        val cleared = copy(exposure = null)
        val recorded = logs.filter { it.dateEpochDay == seen.day && it.mealType == seen.meal &&
            it.createdAtMillis >= seen.since && it.id > seen.lastId }
        if (recorded.isEmpty()) return cleared
        val names = recorded.map { normalizeFoodName(it.name) }.toMutableList()
        val matched = seen.names.count { names.remove(it) }
        if (matched in 1 until seen.names.size) return cleared
        val hit = matched == seen.names.size
        val count = when {
            hit -> 0
            seen.day - lastDay > 30 -> 1
            else -> misses + 1
        }
        return cleared.copy(
            misses = if (count >= 5) 0 else count, lastDay = seen.day,
            resumeDay = if (count >= 5) seen.day + 15 else 0,
            hits = hits + if (hit) 1 else 0, trials = trials + 1,
        )
    }
}

private data class Gate(val days: Int, val share: Double, val recent: Int, val grams: Double, val kcal: Double)

private fun List<Double>.median(): Double {
    val v = sorted()
    return (v[(size - 1) / 2] + v[size / 2]) / 2
}

// Bound every observation, not just the average, before allowing one-tap logging.
private fun List<Double>.stable(limit: Double): Boolean {
    val center = median()
    return center > 0 && all { abs(it - center) <= center * limit }
}

private fun FoodLog.reliable() = grams > 0 && nutrition.caloriesKcal > 0 &&
    components.none { it.needsConfirmation || it.needsCalorieConfirmation ||
        it.weightMaxG - it.weightMinG > it.estimatedWeightG * .6 || it.confidence < .6 }

private fun FoodLog.signature() = listOf(normalizeFoodName(name),
    components.map { normalizeFoodName(it.name) }.sorted()).toString()

private fun FoodLog.portion(weight: Double): FoodLog {
    val ratio = weight / grams
    return copy(id = 0, grams = weight, nutrition = nutrition * ratio, imageUri = null,
        note = null, mealTags = emptyList(), components = components.map {
            it.copy(estimatedWeightG = it.estimatedWeightG * ratio,
                weightMinG = it.weightMinG * ratio, weightMaxG = it.weightMaxG * ratio)
        })
}

internal fun habitualMeals(logs: List<FoodLog>, today: Long): List<MealSuggestion> = buildList {
    val weekend = LocalDate.ofEpochDay(today).dayOfWeek.value >= 6
    val history = logs.filter { it.dateEpochDay in today - 30 until today }
    for ((meal, entries) in history.groupBy { it.mealType }) {
        val gate = when (meal) {
            MealType.BREAKFAST -> Gate(5, .4, 2, .25, .2)
            MealType.SNACK -> Gate(5, .5, 2, .2, .15)
            else -> Gate(8, .6, 3, .2, .15)
        }
        val days = entries.groupBy { it.dateEpochDay }
        if (days.size < gate.days) continue
        val meals = days.values.filter { rows ->
            val times = rows.mapNotNull { it.mealMinuteOfDay }
            times.size == rows.size && times.max() - times.min() <= 60 && rows.all { it.reliable() }
        }.map { it.sortedBy(FoodLog::signature) }
        for ((signature, samples) in meals.groupBy { rows -> rows.map(FoodLog::signature) }) {
            val share = samples.size.toDouble() / days.size
            if (samples.size < gate.days || share < gate.share) continue
            val dates = samples.map { it.first().dateEpochDay }
            if (dates.count { it >= today - 7 } < gate.recent) continue
            if (!samples.map { rows -> rows.sumOf { it.nutrition.caloriesKcal } }.stable(gate.kcal)) continue
            val latest = samples.maxBy { it.first().dateEpochDay }
            val weights = latest.indices.map { i -> samples.map { it[i].grams } }
            if (!weights.all { it.stable(gate.grams) }) continue
            val minute = samples.map { rows -> rows.map { it.mealMinuteOfDay!!.toDouble() }.median() }.median().toInt()
            val similarDays = dates.count { (LocalDate.ofEpochDay(it).dayOfWeek.value >= 6) == weekend }
            val base = 35 * share + 25 * (1 - (today - dates.max()) / 30.0) + 15.0 * similarDays / samples.size
            add(MealSuggestion("$meal:$signature", today, latest.mapIndexed { i, food ->
                food.portion(weights[i].median())
            }, minute, base))
        }
    }
}
