package com.example.crossreel

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlin.math.roundToInt

/**
 * Helper centralizzato Android per l'estrazione sicura (try/finally + scalatura)
 * di metadati e frame da MediaMetadataRetriever, evitando leak e duplicazioni.
 */
internal object AndroidMediaHelper {

    data class BaseVideoProbe(
        val durationMs: Long,
        val hasAudio: Boolean,
        val fps: Int?
    )

    fun probeVideoMetadata(context: Context, uri: Uri, detectFps: Boolean = false): BaseVideoProbe? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasAudioStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            val hasAudio = hasAudioStr == null || hasAudioStr.equals("yes", ignoreCase = true) || hasAudioStr == "1"

            var extractedFps: Int? = null
            if (detectFps && duration >= AiDirectorCore.MIN_IMPORT_CLIP_DURATION_MS) {
                val captureFps = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE
                )?.toFloatOrNull()?.roundToInt()
                if (captureFps != null && captureFps in 24..120) {
                    extractedFps = captureFps
                } else {
                    val frameCount = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT
                    )?.toLongOrNull()
                    if (frameCount != null && duration > 0L) {
                        val calcFps = ((frameCount * 1000f) / duration.toFloat()).roundToInt()
                        if (calcFps in 24..120) {
                            extractedFps = if (calcFps >= 50) 60 else 30
                        }
                    }
                }
            }

            BaseVideoProbe(durationMs = duration, hasAudio = hasAudio, fps = extractedFps)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun Bitmap.ensureSoftwareArgb8888(): Bitmap? {
        if (Build.VERSION.SDK_INT >= 26 && config == Bitmap.Config.HARDWARE) {
            val copy = copy(Bitmap.Config.ARGB_8888, false)
            recycle()
            return copy
        }
        return this
    }
}
