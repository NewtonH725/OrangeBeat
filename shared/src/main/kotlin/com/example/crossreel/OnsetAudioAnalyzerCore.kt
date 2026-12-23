package com.example.crossreel

import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class AudioSlicePlan(
    val startOffsetMs: Long,
    val effectiveBpm: Int,
    val beatTimestampsMs: List<Long>,
    val energyBuckets: FloatArray,
    val waveformEnvelope: FloatArray = FloatArray(0),
    val dropTimestampsMs: List<Long> = emptyList()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioSlicePlan) return false
        return startOffsetMs == other.startOffsetMs &&
            effectiveBpm == other.effectiveBpm &&
            beatTimestampsMs == other.beatTimestampsMs &&
            energyBuckets.contentEquals(other.energyBuckets) &&
            waveformEnvelope.contentEquals(other.waveformEnvelope) &&
            dropTimestampsMs == other.dropTimestampsMs
    }

    override fun hashCode(): Int {
        var result = startOffsetMs.hashCode()
        result = 31 * result + effectiveBpm
        result = 31 * result + beatTimestampsMs.hashCode()
        result = 31 * result + energyBuckets.contentHashCode()
        result = 31 * result + waveformEnvelope.contentHashCode()
        result = 31 * result + dropTimestampsMs.hashCode()
        return result
    }
}

/**
 * Motore DSP condiviso (Audio Engine v4):
 * - Analisi Dual-Band Onset Flux (Low-Kick 45-150 Hz + Pick/Snare Transient > 1800 Hz)
 * - Best-Window Drop Scanner dinamico sulla durata richiesta
 * - Autocorrelazione BPM Octave-Aware (118..176 BPM) con griglia phase-locked
 * - Curva energetica a 500 ms per guidare i tagli di AiDirectorCore
 */
object OnsetAudioAnalyzerCore {

    const val FRAME_MS = 25
    const val ENERGY_BUCKET_MS = 500L
    private const val FRAMES_PER_BUCKET = 20 // 20 * 25ms = 500ms

    class FeatureAccumulator(
        sampleRate: Int = 44100,
        channelCount: Int = 2
    ) {
        private val safeRate = sampleRate.coerceIn(8000, 192000)
        private val safeChannels = channelCount.coerceIn(1, 8)
        private val samplesPerFrame = max(1, (safeRate * FRAME_MS) / 1000)

        private val a45 = min(0.5, 2.0 * PI * 45.0 / safeRate)
        private val a150 = min(0.5, 2.0 * PI * 150.0 / safeRate)
        private val a1800 = min(0.8, 2.0 * PI * 1800.0 / safeRate)

        private var lpf45 = 0.0
        private var lpf150 = 0.0
        private var lpf1800 = 0.0

        private var sumB = 0.0
        private var sumK = 0.0
        private var sumT = 0.0
        private var sampleCountInFrame = 0

        private var channelAcc = 0.0
        private var channelIdx = 0

        private var pendingLowByte = 0
        private var hasPendingLowByte = false

        private class PrimitiveFloatList(initialCapacity: Int = 2600) {
            private var data = FloatArray(initialCapacity)
            var size: Int = 0
                private set

            fun add(value: Float) {
                if (size == data.size) {
                    data = data.copyOf(data.size * 2)
                }
                data[size++] = value
            }

            fun toFloatArray(): FloatArray = data.copyOf(size)
        }

        private val broadbandList = PrimitiveFloatList(2600)
        private val kickList = PrimitiveFloatList(2600)
        private val transList = PrimitiveFloatList(2600)

        val frameCount: Int get() = broadbandList.size

        internal fun getBroadband(): FloatArray = broadbandList.toFloatArray()
        internal fun getKick(): FloatArray = kickList.toFloatArray()
        internal fun getTrans(): FloatArray = transList.toFloatArray()

        fun feedPcmChunk(bytes: ByteArray, length: Int = bytes.size) {
            val safeLen = length.coerceIn(0, bytes.size)
            var idx = 0
            while (idx < safeLen) {
                if (!hasPendingLowByte) {
                    pendingLowByte = bytes[idx].toInt() and 0xFF
                    hasPendingLowByte = true
                    idx++
                } else {
                    val hi = bytes[idx].toInt() shl 8
                    val s = (hi or pendingLowByte).toShort()
                    hasPendingLowByte = false
                    idx++
                    pushSample(s.toDouble())
                }
            }
        }

        fun feedShortBuffer(shorts: ShortBuffer) {
            while (shorts.hasRemaining()) {
                pushSample(shorts.get().toDouble())
            }
        }

        private fun pushSample(sample: Double) {
            if (safeChannels == 1) {
                processMonoSample(sample)
            } else {
                channelAcc += sample
                channelIdx++
                if (channelIdx >= safeChannels) {
                    processMonoSample(channelAcc / safeChannels)
                    channelAcc = 0.0
                    channelIdx = 0
                }
            }
        }

        private fun processMonoSample(x: Double) {
            sumB += x * x
            lpf45 += a45 * (x - lpf45)
            lpf150 += a150 * (x - lpf150)
            val kick = lpf150 - lpf45
            sumK += kick * kick

            lpf1800 += a1800 * (x - lpf1800)
            val trans = x - lpf1800
            sumT += trans * trans

            sampleCountInFrame++
            if (sampleCountInFrame >= samplesPerFrame) {
                val invN = 1.0 / samplesPerFrame
                broadbandList.add(sqrt(sumB * invN).toFloat())
                kickList.add(sqrt(sumK * invN).toFloat())
                transList.add(sqrt(sumT * invN).toFloat())
                sumB = 0.0
                sumK = 0.0
                sumT = 0.0
                sampleCountInFrame = 0
            }
        }
    }

