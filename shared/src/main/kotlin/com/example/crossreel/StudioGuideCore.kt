package com.example.crossreel

data class StudioControlCallout(
    val keyBadge: String,
    val actionTitle: String,
    val explanation: String
)

data class StudioGuideStep(
    val stepNumber: Int,
    val categoryBadge: String,
    val title: String,
    val summary: String,
    val proTip: String,
    val controls: List<StudioControlCallout>
)

/**
 * Single Source of Truth per il Tour / Guida Interattiva dello Studio Deck in stile Adobe.
 * Ogni passo illustra i tasti fisici reali e il flusso ibrido AUTO <-> STUDIO DECK.
 */
object StudioGuideCore {

    const val PREFS_NAME = "orangebeat_studio_onboarding"
    const val PREF_SEEN_TOUR_V4 = "seen_studio_tour_v4_1"
    const val BUTTON_LABEL = "? GUIDA STUDIO"
    const val HEADER_BADGE = "TOUR STUDIO DECK"

    val STEPS: List<StudioGuideStep> = listOf(
        StudioGuideStep(
            stepNumber = 1,
            categoryBadge = "FLUSSO IBRIDO & MONITOR",
            title = "Dal Montaggio AI al Controllo Live",
            summary = "AUTO e STUDIO DECK condividono lo stesso progetto: fai montare all'AI in automatico e rifinisci solo ciò che vuoi, senza mai rianalizzare i video.",
            proTip = "Premi ⚡ ANTEPRIMA AI per generare e ascoltare subito il montaggio nello Studio prima ancora di esportare il primo MP4.",
            controls = listOf(
                StudioControlCallout(
                    keyBadge = "AUTO | STUDIO",
                    actionTitle = "Switch Modalità Condivisa",
                    explanation = "Passa in ogni momento tra generazione automatica e tavolo di montaggio mantenendo clip, musica e cache AI."
                ),
                StudioControlCallout(
                    keyBadge = "⚡ ANTEPRIMA AI",
                    actionTitle = "Regia AI Diretta in Studio",
                    explanation = "Calcola o ricalcola i tagli a tempo di beat direttamente nello Studio Deck con anteprima immediata."
                ),
                StudioControlCallout(
                    keyBadge = "|◀  ▶  ▶|",
                    actionTitle = "Trasporto Tape-Deck Live",
                    explanation = "Salta alla clip precedente/successiva oppure avvia la riproduzione sincronizzata con la traccia musicale."
                ),
                StudioControlCallout(
                    keyBadge = "↺ UNDO",
                    actionTitle = "Annulla Ultima Modifica",
                    explanation = "Ripristina istantaneamente fino alle ultime 25 modifiche effettuate sulla timeline o sugli effetti."
                )
            )
        ),
        StudioGuideStep(
            stepNumber = 2,
            categoryBadge = "TIMELINE & BEAT-SNAP",
            title = "Cambia Scena Senza Perdere il Beat",
            summary = "Correggi i tagli dell'AI mantenendo intatto il sincronismo musicale grazie allo scorrimento finestra e ai maniglioni magnetici.",
            proTip = "Se l'AI ha preso un punto poco incisivo di una clip, usa SLIP FINESTRA: scorri il video originale dentro il taglio lasciando i beat bloccati.",
            controls = listOf(
                StudioControlCallout(
                    keyBadge = "◀ SLIP ▶",
                    actionTitle = "Scorrimento Finestra Sorgente",
                    explanation = "Sposta il momento d'azione interno del video originale senza alterare la durata del taglio sul beat."
                ),
                StudioControlCallout(
                    keyBadge = "MANIGLIONI",
                    actionTitle = "Trim Magnetico della Clip",
                    explanation = "Trascina il maniglione metallico arancione a destra della clip selezionata per allungarla o accorciarla."
                ),
                StudioControlCallout(
                    keyBadge = "BEAT-SNAP",
                    actionTitle = "Magnete Sui Beat (LED MAGNET)",
                    explanation = "Con LED acceso i tagli si calamitano al beat musicale più vicino; spegnilo per tagli liberi al centesimo di secondo."
                ),
                StudioControlCallout(
                    keyBadge = "SPOSTA / + / ✕",
                    actionTitle = "Ordine & Gestione Clip",
                    explanation = "Scambia la posizione della clip selezionata con ◀ SPOSTA / SPOSTA ▶, aggiungi una clip in coda o rimuovila."
                )
            )
        ),
        StudioGuideStep(
            stepNumber = 3,
            categoryBadge = "WAVEFORM AMBRA",
            title = "Naviga sull'Onda Sonora e sul Drop",
            summary = "La finestra retroilluminata ambra mostra l'energia reale della traccia musicale rilevata dal motore DSP on-device.",
            proTip = "Tocca o trascina il dito direttamente sul vetro ambra per posizionare l'ago sul DROP e controllare l'impatto esatto del cambio scena.",
            controls = listOf(
                StudioControlCallout(
                    keyBadge = "ONDA & DROP",
                    actionTitle = "Mappa Energetica del Brano",
                    explanation = "Le barre scure mostrano i picchi di volume reali della base e il punto d'esplosione del DROP."
                ),
                StudioControlCallout(
                    keyBadge = "BEAT GRID",
                    actionTitle = "Griglia Ritmica Verticale",
                    explanation = "Le linee verticali indicano i colpi di cassa e transienti rilevati per guidare i tuoi tagli."
                ),
                StudioControlCallout(
                    keyBadge = "AGO SCRUB",
                    actionTitle = "Cursore Playhead Interattivo",
                    explanation = "Tocca o trascina lungo tutta la finestra ambra per spostarti all'istante preciso nel monitor live."
                )
            )
        ),
        StudioGuideStep(
            stepNumber = 4,
            categoryBadge = "RACK SINGOLA CLIP",
            title = "Velocità, Audio Originale ed Effetti Mirati",
            summary = "Personalizza ogni singolo spezzone in stile banco analogico ed esporta in pochi secondi riutilizzando la Cache AI.",
            proTip = "Quando premi ESPORTA REEL dopo una modifica in Studio, l'analisi Motion/Pose non viene ripetuta: parte subito il rendering Media3.",
            controls = listOf(
                StudioControlCallout(
                    keyBadge = "0.5x – 2.0x",
                    actionTitle = "Fader Velocità Clip",
                    explanation = "Applica Slow-Motion o accelerazione alla sola clip selezionata (con BEAT-SNAP ON mantiene il taglio a tempo)."
                ),
                StudioControlCallout(
                    keyBadge = "AUDIO / MUSICA",
                    actionTitle = "Mixer Voce Clip & Base",
                    explanation = "Ruota la manopola AUDIO CLIP per far sentire l'ambiente originale e tocca il display MUSICA per dosare la traccia."
                ),
                StudioControlCallout(
                    keyBadge = "SOSTITUISCI / DIVIDI",
                    actionTitle = "Cambio Sorgente o Taglio Netto",
                    explanation = "Sostituisci la clip con un altro video centrando il picco d'azione, oppure dividila in due nel punto dell'ago."
                ),
                StudioControlCallout(
                    keyBadge = "FLASH / KEN BURNS",
                    actionTitle = "Micro-LED Effetti & Export",
                    explanation = "Accendi o spegni Flash d'impatto e Zoom dinamico sulla singola clip, poi premi ESPORTA REEL."
                )
            )
        )
    )
}
