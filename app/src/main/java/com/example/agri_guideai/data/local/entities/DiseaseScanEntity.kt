package com.example.agri_guideai.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "disease_scans")
data class DiseaseScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampIso: String,
    val imageBase64: String?,         // optionally store compressed base64 or path to file
    val label: String?,
    val confidence: Double?,
    val detailsJson: String?          // full returned payload if available
)
