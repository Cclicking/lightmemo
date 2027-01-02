package com.click.lightmemo.domain

import java.time.LocalDate
import kotlin.math.abs
import kotlinx.serialization.Serializable

internal data class MealSuggestion(
    val key: String, val day: Long, val foods: List<FoodLog>, val minute: Int, val baseScore: Double,
) {
    val meal = foods.first().mealType
    val names = foods.map { normalizeFoodName(it.name) }
    fun conflicts(logs: List<FoodLog>) = logs.any { it.conflictsWithSuggestion(day, meal, names, minute) }
    fun distance(now: Int) = abs(now - minute).let { minOf(it, 1440 - it) }
}

internal fun FoodLog.conflictsWithSuggestion(day: Long, meal: MealType, names: List<String>, minute: Int): Boolean {
    if (dateEpochDay != day || mealType != meal) return false
    if (meal != MealType.SNACK || normalizeFoodName(name) in names) return true
    val time = mealMinuteOfDay ?: return true
    return abs(time - minute) <= 60
}

@Serializable
internal data class Exposure(
    val day: Long, val meal: MealType, val names: List<String>, val since: Long, val lastId: Long,
    val minute: Int? = null,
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
            it.createdAtMillis >= seen.since && it.id > seen.lastId &&
            (seen.meal != MealType.SNACK || seen.minute == null ||
                it.mealMinuteOfDay?.let { time -> abs(time - seen.minute) <= 60 } == true) }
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

private fun FoodLog.period(): Int = when {
    mealType != MealType.SNACK -> 0
    mealMinuteOfDay == null -> -1
    mealMinuteOfDay < 11 * 60 -> 0
    mealMinuteOfDay < 18 * 60 -> 1
    else -> 2
}

private fun FoodLog.reliable() = grams > 0 && nutrition.caloriesKcal > 0 &&
    components.none { it.needsConfirmation || it.needsCalorieConfirmation ||
        it.weightMaxG - it.weightMinG > it.estimatedWeightG * .6 || it.confidence < .6 }

private fun FoodLog.signature() = listOf(normalizeFoodName(name),
    components.map { normalizeFoodName(it.name) }.sorted().let { names ->
        // Newer single-item records can wrap the same food in a component.
        if (mealType in setOf(MealType.BREAKFAST, MealType.SNACK) &&
            names.singleOrNull() == normalizeFoodName(name)) emptyList() else names
    }).toString()

private fun snackSingles(days: Collection<List<FoodLog>>): List<List<FoodLog>> =
    days.flatMap { rows ->
        // Repeated servings on one day are ambiguous. Never combine or count them twice.
        rows.groupBy { normalizeFoodName(it.name) }.values.filter {
            val food = it.singleOrNull()
            food != null && food.mealMinuteOfDay != null && food.reliable()
        }
    }

private fun FoodLog.portion(weight: Double): FoodLog {
    val ratio = weight / grams
    return copy(id = 0, grams = weight, nutrition = nutrition * ratio, imageUri = null,
        note = null, mealTags = emptyList(), components = components.map {
            it.copy(estimatedWeightG = it.estimatedWeightG * ratio,
                weightMinG = it.weightMinG * ratio, weightMaxG = it.weightMaxG * ratio)
        })
}

// Older logs sometimes carry only a creation timestamp. Never use the time of a later backfill.
private fun FoodLog.withMealTime(): FoodLog? {
    if (mealMinuteOfDay != null) return this
    val created = java.time.Instant.ofEpochMilli(createdAtMillis).atZone(java.time.ZoneId.systemDefault())
    if (created.toLocalDate().toEpochDay() != dateEpochDay) return null
    return copy(mealMinuteOfDay = created.hour * 60 + created.minute)
}

private fun occasions(rows: List<FoodLog>, snack: Boolean): List<List<FoodLog>> {
    val timed = rows.map { it.withMealTime() ?: return emptyList() }.sortedBy { it.mealMinuteOfDay }
    val groups = mutableListOf<MutableList<FoodLog>>()
    for (row in timed) {
        val last = groups.lastOrNull()
        if (last == null || row.mealMinuteOfDay!! - last.first().mealMinuteOfDay!! > 60) {
            if (!snack && last != null) return emptyList()
            groups.add(mutableListOf(row))
        } else last.add(row)
    }
    return groups.filter { it.all(FoodLog::reliable) }.map { it.sortedBy(FoodLog::signature) }
}

