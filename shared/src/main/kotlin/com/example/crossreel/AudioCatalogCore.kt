package com.example.crossreel

import kotlin.random.Random

/**
 * Generi musicali ufficiali di Orange-Beat (Audio Engine v4).
 */
enum class MusicGenre(val displayName: String, val key: String) {
    ROCK("Rock", "ROCK"),
    METAL("Metal", "METAL"),
    TECHNO("Techno", "TECHNO"),
    DUBSTEP("Dubstep", "DUBSTEP");

    companion object {
        fun fromInput(raw: String): MusicGenre {
            val clean = raw.trim().uppercase()
            return entries.firstOrNull { it.key == clean || it.displayName.uppercase() == clean } ?: TECHNO
        }
    }
}

/**
 * Descrittore canonico di una traccia ad alta energia validata nel catalogo offline.
 */
data class BundledTrackSpec(
    val id: String,
    val genre: MusicGenre,
    val rawName: String,
    val nominalBpm: Int
)

data class ShufflePickResult(
    val track: BundledTrackSpec,
    val remainingBagIds: List<String>,
    val lastPickedId: String
)

data class TrackPickWithSeed(
    val track: BundledTrackSpec,
    val variationSeed: Int
)

interface BagHistoryStore {
    fun readBagIds(genreKey: String): List<String>
    fun readLastPickedId(genreKey: String): String?
    fun readVariationSeed(trackId: String): Int
    fun saveSelection(
        genreKey: String,
        remainingBagIds: List<String>,
        lastPickedId: String,
        trackId: String,
        nextVariationSeed: Int
    )
}

/**
 * Registro unico e deterministico delle 16 tracce high-octane condiviso tra Android e Desktop.
 */
object AudioCatalogCore {

    val tracks: List<BundledTrackSpec> = listOf(
        // ROCK
        BundledTrackSpec("rock_01", MusicGenre.ROCK, "rock_01", 150),
        BundledTrackSpec("rock_02", MusicGenre.ROCK, "rock_02", 144),
        BundledTrackSpec("rock_03", MusicGenre.ROCK, "rock_03", 150),
        BundledTrackSpec("rock_04", MusicGenre.ROCK, "rock_04", 150),
        // METAL
        BundledTrackSpec("metal_01", MusicGenre.METAL, "metal_01", 172),
        BundledTrackSpec("metal_02", MusicGenre.METAL, "metal_02", 150),
        BundledTrackSpec("metal_03", MusicGenre.METAL, "metal_03", 141),
        BundledTrackSpec("metal_04", MusicGenre.METAL, "metal_04", 160),
        // TECHNO
        BundledTrackSpec("techno_01", MusicGenre.TECHNO, "techno_01", 140),
        BundledTrackSpec("techno_02", MusicGenre.TECHNO, "techno_02", 137),
        BundledTrackSpec("techno_03", MusicGenre.TECHNO, "techno_03", 140),
        BundledTrackSpec("techno_04", MusicGenre.TECHNO, "techno_04", 140),
        // DUBSTEP
        BundledTrackSpec("dubstep_01", MusicGenre.DUBSTEP, "dubstep_01", 141),
        BundledTrackSpec("dubstep_02", MusicGenre.DUBSTEP, "dubstep_02", 141),
        BundledTrackSpec("dubstep_03", MusicGenre.DUBSTEP, "dubstep_03", 140),
        BundledTrackSpec("dubstep_04", MusicGenre.DUBSTEP, "dubstep_04", 140)
    )

    fun tracksForGenre(genre: MusicGenre): List<BundledTrackSpec> =
        tracks.filter { it.genre == genre }

    fun findById(id: String): BundledTrackSpec? =
        tracks.firstOrNull { it.id == id }
}

/**
 * Selettore a "mazzo di carte" (Shuffle-Bag) privo di bias verso tracce lente:
 * garantisce rotazione completa di tutte le tracce del genere e zero ripetizioni consecutive
 * anche al confine tra un mazzo e il successivo.
 */
object ShuffleBagSelector {

    fun selectNextTrack(
        genre: MusicGenre,
        currentBagIds: List<String>,
        lastPickedId: String?,
        random: Random = Random.Default
    ): ShufflePickResult {
        val genreTracks = AudioCatalogCore.tracksForGenre(genre)
        val validIds = genreTracks.map { it.id }.toSet()

        val filteredBag = currentBagIds.filter { it in validIds }
        val activeBag = if (filteredBag.isNotEmpty()) {
            filteredBag
        } else {
            val reshuffled = genreTracks.map { it.id }.shuffled(random).toMutableList()
            if (reshuffled.size > 1 && lastPickedId != null && reshuffled.first() == lastPickedId) {
                val swapIdx = random.nextInt(1, reshuffled.size)
                val tmp = reshuffled[0]
                reshuffled[0] = reshuffled[swapIdx]
                reshuffled[swapIdx] = tmp
            }
            reshuffled
        }

        val chosenId = activeBag.first()
        val chosenSpec = AudioCatalogCore.findById(chosenId) ?: genreTracks.first()
        return ShufflePickResult(
            track = chosenSpec,
            remainingBagIds = activeBag.drop(1),
            lastPickedId = chosenSpec.id
        )
    }

    fun selectNextTrackWithHistory(
        genre: MusicGenre,
        store: BagHistoryStore,
        random: Random = Random.Default
    ): TrackPickWithSeed {
        val pick = selectNextTrack(
            genre = genre,
            currentBagIds = store.readBagIds(genre.key),
            lastPickedId = store.readLastPickedId(genre.key),
            random = random
        )
        val seed = store.readVariationSeed(pick.track.id)
        store.saveSelection(
            genreKey = genre.key,
            remainingBagIds = pick.remainingBagIds,
            lastPickedId = pick.lastPickedId,
            trackId = pick.track.id,
            nextVariationSeed = seed + 1
        )
        return TrackPickWithSeed(track = pick.track, variationSeed = seed)
    }
}