    fun buildFallbackSlicePlan(nominalBpm: Int, targetDurationMs: Long): AudioSlicePlan {
        val safeNominalBpm = foldToHighOctave(nominalBpm).coerceIn(126, 170)
        val safeTargetMs = targetDurationMs.coerceAtLeast(1000L)
        return fallbackPlan(safeNominalBpm, safeTargetMs)
    }

    fun buildOptimalSlicePlan(
        accumulator: FeatureAccumulator,
        targetDurationMs: Long,
        nominalBpm: Int = 136,
        variationSeed: Int = 0
    ): AudioSlicePlan {
        val safeNominalBpm = foldToHighOctave(nominalBpm).coerceIn(126, 170)
        val safeTargetMs = targetDurationMs.coerceAtLeast(1000L)
        val numFrames = accumulator.frameCount

        if (numFrames < 40) {
            return fallbackPlan(safeNominalBpm, safeTargetMs)
        }

        val broadband = accumulator.getBroadband()
        val kick = accumulator.getKick()
        val trans = accumulator.getTrans()

        // 1. Dual-Band Onset Flux
        val kickFlux = FloatArray(numFrames)
        val transFlux = FloatArray(numFrames)
        for (i in 1 until numFrames) {
            val dk = kick[i] - kick[i - 1]
            val dt = trans[i] - trans[i - 1]
            kickFlux[i] = if (dk > 0f) dk else 0f
            transFlux[i] = if (dt > 0f) dt else 0f
        }

        val k95 = max(1f, percentile(kickFlux, 0.95f))
        val t95 = max(1f, percentile(transFlux, 0.95f))
        val onset = FloatArray(numFrames)
        for (i in 0 until numFrames) {
            val kn = min(2.0f, kickFlux[i] / k95)
            val tn = min(2.0f, transFlux[i] / t95)
            onset[i] = 0.62f * kn + 0.38f * tn
        }

        // 2. Best-Window Drop Scanner
        val targetFrames = ((safeTargetMs / FRAME_MS.toLong()).toInt()).coerceIn(1, numFrames)
        val selectedStartFrame = selectBestWindowStartFrame(
            broadband = broadband,
            onset = onset,
            targetFrames = targetFrames,
            variationSeed = variationSeed
        )

        // Allineamento al primo picco onset nei primi 600ms (24 frame)
        val earlyCheckEnd = min(numFrames, selectedStartFrame + 24)
        var maxEarly = 0f
        for (f in selectedStartFrame until earlyCheckEnd) {
            if (onset[f] > maxEarly) maxEarly = onset[f]
        }
        var alignedStartFrame = selectedStartFrame
        for (f in selectedStartFrame until earlyCheckEnd) {
            if (onset[f] >= maxEarly * 0.70f) {
                alignedStartFrame = f
                break
            }
        }
        val maxValidStartMs = max(0L, (numFrames - targetFrames).toLong() * FRAME_MS.toLong())
        val startOffsetMs = ((alignedStartFrame.toLong() * FRAME_MS.toLong()) - 15L)
            .coerceIn(0L, maxValidStartMs)

        val winStartFrame = (startOffsetMs / FRAME_MS.toLong()).toInt().coerceIn(0, numFrames - 1)
        val winEndFrame = min(numFrames, winStartFrame + targetFrames)

        // 3. Octave-Aware Autocorrelation BPM (118..176 BPM -> lag 13..20 frame)
        val (effectiveBpm, beatPeriodMs) = estimateOctaveAwareBpm(
            onset = onset,
            startFrame = winStartFrame,
            endFrame = winEndFrame,
            nominalBpm = safeNominalBpm
        )

        // 4. Phase-Locked Beat Grid con snap locale sui transienti
        val beats = buildPhaseLockedBeatGrid(
            onset = onset,
            winStartFrame = winStartFrame,
            winEndFrame = winEndFrame,
            targetDurationMs = safeTargetMs,
            beatPeriodMs = beatPeriodMs
        )

        // 5. Energy Buckets a passi di 500ms per AiDirectorCore
        val energyBuckets = computeEnergyBuckets(
            broadband = broadband,
            onset = onset,
            winStartFrame = winStartFrame,
            winEndFrame = winEndFrame,
            targetDurationMs = safeTargetMs
        )

        // 6. Inviluppo forma d'onda ad alta risoluzione (25ms/frame) + Drop Detection reale
        val waveformEnvelope = computeWaveformEnvelope(
            broadband = broadband,
            onset = onset,
            winStartFrame = winStartFrame,
            winEndFrame = winEndFrame
        )
        val dropTimestampsMs = detectDropTimestampsMs(
            broadband = broadband,
            onset = onset,
            winStartFrame = winStartFrame,
            winEndFrame = winEndFrame,
            targetDurationMs = safeTargetMs,
            beats = beats
        )

        return AudioSlicePlan(
            startOffsetMs = startOffsetMs,
            effectiveBpm = effectiveBpm,
            beatTimestampsMs = beats,
            energyBuckets = energyBuckets,
            waveformEnvelope = waveformEnvelope,
            dropTimestampsMs = dropTimestampsMs
        )
    }

