package com.example.crossreel

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.crossreel.AndroidMediaHelper.ensureSoftwareArgb8888
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MotionAndPoseAnalysisResult(
    val globalMotionScore: Float,
    val motionTimeline: List<MotionTimelineSample>,
    val actionPeaksMs: List<Long>,
    val subjectTimestampsMs: List<Long>?,
    val poseSampledTimestampsMs: List<Long>?
)

/**
 * Analisi unificata Motion (SAD 64x64) + Pose Detection (ML Kit 480x270) in un solo passaggio
 * su MediaMetadataRetriever per dimezzare i seek video e garantire 0 OOM su clip 4K.
 */
class MotionAnalyzer {

    suspend fun analyzeMotionAndPoseDetailed(
        context: Context,
        videoUri: Uri,
        durationMs: Long,
        poseDetector: PoseDetector? = null
    ): MotionAndPoseAnalysisResult {
        if (durationMs <= 0L) {
            return MotionAndPoseAnalysisResult(0f, emptyList(), emptyList(), null, null)
        }

        val ownsDetector = poseDetector == null
        val detector = poseDetector ?: createSingleImagePoseDetector()

        val extracted = try {
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, videoUri)

                    val numFrames = (durationMs / 2000L).toInt().coerceIn(6, 20)
                    val intervalMs = durationMs / (numFrames + 1)
                    val argbFrames = ArrayList<IntArray>(numFrames)
                    val timestampsMs = ArrayList<Long>(numFrames)
                    val framePoseY = ArrayList<Pair<Long, Float>>(numFrames)
                    val subjectTimestamps = ArrayList<Long>(numFrames)
                    val sampledTimestamps = ArrayList<Long>(numFrames)

                    for (i in 1..numFrames) {
                        val timeMs = i * intervalMs
                        val timeUs = timeMs * 1000L
                        // Estrae frame scalati a 480x270 (massimo consentito per Pose ML Kit; evita OOM su 4K)
                        val scaled = retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST,
                            480,
                            270
                        ) ?: continue

                        val readableBitmap = scaled.ensureSoftwareArgb8888() ?: continue
                        try {
                            // 1. Scala in memoria a 64x64 per SAD Motion senza secondo seek sul file
                            val sadBitmap = Bitmap.createScaledBitmap(
                                readableBitmap,
                                MotionSadCore.FRAME_WIDTH,
                                MotionSadCore.FRAME_HEIGHT,
                                true
                            )
                            try {
                                val pixels = IntArray(MotionSadCore.FRAME_WIDTH * MotionSadCore.FRAME_HEIGHT)
                                sadBitmap.getPixels(
                                    pixels,
                                    0,
                                    MotionSadCore.FRAME_WIDTH,
                                    0,
                                    0,
                                    MotionSadCore.FRAME_WIDTH,
                                    MotionSadCore.FRAME_HEIGHT
                                )
                                argbFrames.add(pixels)
                                timestampsMs.add(timeMs)
                            } finally {
                                if (sadBitmap !== readableBitmap) sadBitmap.recycle()
                            }

                            // 2. ML Kit Pose sullo stesso frame 480x270
                            try {
                                val image = InputImage.fromBitmap(readableBitmap, 0)
                                val pose = processPose(detector, image)
                                sampledTimestamps.add(timeMs)
                                collectPoseSignals(
                                    pose = pose,
                                    timeMs = timeMs,
                                    subjectTimestamps = subjectTimestamps,
                                    frameData = framePoseY
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        } finally {
                            readableBitmap.recycle()
                        }
                    }

                    ExtractedSamples(
                        argbFrames = argbFrames,
                        timestampsMs = timestampsMs,
                        framePoseY = framePoseY,
                        subjectTimestamps = subjectTimestamps,
                        sampledTimestamps = sampledTimestamps
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
        } finally {
            if (ownsDetector) {
                runCatching { detector.close() }
            }
        }

        if (extracted == null) {
            return MotionAndPoseAnalysisResult(0f, emptyList(), emptyList(), null, null)
        }

        return withContext(Dispatchers.Default) {
            val sad = if (extracted.argbFrames.size >= 2) {
                MotionSadCore.analyzeArgb(extracted.argbFrames, extracted.timestampsMs)
            } else {
                MotionSadAnalysis(0f, emptyList(), LongArray(0))
            }
            val peaks = computePoseActionPeaks(extracted.framePoseY)
            MotionAndPoseAnalysisResult(
                globalMotionScore = sad.globalScore,
                motionTimeline = sad.timeline,
                actionPeaksMs = peaks,
                subjectTimestampsMs = extracted.subjectTimestamps.takeIf { extracted.sampledTimestamps.isNotEmpty() },
                poseSampledTimestampsMs = extracted.sampledTimestamps.takeIf { it.isNotEmpty() }
            )
        }
    }

    private class ExtractedSamples(
        val argbFrames: List<IntArray>,
        val timestampsMs: List<Long>,
        val framePoseY: List<Pair<Long, Float>>,
        val subjectTimestamps: List<Long>,
        val sampledTimestamps: List<Long>
    )
}
