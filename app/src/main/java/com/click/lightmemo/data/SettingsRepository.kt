package com.click.lightmemo.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject

private val Context.settingsStore by preferencesDataStore(name = "food_settings")
private val settingsJson = Json { ignoreUnknownKeys = true }

const val DEFAULT_API_BASE_URL = "https://api.deepseek.com"
const val DEFAULT_API_MODEL = "deepseek-flash"
const val DEFAULT_PROFILE_HEIGHT_CM = 170f
const val DEFAULT_PROFILE_WEIGHT_KG = 60f
const val DEFAULT_PROFILE_AGE_YEARS = 25
const val DEFAULT_BREAKFAST_REMINDER_MINUTE = 8 * 60
const val DEFAULT_LUNCH_REMINDER_MINUTE = 12 * 60
const val DEFAULT_DINNER_REMINDER_MINUTE = 18 * 60

enum class Gender(val label: String) {
    MALE("男"),
    FEMALE("女"),
}

enum class ActivityLevel(val label: String, val factor: Float, val summary: String) {
    LOW("低强度", 1.2f, "久坐，每周几乎不运动"),
    MEDIUM("中强度", 1.55f, "每周 3–5 天中等强度运动"),
    HIGH("高强度", 1.725f, "每周 6–7 天高强度运动"),
}

enum class GallerySaveLocation(val label: String, val relativePath: String) {
    PICTURES("Pictures/轻食记", "Pictures/轻食记"),
    DCIM("DCIM/轻食记", "DCIM/轻食记"),
}

@Serializable
data class ApiPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "默认配置",
    val baseUrl: String = DEFAULT_API_BASE_URL,
    val apiKey: String = "",
    val model: String = DEFAULT_API_MODEL,
)

data class AppSettings(
    val statsCardLayout: StatsCardLayout = StatsCardLayout(),
    val apiPresets: List<ApiPreset> = listOf(ApiPreset()),
    val activePresetId: String = apiPresets.firstOrNull()?.id.orEmpty(),
    val systemBackground: String = "",
    val promptOverrides: Map<String, String> = emptyMap(),
    val foodDataCentralApiKey: String = "",
    val nutritionDatabases: NutritionDatabases = NutritionDatabases(),
    val dailyCalorieTarget: Float = 1800f,
    /** 营养素目标；<=0 表示跟随推荐值 */
    val proteinTargetG: Float = 0f,
    val fatTargetG: Float = 0f,
    val carbsTargetG: Float = 0f,
    val fitnessGoal: FitnessGoal = FitnessGoal.MAINTAIN,
    val targetHistory: List<TargetHistoryEntry> = emptyList(),
    val targetPlan: TargetPlanSchedule = TargetPlanSchedule(),
    val heightCm: Float = 0f,
    val weightKg: Float = 0f,
    val ageYears: Int = 0,
    val gender: Gender = Gender.MALE,
    val activityLevel: ActivityLevel = ActivityLevel.MEDIUM,
    /** ARGB；默认与 TodayScreen 宏量环一致 */
    val proteinRingColor: Long = FoodColorPalette.Multicolor.protein,
    val carbsRingColor: Long = FoodColorPalette.Multicolor.carbs,
    val fatRingColor: Long = FoodColorPalette.Multicolor.fat,
    /** Product-owned colors used by calorie, nutrient, and meal-structure visualizations. */
    val calorieProgressColor: Long = FoodColorPalette.Multicolor.calorie,
    val overTargetColor: Long = FoodColorPalette.Multicolor.overTarget,
    val breakfastColor: Long = FoodColorPalette.Multicolor.breakfast,
    val lunchColor: Long = FoodColorPalette.Multicolor.lunch,
    val dinnerColor: Long = FoodColorPalette.Multicolor.dinner,
    val snackColor: Long = FoodColorPalette.Multicolor.snack,
    val colorTheme: ColorThemePreset = ColorThemePreset.MULTICOLOR,
    val colorSeed: Long = ColorThemePreset.MULTICOLOR.seedColor,
    val colorHarmony: Float = 1f,
    val showMealCalories: Boolean = false,
    val mealSuggestions: Boolean = true,
    /** 总开关：默认关闭玻璃特效，避免弱 GPU/模拟器冷启动首帧 ANR */
    val glassEffectsEnabled: Boolean = false,
    val topGradientBlurEnabled: Boolean = false,
    /** 顶部渐变模糊覆盖范围，单位 dp。 */
    val topGradientBlurRangeDp: Int = 72,
    /** 是否将相机拍摄的照片复制到系统相册。 */
    val savePhotosToGallery: Boolean = true,
    val gallerySaveLocation: GallerySaveLocation = GallerySaveLocation.PICTURES,
    /** 三餐记录提醒总开关；默认关闭，避免升级后未经确认开始推送。 */
    val mealRemindersEnabled: Boolean = false,
    val breakfastReminderMinute: Int = DEFAULT_BREAKFAST_REMINDER_MINUTE,
    val lunchReminderMinute: Int = DEFAULT_LUNCH_REMINDER_MINUTE,
    val dinnerReminderMinute: Int = DEFAULT_DINNER_REMINDER_MINUTE,
) {
    val activePreset: ApiPreset
        get() = apiPresets.firstOrNull { it.id == activePresetId }
            ?: apiPresets.firstOrNull()
            ?: ApiPreset()

    val baseUrl: String get() = activePreset.baseUrl
    val apiKey: String get() = activePreset.apiKey
    val model: String get() = activePreset.model

    val colorPalette: FoodColorPalette
        get() = FoodColorPalette(
            calorie = calorieProgressColor,
            overTarget = overTargetColor,
            protein = proteinRingColor,
            carbs = carbsRingColor,
            fat = fatRingColor,
            breakfast = breakfastColor,
            lunch = lunchColor,
            dinner = dinnerColor,
            snack = snackColor,
        )

    val isRecognitionConfigured: Boolean
        get() = baseUrl.isNotBlank() && apiKey.isNotBlank()

    val hasPersonalProfile: Boolean
        get() = heightCm > 0f && weightKg > 0f && ageYears > 0

    /** Mifflin-St Jeor 基础代谢率；资料不全时返回 null。 */
    val basalMetabolicRate: Float?
        get() = if (!hasPersonalProfile) {
            null
        } else {
            val base = 10f * weightKg + 6.25f * heightCm - 5f * ageYears
            when (gender) {
                Gender.MALE -> base + 5f
                Gender.FEMALE -> base - 161f
            }.coerceAtLeast(800f)
        }

    /** 按活动强度与健身目标估算的推荐每日摄入。 */
    val recommendedCalories: Float?
        get() = basalMetabolicRate?.let { it * activityLevel.factor * fitnessGoal.calorieFactor }

    data class NutrientTargets(
        val calories: Float,
        val proteinG: Float,
        val fatG: Float,
        val carbsG: Float,
    )

    /**
     * 推荐营养素：按健身目标选择蛋白质系数，脂肪约 25% 热量，其余给碳水。
     */
    val recommendedNutrients: NutrientTargets?
        get() {
            val calories = recommendedCalories ?: return null
            val proteinPerKg = if (fitnessGoal != FitnessGoal.MAINTAIN) fitnessGoal.proteinPerKg else when (activityLevel) {
                ActivityLevel.LOW -> 1.0f
                ActivityLevel.MEDIUM, ActivityLevel.HIGH -> 1.2f
            }
            val proteinG = weightKg * proteinPerKg
            val fatG = calories * 0.25f / 9f
            val carbsG = ((calories - proteinG * 4f - fatG * 9f) / 4f).coerceAtLeast(0f)
            return NutrientTargets(
                calories = calories,
                proteinG = proteinG,
                fatG = fatG,
                carbsG = carbsG,
            )
        }

    val currentTargets: DailyTargets
        get() = DailyTargets(dailyCalorieTarget, effectiveProteinG.takeIf { it > 0f } ?: 120f,
            effectiveFatG.takeIf { it > 0f } ?: 60f, effectiveCarbsG.takeIf { it > 0f } ?: 250f)

    private fun historicalTargets(epochDay: Long): DailyTargets? = targetHistory
        .filter { epochDay <= it.throughEpochDay }.minByOrNull { it.throughEpochDay }?.targets

    fun generalTargetsForDate(epochDay: Long): DailyTargets = historicalTargets(epochDay) ?: currentTargets

    fun targetsForDate(epochDay: Long, useDefaultMacros: Boolean = true): DailyTargets =
        targetPlan.activeDay(epochDay)?.targets ?: historicalTargets(epochDay) ?:
            if (useDefaultMacros) currentTargets
            else DailyTargets(dailyCalorieTarget, effectiveProteinG, effectiveFatG, effectiveCarbsG)

    /** 手动营养目标；未设置时回落到推荐值 */
    val effectiveProteinG: Float
        get() = if (proteinTargetG > 0f) proteinTargetG else (recommendedNutrients?.proteinG ?: 0f)

    val effectiveFatG: Float
        get() = if (fatTargetG > 0f) fatTargetG else (recommendedNutrients?.fatG ?: 0f)

    val effectiveCarbsG: Float
        get() = if (carbsTargetG > 0f) carbsTargetG else (recommendedNutrients?.carbsG ?: 0f)
}

