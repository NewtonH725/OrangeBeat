package com.example.crossreel

data class ShootingGuideTip(
    val badge: String,
    val title: String,
    val description: String
)

data class ReelClipPlanPreset(
    val reelDurationSec: Int,
    val formatHint: String,
    val idealClipCount: String,
    val clipDurationRange: String,
    val totalRawFootage: String,
    val directorSummary: String
) {
    val reelDurationLabel: String get() = "${reelDurationSec}s"
}

/**
 * Single Source of Truth per la Guida Riprese AI condivisa tra Android (:app) e Desktop (:desktop).
 * Ogni consiglio è calibrato sui parametri reali del motore di montaggio Orange-Beat.
 */
object ShootingGuideCore {

    const val BUTTON_LABEL = "GUIDA RIPRESE AI • COSA FARE / EVITARE"
    const val BUTTON_LABEL_SHORT = "Guida Riprese AI"
    const val SHEET_TITLE = "Guida Riprese per la Regia AI"
    const val SHEET_SUBTITLE = "Ottimizza numero e durata delle clip (4–12s) per tagli sul beat precisi, Speed-Ramp fluidi e zero clip escluse."

    val QUICK_SPECS: List<String> = listOf(
        "1080p/4K • 60 FPS",
        "Clip da 4–12s (top 5–8s)",
        "Girato ~2× durata Reel",
        "~1s margine REC/STOP",
        "Atleta centrato"
    )

    const val AI_SHIELD_NOTE =
        "Filtro Anti-Pavimento AI attivo: le riprese o code finali ad alto movimento prive di soggetto (es. camminata con camera bassa) vengono penalizzate automaticamente nei momenti chiave."

    const val CLIP_PLAN_TITLE = "🎬 QUANTE CLIP REGISTRARE (SCHEMINO IDEALE)"
    const val CLIP_PLAN_SUBTITLE =
        "Calibrato sul motore AI (137–172 BPM): più è alto il numero di clip dentro il range, meno ripetizioni vedrai; restando sotto il massimo indicato entrano tutte nel montaggio."

    val CLIP_PLAN_PRESETS: List<ReelClipPlanPreset> = listOf(
        ReelClipPlanPreset(
            reelDurationSec = 10,
            formatHint = "Teaser / Intro",
            idealClipCount = "4–6 clip",
            clipDurationRange = "4–8s / clip",
            totalRawFootage = "~20–40s girati",
            directorSummary = "7–10 tagli • 100% clip incluse"
        ),
        ReelClipPlanPreset(
            reelDurationSec = 15,
            formatHint = "IG Reel / Short",
            idealClipCount = "6–8 clip (max 9)",
            clipDurationRange = "5–8s / clip",
            totalRawFootage = "~35–60s girati",
            directorSummary = "10–15 tagli • 1–2× per clip"
        ),
        ReelClipPlanPreset(
            reelDurationSec = 20,
            formatHint = "Mini-WOD / Combo",
            idealClipCount = "8–11 clip (max 12)",
            clipDurationRange = "5–9s / clip",
            totalRawFootage = "~45–80s girati",
            directorSummary = "13–20 tagli • zero effetto loop"
        ),
        ReelClipPlanPreset(
            reelDurationSec = 30,
            formatHint = "Standard IG / TikTok",
            idealClipCount = "10–14 clip (max 18)",
            clipDurationRange = "5–10s (top 6–8s)",
            totalRawFootage = "~60–100s girati",
            directorSummary = "19–33 tagli • Speed-Ramp al top"
        ),
        ReelClipPlanPreset(
            reelDurationSec = 45,
            formatHint = "Recap WOD / Gara",
            idealClipCount = "14–20 clip (max 28)",
            clipDurationRange = "6–10s / clip",
            totalRawFootage = "~90–140s girati",
            directorSummary = "30–53 tagli • ritmo continuo"
        ),
        ReelClipPlanPreset(
            reelDurationSec = 60,
            formatHint = "Aftermovie intero",
            idealClipCount = "18–25 clip (max 36)",
            clipDurationRange = "6–12s / clip",
            totalRawFootage = "~120–180s girati",
            directorSummary = "40–70 tagli • rotazione piena"
        )
    )

