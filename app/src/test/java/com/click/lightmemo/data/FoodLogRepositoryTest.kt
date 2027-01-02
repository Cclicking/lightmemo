package com.click.lightmemo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.MealType
import com.click.lightmemo.domain.Nutrition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FoodLogRepositoryTest {
    @Test fun boundedHistoryWithLargeDatabase() = withRepository { repo ->
        val base = log().copy(mealMinuteOfDay = 720)
        val day = base.dateEpochDay
        var size = 0
        for (total in listOf(10000, 50000)) {
            while (size < total) {
                repo.insertAll(List(1000) {
                    val index = size + it
                    base.copy(dateEpochDay = day - 1 - index / 15, name = "食物${index % 15}")
                })
                size += 1000
            }
            val timings = List(7) {
                val start = System.nanoTime()
                val recent = repo.readRange(day - 30, day)
                val loaded = System.nanoTime()
                assertEquals(450, recent.size)
                assertEquals(1, com.click.lightmemo.domain.habitualMeals(recent, day).size)
                (loaded - start) / 1e6 to (System.nanoTime() - loaded) / 1e6
            }
            println("$total median database ms=${timings.map { it.first }.sorted()[3]} algorithm ms=${timings.map { it.second }.sorted()[3]}")
        }
    }

    @get:Rule val folder = TemporaryFolder()

    private fun log(name: String = "米饭") = FoodLog(
        name = name,
        mealType = MealType.LUNCH,
        grams = 100.0,
        nutrition = Nutrition(116.0, 2.6, 25.9, 0.3),
        createdAtMillis = 1000,
    )

    private fun withRepository(
        legacyStore: DataStore<Preferences>? = null,
        block: suspend (FoodLogRepository) -> Unit,
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = FoodDatabase.createInMemory(context)
        val repo = FoodLogRepository(db.foodLogDao(), legacyStore)
        try {
            repo.ensureMigrated()
            block(repo)
        } finally {
            db.close()
        }
    }

    @Test fun separateSnacksCanBeSavedWithoutDuplicates() = withRepository { repo ->
        val apple = log("苹果").copy(mealType = MealType.SNACK, mealMinuteOfDay = 900)
        val milk = apple.copy(name = "牛奶", mealMinuteOfDay = 1350)
        repo.recordSuggestion(listOf(apple))
        repo.recordSuggestion(listOf(milk))
        assertTrue(runCatching { repo.recordSuggestion(listOf(milk)) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(2, repo.readAll().size)
    }

    @Test fun suggestionIsAtomicAndReversible() = withRepository { repo ->
        val meal = listOf(log(), log("牛奶"))
        val saved = repo.recordSuggestion(meal)
        try {
            repo.recordSuggestion(meal)
            fail("duplicate meal")
        } catch (_: IllegalArgumentException) {}
        assertEquals(saved, repo.readAll())
        repo.applyChange(saved, emptyList())
        assertEquals(0, repo.readAll().size)
    }

    @Test fun assistantChangesAreReversibleAndRejectStaleSnapshots() = withRepository { repo ->
        val initial = repo.applyChange(emptyList(), listOf(log(), log("牛奶")))
        val changed = repo.applyChange(initial, initial.map { it.copy(mealType = MealType.DINNER) })
        assertEquals(initial.map { it.id }, changed.map { it.id })
        assertEquals(changed, repo.readAll())
        try {
            repo.applyChange(initial, emptyList())
            fail("stale deletion")
        } catch (_: IllegalArgumentException) {}
        assertEquals(changed, repo.readAll())
        repo.applyChange(changed, initial)
        repo.applyChange(initial, emptyList())
        assertEquals(0, repo.readAll().size)
        repo.applyChange(emptyList(), initial)
        assertEquals(initial, repo.readAll())
    }

    @Test
    fun concurrentInsertsKeepEveryRecordAndUniqueIds() = withRepository { repo ->
        coroutineScope {
            (1..50).map {
                async(Dispatchers.Default) { repo.insert(log("食物$it")) }
            }.awaitAll()
        }
        val saved = repo.readAll()
        assertEquals(50, saved.size)
        assertEquals(50, saved.map { it.id }.toSet().size)
    }

    @Test
    fun batchValidationFailureWritesNothing() = withRepository { repo ->
        repo.insert(log())
        try {
            repo.insertAll(listOf(log("正常"), log("错误").copy(grams = Double.NaN)))
            fail("must reject invalid batch")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(1, repo.readAll().size)
    }

    @Test
    fun webDavRestoreValidatesBeforeMergingAndPreservesLocalApiConfiguration() = withRepository { logs ->
        val file = folder.newFolder().resolve("webdav.preferences_pb").toOkioPath()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(
            scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file },
        )
        try {
            val settings = SettingsRepository(store)
            val documents = BackupDocuments(logs, settings)
            logs.insert(log("备份记录"))
            settings.updateTargets(DailyTargets(1950f, 120f, 60f, 220f))
            settings.updateActiveApiKey("source-model-secret")
            settings.updateFoodDataCentralApiKey("source-database-secret")
            val backup = documents.create(includeApiConfiguration = false)
            val serialized = backup.toString()
            assertFalse(serialized.contains("source-model-secret"))
            assertFalse(serialized.contains("source-database-secret"))
            assertFalse(backup.getJSONObject("settings").has("apiPresets"))

            logs.deleteById(logs.readAll().single().id)
            logs.insert(log("本机记录"))
            settings.updateTargets(DailyTargets(2150f, 130f, 65f, 230f))
            settings.updateActiveApiKey("local-model-secret")
            settings.updateFoodDataCentralApiKey("local-database-secret")
            backup.getJSONObject("settings").remove("targetPlan")
            assertThrows(Exception::class.java) { documents.prepareWebDavRestore(backup.toString()) }
            assertEquals(listOf("本机记录"), logs.readAll().map { it.name })
            assertEquals(2150f, settings.settings.first().dailyCalorieTarget)

            val prepared = documents.prepareWebDavRestore(serialized)
            val imported = coroutineScope {
                List(2) { async(Dispatchers.Default) { logs.mergeBackupLogs(prepared.logs) } }.awaitAll()
            }
            assertEquals(1, imported.sum())
            settings.applyBackupSettings(prepared.settings)

            assertEquals(setOf("备份记录", "本机记录"), logs.readAll().map { it.name }.toSet())
            val restored = settings.settings.first()
            assertEquals(1950f, restored.dailyCalorieTarget)
            assertEquals("local-model-secret", restored.apiKey)
            assertEquals("local-database-secret", restored.foodDataCentralApiKey)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }

    @Test
    fun deletedIdIsNotReusedAndUndoPreservesNewRecords() = withRepository { repo ->
        val id = repo.insert(log())
        val deleted = repo.deleteById(id)!!
        val next = repo.insert(log("鸡蛋"))
        assertNotEquals(id, next)
        repo.restore(deleted)
        assertEquals(setOf(id, next), repo.readAll().map { it.id }.toSet())
    }

    @Test
    fun editsPersistWithoutChangingIdentity() = withRepository { repo ->
        repo.insert(log())
        val saved = repo.readAll().single()
        repo.update(saved.copy(name = "晚餐米饭", mealType = MealType.DINNER, note = "补记"))
        assertEquals(saved.id, repo.readAll().single().id)
        assertEquals("补记", repo.readAll().single().note)
    }

    @Test
    fun manualTotalsAndCompositionSurviveStorageAndExportImport() = withRepository { repo ->
        val component = com.click.lightmemo.domain.FoodComponent(
            id = "rice", name = "米饭", databaseQuery = "rice",
            source = com.click.lightmemo.domain.ComponentSource.USER_PROVIDED,
            estimatedWeightG = 100.0, weightMinG = 100.0, weightMaxG = 100.0, confidence = 1.0,
            nutritionReference = com.click.lightmemo.domain.NutritionReference(
                "rice", "米饭", "测试", Nutrition(116.0, 3.0, 26.0, 1.0)),
        )
        val id = repo.insert(log().copy(components = listOf(component)))
        val manual = repo.getById(id)!!.copy(nutrition = Nutrition(180.0, 5.0, 30.0, 2.0))
        repo.update(manual)
        assertEquals(manual, repo.getById(id))
        val exported = repo.exportJson()
        repo.deleteById(id)
        assertEquals(1, repo.importJson(exported))
        val restored = repo.readAll().single()
        assertEquals(manual.nutrition, restored.nutrition)
        assertEquals(manual.components, restored.components)
        assertEquals(manual.grams, restored.grams, 0.0)
    }

    @Test
    fun exportImportIsIdempotentAndOmitsLocalImageUris() = withRepository { repo ->
        repo.insert(log().copy(imageUri = "content://local/image"))
        val exported = repo.exportJson()
        assertFalse(exported.contains("content://"))
        assertEquals(0, repo.importJson(exported))
        repo.deleteById(repo.readAll().single().id)
        assertEquals(1, repo.importJson(exported))
        assertEquals(0, repo.importJson(exported))
        assertNull(repo.readAll().single().imageUri)
    }

    @Test
    fun invalidImportPreservesExistingData() = withRepository { repo ->
        repo.insert(log())
        val before = repo.readAll()
        try {
            repo.importJson(repo.exportJson().replace("116", "-116"))
            fail("invalid import")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(before, repo.readAll())
    }

    @Test
    fun rangeQueryOnlyReturnsRequestedDays() = withRepository { repo ->
        val base = log().dateEpochDay
        repo.insertAll(
            listOf(
                log("早").copy(dateEpochDay = base - 1),
                log("中").copy(dateEpochDay = base),
                log("晚").copy(dateEpochDay = base + 1),
            ),
        )
        val ranged = repo.readRange(base, base)
        assertEquals(listOf("中"), ranged.map { it.name })
    }

    @Test
    fun migratesLegacyDataStorePayloadOnceAndPreservesIds() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = folder.newFolder().resolve("logs.preferences_pb")
        val store = PreferenceDataStoreFactory.create(
            scope = scope,
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.toOkioPath() },
        )
        val logsKey = stringPreferencesKey("logs_json")
        val nextIdKey = longPreferencesKey("next_id")
        val legacy = listOf(
            log("旧米饭").copy(id = 7),
            log("旧鸡蛋").copy(id = 9),
        )
        store.edit { prefs ->
            prefs[logsKey] = serializeFoodLogs(legacy)
            prefs[nextIdKey] = 10L
        }
        try {
            withRepository(legacyStore = store) { repo ->
                val migrated = repo.readAll()
                assertEquals(listOf(7L, 9L), migrated.map { it.id })
                assertEquals(listOf("旧米饭", "旧鸡蛋"), migrated.map { it.name })
                val next = repo.insert(log("新记录"))
                assertEquals(10L, next)
                val prefs = store.data.first()
                assertNull(prefs[logsKey])
                assertNull(prefs[nextIdKey])
            }
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
        }
    }
}