    private fun selectBestWindowStartFrame(
        broadband: FloatArray,
        onset: FloatArray,
        targetFrames: Int,
        variationSeed: Int
    ): Int {
        val numFrames = broadband.size
        if (numFrames <= targetFrames + 20) return 0

        // Prefix sums per calcolare medie finestra, attacco 1.5s e blocchi da 1s in O(1) per finestra
        val prefixRms = DoubleArray(numFrames + 1)
        val prefixOnset = DoubleArray(numFrames + 1)
        for (i in 0 until numFrames) {
            prefixRms[i + 1] = prefixRms[i] + broadband[i]
            prefixOnset[i + 1] = prefixOnset[i] + onset[i]
        }

        val maxStart = numFrames - targetFrames
        val step = 10 // 250ms
        val earlyCount = min(60, targetFrames)
        val candidates = ArrayList<Pair<Int, Double>>(maxStart / step + 1)
        var maxScore = Double.NEGATIVE_INFINITY

        var sf = 0
        while (sf <= maxStart) {
            val ef = sf + targetFrames
            val meanRms = (prefixRms[ef] - prefixRms[sf]) / targetFrames
            val meanOnset = (prefixOnset[ef] - prefixOnset[sf]) / targetFrames

            // Controllo attacco nei primi 1.5s (60 frame)
            val earlyRms = (prefixRms[sf + earlyCount] - prefixRms[sf]) / earlyCount
            val introPenalty = if (earlyRms < meanRms * 0.82) 0.35 else 1.0

            // Controllo buchi interni su blocchi da 1s (40 frame)
            var lowSecs = 0
            var secStart = sf
            val lowThreshold = meanRms * 0.58 * 40.0
            while (secStart + 40 <= ef) {
                if ((prefixRms[secStart + 40] - prefixRms[secStart]) < lowThreshold) lowSecs++
                secStart += 40
            }
            val dipPenalty = 1.0 / (1.0 + lowSecs * 0.85)

            val score = meanOnset * sqrt(max(1.0, meanRms)) * introPenalty * dipPenalty
            if (score > maxScore) maxScore = score
            candidates.add(sf to score)
            sf += step
        }

        if (candidates.isEmpty() || maxScore <= 0.0) return 0

        val minSeparationFrames = 140 // 3.5 secondi
        val topThreshold = maxScore * 0.92
        val filtered = ArrayList<Int>()
        for ((startF, score) in candidates.sortedByDescending { it.second }) {
            if (score < topThreshold) break
            if (filtered.none { kotlin.math.abs(it - startF) < minSeparationFrames }) {
                filtered.add(startF)
            }
        }
        if (filtered.isEmpty()) return candidates.maxBy { it.second }.first
        val idx = ((variationSeed % filtered.size) + filtered.size) % filtered.size
        return filtered[idx]
    }

