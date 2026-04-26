package com.example.agri_guideai.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "soil_tests")
data class SoilTestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampIso: String,
    val ph: Double?,
    val moisture: Double?,
    val n: Double?,
    val p: Double?,
    val k: Double?,
    val organicMatter: Double?,
    val notes: String? = null
)
