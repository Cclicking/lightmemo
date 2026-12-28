package com.click.lightmemo.network

import com.click.lightmemo.recognition.RecognitionLogProvider

import com.click.lightmemo.recognition.RecognitionLogModel

import com.click.lightmemo.recognition.RecognitionLogKind

import com.click.lightmemo.recognition.RecognitionDiagnostics

import com.click.lightmemo.recognition.logCategory

import com.click.lightmemo.data.DEFAULT_API_MODEL
import com.click.lightmemo.domain.ComponentSource
import com.click.lightmemo.domain.DishType
import com.click.lightmemo.domain.FoodComponent
import com.click.lightmemo.domain.MealRecognition
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.RecognizedDish
import com.click.lightmemo.domain.RecognitionStage
import com.click.lightmemo.recognition.RecognitionPhase
import com.click.lightmemo.recognition.measureRecognitionPhase
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class RecognitionException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal const val SUPPLEMENT_PROMPT = "继续告诉我还吃了什么、大概多少，我会合并到这餐。"

@Serializable
data class FoodChatMessage(
    val text: String,
    val fromUser: Boolean,
    val question: FoodChatQuestion? = null,
)

// Ignore assistant suggestions and the prompt prefix of a selected answer.
internal fun List<FoodChatMessage>.statedMeal(): MealType? {
    val names = mapOf(
        "早餐" to MealType.BREAKFAST, "早饭" to MealType.BREAKFAST, "早上" to MealType.BREAKFAST,
        "午餐" to MealType.LUNCH, "午饭" to MealType.LUNCH, "中午" to MealType.LUNCH,
        "晚餐" to MealType.DINNER, "晚饭" to MealType.DINNER, "晚上" to MealType.DINNER,
        "加餐" to MealType.SNACK, "夜宵" to MealType.SNACK, "宵夜" to MealType.SNACK,
    )
    val pattern = Regex(names.keys.joinToString("|"))
    for (index in indices.reversed()) {
        val message = this[index]
        if (!message.fromUser) continue
        val prefix = getOrNull(index - 1)?.question?.prompt
        val text = if (prefix == null) message.text else message.text.removePrefix("$prefix：")
        val match = pattern.findAll(text).lastOrNull {
            !text.substring(0, it.range.first).endsWith("不是")
        }
        if (match != null) return names[match.value]
    }
    return null
}

@Serializable
data class FoodChatQuestion(val prompt: String, val options: List<String>) {
    val answerOptions: List<String>
        get() = options + "记不清，按常见份量估算"
}

@Serializable
data class FoodChatReply(
    val reply: String,
    val summary: String,
    val ready: Boolean,
    val question: FoodChatQuestion? = null,
)

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double,
    val max_tokens: Int,
    val thinking: ChatThinking? = null,
    val response_format: ChatResponseFormat? = null,
    val stream: Boolean? = null,
)

@Serializable
data class ChatResponseFormat(val type: String)

@Serializable
data class ChatThinking(val type: String)

@Serializable
data class ChatMessage(val role: String, val content: List<ContentPart>)

@Serializable
data class ContentPart(
    val type: String,
    val text: String? = null,
    val image_url: ImageUrl? = null,
)

@Serializable
data class ImageUrl(val url: String)

@Serializable
internal data class VisualMealDto(
    @SerialName("nutrition_label") val nutritionLabel: NutritionLabelDto? = null,
    @SerialName("is_food_image") val isFoodImage: Boolean = false,
    @SerialName("meal_name") val mealName: String = "餐食",
    val dishes: List<VisualDishDto> = emptyList(),
    @SerialName("overall_confidence") val overallConfidence: Double = 0.0,
    @SerialName("confirmation_questions") val confirmationQuestions: List<String> = emptyList(),
    @SerialName("image_quality_issues") val imageQualityIssues: List<String> = emptyList(),
)

@Serializable
internal data class NutritionLabelDto(
    @SerialName("food_name") val foodName: String = "营养成分表食品",
    @SerialName("basis_weight_g") val basisWeightG: Double,
    val energy: Double,
    @SerialName("energy_unit") val energyUnit: String,
    @SerialName("protein_g") val proteinG: Double,
    @SerialName("carbs_g") val carbsG: Double,
    @SerialName("fat_g") val fatG: Double,
    @SerialName("weight_g") val weightG: Double? = null,
) {
    fun toDish(): RecognizedDish {
        require(basisWeightG.isFinite() && basisWeightG > 0.0) { "营养成分表缺少有效计量基准" }
        require(listOf(energy, proteinG, carbsG, fatG).all { it.isFinite() && it >= 0.0 }) {
            "营养成分表数值无效"
        }
        val kcal = when (energyUnit.lowercase(java.util.Locale.ROOT)) {
            "kj" -> energy / 4.184
            "kcal" -> energy
            else -> error("无法识别营养成分表能量单位")
        }
        return RecognizedDish(
            id = UUID.randomUUID().toString(), name = foodName.ifBlank { "营养成分表食品" },
            type = DishType.SINGLE_FOOD, confidence = 1.0, components = emptyList(),
            nutritionLabel = com.click.lightmemo.domain.NutritionLabel(
                per100g = com.click.lightmemo.domain.Nutrition(kcal, proteinG, carbsG, fatG) * (100.0 / basisWeightG),
                weightG = weightG?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
            ),
        )
    }
}