private fun List<FoodLog>.energy() = sumOf { it.nutrition.caloriesKcal }
private fun List<FoodLog>.minute() = map { it.mealMinuteOfDay!!.toDouble() }.median().toInt()

private fun stableSamples(rows: List<List<FoodLog>>, gate: Gate): List<List<FoodLog>> {
    val kcal = rows.map { it.energy() }.median()
    val grams = rows.first().indices.map { i -> rows.map { it[i].grams }.median() }
    return rows.filter { sample ->
        abs(sample.energy() - kcal) <= kcal * gate.kcal &&
            sample.indices.all { abs(sample[it].grams - grams[it]) <= grams[it] * gate.grams }
    }
}

internal fun habitualMeals(logs: List<FoodLog>, today: Long): List<MealSuggestion> = buildList {
    val weekend = LocalDate.ofEpochDay(today).dayOfWeek.value >= 6
    val history = logs.filter { it.dateEpochDay in today - 30 until today }.map { it.withMealTime() ?: it }
    for (entries in history.groupBy { it.mealType to it.period() }.values) {
        val meal = entries.first().mealType
        val flexible = meal == MealType.BREAKFAST || meal == MealType.SNACK
        val period = entries.first().period()
        if (period < 0) continue
        val gate = when (meal) {
            MealType.BREAKFAST -> Gate(5, .4, 2, .25, .2)
            MealType.SNACK -> Gate(5, .5, 2, .2, .15)
            else -> Gate(8, .6, 3, .2, .15)
        }
        val days = entries.groupBy { it.dateEpochDay }.filterKeys {
            !flexible || (LocalDate.ofEpochDay(it).dayOfWeek.value >= 6) == weekend
        }
        val limits = if (flexible && weekend) gate.copy(days = 3, recent = 1) else gate
        if (days.size < limits.days) continue
        val meals = days.values.flatMap { occasions(it, meal == MealType.SNACK) }
        // A weekend can fall just outside the seven-day window. Only borrow
        // recency from weekdays, never their portions, timing or frequency.
        val recentWeekdaySnacks by lazy {
            snackSingles(entries.filter { it.dateEpochDay >= today - 7 && it.dateEpochDay !in days }
                .groupBy { it.dateEpochDay }.values)
                .groupingBy { it.single().signature() }.eachCount()
        }
        fun addPatterns(observations: List<List<FoodLog>>) {
            for ((signature, matches) in observations.groupBy { rows -> rows.map(FoodLog::signature) }) {
                val byDate = matches.groupBy { it.first().dateEpochDay }
                if (byDate.size < limits.days) continue
                val centers = byDate.values.map { it.first().minute() }
                val center = centers.maxBy { time -> centers.count { abs(it - time) <= 60 } }
                val raw = byDate.values.map { group -> group.minBy { abs(it.minute() - center) } }
                val samples = stableSamples(raw, limits)
                if (samples.size * 5 < raw.size * (if (flexible) 4 else 5)) continue
                val share = samples.size.toDouble() / days.size
                if (samples.size < limits.days || share < limits.share) continue
                val dates = samples.map { it.first().dateEpochDay }
                if (dates.count { it >= today - 7 } < limits.recent) {
                    if (!weekend || meal != MealType.SNACK || signature.size != 1 ||
                        dates.max() < today - 14 || (recentWeekdaySnacks[signature.single()] ?: 0) < gate.recent) continue
                }
                val latest = samples.maxBy { it.first().dateEpochDay }
                val weights = latest.indices.map { i -> samples.map { it[i].grams } }
                val times = samples.map { it.minute() }
                val typical = times.map { it.toDouble() }.median().toInt()
                val minute = if (times.any { abs(it - typical) <= 60 }) typical else center
                val similarDays = dates.count { (LocalDate.ofEpochDay(it).dayOfWeek.value >= 6) == weekend }
                val base = 35 * share + 25 * (1 - (today - dates.max()) / 30.0) + 15.0 * similarDays / samples.size
                add(MealSuggestion("$meal:$signature", today, latest.mapIndexed { i, food ->
                    food.portion(weights[i].median())
                }, minute, base))
            }
        }
        val before = size
        addPatterns(meals)
        if (meal == MealType.SNACK && size == before) addPatterns(snackSingles(days.values))
    }
}
