package com.click.lightmemo.ui.screens

import com.click.lightmemo.data.DefaultPresetFoods
import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.*
import com.click.lightmemo.viewmodel.StatsViewModel
import java.time.LocalDate
import kotlin.math.roundToInt

private val condition = Regex("""(?:如果|若|要是)(?:今天)?(?:剩余)?热量(?:还)?(?:不足|不够|有余|没达标|没超|还剩|有剩余)[，,]?(?:就|则)?(?:再)?(?:推荐|加|安排|来)(?:一份|个)?加餐[。！!？?]?$""")
internal fun conditionalSnack(text: String) = condition.matches(text.filterNot(Char::isWhitespace))
internal fun isSimulation(text: String): Boolean =
    Regex("假如|假设|模拟|试算|如果|要是|假使|算上.+还剩|(?:吃|喝).+(?:的话|可以吗|会不会超|会超吗)").containsMatchIn(condition.replace(text.filterNot(Char::isWhitespace), ""))

private val quantity = Regex("""(半|两|[一二三四五六七八九十]|\d+(?:\.\d+)?)(小碗|千克|kg|克|g|份|个|碗|片|块|盒|杯|根|袋|瓶)""", RegexOption.IGNORE_CASE)

internal fun simulatedFoods(text: String, foods: List<PresetFood>): List<DraftItem>? {
    val compact = text.filterNot(Char::isWhitespace)
        .replace(Regex("^(?:请|帮我|算一下|试算|模拟|假如|假设|如果|要是|假使|算上|我|今天|现在|再|多|还|吃了?|喝了?|[早午晚]餐|加餐|早餐|晚饭|午饭|早饭|打算|想|了|[，,])+"), "")
        .replace(Regex("(?:[？?。]|[，,]?(?:的话|还能吃|还剩|还差|热量|会不会|会超|可以吗|能不能|剩下|多少大卡|多少热量)).*$"), "")
    val items = compact.split(Regex("[，,、和](?:再?[吃喝])?|以及|加上|再吃|再喝|还有")).map { part ->
        val match = quantity.find(part) ?: return null
        if (match.range.first != 0 && match.range.last != part.lastIndex) return null
        val name = part.removeRange(match.range)
        val food = foods.firstOrNull { it.name == name && it.defaultGrams > 0 } ?: return null
        val (amount, unit) = match.destructured
        val n = when (amount) {
            "半" -> 0.5
            "两" -> 2.0
            else -> amount.toDoubleOrNull() ?: ("一二三四五六七八九十".indexOf(amount) + 1).toDouble()
        }
        val grams = when (unit.lowercase()) {
            "克", "g" -> n
            "千克", "kg" -> n * 1000
            "份" -> food.defaultGrams * n
            else -> if (food.portionLabel.replace(" ", "") == "1$unit") food.defaultGrams * n else return null
        }
        if (!grams.isFinite() || grams <= 0 || grams > 10000 || presetNutrition(food).caloriesKcal <= 0) return null
        DraftItem(food, grams)
    }
    return items.takeIf { it.isNotEmpty() }
}

internal fun simulationResult(items: List<DraftItem>, consumed: Nutrition, target: Nutrition): String {
    val added = items.fold(Nutrition()) { sum, item -> sum + item.nutrition }
    val total = consumed + added
    val left = (target.caloriesKcal - total.caloriesKcal).roundToInt()
    val detail = items.joinToString("、") { "${it.food.name} ${it.grams.roundToInt()} g" }
    val macros = macroNames.zip(total.macrosList()).joinToString(" · ") { (name, grams) -> "$name ${grams.roundToInt()} g" }
    val balance = if (left >= 0) "还剩 $left kcal" else "超出目标 ${-left} kcal"
    return "试算 · 未记入饮食记录\n$detail，增加 ${added.caloriesKcal.roundToInt()} kcal\n预计全天 ${total.caloriesKcal.roundToInt()} kcal，$balance\n$macros"
}

internal suspend fun StatsViewModel.simulate(text: String, today: LocalDate): String? {
    val (state, logs) = assistantSnapshot(today, today, today)
    val items = simulatedFoods(text, state.foodPresets + DefaultPresetFoods) ?: return null
    val consumed = logs.fold(Nutrition()) { sum, log -> sum + log.nutrition }
    val target = state.targetSettings.targetsForDate(today.toEpochDay())
    return simulationResult(items, consumed, Nutrition(target.calories.toDouble()))
}

internal fun AssistantReport.priorityMacro(): String? {
    val target = goals?.macrosList() ?: return null
    val actual = consumed?.macrosList() ?: return null
    val index = target.indices.filter { target[it] > actual[it] && target[it] > 0 }
        .maxByOrNull { (target[it] - actual[it]) / target[it] } ?: return null
    return macroNames[index]
}