@Serializable
internal data class VisualDishDto(
    @SerialName("dish_name") val dishName: String,
    @SerialName("dish_type") val dishType: String = "other",
    @SerialName("dish_confidence") val dishConfidence: Double = 0.0,
    val components: List<VisualComponentDto> = emptyList(),
    val children: List<VisualDishDto> = emptyList(),
    @SerialName("needs_confirmation") val needsConfirmation: Boolean = false,
    @SerialName("uncertainty_reason") val uncertaintyReason: String? = null,
)

@Serializable
internal data class VisualComponentDto(
    val name: String,
    @SerialName("database_query") val databaseQuery: String,
    @SerialName("china_database_query") val chinaDatabaseQuery: String? = null,
    val source: String = "visible",
    @SerialName("estimated_weight_g") val estimatedWeightG: Double,
    @SerialName("weight_min_g") val weightMinG: Double,
    @SerialName("weight_max_g") val weightMaxG: Double,
    val confidence: Double = 0.0,
    @SerialName("needs_confirmation") val needsConfirmation: Boolean = false,
)

@Serializable
internal data class NutritionEstimateDto(
    @SerialName("calories_kcal_per_100g") val caloriesKcalPer100g: Double,
    @SerialName("protein_g_per_100g") val proteinGPer100g: Double,
    @SerialName("carbs_g_per_100g") val carbsGPer100g: Double,
    @SerialName("fat_g_per_100g") val fatGPer100g: Double,
)

class FoodRecognitionClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
    private val promptOverrides: suspend () -> Map<String, String> = { emptyMap() },
    private val onCall: (nutritionEstimate: Boolean) -> Unit = {},
) {
    /** Validate a draft with a small text request; this does not verify image support. */
    suspend fun testConnection(baseUrl: String, apiKey: String, model: String) = withContext(Dispatchers.IO) {
        validateConfig(baseUrl, apiKey)
        require(model.isNotBlank()) { "请填写模型名" }
        val content = complete(baseUrl.trim().trimEnd('/'), apiKey.trim(), model.trim(),
            listOf(textMessage("user", "请只回复 OK")))
        if (content.isBlank()) throw RecognitionException("接口返回了空内容")
    }

    suspend fun continueFoodChat(
        baseUrl: String,
        apiKey: String,
        model: String,
        history: List<FoodChatMessage>,
        mealType: String = "",
        previousSummary: String = "",
        onPreview: ((String) -> Unit)? = null,
    ): FoodChatReply = withContext(Dispatchers.IO) {
        validateConfig(baseUrl, apiKey)
        require(history.isNotEmpty() && history.last().fromUser) { "请先描述吃了什么" }
        val stated = history.statedMeal()
        val mealHint = when {
            stated != null -> "用户描述的餐次为${stated.label}。"
            mealType.isNotBlank() -> "表单餐次为$mealType，仅供参考。"
            else -> ""
        }
        val messages = listOf(textMessage("system", """
            你是饮食记录助手，通过中文对话帮助用户记录本人实际吃下的一餐。$mealHint
            允许随时补记任意一餐，以用户最新说明为准。只整理用户主动描述的食物，不能根据时间推断餐次或追问其他餐次。
            未提到餐次也能记录，不必询问餐次。例如“早餐吃了两个蛋”可整理为早餐鸡蛋两个，不需要用户提供其他餐食。
            先整理用户描述，再只追问对摄入量影响最大的缺失信息，例如本人吃的份量、饮料容量、蘸料。
            每轮只问一个简短问题，不重复问已回答的问题。不按聚餐人数直接平分整桌菜。
            每个问题必须提供 2 到 5 个易选择、互不重叠的具体答案选项，包含单位与适用范围。
            例如每盘肉的份量可选“约5片/盘”“约10片/盘”“约15片/盘”。选项不要只写少量或正常。
            应用会自动附加“记不清，按常见份量估算”，你不需要重复提供。用户也可以自行输入答案。
            用户可以用碗、块、片、口描述份量，也可以说记不清；此时按常见个人份量估算并明确说明。
            没有足够食物信息时继续询问，不编造食物。不提供减肥或医疗建议，不声称记录已保存。
            必须只返回 JSON：{"reply":"简短整理或说明，不在此字段夹带问题","summary":"累计整理的本餐食物描述",
            "ready":false,"question":{"prompt":"单个需要确认的问题","options":["答案选项1","答案选项2"]}}。
            普通问候、闲聊或尚未描述食物时自然回复，引导用户描述这一餐，ready=false，question=null，不生成选项。
            当本人食物与份量足够计算时，ready 必须为 true，question 必须为 null，停止追问。
            用户选择记不清时，只对当前问题按常见份量估算，不反复追问同一份量。
            所有必要信息齐全后，应用会询问“还有没有要补充的食物？”并提供“补充食物”和“生成记录”，无需你提问。
            用户补充或更正食物后，保留上轮摘要中未更正的食物，合并新增内容，只针对新增内容追问。
            例如此前为鸡蛋两个，补充牛奶250毫升，则输出 {"reply":"已补充牛奶","summary":"鸡蛋两个，牛奶250毫升","ready":true,"question":null}。
            reply 必须是非空文字。信息齐全无需追问，不要返回空选项或重复询问是否补充。
            summary 必须反映所有轮次的最新更正，仅包括用户实际吃的食物、份量、做法及明确标注的估算。
            summary 不得包含追问、未确认的候选食物或营养数值；尚未提到食物时返回空字符串。
        """.trimIndent())) + history.mapIndexedNotNull { index, message ->
            // Supplement hints are local UI, not another assistant turn (including legacy histories).
            if (!message.fromUser && message.text in setOf(SUPPLEMENT_PROMPT, "好的，$SUPPLEMENT_PROMPT")) {
                return@mapIndexedNotNull null
            }
            val question = message.question?.let { q -> "\n${q.prompt}\n选项：${q.answerOptions.joinToString("；")}" }.orEmpty()
            val text = if (index == history.lastIndex && previousSummary.isNotBlank()) {
                "上轮本餐摘要：$previousSummary\n本轮补充或回答：${message.text}"
            } else message.text
            textMessage(if (message.fromUser) "user" else "assistant", text + question)
        }
        structuredReply(baseUrl, apiKey, model, messages,
            "请按系统要求重新输出完整 JSON，reply 必须非空，summary 要合并本餐所有食物。", onPreview,
        ) { parseFoodChatReply(it, previousSummary) }
    }

    // Retry only a malformed model answer. Transport and authentication failures propagate.
    private suspend fun <T> structuredReply(
        baseUrl: String, apiKey: String, model: String, messages: List<ChatMessage>,
        correction: String, onPreview: ((String) -> Unit)? = null, parse: (String) -> T,
    ): T {
        val first = complete(baseUrl, apiKey, model, messages, preferJson = true, onPreview = onPreview)
        return try {
            parse(first)
        } catch (_: RecognitionException) {
            onPreview?.invoke("")
            kotlin.coroutines.coroutineContext.ensureActive()
            val last = messages.last()
            val retry = messages.dropLast(1) + last.copy(content = last.content + ContentPart("text", correction))
            parse(complete(baseUrl, apiKey, model, retry, preferJson = true))
        }
    }

    internal fun parseFoodChatReply(content: String, previousSummary: String = ""): FoodChatReply {
        val root = try {
            json.parseToJsonElement(extractJson(content)).jsonObject
        } catch (error: IOException) {
            throw RecognitionException("对话回复格式异常，请重试", error)
        } catch (error: IllegalArgumentException) {
            throw RecognitionException("对话回复格式异常，请重试", error)
        }
        fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)
            ?.takeIf { it.isString }?.contentOrNull?.trim().orEmpty()
        val raw = root["question"]
        val question = raw as? JsonObject
        val prompt = question?.text("prompt") ?: root.text("question")
        val result = try {
            val fields = root - "question" + ("reply" to JsonPrimitive(root.text("reply")))
            json.decodeFromJsonElement(FoodChatReply.serializer(), JsonObject(fields))
        } catch (error: IllegalArgumentException) {
            throw RecognitionException("对话回复格式异常，请重试", error)
        }
        val summary = result.summary.trim()
        val reply = result.reply.trim().ifBlank {
            if (result.ready && previousSummary.isNotBlank() && summary.isNotBlank() &&
                summary != previousSummary.trim() && prompt.isBlank()
            ) "已更新本餐食物，请核对下方清单。" else ""
        }
        if (reply.isBlank() && prompt.isBlank()) throw RecognitionException("对话回复为空，请重试")
        if (result.ready) {
            if (summary.isBlank() || prompt.isNotBlank()) throw RecognitionException("餐食草稿不完整，请重试")
            return result.copy(reply = reply, summary = summary)
        }
        val options = (question?.get("options") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.contentOrNull?.trim() }
            .filterNot { it.isBlank() || it.contains("记不清") || it in setOf("自行输入", "其他", "自定义", "不确定", "手动输入") }
            .distinct().take(5)
        val retained = summary.ifBlank { previousSummary }
        if (prompt.isNotBlank() && options.size >= 2) {
            return result.copy(reply = reply.ifBlank { "还需要确认一下份量或做法。" },
                summary = retained, question = FoodChatQuestion(prompt, options))
        }
        // Open questions remain answerable from the composer without a broken option card.
        val text = if (prompt.isEmpty() || reply.contains(prompt)) reply else "$reply\n$prompt".trim()
        return result.copy(reply = text, summary = retained)
    }

    internal suspend fun assistantQuery(settings: com.click.lightmemo.data.AppSettings, instruction: String, query: String) =
        withContext(Dispatchers.IO) {
            validateConfig(settings.baseUrl, settings.apiKey)
            complete(settings.baseUrl, settings.apiKey, settings.model, listOf(
                textMessage("system", instruction), textMessage("user", query),
            ), maxTokens = 800, requireCompleteReply = true).trim()
        }

    internal suspend fun completeTargetPlanChat(
        preset: com.click.lightmemo.data.ApiPreset,
        context: String,
        history: List<Pair<Boolean, String>>,
        dayCount: Long,
        onPreview: ((String) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO) {
        validateConfig(preset.baseUrl, preset.apiKey)
        complete(preset.baseUrl, preset.apiKey, preset.model, buildList {
            add(textMessage("system", targetPlanChatPrompt))
            add(textMessage("user", context))
            history.forEach { (fromUser, message) -> add(textMessage(if (fromUser) "user" else "assistant", message)) }
        },
            maxTokens = (dayCount * 100L + 500L).coerceIn(3000L, 32_000L).toInt(),
            requireCompleteReply = true,
            preferThinking = true,
            onPreview = onPreview,
            preferJson = true,
        )
    }

    suspend fun normalizeFoodQuery(
        baseUrl: String,
        apiKey: String,
        model: String,
        foodName: String,
    ): String = withContext(Dispatchers.IO) {
        val content = complete(
            baseUrl,
            apiKey,
            model,
            listOf(
                promptMessage(RecognitionPrompt.NORMALIZE),
                textMessage("user", foodName),
            ),
            phase = RecognitionPhase.MODEL_NORMALIZE,
        )
        json.parseToJsonElement(extractJson(content)).jsonObject["database_query"]
            ?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: throw RecognitionException("无法标准化食物名称")
    }

    /** 将「份数 + 食物名」交给大模型估计可食用克重。 */
    suspend fun estimatePortionGrams(
        baseUrl: String,
        apiKey: String,
        model: String,
        foodName: String,
        portions: Double,
        portionHint: String = "",
    ): Double = withContext(Dispatchers.IO) {
        validateConfig(baseUrl, apiKey)
        val content = complete(
            baseUrl,
            apiKey,
            model,
            listOf(
                promptMessage(RecognitionPrompt.PORTION),
                textMessage(
                    "user",
                    "食物：$foodName\n份数：$portions 份\n补充说明：${portionHint.ifBlank { "无" }}",
                ),
            ),
            phase = RecognitionPhase.MODEL_PORTION,
        )
        json.parseToJsonElement(extractJson(content)).jsonObject["estimated_weight_g"]
            ?.jsonPrimitive?.content?.toDoubleOrNull()
            ?.takeIf { it > 0.0 }
            ?: throw RecognitionException("无法估计该份数对应的克重")
    }

    /** Estimates nutrition per 100g for a food that is absent from the bundled databases. */
    suspend fun estimateNutrition(
        baseUrl: String,
        apiKey: String,
        model: String,
        foodName: String,
        estimatedWeightG: Double,
    ): com.click.lightmemo.domain.Nutrition = withContext(Dispatchers.IO) {
        validateConfig(baseUrl, apiKey)
        if (foodName.isBlank()) throw RecognitionException("食物名称为空")
        if (!estimatedWeightG.isFinite() || estimatedWeightG <= 0.0) {
            throw RecognitionException("食物重量无效")
        }
        val content = complete(
            baseUrl,
            apiKey,
            model,
            listOf(
                promptMessage(RecognitionPrompt.NUTRITION_ESTIMATE),
                textMessage(
                    "user",
                    "食物名称：${foodName.trim()}\n当前可食用重量：${estimatedWeightG.formatForPrompt()}克",
                ),
            ),
            nutritionEstimate = true,
        )
        parseNutritionEstimate(extractJson(content))
    }

    /** 纯文字快速识别：根据描述拆出完整菜品与组成，并估计克重。 */
    private val textJson = Json(json) { coerceInputValues = true }

    suspend fun recognizeFromText(
        baseUrl: String,
        apiKey: String,
        model: String,
        text: String,
        userDescription: String = "",
        mealType: String = "",
        plateSize: String = "",
    ): MealRecognition = withContext(Dispatchers.IO) {
        validateConfig(baseUrl, apiKey)
        if (text.isBlank()) throw RecognitionException("请输入要识别的食物")
        structuredReply(baseUrl, apiKey, model,
            listOf(
                promptMessage(RecognitionPrompt.TEXT),
                textMessage(
                    "user",
                    """
                    食物描述：$text
                    餐具尺寸：${plateSize.ifBlank { "未提供" }}
                    用户补充说明：${userDescription.ifBlank { "未提供" }}
                    用餐类型：${mealType.ifBlank { "未提供" }}
                    严格按系统 JSON 结构输出，不要 Markdown。
                    """.trimIndent(),
                ),
            ),
            "请按文字识别示例重新输出完整 JSON，每个食材必须包含 name、database_query 和三个数字克重字段。",
        ) { response ->
            try {
                textJson.decodeFromString<VisualMealDto>(extractJson(response)).toDomain()
            } catch (e: Exception) {
                throw RecognitionException("文字识别结果格式不完整，请重试", e)
            }
        }
    }

    private fun validateConfig(baseUrl: String, apiKey: String) {
        if (baseUrl.isBlank() || apiKey.isBlank()) throw RecognitionException("请先配置识别 API")
    }

    /** Tests the draft directly, bypassing saved overrides and production's tolerant parser. */
    suspend fun testPrompt(
        baseUrl: String,
        apiKey: String,
        model: String,
        kind: RecognitionPrompt,
        draft: String,
        imageBase64: String? = null,
    ) = withContext(Dispatchers.IO) {
        validateConfig(baseUrl, apiKey)
        require(draft.isNotBlank()) { "Prompt 不能为空" }
        require(!kind.requiresImage || !imageBase64.isNullOrBlank()) { "图片测试需要食物照片" }
        val image = imageBase64?.let { ContentPart("image_url", image_url = ImageUrl("data:image/jpeg;base64,$it")) }
        val input = when (kind) {
            RecognitionPrompt.TEXT -> "200克熟白米饭，不加油，不含其他食物。"
            RecognitionPrompt.NORMALIZE -> "熟白米饭"
            RecognitionPrompt.PORTION -> "食物：熟白米饭\n份数：2份\n补充说明：每份可食用重量150克"
            RecognitionPrompt.NUTRITION_ESTIMATE -> "食物名称：熟白米饭\n当前可食用重量：200克"
            RecognitionPrompt.IMAGE -> runtimePrompt("", "", "")
            RecognitionPrompt.REVIEW -> {
                val baseline = complete(baseUrl, apiKey, model, listOf(
                    textMessage("system", RecognitionPrompt.IMAGE.defaultText),
                    ChatMessage("user", listOfNotNull(ContentPart("text", text = runtimePrompt("", "", "")), image)),
                ))
                validatePromptResponse(RecognitionPrompt.IMAGE, baseline)
                "待审核结果：$baseline"
            }
        }
        val response = complete(baseUrl, apiKey, model, listOf(
            textMessage("system", draft),
            ChatMessage("user", listOfNotNull(ContentPart("text", text = input), image.takeIf { kind.requiresImage })),
        ))
        validatePromptResponse(kind, response)
        response
    }

    internal fun validatePromptResponse(kind: RecognitionPrompt, response: String) {
        val strict = Json { ignoreUnknownKeys = false }
        val root = strict.parseToJsonElement(response).jsonObject
        when (kind) {
            RecognitionPrompt.NORMALIZE -> {
                val query = root["database_query"]?.jsonPrimitive
                require(root.keys == setOf("database_query") && query?.isString == true &&
                    query.content.contains("rice", ignoreCase = true) && query.content.contains("cooked", ignoreCase = true)) {
                    "名称标准化结果缺少有效的熟米饭英文检索词"
                }
            }
            RecognitionPrompt.PORTION -> {
                val value = root["estimated_weight_g"]?.jsonPrimitive
                val grams = value?.content?.toDoubleOrNull()
                require(root.keys == setOf("estimated_weight_g") && value?.isString == false &&
                    grams != null && grams.isFinite() && kotlin.math.abs(grams - 300.0) < 0.01) {
                    "估重测试应返回数字300克（2份 × 150克）"
                }
            }
            RecognitionPrompt.NUTRITION_ESTIMATE -> {
                val value = strict.decodeFromString<NutritionEstimateDto>(response)
                require(
                    root.keys == setOf(
                        "calories_kcal_per_100g",
                        "protein_g_per_100g",
                        "carbs_g_per_100g",
                        "fat_g_per_100g",
                    ) && value.caloriesKcalPer100g.isFinite() && value.caloriesKcalPer100g >= 0.0 &&
                        value.proteinGPer100g.isFinite() && value.proteinGPer100g >= 0.0 &&
                        value.carbsGPer100g.isFinite() && value.carbsGPer100g >= 0.0 &&
                        value.fatGPer100g.isFinite() && value.fatGPer100g >= 0.0,
                ) { "营养估算值必须是非负数字" }
            }
            else -> {
                require(root.keys.containsAll(listOf("is_food_image", "dishes", "overall_confidence"))) { "缺少餐食必要字段" }
                val meal = strict.decodeFromString<VisualMealDto>(response)
                require(meal.isFoodImage && meal.dishes.isNotEmpty()) { "未识别到测试食物，请检查 Prompt 或照片" }
                require(meal.overallConfidence.isFinite() && meal.overallConfidence in 0.0..1.0) { "餐食置信度无效" }
                require(meal.confirmationQuestions.size <= 3) { "确认问题不能超过3个" }
                fun validateDish(dish: VisualDishDto): List<VisualComponentDto> {
                    require(dish.dishName.isNotBlank() && DishType.entries.any { it.name.equals(dish.dishType, true) }) { "菜品名称或类型无效" }
                    require(dish.dishConfidence.isFinite() && dish.dishConfidence in 0.0..1.0) { "菜品置信度无效" }
                    require(dish.children.isEmpty() || dish.components.isEmpty()) { "父菜品与子菜品重复计重" }
                    val components = dish.components + dish.children.flatMap { validateDish(it) }
                    require(components.isNotEmpty()) { "菜品缺少组成" }
                    components.forEach { c ->
                        require(c.name.isNotBlank() && c.databaseQuery.isNotBlank() && !c.chinaDatabaseQuery.isNullOrBlank()) { "组成缺少名称或中英文检索词" }
                        require(ComponentSource.entries.any { it.name.equals(c.source, true) }) { "组成来源无效" }
                        require(kind != RecognitionPrompt.TEXT || c.source != "visible") { "文字识别不能使用 visible 来源" }
                        require(c.confidence.isFinite() && c.confidence in 0.0..1.0) { "组成置信度无效" }
                        require(c.estimatedWeightG.isFinite() && c.weightMinG.isFinite() && c.weightMaxG.isFinite() &&
                            c.weightMinG > 0 && c.weightMinG <= c.estimatedWeightG && c.estimatedWeightG <= c.weightMaxG) { "组成重量或上下界无效" }
                    }
                    return components
                }
                val components = meal.dishes.flatMap { validateDish(it) }
                if (kind == RecognitionPrompt.TEXT) {
                    require(meal.dishes.size == 1 && components.size == 1 &&
                        components.single().databaseQuery.contains("rice", true) &&
                        kotlin.math.abs(components.sumOf { it.estimatedWeightG } - 200.0) < 0.01) { "文字测试必须保持200克米饭，不能新增配料或重复计重" }
                }
            }
        }
    }

    suspend fun recognize(
        baseUrl: String,
        apiKey: String,
        model: String,
        imageBase64: String,
        mimeType: String = "image/jpeg",
        userDescription: String = "",
        mealType: String = "",
        plateSize: String = "",
        onStage: suspend (RecognitionStage) -> Unit = {},
        fastResult: suspend (MealRecognition) -> MealRecognition? = { null },
        onModelCall: () -> Unit = {},
        onInitialResult: (MealRecognition) -> Unit = {},
        promptSnapshot: Map<String, String>? = null,
    ): MealRecognition = withContext(Dispatchers.IO) {
        validate(baseUrl, apiKey, imageBase64)
        val prompts = promptSnapshot ?: promptOverrides()
        onStage(RecognitionStage.RECOGNIZING)
        val dataUrl = "data:$mimeType;base64,$imageBase64"
        onModelCall()
        val initialContent = complete(
            baseUrl,
            apiKey,
            model,
            listOf(
                textMessage("system", RecognitionPrompt.IMAGE.resolve(prompts)),
                ChatMessage(
                    "user",
                    listOf(
                        ContentPart(type = "text", text = runtimePrompt(plateSize, userDescription, mealType)),
                        ContentPart(type = "image_url", image_url = ImageUrl(dataUrl)),
                    ),
                ),
            ),
            phase = RecognitionPhase.MODEL_RECOGNITION,
        )
        val initialJson = extractJson(initialContent)
        val initial = parseVisualJson(initialJson)
        if (initial.isNutritionLabel || !initial.isFoodImage || initial.dishes.isEmpty()) return@withContext initial
        fastResult(initial)?.let { return@withContext it }
        onInitialResult(initial)

        // 审核服务失败时保留第一阶段结果，营养查询仍可继续。
        runCatching {
            onStage(RecognitionStage.REVIEWING)
            onModelCall()
            val reviewed = complete(
                baseUrl,
                apiKey,
                model,
                listOf(
                    textMessage("system", RecognitionPrompt.REVIEW.resolve(prompts)),
                    ChatMessage(
                        "user",
                        listOf(
                            ContentPart(
                                type = "text",
                                text = runtimePrompt(plateSize, userDescription, mealType) + "\n待审核结果：$initialJson",
                            ),
                            ContentPart(type = "image_url", image_url = ImageUrl(dataUrl)),
                        ),
                    ),
                ),
                phase = RecognitionPhase.MODEL_REVIEW,
            )
            parseVisualJson(extractJson(reviewed))
        }.getOrElse { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            initial.copy(imageQualityIssues = initial.imageQualityIssues + "二次审核未完成，请仔细确认食物和重量")
        }
    }

    internal fun parseChatCompletion(raw: String): MealRecognition = try {
        parseVisualJson(extractJson(chatContent(raw)))
    } catch (e: RecognitionException) {
        throw e
    } catch (e: Exception) {
        throw RecognitionException("无法解析识别结果", e)
    }

    internal fun parseVisualJson(payload: String): MealRecognition = try {
        json.decodeFromString<VisualMealDto>(payload).toDomain()
    } catch (e: Exception) {
        throw RecognitionException("视觉模型返回的结构不完整", e)
    }

    internal fun parseNutritionEstimate(payload: String): com.click.lightmemo.domain.Nutrition = try {
        val value = json.decodeFromString<NutritionEstimateDto>(payload)
        require(
            value.caloriesKcalPer100g.isFinite() && value.caloriesKcalPer100g >= 0.0 &&
                value.proteinGPer100g.isFinite() && value.proteinGPer100g >= 0.0 &&
                value.carbsGPer100g.isFinite() && value.carbsGPer100g >= 0.0 &&
                value.fatGPer100g.isFinite() && value.fatGPer100g >= 0.0,
        )
        com.click.lightmemo.domain.Nutrition(
            caloriesKcal = value.caloriesKcalPer100g,
            proteinG = value.proteinGPer100g,
            carbsG = value.carbsGPer100g,
            fatG = value.fatGPer100g,
        )
    } catch (e: Exception) {
        throw RecognitionException("营养估算结果无效", e)
    }

    private class StreamingUnsupported : Exception()

    private suspend fun complete(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ChatMessage>,
        nutritionEstimate: Boolean = false,
        phase: RecognitionPhase = RecognitionPhase.MODEL_TEXT,
        maxTokens: Int = 3000,
        requireCompleteReply: Boolean = false,
        preferThinking: Boolean = false,
        preferJson: Boolean = false,
        onPreview: ((String) -> Unit)? = null,
    ): String = measureRecognitionPhase(phase) {
        val url = (baseUrl.trimEnd('/') + "/chat/completions").toHttpUrl()
        val effectiveModel = model.trim().ifBlank { DEFAULT_API_MODEL }
        val officialDeepSeek = url.isHttps && url.host == "api.deepseek.com"
        val thinking = if (officialDeepSeek) {
            when {
                preferThinking && isDeepSeekThinkingModel(effectiveModel) -> ChatThinking(type = "enabled")
                !preferThinking && effectiveModel == "deepseek-flash" -> ChatThinking(type = "disabled")
                else -> null
            }
        } else null
        // DeepSeek counts reasoning and the final JSON together in max_tokens.
        val thinkingBudget = if (thinking?.type == "enabled") 8_000 else 0
        val chatRequest = ChatRequest(model = effectiveModel, messages = messages,
            temperature = 0.1, max_tokens = maxTokens + thinkingBudget, thinking = thinking,
            stream = true.takeIf { onPreview != null },
            response_format = if (preferJson && officialDeepSeek) ChatResponseFormat("json_object") else null)
        val body = json.encodeToString(
            ChatRequest.serializer(),
            chatRequest,
        )
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val metrics = kotlinx.coroutines.currentCoroutineContext()[RecognitionDiagnostics]
        metrics?.modelCalled()
        val call = metrics?.nextNetworkRequest()
        val started = System.nanoTime()
        fun elapsed() = ((System.nanoTime() - started) / 1_000_000).coerceAtLeast(0)
        metrics?.logEvent(RecognitionLogKind.HTTP_START, phase,
            request = call, bytes = request.body?.contentLength(),
            thinkingDisabled = chatRequest.thinking?.let { it.type == "disabled" },
            model = when (effectiveModel.lowercase(java.util.Locale.ROOT)) {
                "deepseek-flash" -> RecognitionLogModel.DEEPSEEK_FLASH
                "deepseek-chat" -> RecognitionLogModel.DEEPSEEK_CHAT
                "deepseek-reasoner" -> RecognitionLogModel.DEEPSEEK_REASONER
                else -> RecognitionLogModel.OTHER
            }, provider = if (request.url.host == "api.deepseek.com")
                RecognitionLogProvider.DEEPSEEK_OFFICIAL
                else RecognitionLogProvider.OTHER)
        runCatching { onCall(nutritionEstimate) }
        try {
            httpClient.newCall(request).awaitResponse { response ->
                metrics?.logEvent(RecognitionLogKind.HTTP_HEADERS, phase,
                    durationMs = elapsed(), request = call, httpStatus = response.code)
                val responseBody = response.body
                if (onPreview != null && response.isSuccessful && responseBody != null) {
                    val source = responseBody.source()
                    if (responseBody.contentType()?.subtype == "event-stream" ||
                        source.peek().readUtf8Line()?.trimStart('\uFEFF', ' ')?.let {
                            it.startsWith("data:") || it.startsWith(":") || it.startsWith("event:")
                        } == true
                    ) {
                        val result = try {
                            ChatStreamParser(onPreview).read(source)
                        } catch (error: RecognitionException) {
                            if (error.cause !is StreamInterrupted) throw error
                            throw StreamingUnsupported()
                        } catch (_: java.io.IOException) {
                            throw StreamingUnsupported()
                        }
                        metrics?.logEvent(RecognitionLogKind.HTTP_BODY, phase,
                            durationMs = elapsed(), request = call, httpStatus = response.code)
                        return@awaitResponse result
                    }
                }
                val raw = responseBody?.string().orEmpty()
                if (onPreview != null && response.code in setOf(400, 422, 501) &&
                    Regex("stream|流式", RegexOption.IGNORE_CASE).containsMatchIn(raw) &&
                    Regex("unsupported|not supported|does not support|unknown parameter|must be false|不支持", RegexOption.IGNORE_CASE)
                        .containsMatchIn(raw)
                ) throw StreamingUnsupported()
                val bodyElapsed = elapsed()
                if (metrics?.loggingEnabled == true) {
                    // Parse only optional numeric metadata. Never retain model content in diagnostics.
                    val metadata = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                    val usage = metadata?.get("usage") as? kotlinx.serialization.json.JsonObject
                    fun tokens(key: String): Long? = (usage?.get(key) as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content?.toLongOrNull()?.takeIf { it >= 0 }
                    val details = usage?.get("completion_tokens_details") as? kotlinx.serialization.json.JsonObject
                    val reasoning = (details?.get("reasoning_tokens") as? kotlinx.serialization.json.JsonPrimitive)
                        ?.content?.toLongOrNull()?.takeIf { it >= 0 }
                    val hasReasoning = runCatching { metadata?.get("choices")?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject?.get("reasoning_content")
                        ?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.content?.isNotBlank() }.getOrNull()
                    metrics.logEvent(RecognitionLogKind.HTTP_BODY, phase,
                        durationMs = bodyElapsed, request = call, httpStatus = response.code,
                        bytes = raw.toByteArray(Charsets.UTF_8).size.toLong(), promptTokens = tokens("prompt_tokens"),
                        completionTokens = tokens("completion_tokens"), reasoningTokens = reasoning, reasoningPresent = hasReasoning)
                }
                if (!response.isSuccessful) {
                    throw RecognitionException(recognitionHttpErrorMessage(response.code))
                }
                chatContent(raw, requireCompleteReply)
            }
        } catch (_: StreamingUnsupported) {
            kotlin.coroutines.coroutineContext.ensureActive()
            onPreview?.invoke("")
            complete(baseUrl, apiKey, model, messages, nutritionEstimate, phase, maxTokens,
                requireCompleteReply, preferThinking, preferJson)
        } catch (error: Exception) {
            metrics?.logEvent(RecognitionLogKind.HTTP_ERROR, phase,
                durationMs = elapsed(), request = call, error = error.logCategory())
            throw error
        }
    }

    private fun isDeepSeekThinkingModel(model: String): Boolean = when (model) {
        "deepseek-flash", "deepseek-v4-flash", "deepseek-v4-flash-vision-exp", "deepseek-v4-pro" -> true
        else -> false
    }

    private fun chatContent(raw: String, requireCompleteReply: Boolean = false): String {
        val choice = try {
            json.parseToJsonElement(raw).jsonObject.getValue("choices").jsonArray.first().jsonObject
        } catch (e: Exception) {
            throw RecognitionException("接口响应中没有有效内容", e)
        }
        if (requireCompleteReply && (choice["finish_reason"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "length") {
            throw RecognitionException("回复达到模型长度限制，请重试或缩短计划日期范围")
        }
        return try {
            choice.getValue("message").jsonObject.getValue("content").jsonPrimitive.content
        } catch (e: Exception) {
            throw RecognitionException("接口响应中没有有效内容", e)
        }
    }

    private fun validate(baseUrl: String, apiKey: String, imageBase64: String) {
        validateConfig(baseUrl, apiKey)
        if (imageBase64.isBlank()) throw RecognitionException("图片数据为空")
    }

    private suspend fun promptMessage(kind: RecognitionPrompt) =
        textMessage("system", kind.resolve(promptOverrides()))

    private fun textMessage(role: String, text: String) =
        ChatMessage(role, listOf(ContentPart(type = "text", text = text)))

    private fun extractJson(content: String): String {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) throw IOException("响应中没有 JSON 对象")
        return content.substring(start, end + 1)
    }

    private fun runtimePrompt(plateSize: String, userDescription: String, mealType: String) = """
        分析这张食物照片。先识别完整菜品，再拆解主要组成并估计可食用重量。
        餐具尺寸：${plateSize.ifBlank { "未提供" }}
        用户补充说明：${userDescription.ifBlank { "未提供" }}
        若补充说明包含“两人份”或“三人份”，请先估计图中整份食物的总可食用重量，应用会在识别完成后换算为单人份。
        用餐类型：${mealType.ifBlank { "未提供" }}
        空缺信息仅根据图片判断，不要擅自当作已知事实。严格返回系统规定的 JSON。
    """.trimIndent()

    private fun Double.formatForPrompt(): String =
        if (this % 1.0 == 0.0) toInt().toString() else "%.1f".format(java.util.Locale.ROOT, this)


}

private fun VisualMealDto.toDomain() = MealRecognition(
    isFoodImage = nutritionLabel != null || isFoodImage,
    mealName = mealName,
    dishes = nutritionLabel?.let { listOf(it.toDish()) } ?: dishes.map { it.toDomain() },
    overallConfidence = overallConfidence.coerceIn(0.0, 1.0),
    confirmationQuestions = confirmationQuestions.take(3),
    imageQualityIssues = imageQualityIssues,
)

private fun VisualDishDto.toDomain(): RecognizedDish = RecognizedDish(
    id = UUID.randomUUID().toString(),
    name = dishName,
    type = runCatching { DishType.valueOf(dishType.uppercase()) }.getOrDefault(DishType.OTHER),
    confidence = dishConfidence.coerceIn(0.0, 1.0),
    components = components.map { it.toDomain() },
    needsConfirmation = needsConfirmation,
    uncertaintyReason = uncertaintyReason,
    children = children.map { it.toDomain() },
)

private fun VisualComponentDto.toDomain(): FoodComponent {
    val estimate = estimatedWeightG.coerceAtLeast(0.0)
    return FoodComponent(
        id = UUID.randomUUID().toString(),
        name = name,
        databaseQuery = databaseQuery,
        chinaDatabaseQuery = chinaDatabaseQuery?.takeIf { it.isNotBlank() } ?: name,
        source = runCatching { ComponentSource.valueOf(source.uppercase()) }.getOrDefault(ComponentSource.INFERRED),
        estimatedWeightG = estimate,
        weightMinG = weightMinG.coerceIn(0.0, estimate),
        weightMaxG = weightMaxG.coerceAtLeast(estimate),
        confidence = confidence.coerceIn(0.0, 1.0),
        needsConfirmation = needsConfirmation,
    )
}