    private fun estimateOctaveAwareBpm(
        onset: FloatArray,
        startFrame: Int,
        endFrame: Int,
        nominalBpm: Int
    ): Pair<Int, Double> {
        val len = endFrame - startFrame
        if (len < 60) {
            return nominalBpm to (60000.0 / nominalBpm.toDouble())
        }

        val minLag = 13 // ~184 BPM
        val maxLag = 21 // ~114 BPM
        val corr = DoubleArray(maxLag + 1)
        val nominalLag = 60000.0 / (nominalBpm.toDouble() * FRAME_MS.toDouble())

        var bestLag = minLag
        var bestWeighted = Double.NEGATIVE_INFINITY

        for (lag in minLag..maxLag) {
            var sum = 0.0
            val count = len - lag
            if (count <= 0) continue
            for (i in 0 until count) {
                sum += onset[startFrame + i] * onset[startFrame + i + lag]
            }
            val rawCorr = sum / count
            corr[lag] = rawCorr

            val dist = lag - nominalLag
            val prior = 1.0 + 0.12 * exp(-(dist * dist) / (2.0 * 1.5 * 1.5))
            val weighted = rawCorr * prior
            if (weighted > bestWeighted) {
                bestWeighted = weighted
                bestLag = lag
            }
        }

        var refinedLag = bestLag.toDouble()
        if (bestLag in (minLag + 1) until maxLag) {
            val y1 = corr[bestLag - 1]
            val y2 = corr[bestLag]
            val y3 = corr[bestLag + 1]
            val denom = y1 - 2.0 * y2 + y3
            if (kotlin.math.abs(denom) > 1e-9) {
                val delta = (0.5 * (y1 - y3) / denom).coerceIn(-0.5, 0.5)
                refinedLag = bestLag + delta
            }
        }

        val rawBpm = 60000.0 / (refinedLag * FRAME_MS.toDouble())
        val effectiveBpm = foldToHighOctave(rawBpm.roundToInt()).coerceIn(118, 176)
        val periodMs = 60000.0 / effectiveBpm.toDouble()
        return effectiveBpm to periodMs
    }

