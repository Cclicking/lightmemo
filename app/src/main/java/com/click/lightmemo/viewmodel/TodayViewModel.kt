package com.click.lightmemo.viewmodel

import android.app.Application
import com.click.lightmemo.domain.MealSuggestion
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.click.lightmemo.FoodApp
import com.click.lightmemo.data.PresetFood
import com.click.lightmemo.domain.DayNutritionSummary
import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.Nutrition
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.catch
import com.click.lightmemo.data.DefaultRecommendationFoods
import com.click.lightmemo.data.DefaultPresetFoods
import com.click.lightmemo.data.RecommendationFeedback
import com.click.lightmemo.data.RecommendationFeedbackEntity
import com.click.lightmemo.domain.DishRecommendation
import com.click.lightmemo.domain.FoodPreference
import com.click.lightmemo.domain.RecommendationContext
import com.click.lightmemo.domain.PairingContext
import com.click.lightmemo.domain.normalizeFoodName
import com.click.lightmemo.domain.toFoodLog
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

// Each notification owns exactly one reversible transaction, even for a multi-select action.
internal class TodayUndo(
    val message: String,
    val before: List<FoodLog>,
    val after: List<FoodLog>,
)

data class TodayUiState(
    val date: LocalDate = LocalDate.now(),
    val entries: List<FoodLog> = emptyList(),
    val historyReady: Boolean = false,
    val entriesByDate: Map<Long, List<FoodLog>> = emptyMap(),
    val targetSettings: com.click.lightmemo.data.AppSettings = com.click.lightmemo.data.AppSettings(),
    val target: Float = 1800f,
    val total: Nutrition = Nutrition(),
    val proteinTarget: Float = 120f,
    val carbsTarget: Float = 250f,
    val fatTarget: Float = 60f,
) {
    val progress: Float
        get() = if (target <= 0f) 0f else (total.caloriesKcal / target).toFloat().coerceIn(0f, 1.2f)
}

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(app: Application) : AndroidViewModel(app) {
    private val foodApp = app as FoodApp
    private val repo = foodApp.foodLogRepository
    val readError: StateFlow<String?> = repo.readError
    private val settingsRepo = (app as FoodApp).settingsRepository

    private val _date = MutableStateFlow(LocalDate.now())
    val date: StateFlow<LocalDate> = _date
    private val pendingUndo = MutableStateFlow<TodayUndo?>(null)
    internal val undo: StateFlow<TodayUndo?> = pendingUndo
    val operationError = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    init {
        viewModelScope.launch {
            var previous = LocalDate.now()
            currentDateFlow().collect { current ->
                if (_date.value == previous) _date.value = current
                previous = current
            }
        }
    }

    /** Window covering day-swipe neighbors and adjacent calendar pages (±1 month). */
    private val logWindow = combine(_date, currentDateFlow()) { date, today ->
        val monthStart = YearMonth.from(date).minusMonths(1).atDay(1)
        val from = minOf(monthStart.toEpochDay(), date.minusDays(30).toEpochDay())
        val to = minOf(
            today.toEpochDay(),
            YearMonth.from(date).plusMonths(1).atEndOfMonth().toEpochDay(),
        )
        from to to
    }.distinctUntilChanged()

    val uiState: StateFlow<TodayUiState> = combine(
        logWindow.flatMapLatest { (from, to) -> repo.logsInRange(from, to).map { Triple(from, to, it) } },
        settingsRepo.settings,
        _date,
    ) { (from, to, logs), settings, date ->
        val entries = logs.filter { it.dateEpochDay == date.toEpochDay() }
        val targets = settings.targetsForDate(date.toEpochDay())
        TodayUiState(
            targetSettings = settings,
            date = date,
            entries = entries,
            historyReady = from <= date.toEpochDay() - 30 && to >= date.toEpochDay(),
            entriesByDate = logs.groupBy { it.dateEpochDay },
            target = targets.calories,
            proteinTarget = targets.proteinG,
            carbsTarget = targets.carbsG,
            fatTarget = targets.fatG,
            total = entries.fold(Nutrition()) { acc, item -> acc + item.nutrition },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    fun previousDay() = _date.update { it.minusDays(1) }

    fun nextDay() = _date.update { it.plusDays(1) }

    fun selectDate(date: LocalDate) {
        _date.value = date
    }

    fun delete(id: Long) = deleteSelected(listOf(id))

    fun deleteSelected(ids: Collection<Long>) {
        val selectedIds = ids.distinct()
        if (selectedIds.isEmpty()) return
        perform {
            val deleted = selectedIds.mapNotNull { repo.getById(it) }
            if (deleted.isEmpty()) return@perform
            repo.applyChange(deleted, emptyList())
            val message = deleted.singleOrNull()?.let { "已删除「${it.name}」" }
                ?: "已删除 ${deleted.size} 项食物"
            offerUndo(TodayUndo(message, deleted, emptyList()))
        }
    }

    fun importSelected(ids: Collection<Long>) {
        val selectedIds = ids.distinct()
        if (selectedIds.isEmpty()) return
        perform {
            val now = LocalTime.now()
            val minuteOfDay = now.hour * 60 + now.minute
            val mealType = mealTypeForMinuteOfDay(minuteOfDay)
            val today = LocalDate.now().toEpochDay()
            val createdAt = System.currentTimeMillis()
            val copies = selectedIds.mapNotNull { repo.getById(it) }.map { entry ->
                entry.copy(
                    id = 0L,
                    mealType = mealType,
                    dateEpochDay = today,
                    createdAtMillis = createdAt,
                    mealMinuteOfDay = minuteOfDay,
                )
            }
            if (copies.isNotEmpty()) {
                val saved = repo.applyChange(emptyList(), copies)
                offerUndo(TodayUndo("已再记一次 ${saved.size} 项食物", emptyList(), saved))
            }
        }
    }

    private fun offerUndo(action: TodayUndo) {
        pendingUndo.value = action
        viewModelScope.launch {
            delay(10_000)
            pendingUndo.compareAndSet(action, null)
        }
    }

    internal fun undoAction(action: TodayUndo) = perform {
        if (pendingUndo.value !== action) return@perform
        repo.applyChange(action.after, action.before)
        pendingUndo.compareAndSet(action, null)
    }

    fun update(entry: FoodLog, onSaved: () -> Unit) {
        updateAll(listOf(entry), onSaved)
    }

    fun updateAll(entries: Collection<FoodLog>, onSaved: () -> Unit) {
        val updates = entries.filter { it.id > 0L }.distinctBy { it.id }
        if (updates.isEmpty()) {
            onSaved()
            return
        }
        if (busy.value) return
        busy.value = true
        operationError.value = null
        foodApp.appScope.launch {
            try {
                repo.updateAll(updates)
                withContext(Dispatchers.Main.immediate) { onSaved() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                operationError.value = e.message ?: "操作失败，请重试"
            } finally {
                withContext(Dispatchers.Main.immediate) { busy.value = false }
            }
        }
    }

    internal val suggestions = MealSuggestions(app)

    internal fun disableSuggestions() = perform { settingsRepo.updateMealSuggestions(false) }

    internal fun recordMeal(item: MealSuggestion) = perform {
        val minute = LocalTime.now().toSecondOfDay() / 60
        if (item.day != LocalDate.now().toEpochDay() || item.distance(minute) > 60 ||
            !uiState.value.targetSettings.mealSuggestions) return@perform
        val timestamp = System.currentTimeMillis()
        val saved = repo.recordSuggestion(item.foods.map {
            it.copy(dateEpochDay = item.day, mealMinuteOfDay = minute, createdAtMillis = timestamp)
        })
        offerUndo(TodayUndo("已记录${item.meal.label}", emptyList(), saved))
        // A direct tap is explicit evidence even when it takes less than three seconds.
        viewModelScope.launch {
            try {
                suggestions.expose(item, timestamp, saved.minOf { it.id } - 1)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                android.util.Log.w("MealSuggestions", "Unable to persist acceptance", e)
            }
        }
    }

    private fun perform(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        operationError.value = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                operationError.value = e.message ?: "操作失败，请重试"
            } finally {
                busy.value = false
            }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(app: Application) : AndroidViewModel(app) {
    private val foodApp = app as FoodApp
    private val repo = (app as FoodApp).foodLogRepository
    val readError: StateFlow<String?> = repo.readError
    private val settingsRepo = (app as FoodApp).settingsRepository

    private val period = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)
    private val healthRefresh = MutableStateFlow(0L)
    private val healthRepository = com.click.lightmemo.health.HealthConnectRepository(app)
    val calorieExpenditure = combine(period, currentDateFlow(), healthRefresh) { selected, today, _ ->
        selected ?: (today.minusDays(today.dayOfWeek.value.toLong() - 1) to
            today.minusDays(today.dayOfWeek.value.toLong() - 1).plusDays(6))
    }.flatMapLatest { (start, end) ->
        kotlinx.coroutines.flow.flow {
            emit(com.click.lightmemo.health.CalorieExpenditureState())
            try {
                emit(healthRepository.readDailyCalories(start, end))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SecurityException) {
                emit(com.click.lightmemo.health.CalorieExpenditureState(
                    status = com.click.lightmemo.health.HealthConnectStatus.PERMISSION_REQUIRED,
                    permissions = setOf(com.click.lightmemo.health.HealthConnectRepository.READ_CALORIES),
                ))
            } catch (e: Exception) {
                emit(com.click.lightmemo.health.CalorieExpenditureState(
                    status = com.click.lightmemo.health.HealthConnectStatus.ERROR,
                ))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.click.lightmemo.health.CalorieExpenditureState())

    fun refreshCalorieExpenditure() { healthRefresh.value += 1 }

    data class RecommendationSession(
        val hasResult: Boolean = false,
        val dishName: String? = null,
        val recentResults: List<String> = emptyList(),
        val savedDishName: String? = null,
    )

    private val _recommendationSession = MutableStateFlow(RecommendationSession())
    val recommendationSession: StateFlow<RecommendationSession> = _recommendationSession
    val recommendationOperation = MutableStateFlow(RecommendationOperation())
    private val recommendationRepo = foodApp.recommendationRepository
    val recommendationFeedback: StateFlow<List<RecommendationFeedbackEntity>> = recommendationRepo.feedback
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    data class StatsUiState(
        val rangeDays: Int = 7,
        val elapsedDays: Int = 0,
        val daily: List<DayNutritionSummary> = emptyList(),
        val loggedEpochDays: Set<Long> = emptySet(),
        val calendarDays: List<DayNutritionSummary> = emptyList(),
        val mealTiming: List<MealTimingDay> = emptyList(),
        val averageKcal: Double = 0.0,
        val averageNutrition: Nutrition = Nutrition(),
        val todayNutrition: Nutrition = Nutrition(),
        val foodPresets: List<PresetFood> = emptyList(),
        val recordedFoods: List<PresetFood> = emptyList(),
        val foodFrequency: Map<String, Int> = emptyMap(),
        val foodMealFrequency: Map<MealType, Map<String, Int>> = emptyMap(),
        val recentFoodNames: Set<String> = emptySet(),
        val mealCalories: Map<MealType, Double> = emptyMap(),
        val maxKcal: Double = 0.0,
        val timedDays: Int = 0,
        val averageIntakesPerDay: Double = 0.0,
        val averageFirstMealMinute: Int? = null,
        val averageLastMealMinute: Int? = null,
        val averageEatingWindowMinutes: Int? = null,
        val regularityScore: Int? = null,
        val daysHitTarget: Int = 0,
        val daysOverTarget: Int = 0,
        val loggedDays: Int = 0,
        val targetSettings: com.click.lightmemo.data.AppSettings = com.click.lightmemo.data.AppSettings(),
        val averageTargets: com.click.lightmemo.data.DailyTargets = com.click.lightmemo.data.DailyTargets(1800f, 120f, 60f, 250f),
        val target: Float = 1800f,
        val proteinTarget: Float = 120f,
        val carbsTarget: Float = 250f,
        val fatTarget: Float = 60f,
    ) {
        val hasData: Boolean get() = loggedDays > 0
    }

    private data class StatsWindow(
        val from: Long,
        val to: Long,
        val periodStart: LocalDate,
        val periodEnd: LocalDate,
        val today: LocalDate,
    )

    private val window = combine(period, currentDateFlow()) { selectedPeriod, today ->
        val start = selectedPeriod?.first ?: today.minusDays(today.dayOfWeek.value.toLong() - 1)
        val end = selectedPeriod?.second ?: start.plusDays(6)
        // Adjacent periods so calendar rings are populated while dragging.
        val previewFrom = start.minusMonths(1).minusWeeks(1)
        val previewTo = minOf(end.plusMonths(1).plusWeeks(1), today)
        StatsWindow(
            from = previewFrom.toEpochDay(),
            to = previewTo.toEpochDay(),
            periodStart = start,
            periodEnd = end,
            today = today,
        )
    }.distinctUntilChanged()

    // Period changes do not invalidate all-time frequencies. Recency changes at midnight.
    private val history = combine(repo.allLogs(), currentDateFlow(), ::summarizeHistory)

    private val periodLogs = window.flatMapLatest { w ->
        repo.logsInRange(w.from, w.to).map { logs -> w to logs }
    }

    val uiState: StateFlow<StatsUiState> = combine(
        periodLogs,
        settingsRepo.settings,
        settingsRepo.foodPresets,
        history,
    ) { (w, logs), settings, foodPresets, history ->
        summarize(logs, w, settings, foodPresets, history)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(60_000), StatsUiState())

    internal suspend fun assistantSnapshot(start: LocalDate, end: LocalDate, today: LocalDate): Pair<StatsUiState, List<FoodLog>> {
        val window = StatsWindow(start.toEpochDay(), end.toEpochDay(), start, end, today)
        val logs = repo.allLogs().first()
        check(readError.value == null)
        val state = withContext(Dispatchers.Default) {
            summarize(logs, window, settingsRepo.settings.first(), settingsRepo.foodPresets.first(), summarizeHistory(logs, today))
        }
        return state to logs.filter { it.dateEpochDay in window.from..minOf(window.to, today.toEpochDay()) }
    }

    private fun summarize(
        logs: List<FoodLog>, w: StatsWindow, settings: com.click.lightmemo.data.AppSettings,
        foodPresets: List<PresetFood>, history: FoodHistory,
    ): StatsUiState {
        val start = w.periodStart
        val end = w.periodEnd
        val today = w.today
        val from = start.toEpochDay()
        val to = end.toEpochDay()
        val days = (to - from + 1).toInt()
        val filtered = logs.filter { it.dateEpochDay in from..minOf(to, today.toEpochDay()) }
        val grouped = filtered.groupBy { it.dateEpochDay }
        val mealCalories = MealType.entries.associateWith { mealType ->
            filtered.asSequence()
                .filter { it.mealType == mealType }
                .sumOf { it.nutrition.caloriesKcal }
        }
        val daily = (0 until days).map { offset ->
            val day = from + offset
            DayNutritionSummary(
                dateEpochDay = day,
                total = grouped[day].orEmpty().fold(Nutrition()) { acc, i -> acc + i.nutrition },
            )
        }
        val mealTiming = (0 until days).map { offset ->
            val dateEpochDay = from + offset
            val points = grouped[dateEpochDay].orEmpty()
                .mapNotNull { entry ->
                    entry.mealMinuteOfDay?.let { minute -> minute to entry.mealType }
                }
                // Recognition can save several dishes for one meal. Collapse those records
                // into one intake point so the regularity chart reflects meals, not dishes.
                .groupBy { it.first }
                .toSortedMap()
                .map { (minute, entriesAtSameTime) ->
                    IntakeTimePoint(minuteOfDay = minute, mealType = entriesAtSameTime.first().second)
                }
            MealTimingDay(dateEpochDay = dateEpochDay, points = points)
        }
        val daysWithTiming = mealTiming.filter { it.points.isNotEmpty() }
        val averageFirstMealMinute = daysWithTiming.mapNotNull { it.firstMinute }.averageOrNullInt()
        val averageLastMealMinute = daysWithTiming.mapNotNull { it.lastMinute }.averageOrNullInt()
        val averageEatingWindowMinutes = daysWithTiming.map { it.eatingWindowMinutes }.averageOrNullInt()
        val averageIntakesPerDay = daysWithTiming.map { it.points.size }.average().takeUnless { it.isNaN() } ?: 0.0
        val elapsedDays = (minOf(to, today.toEpochDay()) - from + 1).toInt().coerceIn(0, days)
        val calendarDays = logs.filter { it.dateEpochDay in w.from..w.to }
            .groupBy { it.dateEpochDay }
            .map { (epochDay, entries) ->
                DayNutritionSummary(epochDay, entries.fold(Nutrition()) { total, entry -> total + entry.nutrition })
            }
        val logged = daily.filter { grouped.containsKey(it.dateEpochDay) }
        val todayNutrition = logs
            .asSequence()
            .filter { it.dateEpochDay == today.toEpochDay() }
            .fold(Nutrition()) { acc, item -> acc + item.nutrition }
        val historicalTargets = logged.map { settings.targetsForDate(it.dateEpochDay) }
        val todayTargets = settings.targetsForDate(today.toEpochDay())
        val averageTargets = if (historicalTargets.isEmpty()) todayTargets else com.click.lightmemo.data.DailyTargets(
            historicalTargets.map { it.calories }.average().toFloat(),
            historicalTargets.map { it.proteinG }.average().toFloat(),
            historicalTargets.map { it.fatG }.average().toFloat(),
            historicalTargets.map { it.carbsG }.average().toFloat(),
        )
        return StatsUiState(
            averageTargets = averageTargets,
            targetSettings = settings,
            rangeDays = days,
            daily = daily,
            loggedEpochDays = grouped.keys,
            calendarDays = calendarDays,
            averageKcal = if (logged.isEmpty()) 0.0 else logged.map { it.total.caloriesKcal }.average(),
            averageNutrition = logged.fold(Nutrition()) { acc, day -> acc + day.total }
                .times(1.0 / logged.size.coerceAtLeast(1)),
            todayNutrition = todayNutrition,
            foodPresets = foodPresets,
            recordedFoods = history.recordedFoods,
            foodFrequency = history.foodFrequency,
            foodMealFrequency = history.foodMealFrequency,
            recentFoodNames = history.recentFoodNames,
            mealCalories = mealCalories,
            maxKcal = daily.maxOfOrNull { it.total.caloriesKcal } ?: 0.0,
            mealTiming = mealTiming,
            timedDays = daysWithTiming.size,
            averageIntakesPerDay = averageIntakesPerDay,
            averageFirstMealMinute = averageFirstMealMinute,
            averageLastMealMinute = averageLastMealMinute,
            averageEatingWindowMinutes = averageEatingWindowMinutes,
            regularityScore = calculateRegularityScore(daysWithTiming, elapsedDays),
            daysHitTarget = logged.count { it.total.caloriesKcal in 0.0..settings.targetsForDate(it.dateEpochDay).calories.toDouble() },
            daysOverTarget = logged.count { it.total.caloriesKcal > settings.targetsForDate(it.dateEpochDay).calories },
            loggedDays = logged.size,
            elapsedDays = elapsedDays,
            target = todayTargets.calories,
            proteinTarget = todayTargets.proteinG,
            carbsTarget = todayTargets.carbsG,
            fatTarget = todayTargets.fatG,
        )
    }

    fun setPeriod(start: LocalDate, end: LocalDate) {
        require(!end.isBefore(start))
        period.value = start to end
    }

    fun saveRecommendationResult(dishName: String) {
        _recommendationSession.value = RecommendationSession(
            hasResult = true,
            dishName = dishName,
            recentResults = (_recommendationSession.value.recentResults + dishName).takeLast(3),
        )
    }

    internal suspend fun assistantRecommendationContext(state: StatsUiState) =
        recommendationContext(state, recommendationRepo.feedback.first())

    fun recommendationContext(
        state: StatsUiState, feedback: List<RecommendationFeedbackEntity> = recommendationFeedback.value,
    ): RecommendationContext {
        val time = LocalTime.now()
        val meal = mealTypeForMinuteOfDay(time.hour * 60 + time.minute)
        return RecommendationContext(
            presets = DefaultRecommendationFoods + DefaultPresetFoods + state.foodPresets,
            recordedFoods = state.recordedFoods, todayNutrition = state.todayNutrition,
            target = state.target.toDouble(), proteinTarget = state.proteinTarget.toDouble(),
            carbsTarget = state.carbsTarget.toDouble(), fatTarget = state.fatTarget.toDouble(),
            foodFrequency = state.foodFrequency.entries.groupBy { normalizeFoodName(it.key) }
                .mapValues { (_, rows) -> rows.sumOf { it.value } },
            recentFoodNames = state.recentFoodNames.mapTo(mutableSetOf(), ::normalizeFoodName),
            mealFrequency = state.foodMealFrequency[meal].orEmpty(),
            preferences = feedback.associate { row -> row.foodName to FoodPreference(
                row.likedCount, row.acceptedCount, row.dislikedCount, row.skippedCount, row.lastRejectedAtMillis,
            ) },
        )
    }

    fun clearRecommendationMessage() { recommendationOperation.update { it.copy(message = null) } }

    fun recommendationOpened() {
        foodApp.recordDiagnostic(com.click.lightmemo.data.LocalDiagnosticsEntity(LocalDate.now().toEpochDay(), recommendationOpenCount = 1))
    }

    fun pairingContext(state: StatsUiState, mainAlreadyRecorded: Boolean): PairingContext = PairingContext(
        target = Nutrition(state.target.toDouble(), state.proteinTarget.toDouble(), state.carbsTarget.toDouble(), state.fatTarget.toDouble()),
        todayNutrition = state.todayNutrition,
        userPresets = state.foodPresets.filterNot { it in DefaultPresetFoods },
        recordedFoods = state.recordedFoods,
        foodFrequency = state.foodFrequency,
        mainAlreadyRecorded = mainAlreadyRecorded,
    )

    fun completeRecommendationPick(name: String, skippedName: String?) {
        foodApp.recordDiagnostic(com.click.lightmemo.data.LocalDiagnosticsEntity(LocalDate.now().toEpochDay(),
            recommendationDrawCount = 1, recommendationSkipCount = if (skippedName != null && skippedName != name) 1 else 0))
        saveRecommendationResult(name)
        clearRecommendationMessage()
        if (skippedName != null && skippedName != name) {
            viewModelScope.launch {
                try { recommendationRepo.record(skippedName, RecommendationFeedback.SKIPPED) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { recommendationOperation.update { it.copy(message = "推荐已更新，偏好暂未保存") } }
            }
        }
    }

    fun likeRecommendation(name: String) {
        if (recommendationOperation.value.busy) return
        recommendationOperation.value = RecommendationOperation(busy = true)
        viewModelScope.launch {
            try {
                val liked = recommendationRepo.toggleLike(name)
                if (liked) foodApp.diagnosticsRepository.recordSafely(com.click.lightmemo.data.LocalDiagnosticsEntity(
                    LocalDate.now().toEpochDay(), recommendationLikeCount = 1))
                recommendationOperation.value = RecommendationOperation(message = if (liked) "已记住你的喜欢" else "已取消喜欢")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { recommendationOperation.value = RecommendationOperation(message = "偏好保存失败，请重试") }
            finally { recommendationOperation.update { it.copy(busy = false) } }
        }
    }

    fun acceptRecommendation(dish: DishRecommendation, grams: Double, meal: MealType, onSaved: () -> Unit = {}) {
        if (recommendationOperation.value.busy || recommendationSession.value.savedDishName == dish.preset.name) return
        recommendationOperation.value = RecommendationOperation(busy = true)
        viewModelScope.launch {
            try {
                val time = LocalTime.now()
                val log = dish.toFoodLog(grams, meal, LocalDate.now().toEpochDay(), time.hour * 60 + time.minute, System.currentTimeMillis())
                val saved = recommendationRepo.saveAccepted(log, repo)
                onSaved()
                foodApp.diagnosticsRepository.recordSafely(com.click.lightmemo.data.LocalDiagnosticsEntity(
                    LocalDate.now().toEpochDay(), recommendationAcceptCount = 1))
                _recommendationSession.update { it.copy(savedDishName = dish.preset.name) }
                foodApp.personalFoodMemoryRepository.learnAfterSave(log, log.copy(
                    grams = dish.preset.defaultGrams, nutrition = dish.nutrition, components = dish.preset.components,
                ))
                recommendationOperation.value = RecommendationOperation(message = if (saved.feedbackSaved) "已记录${dish.preset.name}" else "饮食已记录，偏好暂未保存")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { recommendationOperation.value = RecommendationOperation(message = "记录失败：${e.message.orEmpty()}") }
            finally { recommendationOperation.update { it.copy(busy = false) } }
        }
    }
}

data class RecommendationOperation(val busy: Boolean = false, val message: String? = null)

data class IntakeTimePoint(
    val minuteOfDay: Int,
    val mealType: MealType,
)

data class MealTimingDay(
    val dateEpochDay: Long,
    val points: List<IntakeTimePoint>,
) {
    val firstMinute: Int? get() = points.minOfOrNull { it.minuteOfDay }
    val lastMinute: Int? get() = points.maxOfOrNull { it.minuteOfDay }
    val eatingWindowMinutes: Int get() = (lastMinute ?: 0) - (firstMinute ?: 0)
}

private fun List<Int>.averageOrNullInt(): Int? = takeIf { isNotEmpty() }?.average()?.roundToInt()

/**
 * A descriptive score for timing consistency, not a health assessment. It combines time
 * variation, consistency of the number of daily intakes, and how many elapsed days have data.
 */
private fun calculateRegularityScore(days: List<MealTimingDay>, elapsedDays: Int): Int? {
    if (days.size < 2) return null
    val firstTimes = days.mapNotNull { it.firstMinute }
    val lastTimes = days.mapNotNull { it.lastMinute }
    val firstAverage = firstTimes.average()
    val lastAverage = lastTimes.average()
    val firstDeviation = firstTimes.map { abs(it - firstAverage) }.average()
    val lastDeviation = lastTimes.map { abs(it - lastAverage) }.average()
    val timingScore = (1.0 - ((firstDeviation + lastDeviation) / 2.0) / 180.0).coerceIn(0.0, 1.0)

    val intakeCounts = days.map { it.points.size.toDouble() }
    val countAverage = intakeCounts.average()
    val countDeviation = intakeCounts.map { abs(it - countAverage) }.average()
    val countScore = (1.0 - countDeviation / countAverage.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
    val coverageScore = (days.size.toDouble() / elapsedDays.coerceAtLeast(1)).coerceIn(0.0, 1.0)

    return ((timingScore * 0.55 + countScore * 0.25 + coverageScore * 0.20) * 100.0)
        .roundToInt()
        .coerceIn(0, 100)
}

internal fun currentDateFlow() = flow {
    while (true) {
        emit(LocalDate.now())
        delay(30_000)
    }
}.distinctUntilChanged()

internal data class FoodHistory(
    val recordedFoods: List<PresetFood>,
    val foodFrequency: Map<String, Int>,
    val foodMealFrequency: Map<MealType, Map<String, Int>>,
    val recentFoodNames: Set<String>,
)

internal fun summarizeHistory(allLogs: List<FoodLog>, today: LocalDate): FoodHistory {
    val recordedFoods = allLogs
        .asSequence()
        .filter { it.name.isNotBlank() }
        .groupBy { it.name.trim() }
        .mapNotNull { (name, entries) ->
            val latest = entries.maxByOrNull { it.createdAtMillis } ?: return@mapNotNull null
            PresetFood(
                id = "recorded:$name",
                name = name,
                defaultGrams = latest.grams.coerceAtLeast(1.0),
                portionLabel = "历史记录",
                nutrition = latest.nutrition,
                components = latest.components,
            )
        }
    val foodFrequency = allLogs
        .asSequence()
        .filter { it.name.isNotBlank() }
        .groupingBy { it.name.trim() }
        .eachCount()
    val recentFoodCutoff = today.minusDays(14).toEpochDay()
    val recentFoodNames = allLogs
        .asSequence()
        .filter { it.dateEpochDay in recentFoodCutoff..today.toEpochDay() }
        .map { it.name.trim() }
        .filter { it.isNotBlank() }
        .toSet()
    return FoodHistory(
        recordedFoods = recordedFoods,
        foodFrequency = foodFrequency,
        foodMealFrequency = allLogs.groupBy { it.mealType }.mapValues { (_, entries) ->
            entries.groupingBy { normalizeFoodName(it.name) }.eachCount()
        },
        recentFoodNames = recentFoodNames,
    )
}
