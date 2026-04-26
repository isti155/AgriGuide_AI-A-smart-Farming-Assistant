package com.example.agri_guideai.logic

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.example.agri_guideai.IrrigationRecommendation
import com.example.agri_guideai.IrrigationRecommendationType
import com.example.agri_guideai.IrrigationUtils
import com.example.agri_guideai.SoilAdvice
import com.example.agri_guideai.network.RoadmapDay
import com.example.agri_guideai.network.RoadmapRequest
import com.example.agri_guideai.network.RoadmapResponse
import com.example.agri_guideai.network.RoadmapTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

private const val LOG_TAG = "LogicBrain"

data class LogicCropInput(
    val ph: Double,
    val moisture: Double,
    val nitrogen: Double?,
    val phosphorus: Double?,
    val potassium: Double?,
    val organicMatter: Double?,
    val rainfall: Double?,
    val temperature: Double?,
    val humidity: Double?,
    val region: String = "Bangladesh"
)

data class LogicCropResult(
    val bestCrop: String,
    val alternatives: List<Pair<String, Double>>,
    val suitabilityPercent: Int,
    val soilAdvice: List<SoilAdvice>,
    val improvements: List<String>,
    val reasoning: String,
    val engine: String = "logic"
)

data class LogicDiseaseResult(
    val label: String,
    val confidence: Double,
    val severity: String,
    val description: String,
    val treatment: List<String>,
    val prevention: List<String>,
    val candidates: List<Pair<String, Double>> = emptyList(),
    val reasoning: String
)

data class SavedAiResult(
    val type: String,
    val title: String,
    val summary: String,
    val timestampIso: String,
    val payloadJson: String? = null
)

private data class CropSample(
    val recommended: List<String>,
    val ph: Double?,
    val moisture: Double?,
    val n: Double?,
    val p: Double?,
    val k: Double?,
    val organicMatter: Double?,
    val rainfall: Double?,
    val temperature: Double?,
    val humidity: Double?
)

private data class CropProfile(
    val name: String,
    val phRange: ClosedFloatingPointRange<Double>,
    val moistureRange: ClosedFloatingPointRange<Double>,
    val rainfallRange: ClosedFloatingPointRange<Double>,
    val tempRange: ClosedFloatingPointRange<Double>,
    val humidityRange: ClosedFloatingPointRange<Double>? = null,
    val nitrogenRange: ClosedFloatingPointRange<Double>? = null,
    val phosphorusRange: ClosedFloatingPointRange<Double>? = null,
    val potassiumRange: ClosedFloatingPointRange<Double>? = null
)

private data class RoadmapRow(
    val crop: String,
    val season: String?,
    val soilTexture: String?,
    val irrigationType: String?,
    val landPrepDays: Int,
    val plantingDays: Int,
    val fert1Days: Int,
    val fert2Days: Int,
    val irrigationInterval: Int,
    val harvestDays: Int
)

object LogicBrain {

    private var cropSamples: List<CropSample>? = null
    private var roadmapRows: List<RoadmapRow>? = null

