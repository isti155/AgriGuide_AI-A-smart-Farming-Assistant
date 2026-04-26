package com.example.agri_guideai.data.local.dao

import androidx.room.*
import com.example.agri_guideai.data.local.entities.SoilTestEntity

@Dao
interface SoilTestDao {
    @Query("SELECT * FROM soil_tests ORDER BY timestampIso DESC")
    suspend fun getAll(): List<SoilTestEntity>

    @Query("SELECT * FROM soil_tests ORDER BY timestampIso DESC LIMIT 1")
    suspend fun getLatest(): SoilTestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SoilTestEntity): Long

    @Delete
    suspend fun delete(entity: SoilTestEntity)

    // Clear whole table
    @Query("DELETE FROM soil_tests")
    suspend fun clearAll()
}
