package com.example.crossreel

/**
 * Orientamento e risoluzione del video finale esportato.
 */
enum class OutputOrientation(
    val displayName: String,
    val ratioLabel: String,
    val width: Int,
    val height: Int
) {
    PORTRAIT("Verticale", "9:16", 1080, 1920),
    LANDSCAPE("Orizzontale", "16:9", 1920, 1080);

    val aspectRatio: Float
        get() = width.toFloat() / height.toFloat()

    val resolutionLabel: String
        get() = "${width}×${height}"

    val formatBadge: String
        get() = "$ratioLabel FHD"
}

/**
 * Modello dati immutabile per il riepilogo in tempo reale delle specifiche tecniche di output.
 */
data class OutputVideoSpecs(
    val resolutionLabel: String,
    val formatBadge: String,
    val frameRateLabel: String,
    val colorDepthLabel: String,
    val colorSpaceBadge: String = "Rec.709"
) {
    companion object {
        const val DEFAULT_OUTPUT_FPS = 30
        const val OUTPUT_COLOR_DEPTH = "8-bit SDR"
        const val OUTPUT_COLOR_SPACE = "Rec.709"

        fun from(
            orientation: OutputOrientation,
            detectedFps: Int = DEFAULT_OUTPUT_FPS
        ): OutputVideoSpecs {
            val safeFps = if (detectedFps in 24..120) detectedFps else DEFAULT_OUTPUT_FPS
            return OutputVideoSpecs(
                resolutionLabel = orientation.resolutionLabel,
                formatBadge = orientation.formatBadge,
                frameRateLabel = "$safeFps FPS",
                colorDepthLabel = OUTPUT_COLOR_DEPTH,
                colorSpaceBadge = OUTPUT_COLOR_SPACE
            )
        }
    }
}