    private suspend fun loadCropSamples(context: Context): List<CropSample> {
        cropSamples?.let { return it }
        return withContext(Dispatchers.IO) {
            val path = "logic/crop_prediction_dataset.csv"
            val input = context.assets.open(path)
            val reader = BufferedReader(InputStreamReader(input))
            val header = reader.readLine()?.split(",") ?: emptyList()

            val idx = mapOf(
                "ph" to header.indexOfFirst { it.contains("Soil pH", ignoreCase = true) },
                "moisture" to header.indexOfFirst { it.contains("Soil Moisture", ignoreCase = true) },
                "n" to header.indexOfFirst { it.contains("NPK (N", ignoreCase = true) },
                "p" to header.indexOfFirst { it.contains("NPK (P", ignoreCase = true) },
                "k" to header.indexOfFirst { it.contains("NPK (K", ignoreCase = true) },
                "om" to header.indexOfFirst { it.contains("Organic Matter", ignoreCase = true) },
                "rain" to header.indexOfFirst { it.contains("Rainfall", ignoreCase = true) },
                "temp" to header.indexOfFirst { it.contains("Temperature", ignoreCase = true) },
                "humidity" to header.indexOfFirst { it.contains("Humidity", ignoreCase = true) },
                "rec1" to header.indexOfFirst { it.contains("Recommended Crop 1", ignoreCase = true) },
                "rec2" to header.indexOfFirst { it.contains("Recommended Crop 2", ignoreCase = true) },
                "rec3" to header.indexOfFirst { it.contains("Recommended Crop 3", ignoreCase = true) }
            )

            val samples = mutableListOf<CropSample>()
            reader.lineSequence().forEach { line ->
                val cols = line.split(",")
                if (cols.size < header.size) return@forEach
                fun pick(key: String): Double? {
                    val i = idx[key] ?: -1
                    if (i < 0 || i >= cols.size) return null
                    return cols[i].toDoubleOrNull()
                }
                val recs = listOfNotNull(
                    idx["rec1"]?.let { if (it >= 0 && it < cols.size) cols[it] else null },
                    idx["rec2"]?.let { if (it >= 0 && it < cols.size) cols[it] else null },
                    idx["rec3"]?.let { if (it >= 0 && it < cols.size) cols[it] else null }
                ).filter { it.isNotBlank() }

                samples.add(
                    CropSample(
                        recommended = recs,
                        ph = pick("ph"),
                        moisture = pick("moisture"),
                        n = pick("n"),
                        p = pick("p"),
                        k = pick("k"),
                        organicMatter = pick("om"),
                        rainfall = pick("rain"),
                        temperature = pick("temp"),
                        humidity = pick("humidity")
                    )
                )
            }
            reader.close()
            cropSamples = samples
            samples
        }
    }

    private suspend fun loadRoadmapRows(context: Context): List<RoadmapRow> {
        roadmapRows?.let { return it }
        return withContext(Dispatchers.IO) {
            val path = "logic/ai_roadmap.csv"
            val input = context.assets.open(path)
            val reader = BufferedReader(InputStreamReader(input))
            val header = reader.readLine()?.split(",") ?: emptyList()

            fun indexOf(label: String): Int = header.indexOfFirst { it.contains(label, ignoreCase = true) }
            val idx = mapOf(
                "crop" to indexOf("Crop"),
                "season" to indexOf("Season"),
                "soil" to indexOf("Soil Texture"),
                "irrigation" to indexOf("Irrigation Type"),
                "land" to indexOf("Land Prep Days"),
                "plant" to indexOf("Planting Days"),
                "f1" to indexOf("Fertilizer 1 Days"),
                "f2" to indexOf("Fertilizer 2 Days"),
                "interval" to indexOf("Irrigation Interval"),
                "harvest" to indexOf("Harvest Days")
            )

            val rows = mutableListOf<RoadmapRow>()
            reader.lineSequence().forEach { line ->
                val cols = line.split(",")
                if (cols.size < header.size) return@forEach
                fun string(key: String): String? {
                    val i = idx[key] ?: -1
                    if (i < 0 || i >= cols.size) return null
                    return cols[i].ifBlank { null }
                }

                fun intVal(key: String, default: Int): Int {
                    val i = idx[key] ?: -1
                    if (i < 0 || i >= cols.size) return default
                    return cols[i].toDoubleOrNull()?.toInt() ?: default
                }

                val crop = string("crop") ?: return@forEach
                rows.add(
                    RoadmapRow(
                        crop = crop,
                        season = string("season"),
                        soilTexture = string("soil"),
                        irrigationType = string("irrigation"),
                        landPrepDays = intVal("land", 5),
                        plantingDays = intVal("plant", 12),
                        fert1Days = intVal("f1", 30),
                        fert2Days = intVal("f2", 60),
                        irrigationInterval = intVal("interval", 7),
                        harvestDays = intVal("harvest", 120)
                    )
                )
            }
            reader.close()
            roadmapRows = rows
            rows
        }
    }

    private fun rangeScore(value: Double?, range: ClosedFloatingPointRange<Double>, weight: Double): Double {
        if (value == null) return 0.0
        val span = (range.endInclusive - range.start).coerceAtLeast(1.0)
        val center = range.start + span / 2
        val normalized = 1.0 - (abs(value - center) / (span / 2 + 0.01)).coerceAtMost(1.0)
        val penalty = when {
            value < range.start -> (range.start - value) / span
            value > range.endInclusive -> (value - range.endInclusive) / span
            else -> 0.0
        }.coerceAtMost(1.0)
        return weight * ((normalized * 0.7) + ((1.0 - penalty) * 0.3))
    }

