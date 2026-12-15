package com.example.crossreel

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MotionAnalyzer {

    suspend fun analyzeMotion(context: Context, videoUri: Uri, durationMs: Long): Float = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, videoUri)

            val numFrames = 6
            val intervalMs = durationMs / (numFrames + 1)
            val argbFrames = ArrayList<IntArray>(numFrames)

            for (i in 1..numFrames) {
                val timeUs = i * intervalMs * 1000L
                val scaled = retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    MotionSadCore.FRAME_WIDTH,
                    MotionSadCore.FRAME_HEIGHT
                ) ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { bmp ->
                    val s = Bitmap.createScaledBitmap(bmp, MotionSadCore.FRAME_WIDTH, MotionSadCore.FRAME_HEIGHT, true)
                    if (s != bmp) bmp.recycle()
                    s
                }

                if (scaled != null) {
                    val pixels = IntArray(MotionSadCore.FRAME_WIDTH * MotionSadCore.FRAME_HEIGHT)
                    scaled.getPixels(pixels, 0, MotionSadCore.FRAME_WIDTH, 0, 0, MotionSadCore.FRAME_WIDTH, MotionSadCore.FRAME_HEIGHT)
                    scaled.recycle()
                    argbFrames.add(pixels)
                }
            }

            if (argbFrames.size < 2) {
                return@withContext 0f
            }

            return@withContext MotionSadCore.computeActiveBlockScoreFromArgb(argbFrames)
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext 0f
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
