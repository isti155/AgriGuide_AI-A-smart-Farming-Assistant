package com.example.agri_guideai.data

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Query
import com.example.agri_guideai.data.RoadmapModel

class FirestoreRepositoryExtensions(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {

    suspend fun getRoadmapHistoryForUser(userId: String): List<RoadmapModel> {
        val results = mutableListOf<RoadmapModel>()
        try {
            val querySnapshot = db.collection("ai_roadmaps")
                .whereEqualTo("userId", userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .get()
                .await()

            for (doc in querySnapshot.documents) {
                val data = doc.data ?: continue

                val createdAtField = data["createdAt"]
                val createdAt: Timestamp? = when (createdAtField) {
                    is Timestamp -> createdAtField
                    is com.google.firebase.Timestamp -> createdAtField
                    else -> null
                }

                val input = data["input"] as? Map<*, *>
                val output = data["output"] as? Map<*, *>
                val title = (output?.get("crop") as? String)
                    ?: (input?.get("crop") as? String)
                    ?: "Roadmap"

                val roadmap = RoadmapModel(
                    docId = doc.id,
                    title = title,
                    userId = data["userId"] as? String ?: "",
                    roadmap = output ?: input,
                    createdAt = createdAt?.toDate()
                )
                results.add(roadmap)
            }
        } catch (e: Exception) {
            // handle/log
        }
        return results
    }

    suspend fun deleteRoadmap(docId: String) {
        try {
            db.collection("ai_roadmaps").document(docId).delete().await()
        } catch (e: Exception) {
            // swallow
        }
    }

    suspend fun getSoilTestHistory(limit: Long = 50): List<Map<String, Any>> {
        return try {
            val snap = db.collection("soil_tests")
                .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(limit)
                .get()
                .await()
            snap.documents.map { it.data ?: emptyMap<String, Any>() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun getDiseaseScanHistory(limit: Long = 50): List<Map<String, Any>> {
        return try {
            val snap = db.collection("disease_scans")
                .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(limit)
                .get()
                .await()
            snap.documents.map { it.data ?: emptyMap<String, Any>() }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