    private fun heuristicCropScores(input: LogicCropInput): Map<String, Double> {
        val profiles = listOf(
            CropProfile(
                name = "Rice",
                phRange = 5.5..7.0,
                moistureRange = 45.0..80.0,
                rainfallRange = 120.0..260.0,
                tempRange = 20.0..35.0,
                humidityRange = 60.0..100.0,
                nitrogenRange = 80.0..140.0,
                potassiumRange = 80.0..140.0
            ),
            CropProfile(
                name = "Wheat",
                phRange = 6.0..7.8,
                moistureRange = 20.0..60.0,
                rainfallRange = 20.0..90.0,
                tempRange = 10.0..26.0,
                humidityRange = 30.0..70.0,
                nitrogenRange = 60.0..110.0,
                potassiumRange = 60.0..120.0
            ),
            CropProfile(
                name = "Maize",
                phRange = 5.8..7.2,
                moistureRange = 30.0..65.0,
                rainfallRange = 60.0..150.0,
                tempRange = 18.0..32.0,
                humidityRange = 40.0..80.0,
                nitrogenRange = 70.0..130.0,
                potassiumRange = 70.0..140.0
            ),
            CropProfile(
                name = "Mustard",
                phRange = 5.8..7.5,
                moistureRange = 15.0..55.0,
                rainfallRange = 20.0..90.0,
                tempRange = 12.0..28.0,
                humidityRange = 30.0..70.0,
                potassiumRange = 70.0..140.0
            ),
            CropProfile(
                name = "Potato",
                phRange = 5.0..6.8,
                moistureRange = 40.0..75.0,
                rainfallRange = 40.0..120.0,
                tempRange = 12.0..22.0,
                humidityRange = 40.0..85.0
            ),
            CropProfile(
                name = "Jute",
                phRange = 6.0..7.0,
                moistureRange = 30.0..65.0,
                rainfallRange = 150.0..300.0,
                tempRange = 24.0..34.0,
                humidityRange = 60.0..100.0
            ),
            CropProfile(
                name = "Lentil",
                phRange = 6.0..7.5,
                moistureRange = 15.0..45.0,
                rainfallRange = 15.0..70.0,
                tempRange = 12.0..28.0,
                nitrogenRange = 40.0..90.0,
                phosphorusRange = 25.0..60.0
            ),
            CropProfile(
                name = "Sugarcane",
                phRange = 6.0..7.5,
                moistureRange = 45.0..75.0,
                rainfallRange = 120.0..250.0,
                tempRange = 20.0..32.0,
                humidityRange = 60.0..95.0,
                nitrogenRange = 90.0..150.0
            )
        )

        val scores = mutableMapOf<String, Double>()
        fun MutableMap<String, Double>.bump(name: String, delta: Double) {
            this[name] = (this[name] ?: 0.12) + delta
        }

        profiles.forEach { profile ->
            var score = 0.15
            score += rangeScore(input.ph, profile.phRange, 1.0)
            score += rangeScore(input.moisture, profile.moistureRange, 0.9)
            score += rangeScore(input.rainfall, profile.rainfallRange, 0.75)
            score += rangeScore(input.temperature, profile.tempRange, 0.75)
            score += profile.humidityRange?.let { rangeScore(input.humidity, it, 0.4) } ?: 0.0
            score += profile.nitrogenRange?.let { rangeScore(input.nitrogen, it, 0.35) } ?: 0.0
            score += profile.phosphorusRange?.let { rangeScore(input.phosphorus, it, 0.25) } ?: 0.0
            score += profile.potassiumRange?.let { rangeScore(input.potassium, it, 0.3) } ?: 0.0
            scores[profile.name] = score.coerceAtLeast(0.05)
        }

        val rainfall = input.rainfall
        if (rainfall != null && rainfall > 160) {
            scores.bump("Rice", 0.28)
            scores.bump("Jute", 0.18)
            scores.bump("Sugarcane", 0.14)
        } else if (rainfall != null && rainfall < 60) {
            scores.bump("Mustard", 0.12)
            scores.bump("Lentil", 0.12)
            scores.bump("Wheat", 0.1)
        }

        val temp = input.temperature
        if (temp != null && temp < 18) {
            scores.bump("Potato", 0.16)
            scores.bump("Wheat", 0.14)
            scores.bump("Mustard", 0.12)
        } else if (temp != null && temp > 30) {
            scores.bump("Rice", 0.12)
            scores.bump("Maize", 0.12)
            scores.bump("Sugarcane", 0.12)
        }

        if (input.moisture > 65) {
            scores.bump("Rice", 0.1)
            scores.bump("Sugarcane", 0.08)
        } else if (input.moisture < 30) {
            scores.bump("Mustard", 0.08)
            scores.bump("Lentil", 0.06)
        }

        return scores
    }