    private fun buildPhaseLockedBeatGrid(
        onset: FloatArray,
        winStartFrame: Int,
        winEndFrame: Int,
        targetDurationMs: Long,
        beatPeriodMs: Double
    ): List<Long> {
        val stepFrames = max(1, (beatPeriodMs / FRAME_MS.toDouble()).roundToInt())
        val winLen = winEndFrame - winStartFrame
        if (winLen <= 4) return generateRegularBeats(60000.0 / beatPeriodMs, targetDurationMs)

        // Trova la fase iniziale ottimale (0 .. stepFrames-1)
        var bestPhase = 0
        var bestPhaseScore = -1.0
        for (phase in 0 until stepFrames) {
            var score = 0.0
            var f = winStartFrame + phase
            while (f < winEndFrame) {
                score += onset[f]
                f += stepFrames
            }
            if (score > bestPhaseScore) {
                bestPhaseScore = score
                bestPhase = phase
            }
        }

        var winMeanOnset = 0.0
        for (f in winStartFrame until winEndFrame) winMeanOnset += onset[f]
        winMeanOnset /= winLen.toDouble()
        val snapThreshold = max(0.15, winMeanOnset * 1.15)

        val beats = ArrayList<Long>((targetDurationMs / beatPeriodMs).toInt() + 4)
        var gridTimeMs = bestPhase.toDouble() * FRAME_MS.toDouble()
        if (gridTimeMs > beatPeriodMs * 0.5) {
            beats.add(0L)
        }

        while (gridTimeMs <= targetDurationMs.toDouble()) {
            val centerFrame = winStartFrame + (gridTimeMs / FRAME_MS.toDouble()).roundToInt()
            var snappedTimeMs = gridTimeMs.roundToLong()

            // Snap al massimo locale entro ±50ms (±2 frame)
            var bestLocal = -1f
            var bestLocalFrame = centerFrame
            for (f in max(winStartFrame, centerFrame - 2)..min(winEndFrame - 1, centerFrame + 2)) {
                if (onset[f] > bestLocal) {
                    bestLocal = onset[f]
                    bestLocalFrame = f
                }
            }
            if (bestLocal >= snapThreshold) {
                snappedTimeMs = ((bestLocalFrame - winStartFrame).toLong() * FRAME_MS.toLong())
            }

            val safeT = snappedTimeMs.coerceIn(0L, targetDurationMs)
            if (beats.isEmpty() || safeT - beats.last() >= 180L) {
                beats.add(safeT)
            }
            gridTimeMs += beatPeriodMs
        }

        if (beats.isEmpty()) beats.add(0L)
        return beats
    }

    private fun computeEnergyBuckets(
        broadband: FloatArray,
        onset: FloatArray,
        winStartFrame: Int,
        winEndFrame: Int,
        targetDurationMs: Long
    ): FloatArray {
        val bucketCount = max(1, ((targetDurationMs + ENERGY_BUCKET_MS - 1L) / ENERGY_BUCKET_MS).toInt())
        val rawScores = FloatArray(bucketCount)
        var minVal = Float.MAX_VALUE
        var maxVal = Float.MIN_VALUE

        for (b in 0 until bucketCount) {
            val fStart = (winStartFrame + b * FRAMES_PER_BUCKET).coerceAtMost(winEndFrame - 1)
            val fEnd = (fStart + FRAMES_PER_BUCKET).coerceAtMost(winEndFrame)
            var sumRms = 0f
            var sumOnset = 0f
            val count = max(1, fEnd - fStart)
            for (f in fStart until fEnd) {
                sumRms += broadband[f]
                sumOnset += onset[f]
            }
            val avgRms = sumRms / count
            val avgOnset = sumOnset / count
            val score = (0.55f * (avgRms / 8000f).coerceIn(0f, 1.5f)) + (0.45f * avgOnset.coerceIn(0f, 1.5f))
            rawScores[b] = score
            if (score < minVal) minVal = score
            if (score > maxVal) maxVal = score
        }

        val span = maxVal - minVal
        val normalized = FloatArray(bucketCount)
        for (b in 0 until bucketCount) {
            normalized[b] = if (span < 0.05f) {
                0.85f
            } else {
                val rel = (rawScores[b] - minVal) / span
                (0.35f + 0.65f * rel).coerceIn(0f, 1f)
            }
        }
        return normalized
    }