class SettingsRepository(
    private val store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
    private val onboardingCache: SharedPreferences? = null,
) {
    constructor(context: Context) : this(
        context.settingsStore,
        context.getSharedPreferences("onboarding_bootstrap", Context.MODE_PRIVATE),
    )
    val readError = MutableStateFlow<String?>(null)
    private val foodPresetsKey = stringPreferencesKey("food_presets")
    private val onboardingStepKey = intPreferencesKey("onboarding_step")

    /** This one-bit mirror lets returning users render Home before DataStore finishes loading. */
    fun hasCompletedOnboarding(): Boolean = onboardingCache?.getBoolean("completed", false) == true

    suspend fun synchronizeOnboardingCache(step: Int) {
        val completed = step == 4
        if (onboardingCache?.getBoolean("completed", false) == completed) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            onboardingCache?.edit()?.putBoolean("completed", completed)?.commit()
        }
    }

    /** null means the first-run/upgrade decision has not been persisted yet. */
    val onboardingStep: Flow<Int?> = store.data.map { it[onboardingStepKey] }

    suspend fun initializeOnboarding(hasExistingLogs: Boolean): Int {
        val prefs = store.edit {
            if (!it.contains(onboardingStepKey)) {
                // Existing preferences or records indicate an upgrade, rather than a new install.
                it[onboardingStepKey] = if (hasExistingLogs || it.asMap().isNotEmpty()) 4 else 0
            }
        }
        val step = prefs[onboardingStepKey] ?: 0
        synchronizeOnboardingCache(step)
        return step
    }

    suspend fun setOnboardingStep(step: Int) {
        require(step in 0..4)
        store.edit { it[onboardingStepKey] = step }
        synchronizeOnboardingCache(step)
    }

    /** Save a confirmed profile together so recommendations never see a partial update. */
    suspend fun savePersonalProfile(profile: AppSettings) {
        require(profile.heightCm.isFinite() && profile.heightCm in 50f..250f) { "请确认身高" }
        require(profile.weightKg.isFinite() && profile.weightKg in 20f..300f) { "请确认体重" }
        require(profile.ageYears in 10..100) { "请确认年龄" }
        store.edit {
            preserveHistoricalTargets(it)
            it[Keys.HEIGHT] = profile.heightCm
            it[Keys.WEIGHT] = profile.weightKg
            it[Keys.AGE] = profile.ageYears
            it[Keys.GENDER] = profile.gender.name
            it[Keys.ACTIVITY] = profile.activityLevel.name
            it[Keys.FITNESS_GOAL] = profile.fitnessGoal.name
        }
    }

    /** 安全解码：损坏或空数据时回落到默认预设，避免读写整条链路失败。 */
    private fun decodeFoodPresets(raw: String?): List<PresetFood> {
        if (raw.isNullOrBlank()) return DefaultPresetFoods
        return runCatching {
            settingsJson.decodeFromString<List<PresetFood>>(raw)
        }.getOrDefault(DefaultPresetFoods).ifEmpty { DefaultPresetFoods }
    }

    val foodPresets: Flow<List<PresetFood>> = store.data.map { prefs ->
        decodeFoodPresets(prefs[foodPresetsKey])
    }.catch { error ->
        readError.value = "预设读取失败，已恢复默认：${error.message.orEmpty()}"
        emit(DefaultPresetFoods)
    }

    suspend fun updateFoodPreset(updated: PresetFood) {
        require(updated.name.isNotBlank() && updated.defaultGrams.isFinite() && updated.defaultGrams > 0.0) {
            "请填写食物名称和有效重量"
        }
        require(updated.nutrition?.isValid() != false) { "营养素必须是非负有效数字" }
        store.edit { prefs ->
            val current = decodeFoodPresets(prefs[foodPresetsKey])
            val exists = current.any { it.id == updated.id }
            val next = if (exists) {
                current.map { if (it.id == updated.id) updated else it }
            } else {
                current + updated
            }
            prefs[foodPresetsKey] = settingsJson.encodeToString(next)
        }
    }

    suspend fun deleteFoodPreset(presetId: String) {
        store.edit { prefs ->
            val current = decodeFoodPresets(prefs[foodPresetsKey])
            val next = current.filterNot { it.id == presetId }
            if (next.isEmpty()) {
                // 至少保留一条，避免列表完全为空
                prefs[foodPresetsKey] = settingsJson.encodeToString(DefaultPresetFoods)
            } else {
                prefs[foodPresetsKey] = settingsJson.encodeToString(next)
            }
        }
    }

    suspend fun resetFoodPresets() {
        store.edit { it.remove(foodPresetsKey) }
    }

    /**
     * Exports the user-owned settings and food presets as structured JSON.
     *
     * Complete local backups include API configuration. WebDAV backups omit it because model
     * URLs can also contain credentials.
     */
    suspend fun exportBackupJson(includeApiConfiguration: Boolean = true): JSONObject {
        val current = settings.first()
        val presets = foodPresets.first()
        return JSONObject().apply {
            put("settings", encodeBackupSettings(current, includeApiConfiguration))
            put("foodPresets", JSONArray(settingsJson.encodeToString(presets)))
        }
    }

    private fun encodeBackupSettings(current: AppSettings, includeApiConfiguration: Boolean): JSONObject =
        JSONObject().apply {
            if (includeApiConfiguration) {
                put("apiPresets", JSONArray(settingsJson.encodeToString(current.apiPresets)))
                put("activePresetId", current.activePresetId)
                put("foodDataCentralApiKey", current.foodDataCentralApiKey)
            }
            put("statsCardLayout", JSONObject(settingsJson.encodeToString(current.statsCardLayout)))
            put("systemBackground", current.systemBackground)
            put("promptOverrides", JSONObject(settingsJson.encodeToString(current.promptOverrides)))
            put("nutritionDatabases", JSONObject(settingsJson.encodeToString(current.nutritionDatabases)))
            put("dailyCalorieTarget", current.dailyCalorieTarget.toDouble())
            put("proteinTargetG", current.proteinTargetG.toDouble())
            put("fatTargetG", current.fatTargetG.toDouble())
            put("carbsTargetG", current.carbsTargetG.toDouble())
            put("fitnessGoal", current.fitnessGoal.name)
            put("targetHistory", JSONArray(settingsJson.encodeToString(current.targetHistory)))
            put("targetPlan", JSONObject(settingsJson.encodeToString(current.targetPlan)))
            put("heightCm", current.heightCm.toDouble())
            put("weightKg", current.weightKg.toDouble())
            put("ageYears", current.ageYears)
            put("gender", current.gender.name)
            put("activityLevel", current.activityLevel.name)
            put("proteinRingColor", current.proteinRingColor)
            put("carbsRingColor", current.carbsRingColor)
            put("fatRingColor", current.fatRingColor)
            put("calorieProgressColor", current.calorieProgressColor)
            put("overTargetColor", current.overTargetColor)
            put("breakfastColor", current.breakfastColor)
            put("lunchColor", current.lunchColor)
            put("dinnerColor", current.dinnerColor)
            put("snackColor", current.snackColor)
            put("colorTheme", current.colorTheme.name)
            put("colorSeed", current.colorSeed)
            put("colorHarmony", current.colorHarmony.toDouble())
            put("showMealCalories", current.showMealCalories)
            put("mealSuggestions", current.mealSuggestions)
            put("glassEffectsEnabled", current.glassEffectsEnabled)
            put("topGradientBlurEnabled", current.topGradientBlurEnabled)
            put("topGradientBlurRangeDp", current.topGradientBlurRangeDp)
            put("savePhotosToGallery", current.savePhotosToGallery)
            put("gallerySaveLocation", current.gallerySaveLocation.name)
            put("mealRemindersEnabled", current.mealRemindersEnabled)
            put("breakfastReminderMinute", current.breakfastReminderMinute)
            put("lunchReminderMinute", current.lunchReminderMinute)
            put("dinnerReminderMinute", current.dinnerReminderMinute)
        }

    /** Restores the settings portion of a complete app backup. */
    suspend fun importBackupJson(settingsJsonObject: JSONObject, foodPresetsJson: JSONArray) {
        applyBackupSettings(prepareBackupSettings(settingsJsonObject, foodPresetsJson))
    }

    internal fun prepareBackupSettings(
        settingsJsonObject: JSONObject,
        foodPresetsJson: JSONArray,
        includeApiConfiguration: Boolean = true,
    ): Preferences {
        val defaults = AppSettings()
        if (!includeApiConfiguration) {
            val schema = encodeBackupSettings(defaults, includeApiConfiguration = false)
            schema.keys().forEach { name ->
                val value = settingsJsonObject.get(name)
                val expected = schema.get(name)
                require(if (expected is Number) value is Number else expected.javaClass.isInstance(value)) {
                    "WebDAV backup setting has an invalid type: $name"
                }
            }
        }
        val importedPlan = settingsJsonObject.optJSONObject("targetPlan")?.let {
            settingsJson.decodeFromString<TargetPlanSchedule>(it.toString()).also { plan ->
                plan.days.forEach { (epoch, saved) ->
                    validatePlannedDay(saved.day)
                    require(epoch == saved.day.epochDay) { "备份计划日期不匹配：${saved.day.date}" }
                }
            }
        } ?: TargetPlanSchedule()
        val importedFoodPresets = runCatching {
            settingsJson.decodeFromString<List<PresetFood>>(foodPresetsJson.toString())
        }.getOrElse { error -> throw IllegalArgumentException("预设食物无效", error) }
        importedFoodPresets.forEach { preset ->
            require(preset.name.isNotBlank() && preset.defaultGrams.isFinite() && preset.defaultGrams > 0.0) {
                "预设食物包含无效重量"
            }
            require(preset.nutrition?.isValid() != false) { "预设食物包含无效营养数据" }
        }

        fun floatValue(name: String, default: Float): Float = settingsJsonObject
            .optDouble(name, default.toDouble())
            .toFloat()
            .also { require(it.isFinite()) { "$name 不是有效数字" } }

        val gender = settingsJsonObject.optString("gender")
            .let { value -> Gender.entries.firstOrNull { it.name == value } }
            ?: defaults.gender
        val activity = settingsJsonObject.optString("activityLevel")
            .let { value -> ActivityLevel.entries.firstOrNull { it.name == value } }
            ?: defaults.activityLevel
        val colorTheme = settingsJsonObject.optString("colorTheme")
            .let { value -> ColorThemePreset.entries.firstOrNull { it.name == value } }
            ?: defaults.colorTheme
        val gallerySaveLocation = settingsJsonObject.optString("gallerySaveLocation")
            .let { value -> GallerySaveLocation.entries.firstOrNull { it.name == value } }
            ?: defaults.gallerySaveLocation

        return mutablePreferencesOf().also { prefs ->
            if (includeApiConfiguration) {
                val importedPresets = runCatching {
                    settingsJson.decodeFromString<List<ApiPreset>>(
                        settingsJsonObject.getJSONArray("apiPresets").toString(),
                    )
                }.getOrElse { error -> throw IllegalArgumentException("模型配置无效", error) }
                require(importedPresets.isNotEmpty()) { "至少需要一个模型配置" }
                importedPresets.forEach { preset ->
                    require(preset.name.isNotBlank() && preset.baseUrl.isNotBlank() && preset.model.isNotBlank()) {
                        "模型配置不完整"
                    }
                }
                val active = importedPresets.firstOrNull { it.id == settingsJsonObject.optString("activePresetId") }
                    ?: importedPresets.first()
                prefs[Keys.PRESETS] = settingsJson.encodeToString(importedPresets)
                prefs[Keys.ACTIVE_PRESET] = active.id
                prefs[Keys.BASE_URL] = active.baseUrl
                prefs[Keys.API_KEY] = active.apiKey
                prefs[Keys.MODEL] = active.model
                prefs[Keys.FDC_API_KEY] = settingsJsonObject.optString("foodDataCentralApiKey")
            }
            prefs[foodPresetsKey] = settingsJson.encodeToString(importedFoodPresets)
            prefs[Keys.STATS_CARD_LAYOUT] = settingsJson.encodeToString(decodeStatsCardLayout(
                settingsJsonObject.optJSONObject("statsCardLayout")?.toString()))
            prefs[Keys.SYSTEM_BG] = settingsJsonObject.optString("systemBackground")
            prefs[Keys.PROMPT_OVERRIDES] = settingsJson.encodeToString(
                runCatching {
                    settingsJson.decodeFromString<Map<String, String>>(
                        settingsJsonObject.optJSONObject("promptOverrides")?.toString().orEmpty(),
                    )
                }.getOrDefault(emptyMap()),
            )
            prefs[Keys.NUTRITION_DATABASES] = settingsJson.encodeToString(decodeNutritionDatabases(
                settingsJsonObject.optJSONObject("nutritionDatabases")?.toString()))
            prefs[Keys.TARGET] = floatValue("dailyCalorieTarget", defaults.dailyCalorieTarget)
            prefs[Keys.PROTEIN] = floatValue("proteinTargetG", defaults.proteinTargetG)
            prefs[Keys.FAT] = floatValue("fatTargetG", defaults.fatTargetG)
            prefs[Keys.CARBS] = floatValue("carbsTargetG", defaults.carbsTargetG)
            prefs[Keys.FITNESS_GOAL] = FitnessGoal.entries.firstOrNull {
                it.name == settingsJsonObject.optString("fitnessGoal")
            }?.name ?: FitnessGoal.MAINTAIN.name
            prefs[Keys.TARGET_HISTORY] = settingsJson.encodeToString(decodeTargetHistory(
                settingsJsonObject.optJSONArray("targetHistory")?.toString()))
            prefs[Keys.TARGET_PLAN] = settingsJson.encodeToString(importedPlan)
            prefs[Keys.HEIGHT] = floatValue("heightCm", defaults.heightCm)
            prefs[Keys.WEIGHT] = floatValue("weightKg", defaults.weightKg)
            prefs[Keys.AGE] = settingsJsonObject.optInt("ageYears", defaults.ageYears)
            prefs[Keys.GENDER] = gender.name
            prefs[Keys.ACTIVITY] = activity.name
            prefs[Keys.PROTEIN_RING] = settingsJsonObject.optLong("proteinRingColor", defaults.proteinRingColor)
            prefs[Keys.CARBS_RING] = settingsJsonObject.optLong("carbsRingColor", defaults.carbsRingColor)
            prefs[Keys.FAT_RING] = settingsJsonObject.optLong("fatRingColor", defaults.fatRingColor)
            prefs[Keys.CALORIE_PROGRESS] = settingsJsonObject.optLong("calorieProgressColor", defaults.calorieProgressColor)
            prefs[Keys.OVER_TARGET] = settingsJsonObject.optLong("overTargetColor", defaults.overTargetColor)
            prefs[Keys.BREAKFAST] = settingsJsonObject.optLong("breakfastColor", defaults.breakfastColor)
            prefs[Keys.LUNCH] = settingsJsonObject.optLong("lunchColor", defaults.lunchColor)
            prefs[Keys.DINNER] = settingsJsonObject.optLong("dinnerColor", defaults.dinnerColor)
            prefs[Keys.SNACK] = settingsJsonObject.optLong("snackColor", defaults.snackColor)
            prefs[Keys.COLOR_THEME] = colorTheme.name
            prefs[Keys.COLOR_SEED] = settingsJsonObject.optLong("colorSeed", defaults.colorSeed)
            prefs[Keys.COLOR_HARMONY] = settingsJsonObject.optDouble("colorHarmony", 1.0)
                .toFloat().takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
            prefs[Keys.GLASS_EFFECTS] = settingsJsonObject.optBoolean("glassEffectsEnabled", defaults.glassEffectsEnabled)
            prefs[Keys.SHOW_MEAL_CALORIES] = settingsJsonObject.optBoolean(
                "showMealCalories", defaults.showMealCalories,
            )
            prefs[Keys.MEAL_SUGGESTIONS] = settingsJsonObject.optBoolean(
                "mealSuggestions", defaults.mealSuggestions,
            )
            prefs[Keys.TOP_GRADIENT_BLUR] = settingsJsonObject.optBoolean(
                "topGradientBlurEnabled",
                defaults.topGradientBlurEnabled,
            )
            prefs[Keys.TOP_GRADIENT_BLUR_RANGE] = settingsJsonObject
                .optInt("topGradientBlurRangeDp", defaults.topGradientBlurRangeDp)
                .coerceIn(0, 240)
            prefs[Keys.SAVE_PHOTOS_TO_GALLERY] = settingsJsonObject.optBoolean(
                "savePhotosToGallery",
                defaults.savePhotosToGallery,
            )
            prefs[Keys.GALLERY_SAVE_LOCATION] = gallerySaveLocation.name
            prefs[Keys.MEAL_REMINDERS_ENABLED] = settingsJsonObject.optBoolean(
                "mealRemindersEnabled",
                defaults.mealRemindersEnabled,
            )
            prefs[Keys.BREAKFAST_REMINDER_MINUTE] = settingsJsonObject
                .optInt("breakfastReminderMinute", defaults.breakfastReminderMinute)
                .coerceIn(0, 1439)
            prefs[Keys.LUNCH_REMINDER_MINUTE] = settingsJsonObject
                .optInt("lunchReminderMinute", defaults.lunchReminderMinute)
                .coerceIn(0, 1439)
            prefs[Keys.DINNER_REMINDER_MINUTE] = settingsJsonObject
                .optInt("dinnerReminderMinute", defaults.dinnerReminderMinute)
                .coerceIn(0, 1439)
        }
    }

    internal suspend fun applyBackupSettings(prepared: Preferences) {
        store.edit { prefs -> prefs += prepared }
    }

    private object Keys {
        val STATS_CARD_LAYOUT = stringPreferencesKey("stats_card_layout")
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL = stringPreferencesKey("model")
        val FITNESS_GOAL = stringPreferencesKey("fitness_goal")
        val TARGET_HISTORY = stringPreferencesKey("target_history")
        val TARGET_PLAN = stringPreferencesKey("target_plan")
        val TARGET = floatPreferencesKey("daily_target")
        val HEIGHT = floatPreferencesKey("height_cm")
        val WEIGHT = floatPreferencesKey("weight_kg")
        val AGE = intPreferencesKey("age_years")
        val GENDER = stringPreferencesKey("gender")
        val ACTIVITY = stringPreferencesKey("activity_level")
        val PRESETS = stringPreferencesKey("api_presets")
        val ACTIVE_PRESET = stringPreferencesKey("active_preset_id")
        val SYSTEM_BG = stringPreferencesKey("system_background")
        val PROMPT_OVERRIDES = stringPreferencesKey("prompt_overrides")
        val NUTRITION_DATABASES = stringPreferencesKey("nutrition_databases")
        val FDC_API_KEY = stringPreferencesKey("food_data_central_api_key")
        val PROTEIN = floatPreferencesKey("protein_target_g")
        val FAT = floatPreferencesKey("fat_target_g")
        val CARBS = floatPreferencesKey("carbs_target_g")
        val PROTEIN_RING = longPreferencesKey("protein_ring_color")
        val CARBS_RING = longPreferencesKey("carbs_ring_color")
        val FAT_RING = longPreferencesKey("fat_ring_color")
        val CALORIE_PROGRESS = longPreferencesKey("calorie_progress_color")
        val OVER_TARGET = longPreferencesKey("over_target_color")
        val BREAKFAST = longPreferencesKey("breakfast_color")
        val LUNCH = longPreferencesKey("lunch_color")
        val DINNER = longPreferencesKey("dinner_color")
        val SNACK = longPreferencesKey("snack_color")
        val COLOR_THEME = stringPreferencesKey("color_theme")
        val COLOR_SEED = longPreferencesKey("color_seed")
        val COLOR_HARMONY = floatPreferencesKey("color_harmony")
        val GLASS_EFFECTS = booleanPreferencesKey("glass_effects_enabled")
        val SHOW_MEAL_CALORIES = booleanPreferencesKey("show_meal_calories")
        val MEAL_SUGGESTIONS = booleanPreferencesKey("meal_suggestions")
        val TOP_GRADIENT_BLUR = booleanPreferencesKey("top_gradient_blur_enabled")
        val TOP_GRADIENT_BLUR_RANGE = intPreferencesKey("top_gradient_blur_range_dp")
        val SAVE_PHOTOS_TO_GALLERY = booleanPreferencesKey("save_photos_to_gallery")
        val GALLERY_SAVE_LOCATION = stringPreferencesKey("gallery_save_location")
        val MEAL_REMINDERS_ENABLED = booleanPreferencesKey("meal_reminders_enabled")
        val BREAKFAST_REMINDER_MINUTE = intPreferencesKey("breakfast_reminder_minute")
        val LUNCH_REMINDER_MINUTE = intPreferencesKey("lunch_reminder_minute")
        val DINNER_REMINDER_MINUTE = intPreferencesKey("dinner_reminder_minute")
    }

    private fun readSettings(prefs: androidx.datastore.preferences.core.Preferences): AppSettings {
        val presets = parsePresets(
            raw = prefs[Keys.PRESETS],
            legacyBaseUrl = prefs[Keys.BASE_URL],
            legacyApiKey = prefs[Keys.API_KEY],
            legacyModel = prefs[Keys.MODEL],
        )
        val activeId = prefs[Keys.ACTIVE_PRESET]
            ?.takeIf { id -> presets.any { it.id == id } }
            ?: presets.firstOrNull()?.id.orEmpty()

        val storedTheme = prefs[Keys.COLOR_THEME]?.let { name ->
            ColorThemePreset.entries.firstOrNull { it.name == name }
        }
        val storedSeed = prefs[Keys.COLOR_SEED] ?: storedTheme?.seedColor ?: ColorThemePreset.MULTICOLOR.seedColor
        val hasNewPalette = prefs.contains(Keys.COLOR_THEME) || prefs.contains(Keys.CALORIE_PROGRESS)
        val legacyPalette = FoodColorPalette.Multicolor.copy(
            protein = prefs[Keys.PROTEIN_RING] ?: FoodColorPalette.Multicolor.protein,
            carbs = prefs[Keys.CARBS_RING] ?: FoodColorPalette.Multicolor.carbs,
            fat = prefs[Keys.FAT_RING] ?: FoodColorPalette.Multicolor.fat,
        )
        val storedPalette = when {
            storedTheme == ColorThemePreset.MULTICOLOR -> FoodColorPalette.Multicolor
            !hasNewPalette && (prefs.contains(Keys.PROTEIN_RING) || prefs.contains(Keys.CARBS_RING) || prefs.contains(Keys.FAT_RING)) -> legacyPalette
            storedTheme == ColorThemePreset.CUSTOM && !prefs.contains(Keys.CALORIE_PROGRESS) ->
                FoodColorPalette.forPreset(ColorThemePreset.CUSTOM, storedSeed)
            hasNewPalette -> FoodColorPalette.Multicolor.copy(
                calorie = prefs[Keys.CALORIE_PROGRESS] ?: FoodColorPalette.Multicolor.calorie,
                overTarget = prefs[Keys.OVER_TARGET] ?: FoodColorPalette.Multicolor.overTarget,
                protein = prefs[Keys.PROTEIN_RING] ?: FoodColorPalette.Multicolor.protein,
                carbs = prefs[Keys.CARBS_RING] ?: FoodColorPalette.Multicolor.carbs,
                fat = prefs[Keys.FAT_RING] ?: FoodColorPalette.Multicolor.fat,
                breakfast = prefs[Keys.BREAKFAST] ?: FoodColorPalette.Multicolor.breakfast,
                lunch = prefs[Keys.LUNCH] ?: FoodColorPalette.Multicolor.lunch,
                dinner = prefs[Keys.DINNER] ?: FoodColorPalette.Multicolor.dinner,
                snack = prefs[Keys.SNACK] ?: FoodColorPalette.Multicolor.snack,
            )
            else -> FoodColorPalette.forPreset(ColorThemePreset.MULTICOLOR)
        }

        return AppSettings(
            statsCardLayout = decodeStatsCardLayout(prefs[Keys.STATS_CARD_LAYOUT]),
            apiPresets = presets,
            activePresetId = activeId,
            systemBackground = prefs[Keys.SYSTEM_BG] ?: "",
            promptOverrides = decodePromptOverrides(prefs[Keys.PROMPT_OVERRIDES]),
            foodDataCentralApiKey = prefs[Keys.FDC_API_KEY] ?: "",
            nutritionDatabases = decodeNutritionDatabases(prefs[Keys.NUTRITION_DATABASES]),
            dailyCalorieTarget = prefs[Keys.TARGET] ?: 1800f,
            proteinTargetG = prefs[Keys.PROTEIN] ?: 0f,
            fatTargetG = prefs[Keys.FAT] ?: 0f,
            carbsTargetG = prefs[Keys.CARBS] ?: 0f,
            fitnessGoal = FitnessGoal.entries.firstOrNull { it.name == prefs[Keys.FITNESS_GOAL] } ?: FitnessGoal.MAINTAIN,
            targetHistory = decodeTargetHistory(prefs[Keys.TARGET_HISTORY]),
            targetPlan = decodeTargetPlan(prefs[Keys.TARGET_PLAN]),
            heightCm = prefs[Keys.HEIGHT] ?: 0f,
            weightKg = prefs[Keys.WEIGHT] ?: 0f,
            ageYears = prefs[Keys.AGE] ?: 0,
            gender = prefs[Keys.GENDER]?.let { name -> Gender.entries.firstOrNull { it.name == name } }
                ?: Gender.MALE,
            activityLevel = prefs[Keys.ACTIVITY]?.let { name ->
                ActivityLevel.entries.firstOrNull { it.name == name }
            } ?: ActivityLevel.MEDIUM,
            proteinRingColor = storedPalette.protein,
            carbsRingColor = storedPalette.carbs,
            fatRingColor = storedPalette.fat,
            calorieProgressColor = storedPalette.calorie,
            overTargetColor = storedPalette.overTarget,
            breakfastColor = storedPalette.breakfast,
            lunchColor = storedPalette.lunch,
            dinnerColor = storedPalette.dinner,
            snackColor = storedPalette.snack,
            colorTheme = storedTheme ?: if (!hasNewPalette && legacyPalette != FoodColorPalette.Multicolor) {
                ColorThemePreset.CUSTOM
            } else {
                ColorThemePreset.MULTICOLOR
            },
            colorSeed = storedSeed,
            colorHarmony = prefs[Keys.COLOR_HARMONY] ?: 1f,
            glassEffectsEnabled = prefs[Keys.GLASS_EFFECTS] ?: false,
            showMealCalories = prefs[Keys.SHOW_MEAL_CALORIES] ?: false,
            mealSuggestions = prefs[Keys.MEAL_SUGGESTIONS] ?: true,
            topGradientBlurEnabled = prefs[Keys.TOP_GRADIENT_BLUR] ?: false,
            topGradientBlurRangeDp = (prefs[Keys.TOP_GRADIENT_BLUR_RANGE] ?: 72).coerceIn(0, 240),
            savePhotosToGallery = prefs[Keys.SAVE_PHOTOS_TO_GALLERY] ?: true,
            gallerySaveLocation = prefs[Keys.GALLERY_SAVE_LOCATION]?.let { name ->
                GallerySaveLocation.entries.firstOrNull { it.name == name }
            } ?: GallerySaveLocation.PICTURES,
            mealRemindersEnabled = prefs[Keys.MEAL_REMINDERS_ENABLED] ?: false,
            breakfastReminderMinute = (prefs[Keys.BREAKFAST_REMINDER_MINUTE]
                ?: DEFAULT_BREAKFAST_REMINDER_MINUTE).coerceIn(0, 1439),
            lunchReminderMinute = (prefs[Keys.LUNCH_REMINDER_MINUTE]
                ?: DEFAULT_LUNCH_REMINDER_MINUTE).coerceIn(0, 1439),
            dinnerReminderMinute = (prefs[Keys.DINNER_REMINDER_MINUTE]
                ?: DEFAULT_DINNER_REMINDER_MINUTE).coerceIn(0, 1439),
        )
    }

    private fun decodeStatsCardLayout(raw: String?): StatsCardLayout = runCatching {
        settingsJson.decodeFromString<StatsCardLayout>(raw.orEmpty()).normalized()
    }.getOrDefault(StatsCardLayout())

    suspend fun setStatsCardLayout(layout: StatsCardLayout) {
        store.edit { it[Keys.STATS_CARD_LAYOUT] = settingsJson.encodeToString(layout.normalized()) }
    }

    val settings: Flow<AppSettings> = store.data.map { readSettings(it) }.retryWhen { error, _ ->
        readError.value = "设置读取失败，正在重试：${error.message.orEmpty()}"
        delay(5_000)
        true
    }

    private fun parsePresets(
        raw: String?,
        legacyBaseUrl: String?,
        legacyApiKey: String?,
        legacyModel: String?,
    ): List<ApiPreset> {
        val fromJson = raw?.let {
            runCatching { settingsJson.decodeFromString<List<ApiPreset>>(it) }.getOrNull()
        }
        if (!fromJson.isNullOrEmpty()) return fromJson

        return listOf(
            ApiPreset(
                id = "default",
                name = "默认配置",
                baseUrl = legacyBaseUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_API_BASE_URL,
                apiKey = legacyApiKey.orEmpty(),
                model = legacyModel?.takeIf { it.isNotBlank() } ?: DEFAULT_API_MODEL,
            ),
        )
    }

    private suspend fun writePresets(presets: List<ApiPreset>, activeId: String) {
        val active = presets.firstOrNull { it.id == activeId } ?: presets.firstOrNull()
        store.edit { prefs ->
            prefs[Keys.PRESETS] = settingsJson.encodeToString(presets)
            prefs[Keys.ACTIVE_PRESET] = activeId
            if (active != null) {
                prefs[Keys.BASE_URL] = active.baseUrl
                prefs[Keys.API_KEY] = active.apiKey
                prefs[Keys.MODEL] = active.model
            }
        }
    }

    suspend fun selectPreset(presetId: String) {
        store.edit { prefs ->
            prefs[Keys.ACTIVE_PRESET] = presetId
        }
    }

    suspend fun addPreset(name: String) {
        val preset = ApiPreset(name = name.ifBlank { "新配置" })
        store.edit { prefs ->
            val current = parsePresets(prefs[Keys.PRESETS], prefs[Keys.BASE_URL], prefs[Keys.API_KEY], prefs[Keys.MODEL])
            val next = current + preset
            prefs[Keys.PRESETS] = settingsJson.encodeToString(next)
            prefs[Keys.ACTIVE_PRESET] = preset.id
            prefs[Keys.BASE_URL] = preset.baseUrl
            prefs[Keys.API_KEY] = preset.apiKey
            prefs[Keys.MODEL] = preset.model
        }
    }

    suspend fun deletePreset(presetId: String) {
        store.edit { prefs ->
            val current = parsePresets(prefs[Keys.PRESETS], prefs[Keys.BASE_URL], prefs[Keys.API_KEY], prefs[Keys.MODEL])
            if (current.size <= 1) return@edit
            val next = current.filterNot { it.id == presetId }
            val activeId = if (prefs[Keys.ACTIVE_PRESET] == presetId) {
                next.first().id
            } else {
                prefs[Keys.ACTIVE_PRESET] ?: next.first().id
            }
            val active = next.firstOrNull { it.id == activeId } ?: next.first()
            prefs[Keys.PRESETS] = settingsJson.encodeToString(next)
            prefs[Keys.ACTIVE_PRESET] = activeId
            prefs[Keys.BASE_URL] = active.baseUrl
            prefs[Keys.API_KEY] = active.apiKey
            prefs[Keys.MODEL] = active.model
        }
    }

    suspend fun renamePreset(presetId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        store.edit { prefs ->
            val current = parsePresets(prefs[Keys.PRESETS], prefs[Keys.BASE_URL], prefs[Keys.API_KEY], prefs[Keys.MODEL])
            val next = current.map { if (it.id == presetId) it.copy(name = trimmed) else it }
            prefs[Keys.PRESETS] = settingsJson.encodeToString(next)
        }
    }

    /** Persist one edited model configuration atomically after the user taps Save. */
    suspend fun updatePreset(
        presetId: String,
        name: String,
        baseUrl: String,
        apiKey: String,
        model: String,
    ) {
        val updated = ApiPreset(
            id = presetId,
            name = name.trim(),
            baseUrl = baseUrl.trim().trimEnd('/'),
            apiKey = apiKey.trim(),
            model = model.trim(),
        )
        require(updated.name.isNotBlank()) { "配置名称不能为空" }
        store.edit { prefs ->
            val current = parsePresets(prefs[Keys.PRESETS], prefs[Keys.BASE_URL], prefs[Keys.API_KEY], prefs[Keys.MODEL])
            require(current.any { it.id == presetId }) { "配置不存在，请返回后重试" }
            val next = current.map { if (it.id == presetId) updated else it }
            prefs[Keys.PRESETS] = settingsJson.encodeToString(next)
            if (prefs[Keys.ACTIVE_PRESET] == presetId) {
                prefs[Keys.BASE_URL] = updated.baseUrl
                prefs[Keys.API_KEY] = updated.apiKey
                prefs[Keys.MODEL] = updated.model
            }
        }
    }

    suspend fun updateActiveBaseUrl(value: String) {
        updateActivePreset { it.copy(baseUrl = value.trim().trimEnd('/')) }
    }

    suspend fun updateActiveApiKey(value: String) {
        updateActivePreset { it.copy(apiKey = value.trim()) }
    }

    suspend fun updateActiveModel(value: String) {
        updateActivePreset { it.copy(model = value.trim()) }
    }

    private suspend fun updateActivePreset(transform: (ApiPreset) -> ApiPreset) {
        store.edit { prefs ->
            val current = parsePresets(prefs[Keys.PRESETS], prefs[Keys.BASE_URL], prefs[Keys.API_KEY], prefs[Keys.MODEL])
            val activeId = prefs[Keys.ACTIVE_PRESET]
                ?.takeIf { id -> current.any { it.id == id } }
                ?: current.firstOrNull()?.id.orEmpty()
            val next = current.map { if (it.id == activeId) transform(it) else it }
            val active = next.firstOrNull { it.id == activeId } ?: next.firstOrNull()
            prefs[Keys.PRESETS] = settingsJson.encodeToString(next)
            if (active != null) {
                prefs[Keys.BASE_URL] = active.baseUrl
                prefs[Keys.API_KEY] = active.apiKey
                prefs[Keys.MODEL] = active.model
            }
        }
    }

    suspend fun updateSystemBackground(value: String) {
        store.edit { it[Keys.SYSTEM_BG] = value }
    }

    private fun decodePromptOverrides(raw: String?): Map<String, String> =
        raw?.let { runCatching { settingsJson.decodeFromString<Map<String, String>>(it) }.getOrNull() }
            ?: emptyMap()

    /** Only called after a successful prompt test, or to restore a built-in default. */
    suspend fun updatePromptOverride(key: String, value: String?) {
        store.edit { prefs ->
            val next = decodePromptOverrides(prefs[Keys.PROMPT_OVERRIDES]).toMutableMap()
            if (value.isNullOrBlank()) next.remove(key) else next[key] = value
            prefs[Keys.PROMPT_OVERRIDES] = settingsJson.encodeToString(next)
        }
    }

    private fun decodeNutritionDatabases(raw: String?): NutritionDatabases = runCatching {
        settingsJson.decodeFromString<NutritionDatabases>(raw.orEmpty())
    }.getOrDefault(NutritionDatabases())

    suspend fun updateNutritionDatabase(database: NutritionDatabase, enabled: Boolean) {
        store.edit { prefs ->
            val current = decodeNutritionDatabases(prefs[Keys.NUTRITION_DATABASES])
            prefs[Keys.NUTRITION_DATABASES] = settingsJson.encodeToString(current.withEnabled(database, enabled))
        }
    }

    suspend fun updateFoodDataCentralApiKey(value: String) {
        store.edit { it[Keys.FDC_API_KEY] = value.trim() }
    }

    private fun decodeTargetHistory(raw: String?): List<TargetHistoryEntry> = runCatching {
        settingsJson.decodeFromString<List<TargetHistoryEntry>>(raw ?: "[]")
            .sortedBy { it.throughEpochDay }
    }.getOrDefault(emptyList())

    private fun decodeTargetPlan(raw: String?): TargetPlanSchedule =
        raw?.let { settingsJson.decodeFromString<TargetPlanSchedule>(it) } ?: TargetPlanSchedule()

    private suspend fun updateTargetPlan(transform: (TargetPlanSchedule) -> TargetPlanSchedule) {
        store.edit { prefs ->
            val current = decodeTargetPlan(prefs[Keys.TARGET_PLAN])
            prefs[Keys.TARGET_PLAN] = settingsJson.encodeToString(transform(current))
        }
    }

    suspend fun applyTargetPlan(
        draft: TargetPlanDraft,
        overwriteManual: Map<Long, SavedTargetDay>,
        enable: Boolean,
        todayEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
    ) = updateTargetPlan { it.apply(draft, overwriteManual, enable, todayEpochDay) }

    suspend fun saveTargetPlanDay(day: PlannedTargetDay) {
        validatePlannedDay(day)
        updateTargetPlan { it.copy(days = it.days + (day.epochDay to SavedTargetDay(day, manuallyEdited = true))) }
    }

    suspend fun removeTargetPlanDay(epochDay: Long) =
        updateTargetPlan { it.copy(days = it.days - epochDay) }

    suspend fun setTargetPlanEnabled(enabled: Boolean, todayEpochDay: Long = java.time.LocalDate.now().toEpochDay()) =
        updateTargetPlan { it.setEnabled(enabled, todayEpochDay) }

    private fun preserveHistoricalTargets(prefs: androidx.datastore.preferences.core.MutablePreferences,
        todayEpochDay: Long = java.time.LocalDate.now().toEpochDay()) {
        val current = readSettings(prefs)
        val yesterday = todayEpochDay - 1
        if (current.targetHistory.none { it.throughEpochDay >= yesterday }) {
            prefs[Keys.TARGET_HISTORY] = settingsJson.encodeToString(
                current.targetHistory + TargetHistoryEntry(yesterday, current.currentTargets))
        }
    }

    suspend fun updateTargets(targets: DailyTargets, overwriteHistory: Boolean = false,
        todayEpochDay: Long = java.time.LocalDate.now().toEpochDay()) {
        require(targets.errors().isEmpty()) { targets.errors().joinToString("；") }
        store.edit { prefs ->
            if (overwriteHistory) prefs.remove(Keys.TARGET_HISTORY)
            else preserveHistoricalTargets(prefs, todayEpochDay)
            prefs[Keys.TARGET] = targets.calories
            prefs[Keys.PROTEIN] = targets.proteinG
            prefs[Keys.FAT] = targets.fatG
            prefs[Keys.CARBS] = targets.carbsG
        }
    }

    suspend fun updateFitnessGoal(value: FitnessGoal) {
        store.edit { preserveHistoricalTargets(it); it[Keys.FITNESS_GOAL] = value.name }
    }

    suspend fun updateDailyTarget(value: Float) {
        require(value.isFinite()) { "请输入有效数字" }
        store.edit { preserveHistoricalTargets(it); it[Keys.TARGET] = value.coerceIn(500f, 10000f) }
    }

    suspend fun updateProteinTarget(value: Float) {
        require(value.isFinite()) { "请输入有效数字" }
        store.edit { preserveHistoricalTargets(it); it[Keys.PROTEIN] = value.coerceIn(0f, 500f) }
    }

    suspend fun updateFatTarget(value: Float) {
        require(value.isFinite()) { "请输入有效数字" }
        store.edit { preserveHistoricalTargets(it); it[Keys.FAT] = value.coerceIn(0f, 300f) }
    }

    suspend fun updateCarbsTarget(value: Float) {
        require(value.isFinite()) { "请输入有效数字" }
        store.edit { preserveHistoricalTargets(it); it[Keys.CARBS] = value.coerceIn(0f, 800f) }
    }

    suspend fun updateHeight(value: Float) {
        require(value.isFinite()) { "请输入有效数字" }
        store.edit { preserveHistoricalTargets(it); it[Keys.HEIGHT] = value.coerceIn(50f, 250f) }
    }

    suspend fun updateWeight(value: Float) {
        require(value.isFinite()) { "请输入有效数字" }
        store.edit { preserveHistoricalTargets(it); it[Keys.WEIGHT] = value.coerceIn(20f, 300f) }
    }

    suspend fun updateAge(value: Int) {
        store.edit { preserveHistoricalTargets(it); it[Keys.AGE] = value.coerceIn(10, 100) }
    }

    suspend fun updateGender(value: Gender) {
        store.edit { preserveHistoricalTargets(it); it[Keys.GENDER] = value.name }
    }

    suspend fun updateActivityLevel(value: ActivityLevel) {
        store.edit { preserveHistoricalTargets(it); it[Keys.ACTIVITY] = value.name }
    }

    suspend fun updateProteinRingColor(value: Long) {
        store.edit { it[Keys.PROTEIN_RING] = value }
    }

    suspend fun updateCarbsRingColor(value: Long) {
        store.edit { it[Keys.CARBS_RING] = value }
    }

    suspend fun updateFatRingColor(value: Long) {
        store.edit { it[Keys.FAT_RING] = value }
    }

    suspend fun updateColorTheme(theme: ColorThemePreset) {
        val palette = FoodColorPalette.forPreset(theme, theme.seedColor)
        updateColorPalette(theme, theme.seedColor, palette)
    }

    suspend fun updateCustomColorTheme(seedColor: Long) {
        updateColorPalette(ColorThemePreset.CUSTOM, seedColor,
            FoodColorPalette.forPreset(ColorThemePreset.CUSTOM, seedColor))
    }

    suspend fun updateCustomColorTheme(seedColor: Long, harmony: Float) {
        require(harmony.isFinite())
        updateColorPalette(
            theme = ColorThemePreset.CUSTOM,
            seedColor = seedColor,
            palette = FoodPaletteGenerator.fromCustom(seedColor, harmony),
            harmony = harmony.coerceIn(0f, 1f),
        )
    }

    private suspend fun updateColorPalette(
        theme: ColorThemePreset,
        seedColor: Long,
        palette: FoodColorPalette,
        harmony: Float? = null,
    ) {
        store.edit { prefs ->
            prefs[Keys.COLOR_THEME] = theme.name
            prefs[Keys.COLOR_SEED] = seedColor
            if (harmony != null) prefs[Keys.COLOR_HARMONY] = harmony
            else prefs.remove(Keys.COLOR_HARMONY)
            prefs[Keys.CALORIE_PROGRESS] = palette.calorie
            prefs[Keys.OVER_TARGET] = palette.overTarget
            prefs[Keys.PROTEIN_RING] = palette.protein
            prefs[Keys.CARBS_RING] = palette.carbs
            prefs[Keys.FAT_RING] = palette.fat
            prefs[Keys.BREAKFAST] = palette.breakfast
            prefs[Keys.LUNCH] = palette.lunch
            prefs[Keys.DINNER] = palette.dinner
            prefs[Keys.SNACK] = palette.snack
        }
    }

    suspend fun updateGlassEffectsEnabled(value: Boolean) {
        store.edit { it[Keys.GLASS_EFFECTS] = value }
    }

    suspend fun updateShowMealCalories(value: Boolean) {
        store.edit { it[Keys.SHOW_MEAL_CALORIES] = value }
    }
    suspend fun updateMealSuggestions(value: Boolean) {
        store.edit { it[Keys.MEAL_SUGGESTIONS] = value }
    }

    suspend fun updateTopGradientBlurEnabled(value: Boolean) {
        store.edit { it[Keys.TOP_GRADIENT_BLUR] = value }
    }

    suspend fun updateTopGradientBlurRangeDp(value: Int) {
        store.edit { it[Keys.TOP_GRADIENT_BLUR_RANGE] = value.coerceIn(0, 240) }
    }

    suspend fun updateSavePhotosToGallery(value: Boolean) {
        store.edit { it[Keys.SAVE_PHOTOS_TO_GALLERY] = value }
    }

    suspend fun updateGallerySaveLocation(value: GallerySaveLocation) {
        store.edit { it[Keys.GALLERY_SAVE_LOCATION] = value.name }
    }

    suspend fun updateMealRemindersEnabled(value: Boolean) {
        store.edit { it[Keys.MEAL_REMINDERS_ENABLED] = value }
    }

    suspend fun updateBreakfastReminderMinute(value: Int) {
        store.edit { it[Keys.BREAKFAST_REMINDER_MINUTE] = value.coerceIn(0, 1439) }
    }

    suspend fun updateLunchReminderMinute(value: Int) {
        store.edit { it[Keys.LUNCH_REMINDER_MINUTE] = value.coerceIn(0, 1439) }
    }

    suspend fun updateDinnerReminderMinute(value: Int) {
        store.edit { it[Keys.DINNER_REMINDER_MINUTE] = value.coerceIn(0, 1439) }
    }
}