    suspend fun computeCropFallback(context: Context, input: LogicCropInput, advice: List<SoilAdvice>): LogicCropResult =
        withContext(Dispatchers.Default) {
            val samples = runCatching { loadCropSamples(context) }.getOrElse { emptyList() }
            val weightedScores = mutableMapOf<String, Double>()

            fun distance(sample: CropSample): Double {
                var score = 0.0
                var weight = 0.0
                fun acc(value: Double?, target: Double?, w: Double) {
                    if (value == null || target == null) return
                    score += abs(value - target) * w
                    weight += w
                }
                acc(sample.ph, input.ph, 1.2)
                acc(sample.moisture, input.moisture, 1.0)
                acc(sample.n, input.nitrogen, 0.9)
                acc(sample.p, input.phosphorus, 0.9)
                acc(sample.k, input.potassium, 0.9)
                acc(sample.organicMatter, input.organicMatter, 0.6)
                acc(sample.rainfall, input.rainfall, 0.6)
                acc(sample.temperature, input.temperature, 0.6)
                acc(sample.humidity, input.humidity, 0.5)
                if (weight == 0.0) return 999.0
                return score / weight
            }

            samples.forEach { sample ->
                val dist = distance(sample)
                if (dist >= 900) return@forEach
                val base = 1.0 / (1.0 + dist)
                sample.recommended.forEachIndexed { idx, crop ->
                    val weight = when (idx) {
                        0 -> 1.0
                        1 -> 0.65
                        else -> 0.45
                    }
                    weightedScores[crop] = (weightedScores[crop] ?: 0.0) + base * weight
                }
            }

            val heuristicScores = heuristicCropScores(input)
            val combinedScores = mutableMapOf<String, Double>()
            heuristicScores.forEach { (crop, score) ->
                combinedScores[crop] = score
            }
            weightedScores.forEach { (crop, score) ->
                combinedScores[crop] = (combinedScores[crop] ?: 0.18) + score * 0.7
            }
            if (combinedScores.isEmpty()) {
                combinedScores["Rice"] = 0.6
                combinedScores["Wheat"] = 0.55
                combinedScores["Maize"] = 0.5
            }

            val ranked = combinedScores.entries.sortedByDescending { it.value }
            val bestEntry = ranked.firstOrNull()
            val bestCrop = bestEntry?.key ?: "Rice"
            val bestScore = bestEntry?.value ?: 0.6
            val topScore = ranked.maxOfOrNull { it.value }?.takeIf { it > 0 } ?: bestScore
            val normalizedRanks = ranked.take(4).map { entry ->
                entry.key to (entry.value / topScore).coerceAtMost(1.0)
            }
            val secondScore = ranked.getOrNull(1)?.value ?: (bestScore * 0.7)
            val separation = (bestScore - secondScore).coerceAtLeast(0.05)
            val bestNormalized = (bestScore / (bestScore + 0.8)).coerceIn(0.0, 1.0)
            val suitability = (55 + (bestNormalized * 35) + (separation * 25)).toInt().coerceIn(52, 96)

            val improvements = buildSoilCorrections(input)
            val reasoning = buildString {
                append("Offline match uses soil pH, moisture, and local climate to rank crops: ")
                append(normalizedRanks.joinToString { it.first })
                if (input.rainfall != null && input.rainfall > 150) append(". High rainfall favors paddy and jute.")
                if (input.temperature != null && input.temperature < 20) append(". Cooler temps lean toward wheat, mustard, and potato.")
                if (input.temperature != null && input.temperature > 30 && input.moisture > 40) append(". Warm humid weather suits rice and sugarcane.")
            }

            LogicCropResult(
                bestCrop = bestCrop,
                alternatives = normalizedRanks.drop(1).take(3).map { it.first to it.second },
                suitabilityPercent = suitability,
                soilAdvice = advice,
                improvements = improvements,
                reasoning = reasoning
            )
        }

