package com.example.agri_guideai.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "roadmaps")
data class RoadmapEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val docId: String?,               // server Firestore id (nullable)
    val crop: String,
    val startDate: String,
    val createdAtIso: String,
    val rawPayloadJson: String,       // store request payload
    val outputJson: String,           // store roadmap JSON response
    val synced: Boolean = false       // false -> needs upload / update
)
