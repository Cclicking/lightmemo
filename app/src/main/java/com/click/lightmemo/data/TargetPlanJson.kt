package com.click.lightmemo.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

private val planJson = Json { prettyPrint = true }
private val codeBlock = Regex("(?m)^\\s*```[ \\t]*([\\w-]*)[ \\t]*\\r?\\n([\\s\\S]*?)^\\s*```[ \\t]*$")

internal object TargetPlanJson {
    fun encode(draft: TargetPlanDraft): String = planJson.encodeToString(draft.validate())

    fun parse(text: String): TargetPlanDraft = decode(parseObject(text, "计划"))

    fun decode(value: JsonObject): TargetPlanDraft {
        val version = value.number("schemaVersion", "计划").intOrNull
            ?: throw IllegalArgumentException("schemaVersion 必须为整数")
        require(version == 1) { "不支持 schemaVersion $version，目前仅支持版本 1" }
        val start = value.string("startDate", "计划")
        val end = value.string("endDate", "计划")
        TargetPlanRange(planDate(start, "startDate"), planDate(end, "endDate"))
        val days = value["days"] as? JsonArray ?: throw IllegalArgumentException("days 必须为日期数组")
        return TargetPlanDraft(version, start, end, days.mapIndexed { index, element ->
            val row = element as? JsonObject ?: throw IllegalArgumentException("days 第 ${index + 1} 项必须为对象")
            val date = row.string("date", "days 第 ${index + 1} 项")
            fun number(key: String): Float = row.number(key, date).floatOrNull
                ?: throw IllegalArgumentException("$date 的 $key 必须为数字")
            PlannedTargetDay(date, row.string("label", date), number("caloriesKcal"),
                number("proteinG"), number("fatG"), number("carbsG"))
        }).validate()
    }

    fun parseObject(text: String, subject: String): JsonObject {
        val input = text.trim().removePrefix("\uFEFF").trimStart()
        val blocks = codeBlock.findAll(input).toList()
        val json = if (blocks.isEmpty()) input else {
            require(blocks.size == 1 && blocks[0].groupValues[1].lowercase() in setOf("", "json")) {
                "$subject 需要一个 JSON 代码块"
            }
            blocks[0].groupValues[2].trim()
        }
        return try {
            planJson.parseToJsonElement(json) as? JsonObject ?: error("object required")
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("$subject 的 JSON 格式无效，请检查引号、逗号和括号")
        } catch (_: IllegalStateException) {
            throw IllegalArgumentException("$subject 必须是一个 JSON 对象")
        }
    }

    private fun JsonObject.string(key: String, location: String): String =
        (get(key) as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content
            ?: throw IllegalArgumentException("$location 的 $key 必须为非空文本")

    private fun JsonObject.number(key: String, location: String): JsonPrimitive =
        (get(key) as? JsonPrimitive)?.takeUnless { it.isString }
            ?: throw IllegalArgumentException("$location 的 $key 必须为数字")
}