    private fun buildSoilCorrections(input: LogicCropInput): List<String> {
        val fixes = mutableListOf<String>()
        if (input.ph < 5.5) fixes.add("Raise pH toward 6.2-6.8 with lime; retest in 2 weeks.")
        if (input.ph > 7.8) fixes.add("High pH detected; apply gypsum/elemental sulfur for targeted plots.")
        if ((input.nitrogen ?: 0.0) < 50) fixes.add("Add split urea/DAP to lift Nitrogen for cereals/vegetables.")
        if ((input.phosphorus ?: 0.0) < 30) fixes.add("Apply SSP/DAP banded near root zone to boost Phosphorus.")
        if ((input.potassium ?: 0.0) < 50) fixes.add("Muriate of potash or composted manure to raise Potassium.")
        if ((input.organicMatter ?: 0.0) < 2.0) fixes.add("Incorporate 4-6 t/ha compost or FYM before planting.")
        if (input.moisture < 25) fixes.add("Soil moisture low; mulch and irrigate before sowing.")
        if (input.moisture > 70) fixes.add("Soil moisture high; improve drainage to prevent root rot.")
        return fixes
    }

    suspend fun computeDiseaseFallback(imagePath: String): LogicDiseaseResult =
        withContext(Dispatchers.Default) {
            val bmp = BitmapFactory.decodeFile(imagePath)
                ?: return@withContext LogicDiseaseResult(
                    label = "Unknown",
                    confidence = 0.42,
                    severity = "mild",
                    description = "Image unreadable - showing generic guidance.",
                    treatment = listOf("Ensure clear leaf photo under daylight", "Remove severely infected leaves"),
                    prevention = listOf("Avoid overhead irrigation", "Use certified seed", "Rotate crops"),
                    candidates = listOf("Unknown" to 0.42, "Leaf Spot" to 0.25, "Healthy" to 0.2),
                    reasoning = "Image could not be decoded; returning safe agronomy guidance."
                )
            val width = bmp.width
            val height = bmp.height
            val step = max(1, ((width * height) / 40000))

            var greenCount = 0
            var yellowCount = 0
            var brownCount = 0
            var darkEdge = 0
            var total = 0

            for (y in 0 until height step step) {
                for (x in 0 until width step step) {
                    val pixel = bmp.getPixel(x, y)
                    val r = (pixel shr 16 and 0xFF)
                    val g = (pixel shr 8 and 0xFF)
                    val b = (pixel and 0xFF)
                    val sum = (r + g + b).coerceAtLeast(1)
                    val greenRatio = g.toDouble() / sum
                    val redRatio = r.toDouble() / sum

                    if (greenRatio > 0.38) greenCount++
                    if (redRatio > 0.38 && g in 80..200) yellowCount++
                    if (redRatio > 0.45 && g < 120) brownCount++
                    if ((r + g + b) < 90) darkEdge++
                    total++
                }
            }

            val brown = brownCount.toDouble() / total
            val yellow = yellowCount.toDouble() / total
            val green = greenCount.toDouble() / total
            val dark = darkEdge.toDouble() / total
            val lesionLoad = (brown + yellow + dark).coerceIn(0.0, 1.0)

            // Score multiple candidates to keep fallback outputs dynamic and image-dependent.
            fun clamp01(v: Double) = v.coerceIn(0.0, 1.0)
            val candidateScores = mutableMapOf<String, Double>()
            candidateScores["Early Blight"] = clamp01(brown * 0.6 + yellow * 0.25 + dark * 0.15)
            candidateScores["Late Blight"] = clamp01(dark * 0.55 + brown * 0.25 + (1 - green).coerceAtLeast(0.0) * 0.15)
            candidateScores["Leaf Spot"] = clamp01(brown * 0.5 + yellow * 0.15 + green * 0.1)
            candidateScores["Mosaic Virus"] = clamp01(yellow * 0.65 + (1 - dark).coerceAtLeast(0.0) * 0.2 + (1 - brown).coerceAtLeast(0.0) * 0.1)
            candidateScores["Powdery Mildew"] = clamp01((1 - green).coerceAtLeast(0.0) * 0.55 + (1 - dark).coerceAtLeast(0.0) * 0.25 + (1 - brown).coerceAtLeast(0.0) * 0.1)
            candidateScores["Nutrient or Minor Stress"] = clamp01(green * 0.4 + (1 - lesionLoad).coerceAtLeast(0.0) * 0.6)

            val ranked = candidateScores.entries.sortedByDescending { it.value }
            val top = ranked.firstOrNull()
            val label = top?.key ?: "Unknown"
            val rawScore = top?.value ?: 0.35
            val separation = (rawScore - (ranked.getOrNull(1)?.value ?: (rawScore * 0.7))).coerceAtLeast(0.05)
            val conf = (0.48 + rawScore * 0.55 + separation * 0.25 + lesionLoad * 0.1).coerceIn(0.52, 0.93)

            val severity = when {
                lesionLoad > 0.4 -> "severe"
                lesionLoad > 0.25 -> "moderate"
                else -> "mild"
            }

            val description = when (label) {
                "Early Blight" -> "Brown concentric spots with yellow halos suggest blight."
                "Late Blight" -> "Dark necrotic patches with low chlorophyll indicate late blight."
                "Leaf Spot" -> "Scattered brown lesions on green tissue fit leaf spot patterns."
                "Mosaic Virus" -> "Mottled green/yellow mosaic pattern detected."
                "Powdery Mildew" -> "Low chlorophyll with pale overlay suggests mildew."
                "Nutrient or Minor Stress" -> "Mild discoloration; likely nutrient imbalance or early infection."
                else -> "General stress observed; continue monitoring leaf condition."
            }

            val treatments = when (label) {
                "Early Blight", "Late Blight" -> listOf(
                    "Remove infected leaves; destroy away from field",
                    "Spray copper oxychloride or mancozeb as per label",
                    "Maintain 7-10 day interval; avoid overhead irrigation"
                )
                "Leaf Spot" -> listOf("Prune affected leaves", "Apply bio-fungicide (Trichoderma)", "Improve airflow between plants")
                "Powdery Mildew" -> listOf("Use sulfur-based fungicide in cool hours", "Avoid overcrowding and wet foliage")
                "Mosaic Virus" -> listOf("Rogue infected plants", "Control aphids/whiteflies", "Use virus-free seed")
                else -> listOf("Supply balanced NPK and micronutrients", "Monitor for progression over 48 hours")
            }

            val prevention = listOf(
                "Rotate with non-host crops",
                "Sanitize tools and avoid working when leaves are wet",
                "Monitor humidity and irrigate at soil level"
            )

            val candidateList = ranked.take(4).map { it.key to it.value }
            val reasoning = buildString {
                append("Color ratios -> green=${"%.2f".format(green)}, brown=${"%.2f".format(brown)}, yellow=${"%.2f".format(yellow)}, dark=${"%.2f".format(dark)}")
                append(" | ranked: ")
                append(candidateList.joinToString { "${it.first}=${"%.2f".format(it.second)}" })
            }

            LogicDiseaseResult(
                label = label,
                confidence = conf,
                severity = severity,
                description = description,
                treatment = treatments,
                prevention = prevention,
                candidates = candidateList,
                reasoning = reasoning
            )
        }

