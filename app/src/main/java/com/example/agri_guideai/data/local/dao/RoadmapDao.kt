package com.example.agri_guideai.data.local.dao

import androidx.room.*
import com.example.agri_guideai.data.local.entities.RoadmapEntity

@Dao
interface RoadmapDao {

    @Query("SELECT * FROM roadmaps ORDER BY createdAtIso DESC")
    suspend fun getAll(): List<RoadmapEntity>

    @Query("SELECT * FROM roadmaps WHERE synced = 0 ORDER BY createdAtIso ASC")
    suspend fun getUnsynced(): List<RoadmapEntity>

    @Query("SELECT * FROM roadmaps WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RoadmapEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: RoadmapEntity): Long

    @Update
    suspend fun update(entity: RoadmapEntity)

    @Delete
    suspend fun delete(entity: RoadmapEntity)

    // Clear whole table
    @Query("DELETE FROM roadmaps")
    suspend fun clearAll()
}