    private fun computeWaveformEnvelope(
        broadband: FloatArray,
        onset: FloatArray,
        winStartFrame: Int,
        winEndFrame: Int
    ): FloatArray {
        val count = max(1, winEndFrame - winStartFrame)
        val raw = FloatArray(count)
        for (i in 0 until count) {
            val f = (winStartFrame + i).coerceIn(0, broadband.lastIndex)
            raw[i] = (0.62f * broadband[f]) + (0.38f * onset[f] * 5500f)
        }
        val refPeak = percentile(raw, 0.98f).coerceAtLeast(1f)
        val env = FloatArray(count)
        for (i in 0 until count) {
            env[i] = (raw[i] / refPeak).coerceIn(0.06f, 1.0f)
        }
        return env
    }

    private fun detectDropTimestampsMs(
        broadband: FloatArray,
        onset: FloatArray,
        winStartFrame: Int,
        winEndFrame: Int,
        targetDurationMs: Long,
        beats: List<Long>
    ): List<Long> {
        val winLen = winEndFrame - winStartFrame
        if (winLen < 48 || targetDurationMs <= 0L) {
            return if (targetDurationMs > 0L) listOf((targetDurationMs * 0.35).roundToLong()) else emptyList()
        }

        val scanStart = winStartFrame + 16
        val scanEnd = winEndFrame - 24
        if (scanEnd <= scanStart) {
            return listOf((targetDurationMs * 0.35).roundToLong())
        }

        val scores = FloatArray(winLen)
        var maxScore = 0f
        for (f in scanStart..scanEnd) {
            val preStart = max(winStartFrame, f - 40)
            var preSum = 0f
            for (k in preStart until f) preSum += broadband[k]
            val preAvg = preSum / max(1, f - preStart)

            val postEnd = min(winEndFrame, f + 60)
            var postSum = 0f
            for (k in f until postEnd) postSum += broadband[k]
            val postAvg = postSum / max(1, postEnd - f)

            val ratio = (postAvg - preAvg) / max(1f, preAvg)
            val s = if (postAvg > preAvg * 1.15f) {
                ratio.coerceAtLeast(0f) * (1f + onset[f].coerceIn(0f, 3f) * 0.6f)
            } else {
                0f
            }
            scores[f - winStartFrame] = s
            if (s > maxScore) maxScore = s
        }

        val rawDrops = ArrayList<Long>(2)
        if (maxScore > 0.18f) {
            // Seleziona fino a 2 picchi di drop distanziati di almeno 3500ms
            val candidates = ArrayList<Pair<Int, Float>>()
            for (i in 1 until winLen - 1) {
                val sc = scores[i]
                if (sc > maxScore * 0.55f && sc >= scores[i - 1] && sc >= scores[i + 1]) {
                    candidates.add(i to sc)
                }
            }
            candidates.sortByDescending { it.second }
            for ((idx, _) in candidates) {
                val tMs = (idx.toLong() * FRAME_MS.toLong()).coerceIn(0L, targetDurationMs)
                val snapped = snapDropToBeat(tMs, beats, 260L).coerceIn(0L, targetDurationMs)
                if (rawDrops.none { kotlin.math.abs(it - snapped) < 3500L }) {
                    rawDrops.add(snapped)
                    if (rawDrops.size >= 2) break
                }
            }
        }

        if (rawDrops.isEmpty()) {
            // Fallback: picco transiente ad alta energia nella fascia 15%..85%
            val fMin = winStartFrame + (winLen * 0.15f).toInt()
            val fMax = (winStartFrame + (winLen * 0.85f).toInt()).coerceAtLeast(fMin)
            var bestFrame = fMin
            var bestEnergy = -1f
            for (f in fMin..min(winEndFrame - 1, fMax)) {
                val e = broadband[f] * (1f + onset[f].coerceIn(0f, 3f) * 0.5f)
                if (e > bestEnergy) {
                    bestEnergy = e
                    bestFrame = f
                }
            }
            val tMs = ((bestFrame - winStartFrame).toLong() * FRAME_MS.toLong()).coerceIn(0L, targetDurationMs)
            rawDrops.add(snapDropToBeat(tMs, beats, 260L).coerceIn(0L, targetDurationMs))
        }

        rawDrops.sort()
        return rawDrops
    }

