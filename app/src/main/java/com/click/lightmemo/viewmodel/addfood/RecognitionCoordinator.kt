package com.click.lightmemo.viewmodel

import android.net.Uri
import com.click.lightmemo.FoodApp
import com.click.lightmemo.domain.MealRecognition
import com.click.lightmemo.domain.Nutrition
import com.click.lightmemo.domain.PersonalFoodMatcher
import com.click.lightmemo.domain.PersonalFoodSuggestion
import com.click.lightmemo.domain.withPreferredReferences
import kotlinx.coroutines.CancellationException
import com.click.lightmemo.recognition.RecognitionRequest
import com.click.lightmemo.recognition.RecognitionRequestType
import com.click.lightmemo.recognition.RecognitionService
import com.click.lightmemo.recognition.RecognitionTaskRecord
import com.click.lightmemo.recognition.RecognitionTaskStatus
import com.click.lightmemo.recognition.RecognitionTaskStore
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Owns recognition task start / retry / task-store sync.
 * UI step transitions stay expressed against [AddFoodUiState].
 */
internal fun RecognitionRequest.pendingAssistantReview(): AddStep.Review? {
    val key = assistantReviewId ?: return null
    if (type != RecognitionRequestType.TEXT) return null
    val pending = MealRecognition(false, text.orEmpty(), emptyList(), 0.0, emptyList())
    return AddStep.Review(null, pending, assistantReviewId = key)
}

