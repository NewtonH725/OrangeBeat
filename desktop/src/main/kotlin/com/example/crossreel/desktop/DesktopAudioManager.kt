package com.example.crossreel.desktop

import com.example.crossreel.AudioCatalogCore
import com.example.crossreel.AudioSlicePlan
import com.example.crossreel.BundledTrackSpec
import com.example.crossreel.MusicGenre
import com.example.crossreel.OnsetAudioAnalyzerCore
import com.example.crossreel.ShuffleBagSelector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

data class DesktopAudioSession(
    val spec: BundledTrackSpec,
    val file: File,
    val slicePlan: AudioSlicePlan
)

/**
 * Motore Audio Unificato Desktop (Audio Engine v4):
 * 100% offline, usa AudioCatalogCore + ShuffleBagSelector + OnsetAudioAnalyzerCore
 * esattamente come Android, estraendo le risorse nella directory versionata v4/.
 */
object DesktopAudioManager {

    private const val HISTORY_FILE_NAME = "audio_engine_v4.properties"
    private const val MIN_VALID_MP3_BYTES = 10_000L

    suspend fun prepareSession(
        genreInput: String,
        targetDurationMs: Long
    ): DesktopAudioSession {
        val genre = MusicGenre.fromInput(genreInput)

        val (spec, variationSeed, audioFile) = withContext(Dispatchers.IO) {
            val props = loadHistory()
            val bagRaw = props.getProperty("bag_${genre.key}", "")
            val currentBag = bagRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val lastPicked = props.getProperty("last_${genre.key}", "").takeIf { it.isNotBlank() }

            val pick = ShuffleBagSelector.selectNextTrack(
                genre = genre,
                currentBagIds = currentBag,
                lastPickedId = lastPicked
            )
            val seed = props.getProperty("seed_${pick.track.id}", "0").toIntOrNull() ?: 0

            props.setProperty("bag_${genre.key}", pick.remainingBagIds.joinToString(","))
            props.setProperty("last_${genre.key}", pick.lastPickedId)
            props.setProperty("seed_${pick.track.id}", (seed + 1).toString())
            saveHistory(props)

            val file = extractBundledTrack(pick.track)
                ?: error("Risorsa audio mancante nel pacchetto: raw/${pick.track.rawName}.mp3")

            Triple(pick.track, seed, file)
        }

        val slicePlan = withContext(Dispatchers.Default) {
            analyzeWithFfmpeg(audioFile, spec.nominalBpm, targetDurationMs, variationSeed)
        }

        return DesktopAudioSession(
            spec = spec,
            file = audioFile,
            slicePlan = slicePlan
        )
    }

    private fun extractBundledTrack(spec: BundledTrackSpec): File? {
        val resPath = "raw/${spec.rawName}.mp3"
        val versionedDir = File(DesktopPaths.getBundledAudioDir(), "v4").apply { mkdirs() }
        val target = File(versionedDir, "${spec.id}.mp3")

        val stream = DesktopAudioManager::class.java.classLoader.getResourceAsStream(resPath) ?: return null
        val bytes = stream.use { it.readBytes() }
        if (bytes.size < MIN_VALID_MP3_BYTES) return null

        if (!target.exists() || target.length() != bytes.size.toLong()) {
            FileOutputStream(target).use { it.write(bytes) }
        }
        return target
    }

    private fun analyzeWithFfmpeg(
        audioFile: File,
        nominalBpm: Int,
        targetDurationMs: Long,
        variationSeed: Int
    ): AudioSlicePlan {
        val ffmpeg = FfmpegLocator.findFfmpeg()
            ?: return OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
                accumulator = OnsetAudioAnalyzerCore.FeatureAccumulator(),
                targetDurationMs = targetDurationMs,
                nominalBpm = nominalBpm,
                variationSeed = variationSeed
            )

        return try {
            val process = ProcessBuilder(
                ffmpeg,
                "-v", "quiet",
                "-i", audioFile.absolutePath,
                "-vn",
                "-ac", "1",
                "-ar", "44100",
                "-f", "s16le",
                "pipe:1"
            ).start()

            val accumulator = OnsetAudioAnalyzerCore.FeatureAccumulator(sampleRate = 44100, channelCount = 1)
            val buffer = ByteArray(16 * 1024)
            process.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    accumulator.feedPcmChunk(buffer, read)
                }
            }
            process.waitFor()

            OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
                accumulator = accumulator,
                targetDurationMs = targetDurationMs,
                nominalBpm = nominalBpm,
                variationSeed = variationSeed
            )
        } catch (_: Exception) {
            OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
                accumulator = OnsetAudioAnalyzerCore.FeatureAccumulator(),
                targetDurationMs = targetDurationMs,
                nominalBpm = nominalBpm,
                variationSeed = variationSeed
            )
        }
    }

    private fun loadHistory(): Properties {
        val props = Properties()
        val file = File(DesktopPaths.getAppDataDir(), HISTORY_FILE_NAME)
        if (file.exists()) {
            runCatching { FileInputStream(file).use { props.load(it) } }
        }
        return props
    }

    private fun saveHistory(props: Properties) {
        val file = File(DesktopPaths.getAppDataDir(), HISTORY_FILE_NAME)
        runCatching { FileOutputStream(file).use { props.store(it, "OrangeBeat Desktop Audio Engine v4") } }
    }
}
