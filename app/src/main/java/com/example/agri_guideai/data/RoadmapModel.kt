package com.example.agri_guideai.data

import java.util.Date

data class RoadmapModel(
    val docId: String,
    val title: String,
    val userId: String,
    val roadmap: Any?,
    val createdAt: Date?
)