    private fun snapDropToBeat(timeMs: Long, beats: List<Long>, toleranceMs: Long): Long {
        if (beats.isEmpty()) return timeMs
        var bestBeat = timeMs
        var bestDist = Long.MAX_VALUE
        for (b in beats) {
            val d = kotlin.math.abs(b - timeMs)
            if (d <= toleranceMs && d < bestDist) {
                bestDist = d
                bestBeat = b
            }
        }
        return bestBeat
    }

    private fun foldToHighOctave(bpm: Int): Int {
        var b = bpm
        if (b <= 0) return 136
        while (b < 118) b *= 2
        while (b > 176) b /= 2
        return b
    }

    private fun percentile(values: FloatArray, p: Float): Float {
        if (values.isEmpty()) return 1f
        val sorted = values.copyOf()
        sorted.sort()
        val idx = (sorted.size * p).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }

    fun generateRegularBeats(bpm: Double, durationMs: Long): List<Long> {
        val safeBpm = if (bpm <= 0.0) 136.0 else bpm
        val intervalMs = (60000.0 / safeBpm).toLong().coerceAtLeast(180L)
        val beats = ArrayList<Long>((durationMs / intervalMs).toInt() + 2)
        var current = 0L
        while (current < durationMs && beats.size < 10000) {
            beats.add(current)
            current += intervalMs
        }
        if (beats.isEmpty()) beats.add(0L)
        return beats
    }

    private fun fallbackPlan(bpm: Int, targetDurationMs: Long): AudioSlicePlan {
        val beats = generateRegularBeats(bpm.toDouble(), targetDurationMs)
        val bucketsCount = max(1, ((targetDurationMs + ENERGY_BUCKET_MS - 1L) / ENERGY_BUCKET_MS).toInt())
        val buckets = FloatArray(bucketsCount) { 0.85f }
        val envCount = max(1, (targetDurationMs / FRAME_MS.toLong()).toInt())
        val beatIntervalFrames = max(4, ((60_000.0 / bpm.coerceAtLeast(60)) / FRAME_MS).roundToInt())
        val env = FloatArray(envCount) { idx ->
            val phase = (idx % beatIntervalFrames).toFloat() / beatIntervalFrames.toFloat()
            (0.28f + 0.68f * exp(-phase * 3.8f)).coerceIn(0.10f, 1.0f)
        }
        val dropMs = if (targetDurationMs > 0L) {
            listOf(snapDropToBeat((targetDurationMs * 0.35).roundToLong(), beats, 260L))
        } else {
            emptyList()
        }
        return AudioSlicePlan(
            startOffsetMs = 0L,
            effectiveBpm = bpm,
            beatTimestampsMs = beats,
            energyBuckets = buckets,
            waveformEnvelope = env,
            dropTimestampsMs = dropMs
        )
    }
}
