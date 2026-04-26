package com.example.agri_guideai.data.local

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import android.content.Context
import com.example.agri_guideai.data.local.dao.RoadmapDao
import com.example.agri_guideai.data.local.dao.SoilTestDao
import com.example.agri_guideai.data.local.dao.DiseaseScanDao
import com.example.agri_guideai.data.local.entities.RoadmapEntity
import com.example.agri_guideai.data.local.entities.SoilTestEntity
import com.example.agri_guideai.data.local.entities.DiseaseScanEntity

@Database(entities = [RoadmapEntity::class, SoilTestEntity::class, DiseaseScanEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun roadmapDao(): RoadmapDao
    abstract fun soilTestDao(): SoilTestDao
    abstract fun diseaseScanDao(): DiseaseScanDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context.applicationContext).also { INSTANCE = it }
            }

        private fun build(appContext: Context) =
            Room.databaseBuilder(appContext, AppDatabase::class.java, "agri_db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
