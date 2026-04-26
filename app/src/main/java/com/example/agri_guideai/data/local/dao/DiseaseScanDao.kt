package com.example.agri_guideai.data.local.dao

import androidx.room.*
import com.example.agri_guideai.data.local.entities.DiseaseScanEntity

@Dao
interface DiseaseScanDao {
    @Query("SELECT * FROM disease_scans ORDER BY timestampIso DESC")
    suspend fun getAll(): List<DiseaseScanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DiseaseScanEntity): Long

    @Delete
    suspend fun delete(entity: DiseaseScanEntity)

    // Clear whole table
    @Query("DELETE FROM disease_scans")
    suspend fun clearAll()
}
