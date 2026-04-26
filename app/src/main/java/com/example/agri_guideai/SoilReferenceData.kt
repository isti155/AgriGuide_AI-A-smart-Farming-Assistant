package com.example.agri_guideai

import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class SoilParameterRange(
    val key: String,
    val label: String,
    val min: Double,
    val max: Double,
    val median: Double,
    val unit: String,
    val decimals: Int = 0,
    val description: String? = null
) {
    private fun Double.format(decimalsOverride: Int = decimals): String {
        return "%.${decimalsOverride}f".format(this).trimEnd('0').trimEnd('.')
    }

    private fun rangeText(): String {
        val range = "${min.format()}-${max.format()}"
        return if (unit.isBlank()) range else "$range $unit"
    }

    val placeholder: String
        get() = "e.g., ${rangeText()}"

    val idealRange: String
        get() = rangeText()

    fun exampleValue(): String = "${median.format()}${if (unit.isBlank()) "" else " $unit"}"

    fun formatWithUnit(value: Double?): String? = value?.let {
        "${it.format()}${if (unit.isBlank()) "" else " $unit"}"
    }
}

data class SoilAdvice(
    val parameter: String,
    val status: String,
    val explanation: String,
    val improvement: String
)

data class SoilReportRow(
    val parameter: String,
    val value: String,
    val idealRange: String,
    val interpretation: String
)

data class SampleSoilReport(
    val reportTitle: String,
    val labName: String,
    val date: String,
    val rows: List<SoilReportRow>,
    val cropSummary: String,
    val improvementSummary: String
)

private data class SoilGuidance(
    val low: String,
    val high: String,
    val optimal: String
)

object SoilReferenceData {

    // Derived directly from crop_prediction_dataset.csv (min/max/median rounded for readability)
    val parameterRanges: Map<String, SoilParameterRange> = listOf(
        SoilParameterRange("ph", "Soil pH", 5.5, 7.5, 6.5, unit = "", decimals = 1),
        SoilParameterRange("n", "Nitrogen (N)", 50.0, 149.0, 100.0, unit = "kg/ha"),
        SoilParameterRange("p", "Phosphorus (P)", 20.0, 99.0, 60.0, unit = "kg/ha"),
        SoilParameterRange("k", "Potassium (K)", 30.0, 99.0, 64.0, unit = "kg/ha"),
        SoilParameterRange("om", "Organic Matter", 2.0, 5.0, 3.5, unit = "%", decimals = 1),
        SoilParameterRange("moisture", "Soil Moisture", 15.0, 30.0, 22.7, unit = "%", decimals = 1),
        SoilParameterRange("rainfall", "Rainfall", 50.0, 199.0, 125.0, unit = "mm/month"),
        SoilParameterRange("temperature", "Temperature", 28.0, 35.0, 31.5, unit = "C", decimals = 1),
        SoilParameterRange("humidity", "Humidity", 60.0, 89.0, 74.0, unit = "%")
    ).associateBy { it.key }

