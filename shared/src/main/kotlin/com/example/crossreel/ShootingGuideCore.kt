package com.example.crossreel

data class ShootingGuideTip(
    val badge: String,
    val title: String,
    val description: String
)

/**
 * Single Source of Truth per la Guida Riprese AI condivisa tra Android (:app) e Desktop (:desktop).
 * Ogni consiglio è calibrato sui parametri reali del motore di montaggio Orange-Beat.
 */
object ShootingGuideCore {

    const val BUTTON_LABEL = "GUIDA RIPRESE AI • COSA FARE / EVITARE"
    const val BUTTON_LABEL_SHORT = "Guida Riprese AI"
    const val SHEET_TITLE = "Guida Riprese per la Regia AI"
    const val SHEET_SUBTITLE = "Ottimizza le clip in fase di registrazione per tagli sul beat precisi, Slow-Motion fluidi e zero falsi movimenti."

    val QUICK_SPECS: List<String> = listOf(
        "1080p/4K • 60 FPS",
        "Clip da 4–10s",
        "~1s margine REC/STOP",
        "Atleta centrato"
    )

    const val AI_SHIELD_NOTE =
        "Filtro Anti-Pavimento AI attivo: le riprese o code finali ad alto movimento prive di soggetto (es. camminata con camera bassa) vengono penalizzate automaticamente nei momenti chiave."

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
            title = "Clip mirate da 4–10 secondi su un singolo gesto",
            description = "Assicurati di avere almeno 1,5–2s continui attorno all'apice atletico (salto, incastro, trazione, sprint) per permettere lo sviluppo dello Speed-Ramp. Le serie lunghe (> 12s) vengono divise automaticamente in sotto-scene."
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
