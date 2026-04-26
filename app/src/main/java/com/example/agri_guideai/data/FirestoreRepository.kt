package com.example.agri_guideai.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

class FirestoreRepository {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()

    /**
     * Save a generated roadmap (input + output)
     */
    suspend fun saveRoadmap(
        inputPayload: Map<String, Any?>,
        output: Map<String, Any?>
    ): String? {

        val uid = auth.currentUser?.uid ?: return null

        val safeInput = sanitizePayload(inputPayload)
        val safeOutput = sanitizePayload(output)

        val doc = hashMapOf(
            "userId" to uid,
            "input" to safeInput,
            "output" to safeOutput,
            "createdAt" to FieldValue.serverTimestamp()
        )

        val ref = db.collection("ai_roadmaps")
            .add(doc)
            .await()

        return ref.id
    }

    /**
     * fire NEW FIX: Required by SyncWorker
     * SyncWorker passes raw JSON strings stored locally.
     * We must parse them to Maps before saving.
     */
    suspend fun saveRoadmapFromLocal(inputJson: String, outputJson: String): String? {
        return try {
            val inputMap = jsonToMap(inputJson)
            val outputMap = jsonToMap(outputJson)
            saveRoadmap(inputMap, outputMap)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Update output section when regenerating roadmap
     */
    suspend fun updateOutput(docId: String, newOutput: Map<String, Any?>) {

        val safeOutput = sanitizePayload(newOutput)

        val updateMap = mapOf(
            "output" to safeOutput,
            "last_regenerated_at" to FieldValue.serverTimestamp()
        )

        db.collection("ai_roadmaps")
            .document(docId)
            .update(updateMap)
            .await()
    }

    suspend fun getRoadmap(docId: String): Map<String, Any>? {
        val doc = db.collection("ai_roadmaps")
            .document(docId)
            .get()
            .await()

        return doc.data
    }

    suspend fun getUserRoadmaps(): List<Pair<String, Map<String, Any>>> {
        val uid = auth.currentUser?.uid ?: return emptyList()

        val snapshot = db.collection("ai_roadmaps")
            .whereEqualTo("userId", uid)
            .orderBy("createdAt")
            .get()
            .await()

        return snapshot.documents.mapNotNull { doc ->
            doc.data?.let { data ->
                doc.id to data
            }
        }
    }

    suspend fun deleteRoadmap(docId: String) {
        db.collection("ai_roadmaps")
            .document(docId)
            .delete()
            .await()
    }

    /**
     * Save soil test + AI output
     */
    suspend fun saveSoilTest(
        soilData: Map<String, Any?>,
        aiOutput: Map<String, Any?>? = null
    ): String? {
        val uid = auth.currentUser?.uid ?: return null
        val doc = mapOf(
            "userId" to uid,
            "soil_data" to sanitizePayload(soilData),
            "ai_output" to aiOutput?.let { sanitizePayload(it) },
            "createdAt" to FieldValue.serverTimestamp()
        )
        val ref = db.collection("soil_tests")
            .add(doc)
            .await()
        return ref.id
    }

    /**
     * Save disease scan
     */
    suspend fun saveDiseaseScan(
        diagnosis: String?,
        confidence: Double?,
        imageBase64: String? = null,
        raw: Map<String, Any?>? = null
    ): String? {
        val uid = auth.currentUser?.uid ?: return null
        val doc = mapOf(
            "userId" to uid,
            "diagnosis" to (diagnosis ?: "Unknown"),
            "confidence" to confidence,
            "image_base64" to imageBase64,
            "raw" to raw?.let { sanitizePayload(it) },
            "createdAt" to FieldValue.serverTimestamp()
        )
        val ref = db.collection("disease_scans")
            .add(doc)
            .await()
        return ref.id
    }

    // -----------------------------------------------------------------------
    // Safe conversion helpers
    // -----------------------------------------------------------------------

    private fun jsonToMap(jsonString: String): Map<String, Any?> {
        return try {
            val json = JSONObject(jsonString)
            json.toMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // Convert JSONObject to Kotlin Map recursively
    private fun JSONObject.toMap(): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>()
        val keys = keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = this.get(key)
            map[key] = when (value) {
                is JSONObject -> value.toMap()
                else -> value
            }
        }
        return map
    }

    private fun sanitizePayload(map: Map<String, Any?>): Map<String, Any> {
        return map.mapValues { (_, value) ->
            sanitizeValue(value)
        }
    }

    private fun sanitizeValue(value: Any?): Any {
        return when (value) {
            null -> ""
            is Map<*, *> -> {
                value.entries.associate { entry ->
                    entry.key.toString() to sanitizeValue(entry.value)
                }
            }
            is List<*> -> value.map { sanitizeValue(it) }
            is Number, is Boolean, is String -> value
            else -> value.toString()
        }
    }
}
