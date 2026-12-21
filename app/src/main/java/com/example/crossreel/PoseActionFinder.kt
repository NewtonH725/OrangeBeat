package com.example.crossreel

import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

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

internal fun createSingleImagePoseDetector(): PoseDetector {
    val options = PoseDetectorOptions.Builder()
        .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
        .build()
    return PoseDetection.getClient(options)
}

internal fun collectPoseSignals(
    pose: Pose,
    timeMs: Long,
    subjectTimestamps: MutableList<Long>,
    frameData: MutableList<Pair<Long, Float>>
) {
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
}

internal fun computePoseActionPeaks(frameData: List<Pair<Long, Float>>): List<Long> {
    if (frameData.size <= 1) return emptyList()
    // Soglia locale a finestra mobile (±2 intervalli) per non far cannibalizzare i picchi da una sola zona
    val displacements = ArrayList<Pair<Long, Float>>(frameData.size - 1)
    for (i in 1 until frameData.size) {
        val disp = abs(frameData[i].second - frameData[i - 1].second)
        displacements.add(Pair(frameData[i].first, disp))
    }
    val peaks = mutableListOf<Long>()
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
    return peaks
}

internal suspend fun processPose(poseDetector: PoseDetector, image: InputImage): Pose =
    suspendCancellableCoroutine { continuation ->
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
