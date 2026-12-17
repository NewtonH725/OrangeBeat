package com.example.crossreel

import android.net.Uri

class AiDirector {

    private val core = AiDirectorCore()

    companion object {
        fun computeUsableBounds(durationMs: Long): LongRange =
            AiDirectorCore.computeUsableBounds(durationMs)

        fun computeUsableDurationMs(durationMs: Long): Long =
            AiDirectorCore.computeUsableDurationMs(durationMs)
    }

    fun generateEditPlanLocal(
        videos: List<VideoMetadata>,
        beatTimestamps: List<Long>,
        targetDurationSec: Int,
        audioEnergyBuckets: FloatArray = FloatArray(0),
        effectiveBpm: Int = 136,
        directorStyle: DirectorStyle = DirectorStyle.BALANCED
    ): String {
        val sharedVideos = videos.map {
            SharedVideoMetadata(
                id = it.uri.toString(),
                durationMs = it.durationMs,
                motionScore = it.motionScore,
                actionPeaks = it.actionPeaks,
                motionTimeline = it.motionTimeline,
                subjectPresenceTimestampsMs = it.subjectPresenceTimestampsMs,
                poseSampledTimestampsMs = it.poseSampledTimestampsMs
            )
        }
        val clips = core.generateEditPlan(
            videos = sharedVideos,
            beatTimestamps = beatTimestamps,
            targetDurationSec = targetDurationSec,
            audioEnergyBuckets = audioEnergyBuckets,
            effectiveBpm = effectiveBpm,
            directorStyle = directorStyle
        )
        return AiDirectorCore.toJsonString(clips)
    }
}

data class VideoMetadata(
    val uri: Uri,
    val durationMs: Long,
    val motionScore: Float = 0f,
    val actionPeaks: List<Long> = emptyList(),
    val motionTimeline: List<MotionTimelineSample> = emptyList(),
    val subjectPresenceTimestampsMs: List<Long>? = null,
    val poseSampledTimestampsMs: List<Long>? = null
)
