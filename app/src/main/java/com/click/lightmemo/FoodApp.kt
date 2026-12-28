package com.click.lightmemo

import android.app.Application
import androidx.lifecycle.ViewModelStore
import com.click.lightmemo.data.FoodLogRepository
import com.click.lightmemo.data.SettingsRepository
import com.click.lightmemo.data.TeachingTips
import com.click.lightmemo.data.FoodDatabase
import com.click.lightmemo.data.PersonalFoodMemoryRepository
import com.click.lightmemo.data.RecommendationRepository
import com.click.lightmemo.data.DiagnosticsRepository
import com.click.lightmemo.data.BackupDocuments
import com.click.lightmemo.data.WebDavBackupRepository
import com.click.lightmemo.data.WebDavConfigStore
import com.click.lightmemo.network.FoodRecognitionClient
import com.click.lightmemo.network.FoodDataCentralClient
import com.click.lightmemo.network.WebDavBackupClient
import com.click.lightmemo.notification.MealReminderScheduler
import com.click.lightmemo.recognition.RecognitionTaskStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.FlowPreview
import com.click.lightmemo.widget.FoodWidgets
import kotlinx.coroutines.launch

class FoodApp : Application() {
    internal val cachePreferences by lazy { getSharedPreferences("temporary_cache", MODE_PRIVATE) }
    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val targetPlanSessions = mutableMapOf<String, ViewModelStore>()
    internal val teachingTips by lazy { TeachingTips(this, appScope) }
    lateinit var foodLogRepository: FoodLogRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    val recognitionClient = FoodRecognitionClient(
        promptOverrides = { settingsRepository.settings.first().promptOverrides },
        onCall = { nutritionEstimate -> recordDiagnostic(com.click.lightmemo.data.LocalDiagnosticsEntity(
            java.time.LocalDate.now().toEpochDay(), llmCallCount = 1,
            aiNutritionFallbackCount = if (nutritionEstimate) 1 else 0)) },
    )
    val nutritionDatabase by lazy { FoodDataCentralClient(this, databases = { settingsRepository.settings.first().nutritionDatabases }) { source ->
        recordDiagnostic(com.click.lightmemo.domain.DiagnosticEvents.match(java.time.LocalDate.now().toEpochDay(), source))
    } }
    val recognitionTaskStore by lazy { RecognitionTaskStore(this) }
    val personalFoodMemoryRepository by lazy { PersonalFoodMemoryRepository(FoodDatabase.get(this)) }
    val recommendationRepository by lazy { RecommendationRepository(FoodDatabase.get(this)) }
    val diagnosticsRepository by lazy { DiagnosticsRepository(FoodDatabase.get(this)) }
    internal val webDavConfigStore by lazy { WebDavConfigStore(this) }
    internal val webDavClient by lazy { WebDavBackupClient() }
    internal val webDavBackups by lazy {
        WebDavBackupRepository(webDavConfigStore, BackupDocuments(foodLogRepository, settingsRepository), webDavClient)
    }
    val recognitionLogRepository by lazy { com.click.lightmemo.data.RecognitionLogRepository(
        java.io.File(noBackupFilesDir, "diagnostics/recognition-log.json"), appScope) }

    fun recordDiagnostic(delta: com.click.lightmemo.data.LocalDiagnosticsEntity) {
        appScope.launch { diagnosticsRepository.recordSafely(delta) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        appScope.launch {
            runCatching { FoodWidgets.updateAll(this@FoodApp) }
                .onFailure { android.util.Log.w("FoodWidgets", "Unable to refresh widget theme", it) }
        }
    }

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            if (cachePreferences.getBoolean("automatic", true)) {
                runCatching { com.click.lightmemo.data.TemporaryCache.clear(cacheDir, expiredOnly = true) }
                    .onFailure { android.util.Log.w("TemporaryCache", "Cleanup failed", it) }
            }
        }
        foodLogRepository = FoodLogRepository(this)
        settingsRepository = SettingsRepository(this)
        appScope.launch {
            foodLogRepository.ensureMigrated()
            combine(FoodDatabase.get(this@FoodApp).widgetDataChanges(),
                settingsRepository.settings.map { Unit }, settingsRepository.foodPresets.map { Unit }) { _, _, _ -> Unit }
                .debounce(300).collect {
                    runCatching { FoodWidgets.updateAll(this@FoodApp) }
                        .onFailure { android.util.Log.w("FoodWidgets", "Unable to refresh widgets", it) }
                }
        }
        appScope.launch {
            MealReminderScheduler.schedule(this@FoodApp, settingsRepository.settings.first())
        }
    }
}
