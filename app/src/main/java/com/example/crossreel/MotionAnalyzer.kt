package com.example.crossreel

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MotionAnalysisResult(
    val globalScore: Float,
    val timeline: List<MotionTimelineSample>
)

class MotionAnalyzer {

    suspend fun analyzeMotion(context: Context, videoUri: Uri, durationMs: Long): Float =
        analyzeMotionDetailed(context, videoUri, durationMs).globalScore

    suspend fun analyzeMotionDetailed(
        context: Context,
        videoUri: Uri,
        durationMs: Long
    ): MotionAnalysisResult {
        if (durationMs <= 0L) return MotionAnalysisResult(0f, emptyList())

        val extracted = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, videoUri)

                val numFrames = (durationMs / 2000L).toInt().coerceIn(6, 22)
                val intervalMs = durationMs / (numFrames + 1)
                val argbFrames = ArrayList<IntArray>(numFrames)
                val timestampsMs = ArrayList<Long>(numFrames)

                for (i in 1..numFrames) {
                    val timeMs = i * intervalMs
                    val timeUs = timeMs * 1000L
                    val scaled = retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        MotionSadCore.FRAME_WIDTH,
                        MotionSadCore.FRAME_HEIGHT
                    ) ?: continue

                    val readableBitmap = if (android.os.Build.VERSION.SDK_INT >= 26 &&
                        scaled.config == android.graphics.Bitmap.Config.HARDWARE
                    ) {
                        val copy = scaled.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                        scaled.recycle()
                        copy ?: continue
                    } else {
                        scaled
                    }

                    try {
                        val pixels = IntArray(MotionSadCore.FRAME_WIDTH * MotionSadCore.FRAME_HEIGHT)
                        readableBitmap.getPixels(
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
                        readableBitmap.recycle()
                    }
                }

                Pair<List<IntArray>, List<Long>>(argbFrames, timestampsMs)
            } catch (e: Exception) {
                e.printStackTrace()
                Pair<List<IntArray>, List<Long>>(emptyList(), emptyList())
            } finally {
                try {
                    retriever.release()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        val argbFrames = extracted.first
        val timestampsMs = extracted.second
        if (argbFrames.size < 2) {
            return MotionAnalysisResult(0f, emptyList())
        }

        return withContext(Dispatchers.Default) {
            val timeline = MotionSadCore.computeTimelineFromArgb(argbFrames, timestampsMs)
            val globalScore = MotionSadCore.computeActiveBlockScoreFromArgb(argbFrames)
            MotionAnalysisResult(globalScore = globalScore, timeline = timeline)
        }
    }
}
