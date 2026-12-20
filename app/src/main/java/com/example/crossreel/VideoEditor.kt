package com.example.crossreel

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ExportException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import android.media.MediaScannerConnection
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs

@OptIn(UnstableApi::class)
class VideoEditor(private val context: Context) {

    companion object {
        const val DEFAULT_OUTPUT_FPS = 30
        const val OUTPUT_COLOR_DEPTH = "8-bit SDR"
        const val OUTPUT_COLOR_SPACE = "Rec.709"

        fun buildOutputSpecs(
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

        fun parseEditPlanJson(jsonPlan: String): List<EditClipPlan> {
            val planArray = JSONArray(jsonPlan)
            val result = ArrayList<EditClipPlan>(planArray.length())
            for (i in 0 until planArray.length()) {
                val obj = planArray.getJSONObject(i)
                result.add(
                    EditClipPlan(
                        videoIndex = obj.getInt("videoIndex"),
                        startTimeMs = obj.getLong("startTimeMs"),
                        endTimeMs = obj.getLong("endTimeMs"),
                        speed = obj.optDouble("speed", 1.0),
                        section = obj.optString("section", "DROP"),
                        audioVolume = obj.optDouble("audioVolume", 0.0).toFloat(),
                        flashOverride = if (obj.has("flashOverride") && !obj.isNull("flashOverride")) {
                            obj.getBoolean("flashOverride")
                        } else {
                            null
                        },
                        kenBurnsOverride = if (obj.has("kenBurnsOverride") && !obj.isNull("kenBurnsOverride")) {
                            obj.getBoolean("kenBurnsOverride")
                        } else {
                            null
                        }
                    )
                )
            }
            return result
        }
    }

    suspend fun executeEditPlan(
        videos: List<VideoMetadata>,
        jsonPlan: String,
        audioResId: Int,
        targetDurationMs: Long,
        colorPreset: ColorPreset = ColorPreset.NONE,
        vfxPreset: VfxPreset = VfxPreset.NONE,
        outputOrientation: OutputOrientation = OutputOrientation.PORTRAIT
    ): Uri = executeEditPlan(
        videos = videos,
        jsonPlan = jsonPlan,
        audioSource = AudioSource.RawResource(resId = audioResId, trackId = "raw_$audioResId"),
        targetDurationMs = targetDurationMs,
        colorPreset = colorPreset,
        vfxPreset = vfxPreset,
        outputOrientation = outputOrientation
    )

    suspend fun executeEditPlan(
        videos: List<VideoMetadata>,
        jsonPlan: String,
        audioSource: AudioSource,
        targetDurationMs: Long,
        colorPreset: ColorPreset = ColorPreset.NONE,
        vfxPreset: VfxPreset = VfxPreset.NONE,
        outputOrientation: OutputOrientation = OutputOrientation.PORTRAIT
    ): Uri = executeEditPlan(
        videos = videos,
        clips = parseEditPlanJson(jsonPlan),
        audioSource = audioSource,
        targetDurationMs = targetDurationMs,
        colorPreset = colorPreset,
        vfxPreset = vfxPreset,
        outputOrientation = outputOrientation,
        musicVolume = 1.0f
    )

    suspend fun executeEditPlan(
        videos: List<VideoMetadata>,
        clips: List<EditClipPlan>,
        audioSource: AudioSource,
        targetDurationMs: Long,
        colorPreset: ColorPreset = ColorPreset.NONE,
        vfxPreset: VfxPreset = VfxPreset.NONE,
        outputOrientation: OutputOrientation = OutputOrientation.PORTRAIT,
        musicVolume: Float = 1.0f
    ): Uri = suspendCancellableCoroutine { continuation ->

        try {
            val validClips = clips.filter { it.videoIndex in videos.indices }
            require(validClips.isNotEmpty()) { "Nessuna clip valida nel piano di montaggio" }

            val editedMediaItems = mutableListOf<EditedMediaItem>()
            val anyClipAudioActive = validClips.any {
                it.audioVolume > 0.001f && videos[it.videoIndex].hasAudio
            }

            for (clip in validClips) {
                val videoIndex = clip.videoIndex
                val startMs = clip.startTimeMs
                val endMs = clip.endTimeMs
                val speed = clip.speed.toFloat().coerceIn(0.25f, 4.0f)

                val useFlash = StudioTimelineCore.isFlashEffective(clip, vfxPreset)
                val useKenBurns = StudioTimelineCore.isKenBurnsEffective(clip)

                val mediaItem = MediaItem.Builder()
                    .setUri(videos[videoIndex].uri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(startMs)
                            .setEndPositionMs(endMs)
                            .build()
                    )
                    .build()

                val baseMatrixArray = colorPreset.getMatrixArray()

                // Se l'utente seleziona ColorPreset.NONE e non c'è flash attivo, saltiamo completamente
                // il passaggio RgbMatrix per preservare i colori 100% nativi della fotocamera e massimizzare la velocità
                val needsColorMatrix = colorPreset != ColorPreset.NONE || useFlash
                val colorGradingMatrix = if (needsColorMatrix) {
                    object : androidx.media3.effect.RgbMatrix {
                        private var firstPtsUs = -1L
                        private val boostedMatrix = baseMatrixArray.copyOf()

                        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
                            if (firstPtsUs < 0L) firstPtsUs = presentationTimeUs
                            val relativeUs = presentationTimeUs - firstPtsUs

                            if (useFlash) {
                                val flashDurationUs = 120_000L // 120ms di flash (incisivo sul drop)
                                if (relativeUs < flashDurationUs) {
                                    val intensity = 1.0f - (relativeUs.toFloat() / flashDurationUs)
                                    val boost = 1.0f + (intensity * 1.8f)
                                    for (idx in 0 until 16) {
                                        boostedMatrix[idx] = if (idx % 4 < 3) baseMatrixArray[idx] * boost else baseMatrixArray[idx]
                                    }
                                    return boostedMatrix
                                }
                            }
                            return baseMatrixArray
                        }
                    }
                } else null

                // Effetto Zoom Dinamico (Ken Burns) scalato sulla durata reale post-SpeedChange
                val safeSpeed = speed.coerceAtLeast(0.1f)
                val clipDurationUs = (((endMs - startMs).toDouble() / safeSpeed.toDouble()) * 1000.0).toLong()
                val kenBurnsMatrix = if (useKenBurns) KenBurnsMatrix(clipDurationUs) else null

                // Presentation è il PRIMO effetto della catena: ritaglia e scala il frame
                // all'orientamento scelto (1080x1920 Portrait o 1920x1080 Landscape) prima
                // che Color Grading, Ken Burns e gli shader VFX elaborino il fotogramma.
                val videoEffectsList = mutableListOf<androidx.media3.common.Effect>(
                    androidx.media3.effect.Presentation.createForWidthAndHeight(
                        outputOrientation.width,
                        outputOrientation.height,
                        androidx.media3.effect.Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )
                if (colorGradingMatrix != null) {
                    videoEffectsList.add(colorGradingMatrix)
                }
                if (speed != 1.0f) {
                    videoEffectsList.add(androidx.media3.effect.SpeedChangeEffect(speed))
                }
                if (kenBurnsMatrix != null) {
                    videoEffectsList.add(kenBurnsMatrix)
                }
                if (vfxPreset != VfxPreset.NONE && vfxPreset != VfxPreset.FLASH) {
                    videoEffectsList.add(VfxEffect(vfxPreset))
                }

                val keepOriginalAudio = anyClipAudioActive && clip.audioVolume > 0.001f && videos[videoIndex].hasAudio
                val clipAudioProcessors = if (keepOriginalAudio) {
                    buildList<AudioProcessor> {
                        if (abs(speed - 1.0f) > 0.01f) {
                            add(
                                SonicAudioProcessor().apply {
                                    setSpeed(speed)
                                    setPitch(speed)
                                }
                            )
                        }
                        add(
                            VolumeAudioProcessor(
                                volume = clip.audioVolume.coerceIn(0f, 1.5f),
                                fadeInDurationMs = 15L,
                                fadeOutStartMs = -1L,
                                fadeOutDurationMs = 0L
                            )
                        )
                    }
                } else {
                    emptyList()
                }

                val editedItem = EditedMediaItem.Builder(mediaItem)
                    .setRemoveAudio(!keepOriginalAudio)
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            clipAudioProcessors,
                            videoEffectsList
                        )
                    )
                    .build()

                editedMediaItems.add(editedItem)
            }

            val videoSequence = EditedMediaItemSequence(editedMediaItems)
            val effectiveTargetMs = (StudioTimelineCore.totalTimelineDurationMs(validClips)
                .takeIf { it > 0L } ?: targetDurationMs)
                .coerceAtLeast(350L)

            // Aggiungiamo la traccia audio musicale (tagliata alla durata effettiva del montaggio)
            val audioMediaItem = when (audioSource) {
                is AudioSource.RawResource -> {
                    val audioUri = Uri.parse("android.resource://${context.packageName}/${audioSource.resId}")
                    val startMs = audioSource.startOffsetMs
                    val clampedAudioDurMs = effectiveTargetMs.coerceAtMost(60_000L - startMs).coerceAtLeast(350L)
                    MediaItem.Builder()
                        .setUri(audioUri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(startMs)
                                .setEndPositionMs(startMs + clampedAudioDurMs)
                                .build()
                        )
                        .build()
                }
            }

            // Audio: attacco istantaneo (25ms anti-click) + fade-out finale compatto con curva quadratica
            val effectiveFadeOutMs = minOf(750L, effectiveTargetMs / 6L).coerceAtLeast(150L)
            val musicBoostProcessor = VolumeAudioProcessor(
                volume = musicVolume.coerceIn(0f, 1.2f),
                fadeInDurationMs = 25L,
                fadeOutStartMs = maxOf(0L, effectiveTargetMs - effectiveFadeOutMs),
                fadeOutDurationMs = effectiveFadeOutMs
            )

            val audioSequence = EditedMediaItemSequence(
                listOf(
                    EditedMediaItem.Builder(audioMediaItem)
                        .setEffects(
                            androidx.media3.transformer.Effects(
                                listOf(musicBoostProcessor),
                                emptyList()
                            )
                        )
                        .build()
                )
            )

            // Mixiamo video e audio (forceAudioTrack solo se almeno una clip ha audio originale attivo)
            // Tone-mapping OpenGL automatico per clip 10-bit HDR (es. Google Pixel) -> 8-bit SDR
            val compositionBuilder = Composition.Builder(listOf(videoSequence, audioSequence))
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            if (anyClipAudioActive) {
                compositionBuilder.experimentalSetForceAudioTrack(true)
            }
            val composition = compositionBuilder.build()

            val outputFile = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "OrangeBeat_Final_${System.currentTimeMillis()}.mp4"
            )
            outputFile.parentFile?.mkdirs()

            val transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        MediaScannerConnection.scanFile(
                            context,
                            arrayOf(outputFile.absolutePath),
                            arrayOf("video/mp4"),
                            null
                        )
                        continuation.resume(Uri.fromFile(outputFile))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        continuation.resumeWithException(exportException)
                    }
                })
                .build()

            transformer.start(composition, outputFile.absolutePath)

            continuation.invokeOnCancellation {
                transformer.cancel()
            }

        } catch (e: Exception) {
            continuation.resumeWithException(e)
        }
    }
}
