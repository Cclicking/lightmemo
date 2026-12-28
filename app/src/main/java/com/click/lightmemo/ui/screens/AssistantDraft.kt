package com.click.lightmemo.ui.screens

import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.*
import kotlinx.serialization.Serializable
import com.click.lightmemo.viewmodel.buildManualMealRecognition

@Serializable
internal data class DraftItem(val food: PresetFood, val grams: Double) {
    val nutrition get() = presetNutrition(food) * (grams / food.defaultGrams)
    fun log(meal: MealType, day: Long, minute: Int, now: Long) =
        DishRecommendation(food, presetNutrition(food), 0, emptyList()).toFoodLog(grams, meal, day, minute, now)
}

@Serializable
internal data class AssistantDraft(val items: List<DraftItem>, val meal: MealType) {
    val summary get() = items.joinToString("，") { "${it.food.name} ${it.grams} g" }
    val calories get() = items.sumOf { it.nutrition.caloriesKcal }
    fun update(index: Int, value: DraftItem): AssistantDraft {
        require(index in items.indices && value.grams.isFinite() && value.grams > 0)
        return copy(items = items.toMutableList().apply { set(index, value) })
    }
}

internal fun presetDraft(summary: String, foods: List<PresetFood>, meal: MealType): AssistantDraft? {
    val rows = mealRows(summary)
    if (rows.isEmpty()) return null
    val items = rows.map { (name, quantity) ->
        val food = foods.find { it.name == name && it.defaultGrams > 0 } ?: return null
        val match = Regex("""(?:约\s*)?(\d+(?:\.\d+)?)\s*(克|g|千克|kg)""", RegexOption.IGNORE_CASE)
            .matchEntire(quantity ?: return null) ?: return null
        val grams = match.groupValues[1].toDoubleOrNull() ?: return null
        if (grams <= 0 || !grams.isFinite() || presetNutrition(food).caloriesKcal <= 0) return null
        DraftItem(food, grams * if (match.groupValues[2].lowercase() in listOf("千克", "kg")) 1000 else 1)
    }
    return AssistantDraft(items, meal)
}

internal fun replacements(source: DraftItem, foods: List<PresetFood>): List<DraftItem> {
    val calories = source.nutrition.caloriesKcal
    if (calories <= 0) return emptyList()
    return foods.distinctBy { normalizeFoodName(it.name) }.mapNotNull { food ->
        if (normalizeFoodName(food.name) == normalizeFoodName(source.food.name) || food.defaultGrams <= 0) return@mapNotNull null
        val energy = presetNutrition(food).caloriesKcal
        if (energy <= 0) return@mapNotNull null
        val grams = kotlin.math.round(calories * food.defaultGrams / energy)
        if (grams !in 1.0..5000.0) return@mapNotNull null
        DraftItem(food, grams)
    }.sortedBy { item ->
        item.nutrition.macrosList().zip(source.nutrition.macrosList()).sumOf { (a, b) -> kotlin.math.abs(a - b) }
    }
}

internal fun AssistantDraft.reviewResult(): MealRecognition {
    val dishes = items.map { item ->
        val base = buildManualMealRecognition(item.food.name, item.grams, item.nutrition).dishes.single()
        val components = item.log(meal, 0, 0, 0).components
        if (components.isEmpty() || components.any { it.nutritionReference == null }) base
        else base.copy(components = components)
    }
    return MealRecognition(false, meal.label, dishes, 1.0, emptyList())
}
