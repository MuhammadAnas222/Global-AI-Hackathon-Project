package org.leafscan.app.ml

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Mirrors ml/model_meta.json (copied into assets at build time). */
@Serializable
data class ModelMeta(
    val arch: String,
    @SerialName("num_classes") val numClasses: Int,
    val classes: List<DiseaseClass>,
    val preprocess: Preprocess,
    val calibration: Calibration,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): ModelMeta = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class DiseaseClass(val id: Int, val code: String, val name: String) {
    val isHealthy get() = code == "HEALTHY"
}

@Serializable
data class Preprocess(
    @SerialName("input_size") val inputSize: List<Int>, // [height, width]
)

@Serializable
data class Calibration(
    val temperature: Float = 1f,
    @SerialName("abstain_threshold") val abstainThreshold: Float? = null,
)