    const val CLIP_PLAN_RULE_NOTE =
        "• Regola 2× (minimo 1,2×): sotto ~1,1× la durata del Reel, l'AI disattiva gli Speed-Ramp (in Bilanciato/Adrenalina) e forza Slow-Motion per coprire il tempo. Con girato ~2× hai picchi sempre freschi.\n" +
            "• Tutte le clip dentro (N ≤ max): in stile Reference l'AI esegue ~1 taglio ogni 1,5s (~10 su 15s, ~20 su 30s), in Bilanciato/Adrenalina ~1 ogni 0,9–1,1s. Sotto il limite max tutte le clip vengono usate.\n" +
            "• Clip lunghe 10–12s: puoi usarne il ~20–30% in meno (es. 8–10 su 30s o 12–16 su 60s), ma evita di scendere sotto 6 clip su un Reel da 30s per non dimezzare gli Speed-Ramp."

    val DO_TIPS: List<ShootingGuideTip> = listOf(
        ShootingGuideTip(
            badge = "INIZIO / FINE",
            title = "Lascia ~1 secondo prima e dopo l'azione",
            description = "L'app rifila automaticamente fino a 0,5s all'inizio e alla fine di ogni clip per eliminare il micro-mosso del dito su REC/STOP. Premi REC circa 1s prima del gesto atletico e STOP 1s dopo averlo completato."
        ),
        ShootingGuideTip(
            badge = "60 FPS • SLOW-MO",
            title = "Registra a 60 FPS per Slow-Motion e Speed-Ramp",
            description = "Gli slow-motion (0.50x) e gli Speed-Ramp (0.45x) dimezzano la velocità dei frame: registrando a 60 fps mantieni ~30 fps reali fluidissimi, evitando micro-scatti nei rallenty."
        ),
        ShootingGuideTip(
            badge = "DURATA IDEALE",
            title = "Clip mirate da 4–12 secondi (fascia d'oro: 5–8s)",
            description = "Sotto i 4s, tolto il margine REC/STOP, resta poco spazio per centrare l'apice e sviluppare uno Speed-Ramp (1,5–2s continui attorno al gesto). Tra 4 e 12s la clip resta una scena unitaria con campionamento fitto; oltre i 12s l'AI la divide in sotto-scene da 5,5–11,5s."
        ),
        ShootingGuideTip(
            badge = "POSE & MOTION",
            title = "Camera stabile e figura dell'atleta ben visibile",
            description = "Mantieni busto, spalle e fianchi visibili nell'inquadratura: l'AI traccia il corpo umano per centrare i rallenty sul picco esplosivo e distinguere il vero gesto sportivo dal semplice movimento della fotocamera."
        ),
        ShootingGuideTip(
            badge = "INQUADRATURA",
            title = "Mantieni il soggetto al centro del frame",
            description = "Se mescoli clip verticali e orizzontali, l'adattamento automatico 9:16 / 16:9 applica un ritaglio centrale: tenere l'atleta al centro evita tagli su testa o attrezzi."
        )
    )

    val DONT_TIPS: List<ShootingGuideTip> = listOf(
        ShootingGuideTip(
            badge = "FALSO MOVIMENTO",
            title = "Non camminare con REC acceso puntando il pavimento",
            description = "Dimenticare la camera accesa mentre cammini inquadrando terra, erba o attrezzi genera un forte scorrimento dei pixel. Premi STOP prima di abbassare il telefono (o rifila la coda finale in galleria prima di importare)."
        ),
        ShootingGuideTip(
            badge = "NO WHIP-PAN",
            title = "Evita panoramiche brusche a vuoto e zoom a scatti",
            description = "Spostamenti repentini della fotocamera su sfondi vuoti o zoom digitali veloci creano picchi artificiali senza azione sportiva e riducono la nitidezza dei tagli."
        ),
        ShootingGuideTip(
            badge = "MINIMO 1,5 SECONDI",
            title = "Non usare micro-clip sotto 1,5 secondi",
            description = "I video più corti di 1,5 secondi vengono scartati automaticamente in importazione perché non offrono margine sufficiente per i tagli sul beat e i rallenty."
        ),
        ShootingGuideTip(
            badge = "TEMPI MORTI",
            title = "Evita lunghe attese a fotocamera accesa",
            description = "Lasciare 15–20 secondi di recupero o preparazione immobile prima dell'esercizio diluisce l'energia media della clip e rallenta l'analisi."
        )
    )
}
