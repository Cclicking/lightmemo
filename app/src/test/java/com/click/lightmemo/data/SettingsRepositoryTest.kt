package com.click.lightmemo.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.okio.OkioStorage
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @Test fun planWritesAreAtomicAndBackupRetainsHistoryAndManualDays() = runBlocking {
        val file = folder.newFolder().resolve("target-plan.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            val today = LocalDate.of(2026, 12, 1)
            val epoch = today.toEpochDay()
            val example = planFormatExample(today)
            val days = List(4) { example.days.single().copy(date = today.plusDays(it.toLong()).toString()) }
            val draft = example.copy(endDate = days.last().date, days = days)
            repo.updateTargets(DailyTargets(1950f, 120f, 60f, 220f), todayEpochDay = epoch)
            repo.applyTargetPlan(draft, emptyMap(), enable = true, todayEpochDay = epoch)
            repo.saveTargetPlanDay(days[0].copy(caloriesKcal = 2300f))
            repo.setTargetPlanEnabled(false, epoch + 1)
            repo.setTargetPlanEnabled(true, epoch + 3)
            val expected = repo.settings.first()
            val invalid = draft.copy(days = draft.days + days.first().copy(carbsG = 0f))
            assertTrue(runCatching { repo.applyTargetPlan(invalid, emptyMap(), false, epoch) }.isFailure)
            assertEquals(expected.targetPlan, repo.settings.first().targetPlan)
            assertEquals(listOf(1800f, 2300f, 1950f, 1950f, 2100f, 1950f),
                (-1L..4L).map { expected.targetsForDate(epoch + it).calories })
            assertTrue(expected.targetPlan.days.getValue(epoch).manuallyEdited)
            val backup = repo.exportBackupJson()
            repo.removeTargetPlanDay(epoch)
            assertEquals(1950f, repo.settings.first().targetsForDate(epoch).calories)
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            val restored = repo.settings.first()
            assertEquals(expected.targetPlan, restored.targetPlan)
            assertEquals(expected.targetHistory, restored.targetHistory)
            backup.getJSONObject("settings").remove("targetPlan")
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            val legacy = repo.settings.first()
            assertEquals(TargetPlanSchedule(), legacy.targetPlan)
            assertEquals(expected.targetHistory, legacy.targetHistory)
            assertEquals(1800f, legacy.targetsForDate(epoch - 1).calories)
            assertEquals(1950f, legacy.targetsForDate(epoch).calories)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }

    @Test fun customColorRelationshipSurvivesReopeningAndBackupRestore() = runBlocking {
        val file = folder.newFolder().resolve("custom-relationship.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        val seed = 0xFFADB9CFL
        val harmony = 0.35f
        useStore { it.updateCustomColorTheme(seed, harmony) }
        useStore { repo ->
            val saved = repo.settings.first()
            assertEquals(harmony, saved.colorHarmony)
            assertEquals(FoodPaletteGenerator.fromCustom(seed, harmony), saved.colorPalette)
            val backup = repo.exportBackupJson()
            repo.updateColorTheme(ColorThemePreset.ORANGE)
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            val restored = repo.settings.first()
            assertEquals(saved.colorPalette, restored.colorPalette)
            assertEquals(seed, restored.colorSeed)
            assertEquals(harmony, restored.colorHarmony)
            assertEquals(ColorThemePreset.CUSTOM, restored.colorTheme)
        }
    }

    @Test fun databaseSwitchesPersistIndependentlyAndRoundTripInBackup() = runBlocking {
        val file = folder.newFolder().resolve("database-switches.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        useStore { repo ->
            assertEquals(NutritionDatabases(), repo.settings.first().nutritionDatabases)
            repo.updateNutritionDatabase(NutritionDatabase.FOUNDATION, false)
            repo.updateNutritionDatabase(NutritionDatabase.ONLINE, false)
            repo.updateNutritionDatabase(NutritionDatabase.TFDA, false)
        }
        useStore { repo ->
            val expected = NutritionDatabases(foundation = false, online = false, tfda = false)
            assertEquals(expected, repo.settings.first().nutritionDatabases)
            val backup = repo.exportBackupJson()
            repo.updateNutritionDatabase(NutritionDatabase.FOUNDATION, true)
            repo.updateNutritionDatabase(NutritionDatabase.TFDA, true)
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            assertEquals(expected, repo.settings.first().nutritionDatabases)
            backup.getJSONObject("settings").getJSONObject("nutritionDatabases").remove("tfda")
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            assertEquals(expected.copy(tfda = true), repo.settings.first().nutritionDatabases)
            backup.getJSONObject("settings").remove("nutritionDatabases")
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            assertEquals(NutritionDatabases(), repo.settings.first().nutritionDatabases)
        }
    }

    @Test fun onboardingResumesAndDoesNotTreatItsOwnProgressAsAnUpgrade() = runBlocking {
        val file = folder.newFolder().resolve("onboarding.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        useStore { repo ->
            assertNull(repo.onboardingStep.first())
            assertEquals(0, repo.initializeOnboarding(false))
            repo.savePersonalProfile(AppSettings(heightCm = 175f, weightKg = 70f, ageYears = 28,
                gender = Gender.FEMALE, activityLevel = ActivityLevel.LOW, fitnessGoal = FitnessGoal.FAT_LOSS))
            repo.setOnboardingStep(2)
        }
        useStore { repo ->
            assertEquals(2, repo.initializeOnboarding(true))
            assertEquals(175f, repo.settings.first().heightCm)
            assertEquals(FitnessGoal.FAT_LOSS, repo.settings.first().fitnessGoal)
            repo.setOnboardingStep(4)
        }
        useStore { repo -> assertEquals(4, repo.initializeOnboarding(false)) }
    }

    @Test fun existingUsersBypassOnboardingAndInvalidProfileDoesNotPartiallySave() = runBlocking {
        for (hasLogs in listOf(false, true)) {
            val file = folder.newFolder().resolve("upgrade.preferences_pb").toOkioPath()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try {
                val repo = SettingsRepository(store)
                if (!hasLogs) repo.updateDailyTarget(2100f)
                assertEquals(4, repo.initializeOnboarding(hasLogs))
                try {
                    repo.savePersonalProfile(AppSettings(heightCm = 175f, weightKg = Float.NaN, ageYears = 28))
                    fail("Invalid profile must be rejected")
                } catch (_: IllegalArgumentException) { }
                assertEquals(0f, repo.settings.first().heightCm)
                assertEquals(0, repo.settings.first().ageYears)
            } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
    }

    @Test fun statsCardLayoutSurvivesReopeningAndBackupRestore() = runBlocking {
        val file = folder.newFolder().resolve("stats-layout.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        val layout = StatsCardLayout().move("calorie_balance", false, 0).move("meal_timing", true, 0)
        useStore { repo -> repo.setStatsCardLayout(layout) }
        useStore { repo ->
            assertEquals(layout, repo.settings.first().statsCardLayout)
            val backup = repo.exportBackupJson()
            repo.setStatsCardLayout(StatsCardLayout())
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            assertEquals(layout, repo.settings.first().statsCardLayout)
        }
    }
    @get:Rule val folder = TemporaryFolder()
    @Test fun emptyApiPresetUsesDeepSeekDefaults() = runBlocking {
        val file = folder.newFolder().resolve("empty-settings.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val preset = SettingsRepository(store).settings.first().activePreset
            assertEquals(DEFAULT_API_BASE_URL, preset.baseUrl)
            assertEquals(DEFAULT_API_MODEL, preset.model)
            assertEquals("", preset.apiKey)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun existingApiPresetIsNotReplacedByNewDefaults() = runBlocking {
        val file = folder.newFolder().resolve("existing-settings.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            val id = repo.settings.first().activePreset.id
            repo.updatePreset(id, "我的服务", "https://example.com/v1", "user-key", "user-model")

            val saved = repo.settings.first().activePreset
            assertEquals("https://example.com/v1", saved.baseUrl)
            assertEquals("user-key", saved.apiKey)
            assertEquals("user-model", saved.model)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun promptOverridesPersistAndRestoreIndependently() = runBlocking {
        val file = folder.newFolder().resolve("prompts.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        useStore { repo ->
            assertTrue(repo.settings.first().promptOverrides.isEmpty())
            repo.updatePromptOverride("TEXT", "文字提示词\nJSON")
            repo.updatePromptOverride("IMAGE", "图片提示词")
            repo.updateSystemBackground("清淡饮食")
        }
        useStore { repo ->
            assertEquals("文字提示词\nJSON", repo.settings.first().promptOverrides["TEXT"])
            repo.updatePromptOverride("TEXT", null)
            assertEquals(mapOf("IMAGE" to "图片提示词"), repo.settings.first().promptOverrides)
            assertEquals("清淡饮食", repo.settings.first().systemBackground)
        }
    }
    @Test fun presetsSurviveReopeningAndCanBeReset() = runBlocking {
        val file = folder.newFolder().resolve("settings.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        val edited = DefaultPresetFoods.first().copy(name = "我的米饭", defaultGrams = 180.0)
        useStore { repo -> repo.updateFoodPreset(edited) }
        useStore { repo ->
            assertEquals(edited, repo.foodPresets.first().first())
            repo.resetFoodPresets()
            assertEquals(DefaultPresetFoods, repo.foodPresets.first())
        }
    }

    @Test fun corruptFoodPresetsFallBackToDefaultsAndCanBeSavedAgain() = runBlocking {
        val file = folder.newFolder().resolve("settings.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            store.edit { it[stringPreferencesKey("food_presets")] = "{not-json" }
            assertEquals(DefaultPresetFoods, repo.foodPresets.first())
            val edited = DefaultPresetFoods.first().copy(name = "修复后的米饭")
            repo.updateFoodPreset(edited)
            assertEquals(edited, repo.foodPresets.first().first())
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun defaultApiPresetIdentityRemainsStableAcrossSettingsChanges() = runBlocking {
        val file = folder.newFolder().resolve("settings.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            val initial = repo.settings.first().activePreset
            repo.updateDailyTarget(2000f)
            assertEquals(initial.id, repo.settings.first().activePreset.id)
            repo.renamePreset(initial.id, "我的接口")
            assertEquals("我的接口", repo.settings.first().activePreset.name)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun modelPresetDraftIsSavedAtomically() = runBlocking {
        val file = folder.newFolder().resolve("preset-draft.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            val id = repo.settings.first().activePreset.id
            repo.updatePreset(id, "我的服务", "https://example.com/v1/", "  secret-key  ", "  vision-model  ")

            val saved = repo.settings.first().activePreset
            assertEquals("我的服务", saved.name)
            assertEquals("https://example.com/v1", saved.baseUrl)
            assertEquals("secret-key", saved.apiKey)
            assertEquals("vision-model", saved.model)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun colorThemeAndGeneratedPalettePersistAcrossReopening() = runBlocking {
        val file = folder.newFolder().resolve("colors.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }

        val seed = 0xFFF28B3CL
        useStore { repo ->
            repo.updateColorTheme(ColorThemePreset.BLUE)
            assertEquals(ColorThemePreset.BLUE, repo.settings.first().colorTheme)
            assertEquals(FoodColorPalette.forPreset(ColorThemePreset.BLUE), repo.settings.first().colorPalette)
            repo.updateCustomColorTheme(seed)
        }
        useStore { repo ->
            val settings = repo.settings.first()
            assertEquals(ColorThemePreset.CUSTOM, settings.colorTheme)
            assertEquals(seed, settings.colorSeed)
            assertEquals(FoodColorPalette.forPreset(ColorThemePreset.CUSTOM, seed), settings.colorPalette)
        }
    }

    @Test fun completeBackupContainsAndRestoresAllUserOwnedSettings() = runBlocking {
        val file = folder.newFolder().resolve("complete-backup.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            val preset = DefaultPresetFoods.first().copy(name = "我的米饭", defaultGrams = 180.0)
            repo.updateFoodPreset(preset)
            repo.updateActiveBaseUrl("https://example.com/v1")
            repo.updateActiveApiKey("model-secret")
            repo.updateActiveModel("vision-model")
            repo.updateFoodDataCentralApiKey("database-secret")
            repo.updatePromptOverride("TEXT", "自定义提示")
            repo.updateHeight(172f)
            repo.updateWeight(68f)
            repo.updateAge(31)
            repo.updateDailyTarget(2100f)
            repo.updateProteinTarget(130f)
            repo.updateColorTheme(ColorThemePreset.BLUE)
            repo.updateGlassEffectsEnabled(true)
            repo.updateTopGradientBlurEnabled(true)
            repo.updateTopGradientBlurRangeDp(96)

            val backup = repo.exportBackupJson()
            assertEquals("model-secret", backup.getJSONObject("settings")
                .getJSONArray("apiPresets").getJSONObject(0).getString("apiKey"))
            assertEquals("database-secret", backup.getJSONObject("settings")
                .getString("foodDataCentralApiKey"))
            assertEquals("我的米饭", backup.getJSONArray("foodPresets").getJSONObject(0).getString("name"))
            assertEquals(172.0, backup.getJSONObject("settings").getDouble("heightCm"), 0.001)
            assertEquals("BLUE", backup.getJSONObject("settings").getString("colorTheme"))
            assertTrue(backup.getJSONObject("settings").getBoolean("glassEffectsEnabled"))

            repo.updateDailyTarget(1500f)
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            val restored = repo.settings.first()
            assertEquals(2100f, restored.dailyCalorieTarget)
            assertEquals("vision-model", restored.model)
            assertEquals("model-secret", restored.apiKey)
            assertEquals("database-secret", restored.foodDataCentralApiKey)
            assertEquals("自定义提示", restored.promptOverrides["TEXT"])
            assertEquals(ColorThemePreset.BLUE, restored.colorTheme)
            assertEquals(96, restored.topGradientBlurRangeDp)
            assertEquals(preset, repo.foodPresets.first().first())
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }
    @Test fun targetChangesPreserveDatesAndExplicitOverwriteReplacesHistory() = runBlocking {
        val file = folder.newFolder().resolve("target-history.preferences_pb").toOkioPath()
        suspend fun useStore(block: suspend (SettingsRepository) -> Unit) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope,
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
            try { block(SettingsRepository(store)) }
            finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
        }
        val first = DailyTargets(2000f, 120f, 60f, 245f)
        val second = DailyTargets(2200f, 150f, 60f, 265f)
        val third = DailyTargets(2400f, 160f, 80f, 260f)
        useStore { repo ->
            val baseline = repo.settings.first().currentTargets
            repo.updateTargets(first, todayEpochDay = 100)
            repo.updateTargets(second, todayEpochDay = 100)
            val sameDay = repo.settings.first()
            assertEquals(baseline, sameDay.targetsForDate(99))
            assertEquals(second, sameDay.targetsForDate(100))
            assertEquals(1, sameDay.targetHistory.size)
            repo.updateTargets(third, todayEpochDay = 103)
        }
        useStore { repo ->
            val saved = repo.settings.first()
            assertEquals(second, saved.targetsForDate(102))
            assertEquals(third, saved.targetsForDate(103))
            val backup = repo.exportBackupJson()
            repo.updateTargets(first, overwriteHistory = true, todayEpochDay = 104)
            assertEquals(first, repo.settings.first().targetsForDate(99))
            assertTrue(repo.settings.first().targetHistory.isEmpty())
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            assertEquals(saved.targetHistory, repo.settings.first().targetHistory)
        }
    }

    @Test fun invalidTargetsDoNotPartiallySaveAndWarningsRemainOverridable() = runBlocking {
        val file = folder.newFolder().resolve("target-validation.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            val initial = repo.settings.first()
            for (invalid in listOf(DailyTargets(Float.NaN, 100f, 50f, 100f),
                DailyTargets(2000f, 501f, 50f, 100f), DailyTargets(499f, 100f, 50f, 100f))) {
                try { repo.updateTargets(invalid); fail("Expected validation failure") }
                catch (_: IllegalArgumentException) { }
                assertEquals(initial, repo.settings.first())
            }
            val intentional = DailyTargets(2000f, 100f, 50f, 100f)
            assertTrue(intentional.warnings().isNotEmpty())
            repo.updateTargets(intentional)
            assertEquals(intentional, repo.settings.first().currentTargets)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun fitnessGoalPersistsAndOnlyChangesRecommendationsUntilApplied() = runBlocking {
        val file = folder.newFolder().resolve("fitness-goal.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file })
        try {
            val repo = SettingsRepository(store)
            repo.updateHeight(170f)
            repo.updateWeight(60f)
            repo.updateAge(25)
            val maintain = repo.settings.first()
            repo.updateFitnessGoal(FitnessGoal.FAT_LOSS)
            val loss = repo.settings.first()
            assertEquals(FitnessGoal.FAT_LOSS, loss.fitnessGoal)
            assertTrue(loss.recommendedCalories!! < maintain.recommendedCalories!!)
            assertEquals(maintain.dailyCalorieTarget, loss.dailyCalorieTarget)
            assertEquals(maintain.targetsForDate(java.time.LocalDate.now().toEpochDay() - 1),
                loss.targetsForDate(java.time.LocalDate.now().toEpochDay() - 1))
            repo.updateFitnessGoal(FitnessGoal.MUSCLE_GAIN)
            assertTrue(repo.settings.first().recommendedCalories!! > maintain.recommendedCalories!!)
            val backup = repo.exportBackupJson()
            repo.updateFitnessGoal(FitnessGoal.MAINTAIN)
            repo.importBackupJson(backup.getJSONObject("settings"), backup.getJSONArray("foodPresets"))
            assertEquals(FitnessGoal.MUSCLE_GAIN, repo.settings.first().fitnessGoal)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

}