    suspend fun generateRoadmapFallback(
        context: Context,
        request: RoadmapRequest,
        weatherDaily: Map<String, Any>? = null
    ): RoadmapResponse = withContext(Dispatchers.Default) {
        val rows = runCatching { loadRoadmapRows(context) }.getOrElse { emptyList() }
        val startDate = runCatching { LocalDate.parse(request.startDate) }.getOrDefault(LocalDate.now().plusDays(1))

        val best = rows.filter { it.crop.equals(request.crop, ignoreCase = true) }
            .ifEmpty { rows.filter { it.season?.equals(request.season, ignoreCase = true) == true } }
        val chosen = best.minByOrNull { abs(it.harvestDays - 120) } ?: RoadmapRow(
            crop = request.crop,
            season = request.season,
            soilTexture = request.soilTexture,
            irrigationType = request.irrigationType,
            landPrepDays = 7,
            plantingDays = 14,
            fert1Days = 30,
            fert2Days = 60,
            irrigationInterval = 7,
            harvestDays = 120
        )

        fun toTask(title: String, icon: String, start: LocalDate, duration: Int, details: String, weatherSensitive: Boolean = false): RoadmapTask {
            val end = start.plusDays(max(1, duration).toLong())
            return RoadmapTask(
                name = title,
                details = details,
                durationMinutes = 90,
                priority = "medium",
                materials = emptyList(),
                weatherSensitive = weatherSensitive,
                timeWindow = "06:00-10:00",
                aiNotes = "logic_engine",
                start = start.toString(),
                end = end.toString(),
                icon = icon
            )
        }

        val tasks = mutableListOf<RoadmapTask>()
        val landPrepStart = startDate
        val plantingStart = landPrepStart.plusDays(chosen.landPrepDays.toLong())
        val fert1Date = plantingStart.plusDays(chosen.fert1Days.toLong())
        val fert2Date = plantingStart.plusDays(chosen.fert2Days.toLong())
        val harvestDate = plantingStart.plusDays(chosen.harvestDays.toLong())

        tasks += toTask("Land Preparation", "prep", landPrepStart, chosen.landPrepDays, "Plough, level, add compost/FYM; ensure workable moisture.", weatherSensitive = true)
        tasks += toTask("Sowing/Planting", "plant", plantingStart, chosen.plantingDays, "Seed treatment + line sowing; maintain optimum spacing.", weatherSensitive = true)
        tasks += toTask("Fertilizer Split 1", "fert", fert1Date, 2, "Apply basal NPK + zinc/boron as per soil test.", weatherSensitive = true)
        tasks += toTask("Weeding & Mulch", "weed", plantingStart.plusDays(18), 2, "Light irrigation after weeding; mulch to conserve moisture.")
        tasks += toTask("Topdress & Protection", "fert", fert2Date, 2, "Top-dress urea/K; scout pests, apply IPM-safe spray.")
        tasks += toTask("Irrigation Cycle", "irrigation", plantingStart.plusDays(chosen.irrigationInterval.toLong()), 1, "Irrigate if soil moisture below threshold; pause if rain forecast.", weatherSensitive = true)
        tasks += toTask("Harvest Window", "harvest", harvestDate, 7, "Harvest at physiological maturity; dry/pack in shade.", weatherSensitive = true)

        // Build roadmap days for calendar: first 30 days + milestones
        val roadmapDays = mutableListOf<RoadmapDay>()
        val generationDate = LocalDate.now()
        val focusDates = listOf(
            landPrepStart,
            plantingStart,
            fert1Date,
            fert2Date,
            plantingStart.plusDays((chosen.irrigationInterval).toLong()),
            harvestDate
        ).sorted()
        focusDates.forEach { date ->
            val dayIndex = ChronoUnit.DAYS.between(generationDate, date).toInt()
            val dateTasks = tasks.filter { it.start == date.toString() }
            if (dateTasks.isNotEmpty()) {
                roadmapDays.add(
                    RoadmapDay(
                        dayIndex = dayIndex,
                        date = date.toString(),
                        tasks = dateTasks
                    )
                )
            }
        }

        RoadmapResponse(
            status = "success",
            generationDate = generationDate.toString(),
            startDate = startDate.toString(),
            crop = request.crop,
            gpsCoordinates = request.gpsCoordinates,
            predictedOffsets = mapOf(
                "Land Prep Days" to chosen.landPrepDays.toDouble(),
                "Planting Days" to chosen.plantingDays.toDouble(),
                "Fertilizer 1 Days" to chosen.fert1Days.toDouble(),
                "Fertilizer 2 Days" to chosen.fert2Days.toDouble(),
                "Harvest Days" to chosen.harvestDays.toDouble()
            ),
            weatherSnapshot = weatherDaily,
            forecastDaily = weatherDaily,
            roadmap = tasks,
            roadmapDays = roadmapDays
        )
    }

    fun buildIrrigationFallback(
        crop: String,
        soilMoisture: Double,
        humidity: Double?,
        rainTomorrow: Double,
        rainNext3d: Double,
        fieldAreaHa: Double,
        overrideThreshold: Double?
    ): Pair<IrrigationRecommendation, List<String>> {
        val threshold = overrideThreshold ?: IrrigationUtils.thresholdForCrop(crop)
        val base = IrrigationUtils.buildRecommendation(
            crop = crop,
            soilMoisture = soilMoisture,
            fieldAreaHa = fieldAreaHa,
            rainTomorrow = rainTomorrow,
            rainNext3d = rainNext3d,
            thresholdOverride = threshold
        )
        val warnings = mutableListOf<String>()
        if (humidity != null && humidity > 85 && base.type == IrrigationRecommendationType.IRRIGATE_NOW) {
            warnings.add("High humidity (>85%) - irrigate early morning to reduce disease pressure.")
        }
        if (rainNext3d > 15 && base.type != IrrigationRecommendationType.IRRIGATE_NOW) {
            warnings.add("Rain predicted in next 3 days (${rainNext3d}mm) - monitor field before watering.")
        }
        return base to warnings
    }
}
