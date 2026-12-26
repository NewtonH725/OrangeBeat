package com.example.crossreel.desktop

import com.example.crossreel.MotionSadCore
import com.example.crossreel.MotionTimelineSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ProcessBuilder.Redirect
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class DesktopVideoProbe(
    val durationMs: Long,
    val fps: Int?
)

data class DesktopVideoAnalysis(
    val motionScore: Float,
    val actionPeaksMs: List<Long>,
    val motionTimeline: List<MotionTimelineSample> = emptyList()
)

object DesktopMediaAnalyzer {

    suspend fun probeVideo(file: File): DesktopVideoProbe = withContext(Dispatchers.IO) {
        val ffprobe = FfmpegLocator.findFfprobe() ?: return@withContext DesktopVideoProbe(0L, null)
        var process: Process? = null
        try {
            process = ProcessBuilder(
                ffprobe,
                "-v", "quiet",
                "-protocol_whitelist", "file",
                "-print_format", "json",
                "-show_format",
                "-show_streams",
                file.absolutePath
            )
                .redirectError(Redirect.DISCARD)
                .start()

            val stdout = process.inputStream.use { input ->
                val buf = ByteArray(8 * 1024)
                val out = ByteArrayOutputStream()
                var total = 0
                val maxProbeBytes = 1024 * 1024
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxProbeBytes) break
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return@withContext DesktopVideoProbe(0L, null)
            }

            if (stdout.isBlank()) return@withContext DesktopVideoProbe(0L, null)
            val root = JSONObject(stdout)

            val durationSec = root.optJSONObject("format")?.optString("duration", "0")?.toDoubleOrNull() ?: 0.0
            val durationMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L)

            var fps: Int? = null
            val streams = root.optJSONArray("streams")
            if (streams != null) {
                for (i in 0 until streams.length()) {
                    val s = streams.optJSONObject(i) ?: continue
                    if (s.optString("codec_type") == "video") {
                        val rateStr = s.optString("avg_frame_rate", "").ifBlank { s.optString("r_frame_rate", "") }
                        fps = parseFps(rateStr)
                        if (fps != null) break
                    }
                }
            }

            DesktopVideoProbe(durationMs = durationMs, fps = fps)
        } catch (_: Exception) {
            DesktopVideoProbe(0L, null)
        } finally {
            process?.destroyForcibly()
        }
    }

    suspend fun analyzeMotionAndPeaks(file: File, durationMs: Long): DesktopVideoAnalysis {
        val ffmpeg = FfmpegLocator.findFfmpeg() ?: return DesktopVideoAnalysis(0f, emptyList())
        if (durationMs <= 0L) return DesktopVideoAnalysis(0f, emptyList())

        val numFrames = (durationMs / 2000L).toInt().coerceIn(8, 22)
        val frames = withContext(Dispatchers.IO) {
            extractScaledRgbFramesSinglePass(ffmpeg, file, durationMs, numFrames)
        }

        if (frames.size < 2) {
            return DesktopVideoAnalysis(0f, emptyList(), emptyList())
        }

        return withContext(Dispatchers.Default) {
            val intervalMs = durationMs / (frames.size + 1)
            val timestamps = List(frames.size) { idx -> (idx + 1) * intervalMs }

            val sad = MotionSadCore.analyzeRgb24(frames, timestamps)
            val pairDiffs = sad.pairTotalDiffs
            val globalAvg = if (pairDiffs.isNotEmpty()) {
                pairDiffs.sum().toDouble() / pairDiffs.size
            } else {
                0.0
            }

            // Calcola i picchi energetici con finestra locale (±2 intervalli) per non farli monopolizzare da un solo segmento
            val peaks = pairDiffs.indices.mapNotNull { idx ->
                val wStart = (idx - 2).coerceAtLeast(0)
                val wEnd = (idx + 2).coerceAtMost(pairDiffs.lastIndex)
                var sum = 0.0
                var count = 0
                for (j in wStart..wEnd) {
                    sum += pairDiffs[j].toDouble()
                    count++
                }
                val localAvg = if (count > 0) sum / count else globalAvg
                val diff = pairDiffs[idx].toDouble()
                if (diff > localAvg * 1.25 && diff > globalAvg * 0.45) timestamps[idx + 1] else null
            }

            DesktopVideoAnalysis(
                motionScore = sad.globalScore,
                actionPeaksMs = peaks,
                motionTimeline = sad.timeline
            )
        }
    }

    private fun extractScaledRgbFramesSinglePass(
        ffmpeg: String,
        file: File,
        durationMs: Long,
        targetFrames: Int
    ): List<ByteArray> {
        val sampleFps = (targetFrames.toDouble() / (durationMs / 1000.0)).coerceIn(0.1, 30.0)
        val fpsExpr = String.format(Locale.US, "%.4f", sampleFps)
        var process: Process? = null
        return try {
            process = ProcessBuilder(
                ffmpeg,
                "-v", "quiet",
                "-protocol_whitelist", "file,pipe",
                "-i", file.absolutePath,
                "-vf", "fps=$fpsExpr,scale=${MotionSadCore.FRAME_WIDTH}:${MotionSadCore.FRAME_HEIGHT}:flags=fast_bilinear",
                "-frames:v", targetFrames.toString(),
                "-f", "rawvideo",
                "-pix_fmt", "rgb24",
                "pipe:1"
            )
                .redirectError(Redirect.DISCARD)
                .start()

            val frames = ArrayList<ByteArray>(targetFrames)
            process.inputStream.use { input ->
                while (frames.size < targetFrames) {
                    val buf = input.readNBytes(MotionSadCore.FRAME_RGB_BYTES)
                    if (buf.size < MotionSadCore.FRAME_RGB_BYTES) break
                    frames.add(buf)
                }
            }
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
            frames
        } catch (_: Exception) {
            emptyList()
        } finally {
            process?.destroyForcibly()
        }
    }

    private fun parseFps(rateStr: String): Int? {
        if (rateStr.isBlank()) return null
        return if (rateStr.contains('/')) {
            val parts = rateStr.split('/')
            val num = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
            val den = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
            if (den <= 0.0) null else (num / den).roundToInt().takeIf { it in 24..120 }
        } else {
            rateStr.toDoubleOrNull()?.roundToInt()?.takeIf { it in 24..120 }
        }
    }
}
