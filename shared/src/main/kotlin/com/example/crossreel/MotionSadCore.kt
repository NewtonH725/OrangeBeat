package com.example.crossreel

import kotlin.math.abs

data class MotionTimelineSample(
    val timeMs: Long,
    val score: Float,
    val panUniformity: Float = 0f
)

/**
 * Calcolo puro della Sum of Absolute Differences (SAD) basato su Active-Block (90° percentile / top 25%)
 * su frame 64x64 divisi in 64 blocchi 8x8. Ignora lo sfondo statico (es. riprese da treppiede).
 */
object MotionSadCore {

    const val FRAME_WIDTH = 64
    const val FRAME_HEIGHT = 64
    const val FRAME_RGB_BYTES = FRAME_WIDTH * FRAME_HEIGHT * 3
    private const val BLOCK_SIZE = 8
    private const val BLOCKS_PER_AXIS = FRAME_WIDTH / BLOCK_SIZE // 8
    private const val TOTAL_BLOCKS = BLOCKS_PER_AXIS * BLOCKS_PER_AXIS // 64
    private const val TOP_ACTIVE_BLOCKS = 16 // Top 25% dei blocchi
    private const val PIXELS_PER_BLOCK = BLOCK_SIZE * BLOCK_SIZE // 64

    fun computeNormalizedSadScore(rgbFrames: List<ByteArray>): Float =
        computeActiveBlockScoreFromRgb24(rgbFrames)

    fun computeActiveBlockScoreFromRgb24(rgbFrames: List<ByteArray>): Float {
        if (rgbFrames.size < 2) return 0f

        var pairSum = 0.0
        var validPairs = 0
        val blockDiffs = DoubleArray(TOTAL_BLOCKS)

        for (i in 0 until rgbFrames.size - 1) {
            val activeMean = computePairActiveMeanRgb24(rgbFrames[i], rgbFrames[i + 1], blockDiffs) ?: continue
            pairSum += activeMean
            validPairs++
        }

        if (validPairs == 0) return 0f
        return normalizeActiveMean(pairSum / validPairs)
    }

    fun computeActiveBlockScoreFromArgb(argbFrames: List<IntArray>): Float {
        if (argbFrames.size < 2) return 0f

        var pairSum = 0.0
        var validPairs = 0
        val blockDiffs = DoubleArray(TOTAL_BLOCKS)

        for (i in 0 until argbFrames.size - 1) {
            val activeMean = computePairActiveMeanArgb(argbFrames[i], argbFrames[i + 1], blockDiffs) ?: continue
            pairSum += activeMean
            validPairs++
        }

        if (validPairs == 0) return 0f
        return normalizeActiveMean(pairSum / validPairs)
    }

    fun computeTimelineFromRgb24(
        rgbFrames: List<ByteArray>,
        timestampsMs: List<Long>
    ): List<MotionTimelineSample> {
        if (rgbFrames.size < 2 || timestampsMs.size < rgbFrames.size) return emptyList()
        val samples = ArrayList<MotionTimelineSample>(rgbFrames.size - 1)
        val blockDiffs = DoubleArray(TOTAL_BLOCKS)
        for (i in 0 until rgbFrames.size - 1) {
            val metrics = computePairMetricsRgb24(rgbFrames[i], rgbFrames[i + 1], blockDiffs) ?: continue
            val midTimeMs = (timestampsMs[i] + timestampsMs[i + 1]) / 2L
            samples.add(
                MotionTimelineSample(
                    timeMs = midTimeMs,
                    score = normalizeActiveMean(metrics.first),
                    panUniformity = metrics.second
                )
            )
        }
        return samples
    }

    fun computeTimelineFromArgb(
        argbFrames: List<IntArray>,
        timestampsMs: List<Long>
    ): List<MotionTimelineSample> {
        if (argbFrames.size < 2 || timestampsMs.size < argbFrames.size) return emptyList()
        val samples = ArrayList<MotionTimelineSample>(argbFrames.size - 1)
        val blockDiffs = DoubleArray(TOTAL_BLOCKS)
        for (i in 0 until argbFrames.size - 1) {
            val metrics = computePairMetricsArgb(argbFrames[i], argbFrames[i + 1], blockDiffs) ?: continue
            val midTimeMs = (timestampsMs[i] + timestampsMs[i + 1]) / 2L
            samples.add(
                MotionTimelineSample(
                    timeMs = midTimeMs,
                    score = normalizeActiveMean(metrics.first),
                    panUniformity = metrics.second
                )
            )
        }
        return samples
    }

