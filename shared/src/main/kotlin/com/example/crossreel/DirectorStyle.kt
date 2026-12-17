package com.example.crossreel

/**
 * Stile di regia automatica selezionabile dall'utente.
 */
enum class DirectorStyle(
    val chipLabel: String,
    val badgeLabel: String,
    val description: String
) {
    BALANCED(
        chipLabel = "Bilanciato",
        badgeLabel = "BILANCIATO • NARRATIVO",
        description = "Alterna azione rapida e intermezzi più distesi con zoom dinamico (split auto clip > 12s)."
    ),
    ADRENALINE(
        chipLabel = "Adrenalina",
        badgeLabel = "100% ADRENALINA",
        description = "Privilegia movimenti esplosivi, tagli serrati sul beat e massima intensità continua."
    ),
    REFERENCE(
        chipLabel = "Reference",
        badgeLabel = "REFERENCE • DOE CALIBRATO",
        description = "Pacing, stacchi sul beat e dinamica Speed-Ramp calibrati su profili video di reference."
    )
}

/**
 * Profilo immutabile di regia calibrato tramite il layer DOE Python (`execution/analyze_reference_reel.py`).
 * Tutti i nomi dei campi corrispondono 1:1 alla sezione `calibrated_director_profile` del JSON esportato.
 * Placeholder calibrati di default aggiornabili deterministicamente dopo analisi di nuovi video reference.
 */
data class ReferenceDirectorProfile(
    val profileId: String = "crossfit-ref-26reels-v26-slowmo",
    val schemaVersion: String = "1.0",
    val introPattern: List<Int> = listOf(2, 4, 2, 4),
    val buildupPattern: List<Int> = listOf(2, 2, 2, 2, 4, 4),
    val dropPatternShort: List<Int> = listOf(2, 4, 2, 2, 2, 2, 4),
    val dropPatternLong: List<Int> = listOf(2, 4, 2, 2, 2, 2, 2, 4),
    val breakdownPattern: List<Int> = listOf(2, 2, 2, 2),
    val climaxPattern: List<Int> = listOf(4, 4, 2, 2, 4, 4),
    val climaxFinalBurstPattern: List<Int> = listOf(1, 1, 2, 1, 1, 1),
    val minCutTimelineMs: Long = 715L,
    val minCalmCutTimelineMs: Long = 1516L,
    val maxCalmCutTimelineMs: Long = 2443L,
    val breakdownEnergyMax: Float = 0.406f,
    val dropEnergyMin: Float = 0.64f,
    val climaxStartProgress: Float = 0.76f,
    val enableIntroWindowOnLongReels: Boolean = false,
    val calmCadenceShortMs: Long = 6_800L,
    val calmCadenceMediumMs: Long = 8_200L,
    val calmCadenceLongMs: Long = 9_500L,
    val highEnergyMotionWeight: Float = 0.92f,
    val buildupMotionWeight: Float = 0.612f,
    val calmInverseMotionWeight: Float = 0.463f,
    val calmAliveBonus: Float = 0.158f,
    val speedRampMinMotionScore: Float = 0.20f,
    val speedRampProbability: Float = 0.42f,
    val adaptiveSlowMoProbability: Float = 0.48f,
    val calmSlowMoProbability: Float = 0.55f,
    val slowMoSpeedFactor: Float = 0.55f
) {
    companion object {
        val DEFAULT = ReferenceDirectorProfile()
    }
}
