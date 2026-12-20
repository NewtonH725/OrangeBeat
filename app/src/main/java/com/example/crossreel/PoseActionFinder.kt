package com.example.crossreel

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

data class PoseAnalysisResult(
    val actionPeaksMs: List<Long>,
    val subjectTimestampsMs: List<Long>,
    val sampledTimestampsMs: List<Long>
)

private val CORE_SUBJECT_LANDMARKS = intArrayOf(
    PoseLandmark.NOSE,
    PoseLandmark.LEFT_SHOULDER,
    PoseLandmark.RIGHT_SHOULDER,
    PoseLandmark.LEFT_HIP,
    PoseLandmark.RIGHT_HIP,
    PoseLandmark.LEFT_WRIST,
    PoseLandmark.RIGHT_WRIST,
    PoseLandmark.LEFT_KNEE,
    PoseLandmark.RIGHT_KNEE,
    PoseLandmark.LEFT_ANKLE,
    PoseLandmark.RIGHT_ANKLE
)

suspend fun findActionPeaks(context: Context, videoUri: Uri, durationMs: Long): List<Long> =
    analyzePoseAndSubject(context, videoUri, durationMs).actionPeaksMs

suspend fun analyzePoseAndSubject(context: Context, videoUri: Uri, durationMs: Long): PoseAnalysisResult = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        if (durationMs <= 0L) return@withContext PoseAnalysisResult(emptyList(), emptyList(), emptyList())
        retriever.setDataSource(context, videoUri)
        
        // Campionamento adattivo alla durata (6..20 frame) per coprire anche clip brevi da 1,5s+
        val numFrames = (durationMs / 2500L).toInt().coerceIn(6, 20)
        val intervalMs = durationMs / (numFrames + 1)
        
        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
            .build()
        val poseDetector = PoseDetection.getClient(options)
        
        try {
            val frameData = mutableListOf<Pair<Long, Float>>()
            val subjectTimestamps = mutableListOf<Long>()
            val sampledTimestamps = mutableListOf<Long>()
            
            for (i in 1..numFrames) {
                val timeMs = i * intervalMs
                val timeUs = timeMs * 1000L
                // Estrae solo frame scalati a 480x270 per prevenire OOM su video 4K
                val rawBitmap = retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, 480, 270)
                    ?: continue

                val bitmap = if (android.os.Build.VERSION.SDK_INT >= 26 &&
                    rawBitmap.config == Bitmap.Config.HARDWARE
                ) {
                    val copy = rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    rawBitmap.recycle()
                    copy ?: continue
                } else {
                    rawBitmap
                }
                
                try {
                    val image = InputImage.fromBitmap(bitmap, 0)
                    val pose = processPose(poseDetector, image)
                    sampledTimestamps.add(timeMs)

                    var confidentLandmarks = 0
                    for (landmarkType in CORE_SUBJECT_LANDMARKS) {
                        val lm = pose.getPoseLandmark(landmarkType)
                        if (lm != null && lm.inFrameLikelihood >= 0.50f) {
                            confidentLandmarks++
                        }
                    }
                    if (confidentLandmarks >= 2) {
                        subjectTimestamps.add(timeMs)
                    }
                    
                    // Track the vertical (Y) coordinate of the hips (or shoulders)
                    val leftHip = pose.getPoseLandmark(PoseLandmark.LEFT_HIP)
                    val rightHip = pose.getPoseLandmark(PoseLandmark.RIGHT_HIP)
                    
                    if (leftHip != null && rightHip != null && leftHip.inFrameLikelihood >= 0.45f && rightHip.inFrameLikelihood >= 0.45f) {
                        val avgY = (leftHip.position.y + rightHip.position.y) / 2f
                        frameData.add(Pair(timeMs, avgY))
                    } else {
                        val leftShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
                        val rightShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
                        if (leftShoulder != null && rightShoulder != null && leftShoulder.inFrameLikelihood >= 0.45f && rightShoulder.inFrameLikelihood >= 0.45f) {
                            val avgY = (leftShoulder.position.y + rightShoulder.position.y) / 2f
                            frameData.add(Pair(timeMs, avgY))
                        }
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            
            // Soglia locale a finestra mobile (±2 intervalli) per non far cannibalizzare i picchi da una sola zona
            val peaks = mutableListOf<Long>()
            if (frameData.size > 1) {
                val displacements = ArrayList<Pair<Long, Float>>(frameData.size - 1)
                for (i in 1 until frameData.size) {
                    val disp = abs(frameData[i].second - frameData[i - 1].second)
                    displacements.add(Pair(frameData[i].first, disp))
                }
                for (k in displacements.indices) {
                    val wStart = (k - 2).coerceAtLeast(0)
                    val wEnd = (k + 2).coerceAtMost(displacements.lastIndex)
                    var sum = 0f
                    var count = 0
                    for (j in wStart..wEnd) {
                        sum += displacements[j].second
                        count++
                    }
                    val localAvg = if (count > 0) sum / count else 0f
                    val disp = displacements[k].second
                    if (disp > localAvg * 1.35f && disp > 8f) {
                        peaks.add(displacements[k].first)
                    }
                }
            }
            
            return@withContext PoseAnalysisResult(
                actionPeaksMs = peaks,
                subjectTimestampsMs = subjectTimestamps,
                sampledTimestampsMs = sampledTimestamps
            )
        } finally {
            poseDetector.close()
        }
        
    } finally {
        retriever.release()
    }
}

private suspend fun processPose(poseDetector: PoseDetector, image: InputImage): Pose = suspendCancellableCoroutine { continuation ->
    poseDetector.process(image)
        .addOnSuccessListener { pose ->
            if (continuation.isActive) {
                continuation.resume(pose)
            }
        }
        .addOnFailureListener { e ->
            if (continuation.isActive) {
                continuation.resumeWithException(e)
            }
        }
}