    private fun computePairActiveMeanRgb24(
        f1: ByteArray,
        f2: ByteArray,
        blockDiffs: DoubleArray
    ): Double? = computePairMetricsRgb24(f1, f2, blockDiffs)?.first

    private fun computePairMetricsRgb24(
        f1: ByteArray,
        f2: ByteArray,
        blockDiffs: DoubleArray
    ): Pair<Double, Float>? {
        if (f1.size < FRAME_RGB_BYTES || f2.size < FRAME_RGB_BYTES) return null
        blockDiffs.fill(0.0)
        for (y in 0 until FRAME_HEIGHT) {
            val by = y / BLOCK_SIZE
            val rowOffset = y * FRAME_WIDTH
            for (x in 0 until FRAME_WIDTH) {
                val bx = x / BLOCK_SIZE
                val p = (rowOffset + x) * 3
                val d = abs((f1[p].toInt() and 0xFF) - (f2[p].toInt() and 0xFF)) +
                    abs((f1[p + 1].toInt() and 0xFF) - (f2[p + 1].toInt() and 0xFF)) +
                    abs((f1[p + 2].toInt() and 0xFF) - (f2[p + 2].toInt() and 0xFF))
                blockDiffs[by * BLOCKS_PER_AXIS + bx] += d.toDouble()
            }
        }
        return computePairMetricsFromBlocks(blockDiffs)
    }

    private fun computePairActiveMeanArgb(
        f1: IntArray,
        f2: IntArray,
        blockDiffs: DoubleArray
    ): Double? = computePairMetricsArgb(f1, f2, blockDiffs)?.first

    private fun computePairMetricsArgb(
        f1: IntArray,
        f2: IntArray,
        blockDiffs: DoubleArray
    ): Pair<Double, Float>? {
        val pixelCount = FRAME_WIDTH * FRAME_HEIGHT
        if (f1.size < pixelCount || f2.size < pixelCount) return null
        blockDiffs.fill(0.0)
        for (y in 0 until FRAME_HEIGHT) {
            val by = y / BLOCK_SIZE
            val rowOffset = y * FRAME_WIDTH
            for (x in 0 until FRAME_WIDTH) {
                val bx = x / BLOCK_SIZE
                val idx = rowOffset + x
                val c1 = f1[idx]
                val c2 = f2[idx]
                val d = abs(((c1 ushr 16) and 0xFF) - ((c2 ushr 16) and 0xFF)) +
                    abs(((c1 ushr 8) and 0xFF) - ((c2 ushr 8) and 0xFF)) +
                    abs((c1 and 0xFF) - (c2 and 0xFF))
                blockDiffs[by * BLOCKS_PER_AXIS + bx] += d.toDouble()
            }
        }
        return computePairMetricsFromBlocks(blockDiffs)
    }

    private fun computePairMetricsFromBlocks(blockDiffs: DoubleArray): Pair<Double, Float> {
        for (b in 0 until TOTAL_BLOCKS) {
            blockDiffs[b] /= (PIXELS_PER_BLOCK * 3.0)
        }
        blockDiffs.sort()
        var topSum = 0.0
        for (b in (TOTAL_BLOCKS - TOP_ACTIVE_BLOCKS) until TOTAL_BLOCKS) {
            topSum += blockDiffs[b]
        }
        val topMean = topSum / TOP_ACTIVE_BLOCKS

        var lowerMidSum = 0.0
        for (b in 8 until 32) {
            lowerMidSum += blockDiffs[b]
        }
        val lowerMidMean = lowerMidSum / 24.0
        val uniformity = if (topMean > 8.0) (lowerMidMean / topMean).toFloat().coerceIn(0f, 1f) else 0f
        return Pair(topMean, uniformity)
    }

    private fun normalizeActiveMean(activeMean: Double): Float =
        ((activeMean - 5.0) / 43.0).toFloat().coerceIn(0f, 1f)
}
