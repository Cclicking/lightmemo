package com.click.lightmemo.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.click.lightmemo.domain.FoodLog
import com.click.lightmemo.domain.conflictsWithSuggestion
import com.click.lightmemo.domain.normalizeFoodName
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodLogDao {
    @Query("SELECT * FROM food_logs WHERE dateEpochDay BETWEEN :fromEpochDay AND :toEpochDay ORDER BY id ASC")
    fun observeRange(fromEpochDay: Long, toEpochDay: Long): Flow<List<FoodLogEntity>>

    @Query("SELECT * FROM food_logs ORDER BY id ASC")
    fun observeAll(): Flow<List<FoodLogEntity>>

    @Query("SELECT * FROM food_logs ORDER BY id ASC")
    suspend fun getAll(): List<FoodLogEntity>

    @Query("SELECT * FROM food_logs WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FoodLogEntity?

    @Query("DELETE FROM food_logs WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("SELECT COUNT(*) FROM food_logs")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<FoodLogEntity>): List<Long>

    @Update
    suspend fun update(entity: FoodLogEntity): Int

    @Query("SELECT * FROM food_logs WHERE dateEpochDay = :day AND mealType = :meal")
    suspend fun mealRows(day: Long, meal: String): List<FoodLogEntity>

    @Transaction
    suspend fun recordSuggestion(logs: List<FoodLog>, minute: Int): List<FoodLog> {
        val first = logs.first()
        val names = logs.map { normalizeFoodName(it.name) }
        require(mealRows(first.dateEpochDay, first.mealType.name).none {
            it.toDomain().conflictsWithSuggestion(first.dateEpochDay, first.mealType, names, minute)
        }) { "该餐次已有记录" }
        return applyChange(emptyList(), logs)
    }

    @Transaction
    suspend fun applyChange(before: List<FoodLog>, after: List<FoodLog>): List<FoodLog> {
        val previous = before.associateBy { it.id }
        before.forEach {
            require(getById(it.id)?.toDomain() == it) { "记录已变化，请重新查询" }
        }
        before.filter { old -> after.none { it.id == old.id } }.forEach { check(deleteById(it.id) == 1) }
        return after.map { log ->
            if (log.id in previous) {
                check(update(log.toEntity()) == 1)
                log
            } else log.copy(id = insertAll(listOf(log.toEntity())).single())
        }
    }

    @Transaction
    suspend fun mergeBackupLogs(logs: List<FoodLog>): Int {
        val fingerprints = getAll().map { it.toDomain().copy(id = 0L, imageUri = null) }.toMutableSet()
        val additions = logs.filter(fingerprints::add).map { it.toEntity() }
        if (additions.isNotEmpty()) insertAll(additions)
        return additions.size
    }
}