    private val guidanceLibrary: Map<String, SoilGuidance> = mapOf(
        "ph" to SoilGuidance(
            low = "Soil is acidic. Apply agricultural lime and add compost to raise pH towards 6.0-7.0.",
            high = "Soil is alkaline. Incorporate organic matter or gypsum and avoid over-liming.",
            optimal = "pH is comfortable for most cereals and vegetables."
        ),
        "n" to SoilGuidance(
            low = "Nitrogen is below field norms. Apply 10-20 kg/ha urea or DAP before sowing and split applications.",
            high = "Nitrogen is high. Reduce urea, favor slow-release sources, and use cover crops.",
            optimal = "Nitrogen is balanced - maintain residue return and modest top-dressings."
        ),
        "p" to SoilGuidance(
            low = "Phosphorus is low. Add 8-15 kg/ha P using DAP/TSP at planting and band near seed.",
            high = "Phosphorus is high. Pause P fertilizers this season and use legumes to draw it down gradually.",
            optimal = "Phosphorus is adequate - maintain with compost and balanced NPK."
        ),
        "k" to SoilGuidance(
            low = "Potassium is low. Apply 20-40 kg/ha MOP or use ash/compost rich in K.",
            high = "Potassium is high. Avoid muriate of potash and irrigate well to prevent salt build-up.",
            optimal = "Potassium is within the local range."
        ),
        "om" to SoilGuidance(
            low = "Organic matter is low. Incorporate farmyard manure/compost and retain crop residues.",
            high = "Organic matter is high. Maintain with minimal tillage and avoid burning residues.",
            optimal = "Organic matter is healthy - keep rotating with legumes and mulching."
        ),
        "moisture" to SoilGuidance(
            low = "Soil is dry. Irrigate lightly and mulch to keep 15-30% moisture.",
            high = "Soil is waterlogged. Improve drainage and reduce irrigation frequency.",
            optimal = "Soil moisture is in the workable band."
        ),
        "rainfall" to SoilGuidance(
            low = "Rainfall is low. Schedule supplemental irrigation and prioritize drought-tolerant crops.",
            high = "Rainfall is high. Improve drainage and select varieties tolerant to excess moisture.",
            optimal = "Rainfall is adequate for most staple crops."
        ),
        "temperature" to SoilGuidance(
            low = "Temperature is cool. Choose early-maturing varieties and ensure seed priming.",
            high = "Temperature is hot. Use heat-tolerant varieties and irrigate during cooler hours.",
            optimal = "Temperature is in the comfortable band for most kharif crops."
        ),
        "humidity" to SoilGuidance(
            low = "Air is dry. Monitor irrigation and mulching to reduce evapotranspiration.",
            high = "Humidity is high. Increase field ventilation and watch for fungal disease.",
            optimal = "Humidity is stable for vegetative growth."
        )
    )

    fun placeholderFor(key: String): String = parameterRanges[key]?.placeholder ?: ""

    fun idealRangeFor(key: String): String = parameterRanges[key]?.idealRange ?: ""

    fun buildAdvice(values: Map<String, Double?>): List<SoilAdvice> {
        val advice = mutableListOf<SoilAdvice>()
        parameterRanges.values.forEach { range ->
            val rawValue = values[range.key]
            val guidance = guidanceLibrary[range.key]
            rawValue ?: return@forEach

            val status = when {
                rawValue < range.min -> "Below normal"
                rawValue > range.max -> "Above normal"
                else -> "Within range"
            }

            val rangeText = range.idealRange
            val explanation = when {
                rawValue < range.min ->
                    "${range.label} is low compared to local samples ($rangeText). Dataset median is ${range.exampleValue()}."
                rawValue > range.max ->
                    "${range.label} is high compared to local samples ($rangeText). Dataset median is ${range.exampleValue()}."
                else ->
                    "${range.label} sits within the observed range ($rangeText). Maintain around ${range.exampleValue()}."
            }

            val improvement = when {
                rawValue < range.min -> guidance?.low
                rawValue > range.max -> guidance?.high
                else -> guidance?.optimal
            } ?: "Maintain balanced field practices."

            advice += SoilAdvice(
                parameter = range.label,
                status = status,
                explanation = explanation,
                improvement = improvement
            )
        }
        return advice
    }

    fun sampleReport(): SampleSoilReport {
        val rows = listOf(
            SoilReportRow(
                parameter = "Nitrogen (N)",
                value = "55 kg/ha",
                idealRange = idealRangeFor("n"),
                interpretation = "Medium - within observed field band"
            ),
            SoilReportRow(
                parameter = "Phosphorus (P)",
                value = "12 kg/ha",
                idealRange = idealRangeFor("p"),
                interpretation = "Adequate for early rooting"
            ),
            SoilReportRow(
                parameter = "Potassium (K)",
                value = "90 kg/ha",
                idealRange = idealRangeFor("k"),
                interpretation = "Good - supports grain filling"
            ),
            SoilReportRow(
                parameter = "pH",
                value = "6.5",
                idealRange = idealRangeFor("ph"),
                interpretation = "Slightly acidic, farmer-friendly"
            )
        )

        val date = DateTimeFormatter.ofPattern("dd MMM yyyy").format(LocalDate.now())
        return SampleSoilReport(
            reportTitle = "Soil Health Report - Sample",
            labName = "District Soil Lab / Agriculture Dept.",
            date = date,
            rows = rows,
            cropSummary = "Suitable Crops: Rice, Maize, Wheat (based on your soil composition)",
            improvementSummary = "Soil improvement suggestion: Add 10-20 kg/ha nitrogen fertilizer before sowing and keep pH near 6.5."
        )
    }
}