internal class RecognitionCoordinator(
    private val app: FoodApp,
    private val store: RecognitionTaskStore,
    private val uiState: MutableStateFlow<AddFoodUiState>,
    private val notify: (String) -> Unit,
    private val loadMemories: suspend () -> List<com.click.lightmemo.domain.PersonalFoodMemory> = { app.personalFoodMemoryRepository.readAll() },
) {
    private var activeTaskId: String? = null
    private var completedTaskId: String? = null

    val currentRecord: RecognitionTaskRecord?
        get() = store.state.value

    fun clear(taskId: String? = null) {
        store.clear(taskId)
    }

    fun start(request: RecognitionRequest, startMessage: String) {
        val previous = store.state.value
        if (previous?.status == RecognitionTaskStatus.RUNNING) {
            RecognitionService.cancel(app, previous.request.id)
        }
        store.begin(request)
        uiState.value = uiState.value.copy(
            canRetryRecognition = false,
            error = null,
            aiEstimatingComponentIds = emptySet(),
            pendingImageReuse = null,
        )
        if (request.assistantReviewId == null) notify(startMessage)
        try {
            RecognitionService.start(app, request)
        } catch (error: Exception) {
            val message = error.message ?: "无法启动后台识别"
            store.fail(request.id, message)
            notify(message)
        }
    }

    /** 失败后用原请求重新发起识别（新 id，避免与旧任务冲突）。 */
    fun retry() {
        val record = store.state.value
        if (record?.status != RecognitionTaskStatus.FAILED) return
        val request = record.request
        val state = uiState.value
        when (request.type) {
            RecognitionRequestType.MANUAL_GRAMS,
            RecognitionRequestType.MANUAL_PORTIONS,
            -> {
                val name = request.foodName.orEmpty()
                val grams = record.estimatedPortionGrams ?: request.grams ?: 0.0
                uiState.value = state.copy(
                    step = AddStep.Review(
                        imageUri = null,
                        result = buildManualMealRecognition(name, grams, Nutrition()),
                    ),
                    recognizing = true,
                    recognitionStage = com.click.lightmemo.domain.RecognitionStage.PREPARING,
                    quantityMode = if (request.type == RecognitionRequestType.MANUAL_PORTIONS) {
                        QuantityMode.PORTIONS
                    } else {
                        state.quantityMode
                    },
                    portionCount = request.portions ?: state.portionCount,
                )
            }

            RecognitionRequestType.REPLACE_DISH -> {
                val base = request.baseResult ?: return
                uiState.value = state.copy(
                    step = AddStep.Review(request.imageUri, base, assistantReviewId = request.assistantReviewId),
                    recognizing = true,
                    recognitionStage = com.click.lightmemo.domain.RecognitionStage.PREPARING,
                    replacingDishId = request.replaceDishId,
                )
            }

            RecognitionRequestType.TEXT,
            RecognitionRequestType.IMAGE,
            -> {
                uiState.value = state.copy(
                    step = request.pendingAssistantReview() ?: AddStep.PickSource,
                    quickInput = request.text ?: request.foodName ?: state.quickInput,
                    recognizing = true,
                    recognitionStage = com.click.lightmemo.domain.RecognitionStage.PREPARING,
                )
            }
        }
        start(
            request.copy(id = java.util.UUID.randomUUID().toString()),
            "正在重试识别…",
        )
    }

    suspend fun sync(record: RecognitionTaskRecord?) {
        if (record == null) {
            uiState.value = uiState.value.copy(
                recognizing = false,
                recognitionStage = null,
                replacingDishId = null,
                pendingImageReuse = null,
            )
            return
        }

        val request = record.request
        if (record.status == RecognitionTaskStatus.COMPLETED && completedTaskId == request.id) return
        val baseState = uiState.value.copy(
            mealType = request.mealType,
            targetDateEpochDay = request.targetDateEpochDay,
            mealMinuteOfDay = request.mealMinuteOfDay,
            note = request.note,
            selectedTags = request.selectedTags.toSet(),
            plateSize = request.plateSize,
        )
        when (record.status) {
            RecognitionTaskStatus.AWAITING_CACHE_CONFIRMATION -> {
                uiState.value = baseState.copy(recognizing = false, recognitionStage = null, pendingImageReuse = request)
            }
            RecognitionTaskStatus.RUNNING -> {
                activeTaskId = request.id
                val step = when (request.type) {
                    RecognitionRequestType.MANUAL_GRAMS,
                    RecognitionRequestType.MANUAL_PORTIONS,
                    -> {
                        val name = request.foodName.orEmpty()
                        val grams = request.grams ?: 0.0
                        val existing = uiState.value.step as? AddStep.Review
                        existing ?: AddStep.Review(
                            imageUri = null,
                            result = buildManualMealRecognition(name, grams, Nutrition()),
                        )
                    }

                    RecognitionRequestType.REPLACE_DISH -> AddStep.Review(
                        imageUri = request.imageUri,
                        result = request.baseResult ?: return,
                        originalResult = request.baseOriginalResult ?: request.baseResult,
                        assistantReviewId = request.assistantReviewId,
                    )

                    else -> request.pendingAssistantReview() ?: AddStep.PickSource
                }
                uiState.value = baseState.copy(
                    step = step,
                    quickInput = request.text ?: request.foodName ?: baseState.quickInput,
                    quantityMode = if (request.type == RecognitionRequestType.MANUAL_PORTIONS) {
                        QuantityMode.PORTIONS
                    } else {
                        baseState.quantityMode
                    },
                    portionCount = request.portions ?: baseState.portionCount,
                    recognizing = true,
                    recognitionStage = record.stage,
                    replacingDishId = request.replaceDishId,
                    error = null,
                    pendingImageReuse = null,
                )
            }

            RecognitionTaskStatus.COMPLETED -> {
                val previousReview = uiState.value.step as? AddStep.Review
                val shouldNotify = activeTaskId == request.id
                activeTaskId = null
                when (request.type) {
                    RecognitionRequestType.MANUAL_GRAMS,
                    RecognitionRequestType.MANUAL_PORTIONS,
                    -> {
                        val name = request.foodName.orEmpty()
                        val grams = record.estimatedPortionGrams
                            ?: request.grams
                            ?: 0.0
                        val nutrition = record.manualNutrition ?: Nutrition()
                        uiState.value = baseState.copy(
                            step = reviewWithMemory(
                                imageUri = null,
                                result = buildManualMealRecognition(name, grams, nutrition),
                            ),
                            quantityMode = if (request.type == RecognitionRequestType.MANUAL_PORTIONS) {
                                QuantityMode.PORTIONS
                            } else {
                                QuantityMode.GRAMS
                            },
                            portionCount = request.portions ?: baseState.portionCount,
                            estimatedPortionGrams = record.estimatedPortionGrams,
                            manualNutrition = nutrition,
                            recognizing = false,
                            recognitionStage = null,
                            replacingDishId = null,
                            error = null,
                        )
                    }

                    RecognitionRequestType.TEXT,
                    RecognitionRequestType.IMAGE,
                    -> record.result?.let { result ->
                        uiState.value = baseState.copy(
                            step = reviewWithMemory(record.imageUri, result).copy(assistantReviewId = request.assistantReviewId),
                            quickInput = request.text ?: request.foodName ?: baseState.quickInput,
                            recognizing = false,
                            recognitionStage = null,
                            replacingDishId = null,
                            error = null,
                        )
                    }

                    RecognitionRequestType.REPLACE_DISH -> record.result?.let { replacement ->
                        uiState.value = baseState.copy(
                            step = reviewWithMemory(
                                request.imageUri,
                                mergeReplacement(request, replacement),
                                previousReview?.originalResult,
                            ).copy(assistantReviewId = request.assistantReviewId),
                            recognizing = false,
                            recognitionStage = null,
                            replacingDishId = null,
                            error = null,
                        )
                    }
                }
                completedTaskId = request.id
                if (shouldNotify) {
                    notify(
                        when (request.type) {
                            RecognitionRequestType.MANUAL_GRAMS,
                            RecognitionRequestType.MANUAL_PORTIONS,
                            -> "营养识别完成，已自动回填"
                            RecognitionRequestType.REPLACE_DISH -> "菜品已更换"
                            else -> "识别完成，请确认结果"
                        },
                    )
                }
            }

            RecognitionTaskStatus.FAILED -> {
                val shouldNotify = activeTaskId == request.id
                activeTaskId = null
                uiState.value = baseState.copy(
                    step = request.pendingAssistantReview() ?: baseState.step,
                    recognizing = false,
                    recognitionStage = null,
                    replacingDishId = null,
                    error = record.error ?: "识别失败",
                    canRetryRecognition = true,
                )
                if (shouldNotify) notify(record.error ?: "识别失败")
            }
        }
    }

    private fun mergeReplacement(
        request: RecognitionRequest,
        replacement: MealRecognition,
    ): MealRecognition {
        val original = request.baseResult ?: return replacement
        val replacementDishes = replacement.dishes.mapIndexed { index, dish ->
            val fresh = dish.withFreshIds()
            if (index == 0) fresh.copy(id = request.replaceDishId ?: fresh.id) else fresh
        }
        return original.copy(
            dishes = original.dishes.flatMap { dish ->
                if (dish.id == request.replaceDishId) replacementDishes else listOf(dish)
            },
        )
    }

    private suspend fun reviewWithMemory(
        imageUri: String?,
        result: MealRecognition,
        originalResult: MealRecognition? = null,
    ): AddStep.Review {
        if (result.isNutritionLabel) return AddStep.Review(imageUri, result, originalResult ?: result)
        return try {
            val memories = loadMemories()
            val suggestions = result.dishes.mapNotNull { dish ->
                val match = PersonalFoodMatcher.match(dish.name, memories) ?: return@mapNotNull null
                val preferred = if (match.canApply) dish.withPreferredReferences(match.memory) else dish
                PersonalFoodSuggestion(dish.id, match, referenceApplied = preferred != dish)
            }
            val assisted = result.copy(dishes = result.dishes.map { dish ->
                val suggestion = suggestions.find { it.dishId == dish.id }
                if (suggestion?.match?.canApply == true) dish.withPreferredReferences(suggestion.match.memory) else dish
            })
            AddStep.Review(imageUri, assisted, originalResult ?: assisted, result, suggestions)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AddStep.Review(imageUri, result, originalResult ?: result)
        }
    }
}
