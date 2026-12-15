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
    )
}
