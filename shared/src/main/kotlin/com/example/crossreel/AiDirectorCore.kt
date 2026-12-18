package com.example.crossreel

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong
import kotlin.random.Random

data class EditClipPlan(
    val videoIndex: Int,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val speed: Double,
    val section: String,
    val audioVolume: Float = 0f,
    val flashOverride: Boolean? = null,
    val kenBurnsOverride: Boolean? = null
)

data class SharedVideoMetadata(
    val id: String,
    val durationMs: Long,
    val motionScore: Float = 0f,
    val actionPeaks: List<Long> = emptyList(),
    val motionTimeline: List<MotionTimelineSample> = emptyList(),
    val subjectPresenceTimestampsMs: List<Long>? = null,
    val poseSampledTimestampsMs: List<Long>? = null
)

class AiDirectorCore(
    private val referenceProfile: ReferenceDirectorProfile = ReferenceDirectorProfile.DEFAULT
) {

    companion object {
        const val MIN_IMPORT_CLIP_DURATION_MS = 1500L
        private const val BIN_SIZE_MS = 100L
        private const val MIN_CUT_TIMELINE_MS = 380L
        private const val MIN_SOURCE_SPAN_MS = 260L

        private const val LONG_CLIP_THRESHOLD_MS = 12_000L
        private const val TARGET_VIRTUAL_SCENE_MS = 9_000L
        private const val MIN_VIRTUAL_SCENE_MS = 5_500L
        private const val MAX_VIRTUAL_SCENE_MS = 11_500L

        private const val DEAD_MOTION_THRESHOLD = 0.008f
        private const val CALM_ALIVE_MAX_SCORE = 0.40f
        private const val REGIME_JUMP_THRESHOLD = 0.14f

        private const val MIN_CALM_CUT_TIMELINE_MS = 1550L
        private const val MAX_CALM_CUT_TIMELINE_MS = 2550L

        fun computeUsableBounds(durationMs: Long): LongRange {
            if (durationMs <= 0L) return 0L..0L
            val margin = minOf((durationMs * 0.05f).toLong(), 500L)
            val uStart = margin
            val uEnd = durationMs - margin
            return if (uEnd - uStart >= 1500L) (uStart..uEnd) else (0L..durationMs)
        }

        fun computeUsableDurationMs(durationMs: Long): Long {
            val bounds = computeUsableBounds(durationMs)
            return (bounds.last - bounds.first).coerceAtLeast(0L)
        }

        fun toJsonString(clips: List<EditClipPlan>): String {
            val sb = StringBuilder(clips.size * 96 + 2)
            sb.append('[')
            clips.forEachIndexed { index, clip ->
                if (index > 0) sb.append(',')
                sb.append('{')
                sb.append("\"videoIndex\":").append(clip.videoIndex).append(',')
                sb.append("\"startTimeMs\":").append(clip.startTimeMs).append(',')
                sb.append("\"endTimeMs\":").append(clip.endTimeMs).append(',')
                sb.append("\"speed\":").append(clip.speed).append(',')
                sb.append("\"section\":\"").append(clip.section).append('"')
                sb.append(",\"audioVolume\":").append(clip.audioVolume)
                if (clip.flashOverride != null) {
                    sb.append(",\"flashOverride\":").append(clip.flashOverride)
                }
                if (clip.kenBurnsOverride != null) {
                    sb.append(",\"kenBurnsOverride\":").append(clip.kenBurnsOverride)
                }
                sb.append('}')
            }
            sb.append(']')
            return sb.toString()
        }
    }

    enum class MusicSection(val startPct: Float, val endPct: Float) {
        INTRO(0.00f, 0.15f),
        BUILDUP(0.15f, 0.35f),
        DROP(0.35f, 0.60f),
        BREAKDOWN(0.60f, 0.75f),
        CLIMAX(0.75f, 1.00f)
    }

    private data class VirtualScene(
        val sceneIdx: Int,
        val parentVideoIdx: Int,
        val rangeStartMs: Long,
        val rangeEndMs: Long,
        val motionScore: Float,
        val isDeadStatic: Boolean,
        val isAliveCalm: Boolean,
        val actionPeaks: List<Long>,
        val timelineSamples: List<MotionTimelineSample>,
        val isSubjectlessShake: Boolean = false,
        val subjectTimestampsMs: List<Long> = emptyList(),
        val noSubjectTimestampsMs: List<Long> = emptyList()
    ) {
        val durationMs: Long get() = (rangeEndMs - rangeStartMs).coerceAtLeast(1L)
        val isAvoidableError: Boolean get() = isDeadStatic || isSubjectlessShake
    }

    private fun buildVirtualScenes(videos: List<SharedVideoMetadata>): List<VirtualScene> {
        val scenes = ArrayList<VirtualScene>(videos.size * 2)

        for (parentIdx in videos.indices) {
            val video = videos[parentIdx]
            val bounds = computeUsableBounds(video.durationMs)
            val usableSpan = (bounds.last - bounds.first).coerceAtLeast(1L)
            val sortedTimeline = video.motionTimeline.sortedBy { it.timeMs }
            val poseSampledAll = video.poseSampledTimestampsMs?.sorted().orEmpty()
            val subjectSet = video.subjectPresenceTimestampsMs.orEmpty().toSet()

            val subRanges: List<LongRange> = if (video.durationMs <= LONG_CLIP_THRESHOLD_MS || usableSpan < MIN_VIRTUAL_SCENE_MS * 2L) {
                listOf(bounds)
            } else {
                splitLongClipIntoSubRanges(bounds, sortedTimeline)
            }

            for (range in subRanges) {
                val rStart = range.first
                val rEnd = range.last.coerceAtLeast(rStart + 1L)
                val samplesInScene = sortedTimeline.filter { it.timeMs in rStart..rEnd }
                val rawLocalScore = computeLocalMotionScore(
                    samplesInScene = samplesInScene,
                    fullTimeline = sortedTimeline,
                    centerMs = (rStart + rEnd) / 2L,
                    fallbackScore = video.motionScore
                )

                val subjectInScene: List<Long>
                val noSubjectInScene: List<Long>
                val isSubjectlessShake: Boolean

                if (poseSampledAll.isNotEmpty()) {
                    val sampledInScene = poseSampledAll.filter { it in rStart..rEnd }
                    subjectInScene = sampledInScene.filter { it in subjectSet }
                    noSubjectInScene = sampledInScene.filter { it !in subjectSet }
                    isSubjectlessShake = sampledInScene.size >= 2 && subjectInScene.isEmpty() && rawLocalScore >= 0.18f
                } else {
                    val meanUniformity = if (samplesInScene.isNotEmpty()) {
                        samplesInScene.map { it.panUniformity }.average().toFloat()
                    } else {
                        0f
                    }
                    isSubjectlessShake = samplesInScene.size >= 2 && rawLocalScore >= 0.68f && meanUniformity >= 0.84f
                    noSubjectInScene = samplesInScene.filter { it.score >= 0.68f && it.panUniformity >= 0.85f }.map { it.timeMs }
                    subjectInScene = samplesInScene.filter { !(it.score >= 0.68f && it.panUniformity >= 0.85f) }.map { it.timeMs }
                }

                val effectiveLocalScore = if (subjectInScene.isNotEmpty() && noSubjectInScene.isNotEmpty() && samplesInScene.isNotEmpty()) {
                    val cleanSamples = samplesInScene.filter { sample ->
                        !isSampleInNoSubjectZone(sample.timeMs, subjectInScene, noSubjectInScene)
                    }
                    if (cleanSamples.isNotEmpty()) {
                        computeLocalMotionScore(
                            samplesInScene = cleanSamples,
                            fullTimeline = sortedTimeline,
                            centerMs = (rStart + rEnd) / 2L,
                            fallbackScore = rawLocalScore
                        )
                    } else {
                        rawLocalScore
                    }
                } else {
                    rawLocalScore
                }

                val rawPeaks = if (effectiveLocalScore < 0.32f) {
                    emptyList()
                } else {
                    video.actionPeaks.filter { it in (rStart + 150L)..(rEnd - 150L) }
                }
                val filteredPeaks = if (noSubjectInScene.isNotEmpty()) {
                    rawPeaks.filter { peak ->
                        !isSampleInNoSubjectZone(peak, subjectInScene, noSubjectInScene)
                    }
                } else {
                    rawPeaks
                }

                val isDead = subjectInScene.isEmpty() && effectiveLocalScore < DEAD_MOTION_THRESHOLD
                scenes.add(
                    VirtualScene(
                        sceneIdx = scenes.size,
                        parentVideoIdx = parentIdx,
                        rangeStartMs = rStart,
                        rangeEndMs = rEnd,
                        motionScore = effectiveLocalScore,
                        isDeadStatic = isDead,
                        isAliveCalm = !isDead && !isSubjectlessShake && effectiveLocalScore <= CALM_ALIVE_MAX_SCORE,
                        actionPeaks = filteredPeaks,
                        timelineSamples = samplesInScene.ifEmpty { sortedTimeline },
                        isSubjectlessShake = isSubjectlessShake,
                        subjectTimestampsMs = subjectInScene,
                        noSubjectTimestampsMs = noSubjectInScene
                    )
                )
            }
        }

        return scenes
    }

    private fun isSampleInNoSubjectZone(
        timeMs: Long,
        subjectTimestampsMs: List<Long>,
        noSubjectTimestampsMs: List<Long>
    ): Boolean {
        if (noSubjectTimestampsMs.isEmpty()) return false
        val nearNoSubject = noSubjectTimestampsMs.any { abs(it - timeMs) <= 850L }
        if (!nearNoSubject) return false
        val nearSubject = subjectTimestampsMs.any { abs(it - timeMs) <= 850L }
        return !nearSubject
    }

    private fun splitLongClipIntoSubRanges(
        bounds: LongRange,
        timeline: List<MotionTimelineSample>
    ): List<LongRange> {
        val totalSpan = bounds.last - bounds.first
        if (timeline.size < 3) {
            val parts = ((totalSpan + TARGET_VIRTUAL_SCENE_MS / 2L) / TARGET_VIRTUAL_SCENE_MS).toInt().coerceAtLeast(2)
            return splitUniformly(bounds.first, bounds.last, parts)
        }

        val ranges = mutableListOf<LongRange>()
        var cur = bounds.first

        while (bounds.last - cur > MAX_VIRTUAL_SCENE_MS) {
            val winStart = cur + MIN_VIRTUAL_SCENE_MS
            val winEnd = minOf(cur + MAX_VIRTUAL_SCENE_MS, bounds.last - MIN_VIRTUAL_SCENE_MS)
            var bestCut = -1L
            var bestJump = 0f

            if (winEnd >= winStart) {
                for (i in 1 until timeline.size) {
                    val boundaryMs = (timeline[i - 1].timeMs + timeline[i].timeMs) / 2L
                    if (boundaryMs in winStart..winEnd) {
                        val leftStart = (i - 2).coerceAtLeast(0)
                        val rightEnd = (i + 1).coerceAtMost(timeline.lastIndex)
                        var leftSum = 0f
                        var leftCount = 0
                        for (j in leftStart until i) {
                            leftSum += timeline[j].score
                            leftCount++
                        }
                        var rightSum = 0f
                        var rightCount = 0
                        for (j in i..rightEnd) {
                            rightSum += timeline[j].score
                            rightCount++
                        }
                        val leftMean = if (leftCount > 0) leftSum / leftCount else 0f
                        val rightMean = if (rightCount > 0) rightSum / rightCount else 0f
                        val jump = abs(leftMean - rightMean)
                        if (jump > bestJump) {
                            bestJump = jump
                            bestCut = boundaryMs
                        }
                    }
                }
            }

            val nextCut = if (bestCut > cur && bestJump >= REGIME_JUMP_THRESHOLD) {
                bestCut
            } else {
                val remainingSpan = bounds.last - cur
                val remainingParts = ceil(remainingSpan.toDouble() / TARGET_VIRTUAL_SCENE_MS.toDouble()).toInt().coerceAtLeast(2)
                (cur + remainingSpan / remainingParts).coerceIn(cur + MIN_VIRTUAL_SCENE_MS, bounds.last - MIN_VIRTUAL_SCENE_MS)
            }

            ranges.add(cur..nextCut)
            cur = nextCut
        }

        if (bounds.last > cur) {
            ranges.add(cur..bounds.last)
        }
        return ranges.ifEmpty { listOf(bounds) }
    }

    private fun splitUniformly(startMs: Long, endMs: Long, parts: Int): List<LongRange> {
        val safeParts = parts.coerceAtLeast(1)
        val span = (endMs - startMs).coerceAtLeast(1L)
        val result = ArrayList<LongRange>(safeParts)
        for (i in 0 until safeParts) {
            val s = startMs + (span * i) / safeParts
            val e = if (i == safeParts - 1) endMs else startMs + (span * (i + 1)) / safeParts
            result.add(s..e)
        }
        return result
    }

    private fun computeLocalMotionScore(
        samplesInScene: List<MotionTimelineSample>,
        fullTimeline: List<MotionTimelineSample>,
        centerMs: Long,
        fallbackScore: Float
    ): Float {
        if (samplesInScene.isNotEmpty()) {
            var sum = 0f
            for (s in samplesInScene) sum += s.score
            return (sum / samplesInScene.size).coerceIn(0f, 1f)
        }
        if (fullTimeline.isNotEmpty()) {
            return fullTimeline.minBy { abs(it.timeMs - centerMs) }.score.coerceIn(0f, 1f)
        }
        return fallbackScore.coerceIn(0f, 1f)
    }

    private fun computeMedianEnergy(buckets: FloatArray): Float {
        if (buckets.isEmpty()) return 0.80f
        val sorted = buckets.copyOf()
        sorted.sort()
        return sorted[sorted.size / 2]
    }

    private fun resolveDynamicSection(
        currentTimelineMs: Long,
        targetMs: Long,
        targetDurationSec: Int,
        cutCounter: Int,
        audioEnergyBuckets: FloatArray,
        medianAudioEnergy: Float,
        directorStyle: DirectorStyle,
        hasCalmScenes: Boolean,
        calmSceneCount: Int,
        hasEmittedCalmCut: Boolean,
        msSinceLastCalmCut: Long,
        consecutiveCalmCuts: Int
    ): MusicSection {
        val progress = if (targetMs > 0L) (currentTimelineMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f) else 0f
        val remainingTimelineMs = targetMs - currentTimelineMs

        // Hook iniziale sempre incisivo sul primo taglio
        if (cutCounter == 0) return MusicSection.DROP
        val climaxThreshold = if (directorStyle == DirectorStyle.REFERENCE) referenceProfile.climaxStartProgress else 0.78f
        if (progress >= climaxThreshold) return MusicSection.CLIMAX

        val bucketIdx = (currentTimelineMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()
        val energy = if (audioEnergyBuckets.isNotEmpty()) {
            audioEnergyBuckets[bucketIdx.coerceIn(0, audioEnergyBuckets.lastIndex)]
        } else {
            0.80f
        }

        if (directorStyle == DirectorStyle.ADRENALINE) {
            return when {
                energy < 0.40f -> MusicSection.BREAKDOWN
                energy >= 0.68f -> MusicSection.DROP
                else -> MusicSection.BUILDUP
            }
        }

        if (directorStyle == DirectorStyle.REFERENCE) {
            if (hasCalmScenes && remainingTimelineMs >= 2200L) {
                if (referenceProfile.enableIntroWindowOnLongReels &&
                    targetDurationSec >= 20 &&
                    !hasEmittedCalmCut &&
                    currentTimelineMs in 1800L..4800L
                ) {
                    return MusicSection.INTRO
                }

                val calmCadenceMs = when {
                    targetDurationSec >= 40 -> referenceProfile.calmCadenceLongMs
                    targetDurationSec >= 25 -> referenceProfile.calmCadenceMediumMs
                    else -> referenceProfile.calmCadenceShortMs
                }
                val maxCalmStreak = if (targetDurationSec >= 35 && calmSceneCount >= 2) 2 else 1
                val relativeDip = energy <= (medianAudioEnergy - 0.10f).coerceAtLeast(0.52f)

                if (consecutiveCalmCuts == 0 && (msSinceLastCalmCut >= calmCadenceMs || (msSinceLastCalmCut >= 4_500L && relativeDip))) {
                    return MusicSection.BREAKDOWN
                }
                if (consecutiveCalmCuts in 1 until maxCalmStreak && relativeDip && energy < 0.62f) {
                    return MusicSection.BREAKDOWN
                }
            }

            return when {
                energy < referenceProfile.breakdownEnergyMax -> MusicSection.BREAKDOWN
                energy >= referenceProfile.dropEnergyMin -> MusicSection.DROP
                else -> MusicSection.BUILDUP
            }
        }

        // Modalità BALANCED: Wave Pacing con finestre INTRO e BREAKDOWN per valorizzare scene calme/ritmiche
        if (hasCalmScenes && remainingTimelineMs >= 2200L) {
            // Breve finestra INTRO subito dopo l'hook nei reel >= 20s
            if (targetDurationSec >= 20 && !hasEmittedCalmCut && currentTimelineMs in 1800L..4800L) {
                return MusicSection.INTRO
            }

            val calmCadenceMs = when {
                targetDurationSec >= 40 -> 9_000L
                targetDurationSec >= 25 -> 8_000L
                else -> 6_800L
            }
            val maxCalmStreak = if (targetDurationSec >= 35 && calmSceneCount >= 2) 2 else 1
            val relativeDip = energy <= (medianAudioEnergy - 0.10f).coerceAtLeast(0.52f)

            if (consecutiveCalmCuts == 0 && (msSinceLastCalmCut >= calmCadenceMs || (msSinceLastCalmCut >= 4_500L && relativeDip))) {
                return MusicSection.BREAKDOWN
            }
            if (consecutiveCalmCuts in 1 until maxCalmStreak && relativeDip && energy < 0.62f) {
                return MusicSection.BREAKDOWN
            }
        }

        return when {
            energy < 0.45f -> MusicSection.BREAKDOWN
            energy >= 0.72f -> MusicSection.DROP
            else -> MusicSection.BUILDUP
        }
    }

    private fun getRhythmPattern(
        section: MusicSection,
        isLongReel: Boolean,
        inFinalBurst: Boolean,
        isVeryScarceFootage: Boolean,
        directorStyle: DirectorStyle = DirectorStyle.BALANCED
    ): List<Int> {
        val basePattern = if (directorStyle == DirectorStyle.REFERENCE) {
            when (section) {
                MusicSection.INTRO -> referenceProfile.introPattern
                MusicSection.BUILDUP -> referenceProfile.buildupPattern
                MusicSection.DROP -> if (isLongReel) referenceProfile.dropPatternLong else referenceProfile.dropPatternShort
                MusicSection.BREAKDOWN -> referenceProfile.breakdownPattern
                MusicSection.CLIMAX -> if (isLongReel && inFinalBurst) {
                    referenceProfile.climaxFinalBurstPattern
                } else {
                    referenceProfile.climaxPattern
                }
            }.ifEmpty { listOf(2, 2, 1, 1) }
        } else {
            when (section) {
                MusicSection.INTRO -> listOf(2, 2, 2, 1)
                MusicSection.BUILDUP -> listOf(2, 2, 2, 1, 2, 1)
                MusicSection.DROP -> if (isLongReel) {
                    listOf(2, 2, 1, 1, 2, 2, 1, 1)
                } else {
                    listOf(2, 1, 1, 2, 2, 1, 1)
                }
                MusicSection.BREAKDOWN -> listOf(4, 2, 4)
                MusicSection.CLIMAX -> if (isLongReel) {
                    if (inFinalBurst) {
                        listOf(1, 1, 2, 1, 1, 2)
                    } else {
                        listOf(2, 1, 2, 1, 1, 2)
                    }
                } else {
                    listOf(1, 1, 2, 1, 1, 2)
                }
            }
        }

        if (isVeryScarceFootage && !inFinalBurst) {
            return basePattern.map { beats ->
                when {
                    beats <= 1 -> 2
                    beats == 2 && (section == MusicSection.BREAKDOWN || section == MusicSection.BUILDUP) -> 4
                    else -> beats
                }
            }
        }
        return basePattern
    }

    fun generateEditPlan(
        videos: List<SharedVideoMetadata>,
        beatTimestamps: List<Long>,
        targetDurationSec: Int,
        audioEnergyBuckets: FloatArray = FloatArray(0),
        @Suppress("UNUSED_PARAMETER") effectiveBpm: Int = 136,
        directorStyle: DirectorStyle = DirectorStyle.BALANCED
    ): List<EditClipPlan> {
        val plan = mutableListOf<EditClipPlan>()
        var currentTimelineMs = 0L
        val targetMs = targetDurationSec * 1000L
        val totalBeats = beatTimestamps.size

        if (videos.isEmpty() || beatTimestamps.isEmpty() || targetMs <= 0L) return emptyList()

        val scenes = buildVirtualScenes(videos)
        if (scenes.isEmpty()) return emptyList()

        val sceneCount = scenes.size
        val isLongReel = targetDurationSec > 30

        val usageBins = Array(videos.size) { idx ->
            val binCount = maxOf(1, ((videos[idx].durationMs + BIN_SIZE_MS - 1L) / BIN_SIZE_MS).toInt())
            IntArray(binCount) { 0 }
        }
        val lastSceneStartMs = LongArray(sceneCount) { -1L }

        val totalUsableMs = scenes.sumOf { it.durationMs }
        val coverageRatio = totalUsableMs.toFloat() / targetMs.toFloat()
        val isScarceFootage = coverageRatio < 1.10f
        val isVeryScarceFootage = coverageRatio < 0.70f

        val sceneMotionRank = computeNormalizedMotionScores(scenes)
        val hasCleanSubjectScenes = scenes.any { !it.isDeadStatic && !it.isSubjectlessShake }
        val calmSceneCount = scenes.indices.count { idx ->
            !scenes[idx].isDeadStatic &&
                (!hasCleanSubjectScenes || !scenes[idx].isSubjectlessShake) &&
                (scenes[idx].isAliveCalm || sceneMotionRank[idx] <= 0.42f)
        }
        val hasCalmScenes = sceneCount >= 2 && calmSceneCount > 0
        val hasNonDeadScenes = scenes.any { !it.isDeadStatic }
        val medianAudioEnergy = computeMedianEnergy(audioEnergyBuckets)

        val parentAppearances = IntArray(videos.size) { 0 }
        val validParentVideos: Set<Int> = scenes
            .filter { (!hasNonDeadScenes || !it.isDeadStatic) && (!hasCleanSubjectScenes || !it.isSubjectlessShake) }
            .mapTo(HashSet()) { it.parentVideoIdx }
            .ifEmpty { videos.indices.toSet() }
        val validParentCount = validParentVideos.size

        val fullCooldownSize = when {
            sceneCount <= 1 -> 0
            sceneCount == 2 -> 1
            sceneCount == 3 -> 2
            sceneCount == 4 -> 2
            else -> minOf(sceneCount - 2, maxOf(3, (sceneCount * 2) / 3))
        }
        val recentSceneCooldownQueue = ArrayDeque<Int>()

        fun getFreshUnseenMs(sceneIdx: Int): Long {
            val scene = scenes[sceneIdx]
            val bins = usageBins[scene.parentVideoIdx]
            val bStart = (scene.rangeStartMs / BIN_SIZE_MS).toInt().coerceIn(0, bins.lastIndex)
            val bEnd = ((scene.rangeEndMs - 1L).coerceAtLeast(scene.rangeStartMs) / BIN_SIZE_MS).toInt().coerceIn(bStart, bins.lastIndex)
            var unseenBins = 0
            for (b in bStart..bEnd) {
                if (bins[b] == 0) unseenBins++
            }
            return unseenBins * BIN_SIZE_MS
        }

        fun getAverageUtilization(sceneIdx: Int): Float {
            val scene = scenes[sceneIdx]
            val bins = usageBins[scene.parentVideoIdx]
            val bStart = (scene.rangeStartMs / BIN_SIZE_MS).toInt().coerceIn(0, bins.lastIndex)
            val bEnd = ((scene.rangeEndMs - 1L).coerceAtLeast(scene.rangeStartMs) / BIN_SIZE_MS).toInt().coerceIn(bStart, bins.lastIndex)
            val count = (bEnd - bStart + 1).coerceAtLeast(1)
            var sum = 0
            for (b in bStart..bEnd) {
                sum += bins[b]
            }
            return sum.toFloat() / count.toFloat()
        }

        fun markSegmentUsed(parentVideoIdx: Int, sceneIdx: Int, startMs: Long, endMs: Long) {
            val bins = usageBins[parentVideoIdx]
            val bStart = (startMs / BIN_SIZE_MS).toInt().coerceIn(0, bins.lastIndex)
            val bEnd = ((endMs - 1L).coerceAtLeast(startMs) / BIN_SIZE_MS).toInt().coerceIn(bStart, bins.lastIndex)
            for (b in bStart..bEnd) {
                bins[b]++
            }
            lastSceneStartMs[sceneIdx] = startMs
        }

        fun getWindowUsageStats(parentVideoIdx: Int, startMs: Long, endMs: Long): Float {
            val bins = usageBins[parentVideoIdx]
            val bStart = (startMs / BIN_SIZE_MS).toInt().coerceIn(0, bins.lastIndex)
            val bEnd = ((endMs - 1L).coerceAtLeast(startMs) / BIN_SIZE_MS).toInt().coerceIn(bStart, bins.lastIndex)
            val count = (bEnd - bStart + 1).coerceAtLeast(1)
            var sum = 0
            for (b in bStart..bEnd) {
                sum += bins[b]
            }
            return sum.toFloat() / count.toFloat()
        }

        var beatIdx = 0
        var cutCounter = 0
        var lastParentVideoIdx = -1
        var hasEmittedCalmCut = false
        var msSinceLastCalmCut = 0L
        var consecutiveCalmCuts = 0
        var lastCutWasSpeedRamp = false
        var consecutiveSlowMoCuts = 0
        var cutsSinceLastSlowEffect = 0

        val sectionRhythmIdx = mutableMapOf<MusicSection, Int>()
        var currentSection: MusicSection? = null
        var enteredFinalBurst = false

        while (targetMs - currentTimelineMs >= 150L) {
            while (beatIdx < totalBeats - 1 && beatTimestamps[beatIdx] < currentTimelineMs + 180L) {
                beatIdx++
            }

            val remainingTimelineMs = targetMs - currentTimelineMs
            val section = resolveDynamicSection(
                currentTimelineMs = currentTimelineMs,
                targetMs = targetMs,
                targetDurationSec = targetDurationSec,
                cutCounter = cutCounter,
                audioEnergyBuckets = audioEnergyBuckets,
                medianAudioEnergy = medianAudioEnergy,
                directorStyle = directorStyle,
                hasCalmScenes = hasCalmScenes,
                calmSceneCount = calmSceneCount,
                hasEmittedCalmCut = hasEmittedCalmCut,
                msSinceLastCalmCut = msSinceLastCalmCut,
                consecutiveCalmCuts = consecutiveCalmCuts
            )

            val inFinalBurst = isLongReel &&
                section == MusicSection.CLIMAX &&
                remainingTimelineMs in 1801L..7300L

            if (section != currentSection || (inFinalBurst && !enteredFinalBurst)) {
                currentSection = section
                if (inFinalBurst) enteredFinalBurst = true
                sectionRhythmIdx[section] = 0
            }

            val isCalmSection = section == MusicSection.INTRO || section == MusicSection.BREAKDOWN
            val minCutMs = if (directorStyle == DirectorStyle.REFERENCE) referenceProfile.minCutTimelineMs else MIN_CUT_TIMELINE_MS
            var clipDuration: Long
            var nextBeatIdx: Int

            if (remainingTimelineMs <= 1800L) {
                nextBeatIdx = totalBeats - 1
                clipDuration = remainingTimelineMs
            } else {
                val pattern = getRhythmPattern(section, isLongReel, inFinalBurst, isVeryScarceFootage, directorStyle)
                val patternIdx = sectionRhythmIdx[section] ?: 0
                val beatJump = pattern[patternIdx % pattern.size]
                sectionRhythmIdx[section] = patternIdx + 1

                nextBeatIdx = minOf(beatIdx + beatJump - 1, totalBeats - 1)
                clipDuration = beatTimestamps[nextBeatIdx] - currentTimelineMs

                while (clipDuration < minCutMs && nextBeatIdx < totalBeats - 1) {
                    nextBeatIdx++
                    clipDuration = beatTimestamps[nextBeatIdx] - currentTimelineMs
                }

                // In modalità Bilanciato, gli intermezzi calmi durano un filo più a lungo (~1.55s - 2.55s)
                if (directorStyle == DirectorStyle.BALANCED && isCalmSection && remainingTimelineMs > 2000L) {
                    while (clipDuration < MIN_CALM_CUT_TIMELINE_MS && nextBeatIdx < totalBeats - 1) {
                        val candidateNext = beatTimestamps[nextBeatIdx + 1] - currentTimelineMs
                        if (candidateNext > MAX_CALM_CUT_TIMELINE_MS && clipDuration >= MIN_CUT_TIMELINE_MS) {
                            break
                        }
                        nextBeatIdx++
                        clipDuration = candidateNext
                    }
                    if (clipDuration > MAX_CALM_CUT_TIMELINE_MS && nextBeatIdx > beatIdx) {
                        val prevDuration = beatTimestamps[nextBeatIdx - 1] - currentTimelineMs
                        if (prevDuration >= MIN_CALM_CUT_TIMELINE_MS) {
                            nextBeatIdx--
                            clipDuration = prevDuration
                        }
                    }
                } else if (directorStyle == DirectorStyle.REFERENCE && isCalmSection && remainingTimelineMs > 2000L) {
                    val refMinCalm = referenceProfile.minCalmCutTimelineMs
                    val refMaxCalm = referenceProfile.maxCalmCutTimelineMs
                    while (clipDuration < refMinCalm && nextBeatIdx < totalBeats - 1) {
                        val candidateNext = beatTimestamps[nextBeatIdx + 1] - currentTimelineMs
                        if (candidateNext > refMaxCalm && clipDuration >= minCutMs) {
                            break
                        }
                        nextBeatIdx++
                        clipDuration = candidateNext
                    }
                    if (clipDuration > refMaxCalm && nextBeatIdx > beatIdx) {
                        val prevDuration = beatTimestamps[nextBeatIdx - 1] - currentTimelineMs
                        if (prevDuration >= refMinCalm) {
                            nextBeatIdx--
                            clipDuration = prevDuration
                        }
                    }
                }

                if (clipDuration <= 0L || currentTimelineMs + clipDuration > targetMs) {
                    clipDuration = remainingTimelineMs
                }
            }

            if (clipDuration <= 0L) break

            val isHighEnergy = section == MusicSection.DROP || section == MusicSection.CLIMAX
            val minFreshThresholdMs = maxOf(650L, (clipDuration * 0.60f).toLong())

            val unseenParentVideos: Set<Int> = if (validParentVideos.any { parentAppearances[it] == 0 }) {
                validParentVideos.filterTo(HashSet()) { parentAppearances[it] == 0 }
            } else {
                emptySet()
            }

            val selectedSceneIdx = selectNextSceneIndex(
                scenes = scenes,
                section = section,
                directorStyle = directorStyle,
                isHighEnergy = isHighEnergy,
                hasNonDeadScenes = hasNonDeadScenes,
                hasCleanSubjectScenes = hasCleanSubjectScenes,
                minFreshThresholdMs = minFreshThresholdMs,
                lastParentVideoIdx = lastParentVideoIdx,
                recentSceneCooldownQueue = recentSceneCooldownQueue,
                sceneMotionRank = sceneMotionRank,
                getFreshUnseenMs = ::getFreshUnseenMs,
                getAverageUtilization = ::getAverageUtilization,
                unseenParentVideos = unseenParentVideos,
                parentAppearances = parentAppearances,
                validParentCount = validParentCount
            )

            val scene = scenes[selectedSceneIdx]
            val parentIdx = scene.parentVideoIdx
            val parentDuration = videos[parentIdx].durationMs
            val sceneFreshMs = getFreshUnseenMs(selectedSceneIdx)

            val candidatePeaks = if (directorStyle == DirectorStyle.REFERENCE) {
                resolveReferenceActionPeaks(scene)
            } else {
                scene.actionPeaks
            }

            if (directorStyle == DirectorStyle.REFERENCE) {
                val refRampSectionEligible = isHighEnergy || section == MusicSection.BUILDUP
                val refCanUseScene = (!scene.isDeadStatic || !hasNonDeadScenes) && (!scene.isSubjectlessShake || !hasCleanSubjectScenes)
                if (
                    referenceProfile.speedRampProbability > 0f &&
                    !isVeryScarceFootage &&
                    parentDuration >= 1800L &&
                    refRampSectionEligible &&
                    !inFinalBurst &&
                    !lastCutWasSpeedRamp &&
                    refCanUseScene &&
                    (scene.motionScore >= referenceProfile.speedRampMinMotionScore || candidatePeaks.isNotEmpty()) &&
                    (totalBeats - beatIdx > 4) &&
                    Random.nextFloat() < referenceProfile.speedRampProbability
                ) {
                    val freshPeaksForRamp = candidatePeaks.filter { peak ->
                        val checkStart = (peak - 900L).coerceAtLeast(scene.rangeStartMs)
                        val checkEnd = (peak + 900L).coerceAtMost(scene.rangeEndMs)
                        getWindowUsageStats(parentIdx, checkStart, checkEnd) < 0.25f
                    }
                    val selectedPeakMs = when {
                        freshPeaksForRamp.isNotEmpty() -> freshPeaksForRamp.random()
                        candidatePeaks.isNotEmpty() -> {
                            candidatePeaks
                                .filter { peak ->
                                    val checkStart = (peak - 900L).coerceAtLeast(scene.rangeStartMs)
                                    val checkEnd = (peak + 900L).coerceAtMost(scene.rangeEndMs)
                                    getWindowUsageStats(parentIdx, checkStart, checkEnd) < 0.75f
                                }
                                .minByOrNull { peak ->
                                    val checkStart = (peak - 900L).coerceAtLeast(scene.rangeStartMs)
                                    val checkEnd = (peak + 900L).coerceAtMost(scene.rangeEndMs)
                                    getWindowUsageStats(parentIdx, checkStart, checkEnd)
                                }
                        }
                        else -> null
                    }
                    if (selectedPeakMs != null) {
                        var rampBeatIdx = minOf(beatIdx + 4, totalBeats - 1)
                        var rampClipDuration = beatTimestamps[rampBeatIdx] - currentTimelineMs
                        while (rampClipDuration < 1550L && rampBeatIdx < totalBeats - 1) {
                            rampBeatIdx++
                            rampClipDuration = beatTimestamps[rampBeatIdx] - currentTimelineMs
                        }
                        if (currentTimelineMs + rampClipDuration > targetMs) {
                            rampClipDuration = targetMs - currentTimelineMs
                        }
                        if (rampClipDuration >= 1350L) {
                            val fastHalfTimelineMs = (rampClipDuration * 0.19).roundToLong().coerceAtLeast(200L)
                            val slowTimelineMs = (rampClipDuration - fastHalfTimelineMs * 2L).coerceAtLeast(800L)
                            val slowVideoMs = maxOf(MIN_SOURCE_SPAN_MS, (slowTimelineMs * 0.45).roundToLong())
                            val halfFastVideoMs = maxOf(MIN_SOURCE_SPAN_MS, (fastHalfTimelineMs * 1.85).roundToLong())
                            val totalSourceMs = halfFastVideoMs * 2L + slowVideoMs

                            if (totalSourceMs <= parentDuration) {
                                val boundStart = if (totalSourceMs <= scene.durationMs) scene.rangeStartMs else 0L
                                val boundEnd = if (totalSourceMs <= scene.durationMs) scene.rangeEndMs else parentDuration
                                val maxRampStart = (boundEnd - totalSourceMs).coerceAtLeast(boundStart)
                                val rampStartMs = (selectedPeakMs - (slowVideoMs / 2L) - halfFastVideoMs).coerceIn(boundStart, maxRampStart)
                                val rampEndMs = rampStartMs + totalSourceMs

                                if (rampEndMs <= parentDuration) {
                                    plan.add(EditClipPlan(parentIdx, rampStartMs, rampStartMs + halfFastVideoMs, 1.85, section.name))
                                    plan.add(EditClipPlan(parentIdx, rampStartMs + halfFastVideoMs, rampStartMs + halfFastVideoMs + slowVideoMs, 0.45, section.name))
                                    plan.add(EditClipPlan(parentIdx, rampStartMs + halfFastVideoMs + slowVideoMs, rampEndMs, 1.85, section.name))

                                    markSegmentUsed(parentIdx, selectedSceneIdx, rampStartMs, rampEndMs)
                                    parentAppearances[parentIdx]++
                                    updateCooldown(recentSceneCooldownQueue, selectedSceneIdx, fullCooldownSize)
                                    lastParentVideoIdx = parentIdx
                                    lastCutWasSpeedRamp = true
                                    consecutiveSlowMoCuts = 0
                                    cutsSinceLastSlowEffect = 0

                                    val actualRampTimelineMs = ((halfFastVideoMs / 1.85) * 2.0 + (slowVideoMs / 0.45)).roundToLong()
                                    currentTimelineMs += actualRampTimelineMs
                                    msSinceLastCalmCut += actualRampTimelineMs
                                    consecutiveCalmCuts = 0
                                    cutCounter++
                                    continue
                                }
                            }
                        }
                    }
                }
            } else {
                // Speed-Ramp solo su scene ad alta energia e movimento effettivo
                val canRampScene = !scene.isSubjectlessShake || !hasCleanSubjectScenes
                if (!isScarceFootage && isHighEnergy && !inFinalBurst && canRampScene && scene.motionScore >= 0.35f && (totalBeats - beatIdx > 4) && Random.nextFloat() < 0.35f) {
                    val freshPeaksForRamp = candidatePeaks.filter { peak ->
                        val checkStart = (peak - 900L).coerceAtLeast(scene.rangeStartMs)
                        val checkEnd = (peak + 900L).coerceAtMost(scene.rangeEndMs)
                        getWindowUsageStats(parentIdx, checkStart, checkEnd) < 0.25f
                    }
                    if (freshPeaksForRamp.isNotEmpty()) {
                        val peakMs = freshPeaksForRamp.random()
                        var rampBeatIdx = minOf(beatIdx + 4, totalBeats - 1)
                        var rampClipDuration = beatTimestamps[rampBeatIdx] - currentTimelineMs
                        if (currentTimelineMs + rampClipDuration > targetMs) {
                            rampClipDuration = targetMs - currentTimelineMs
                        }
                        if (rampClipDuration >= 1600L && (rampClipDuration * 1.2f).toLong() <= parentDuration) {
                            val slowTimelineMs = (rampClipDuration * 0.5f).toLong()
                            val fastTimelineMs = rampClipDuration - slowTimelineMs
                            val slowVideoMs = maxOf(MIN_SOURCE_SPAN_MS, (slowTimelineMs * 0.4f).toLong())
                            val halfFastVideoMs = maxOf(MIN_SOURCE_SPAN_MS, (fastTimelineMs * 2.0f).toLong() / 2L)
                            val totalSourceMs = halfFastVideoMs * 2L + slowVideoMs

                            val boundStart = if (totalSourceMs <= scene.durationMs) scene.rangeStartMs else 0L
                            val boundEnd = if (totalSourceMs <= scene.durationMs) scene.rangeEndMs else parentDuration
                            val maxRampStart = (boundEnd - totalSourceMs).coerceAtLeast(boundStart)
                            val rampStartMs = (peakMs - (slowVideoMs / 2L) - halfFastVideoMs).coerceIn(boundStart, maxRampStart)
                            val rampEndMs = rampStartMs + totalSourceMs

                            if (rampEndMs <= parentDuration) {
                                plan.add(EditClipPlan(parentIdx, rampStartMs, rampStartMs + halfFastVideoMs, 2.0, section.name))
                                plan.add(EditClipPlan(parentIdx, rampStartMs + halfFastVideoMs, rampStartMs + halfFastVideoMs + slowVideoMs, 0.4, section.name))
                                plan.add(EditClipPlan(parentIdx, rampStartMs + halfFastVideoMs + slowVideoMs, rampEndMs, 2.0, section.name))

                                markSegmentUsed(parentIdx, selectedSceneIdx, rampStartMs, rampEndMs)
                                parentAppearances[parentIdx]++
                                updateCooldown(recentSceneCooldownQueue, selectedSceneIdx, fullCooldownSize)
                                lastParentVideoIdx = parentIdx
                                lastCutWasSpeedRamp = true
                                consecutiveSlowMoCuts = 0
                                cutsSinceLastSlowEffect = 0

                                val actualRampTimelineMs = ((halfFastVideoMs / 2.0) * 2.0 + (slowVideoMs / 0.4)).roundToLong()
                                currentTimelineMs += actualRampTimelineMs
                                msSinceLastCalmCut += actualRampTimelineMs
                                consecutiveCalmCuts = 0
                                cutCounter++
                                continue
                            }
                        }
                    }
                }
            }

            val chosenSpeed = chooseAdaptiveSpeed(
                section = section,
                isHighEnergy = isHighEnergy,
                inFinalBurst = inFinalBurst,
                clipDurationMs = clipDuration,
                isScarceFootage = isScarceFootage,
                isVeryScarceFootage = isVeryScarceFootage,
                hasActionPeaks = if (directorStyle == DirectorStyle.REFERENCE) candidatePeaks.isNotEmpty() else scene.actionPeaks.isNotEmpty(),
                videoHasFreshScenes = sceneFreshMs >= minFreshThresholdMs,
                cutCounter = cutCounter,
                directorStyle = directorStyle,
                isAliveScene = (!scene.isDeadStatic || !hasNonDeadScenes) && (!scene.isSubjectlessShake || !hasCleanSubjectScenes),
                consecutiveSlowMoCuts = consecutiveSlowMoCuts,
                cutsSinceLastSlowEffect = cutsSinceLastSlowEffect,
                remainingTimelineMs = remainingTimelineMs
            )

            if (directorStyle == DirectorStyle.REFERENCE && chosenSpeed < 0.95f && remainingTimelineMs > 1350L) {
                val minSlowCutMs = maxOf(1350L, (referenceProfile.minCalmCutTimelineMs * 0.90f).toLong())
                val maxSlowCutMs = minOf(referenceProfile.maxCalmCutTimelineMs, remainingTimelineMs)
                while (clipDuration < minSlowCutMs && nextBeatIdx < totalBeats - 1) {
                    val candidateDuration = beatTimestamps[nextBeatIdx + 1] - currentTimelineMs
                    val requiredSourceMs = (candidateDuration.toDouble() * chosenSpeed.toDouble()).roundToLong()
                    if (candidateDuration > maxSlowCutMs || requiredSourceMs > parentDuration) {
                        break
                    }
                    nextBeatIdx++
                    clipDuration = candidateDuration
                }
            }

            val maxTimelineAtSpeedMs = (parentDuration.toDouble() / chosenSpeed.toDouble()).toLong().coerceAtLeast(MIN_SOURCE_SPAN_MS)

            if (clipDuration > maxTimelineAtSpeedMs) {
                var fittedBeatIdx = nextBeatIdx
                while (fittedBeatIdx > beatIdx && (beatTimestamps[fittedBeatIdx] - currentTimelineMs) > maxTimelineAtSpeedMs) {
                    fittedBeatIdx--
                }
                val fittedDuration = beatTimestamps[fittedBeatIdx] - currentTimelineMs
                val minFitMs = if (directorStyle == DirectorStyle.REFERENCE) referenceProfile.minCutTimelineMs else MIN_CUT_TIMELINE_MS
                clipDuration = if (fittedDuration in minFitMs..maxTimelineAtSpeedMs) {
                    fittedDuration
                } else {
                    maxTimelineAtSpeedMs
                }
            }

            val remainderMs = targetMs - (currentTimelineMs + clipDuration)
            if (remainderMs in 1L..450L && clipDuration + remainderMs <= maxTimelineAtSpeedMs) {
                clipDuration += remainderMs
            }

            val sourceSpanMs = (clipDuration.toDouble() * chosenSpeed.toDouble())
                .roundToLong()
                .coerceIn(minOf(MIN_SOURCE_SPAN_MS, parentDuration), parentDuration)

            val startMs = selectBestSegmentStartInScene(
                scene = scene,
                parentDurationMs = parentDuration,
                sourceSpanMs = sourceSpanMs,
                isHighEnergy = isHighEnergy,
                lastStartMs = lastSceneStartMs[selectedSceneIdx],
                getWindowUsageStats = ::getWindowUsageStats,
                overridePeaks = candidatePeaks,
                preferPeakCentering = if (directorStyle == DirectorStyle.REFERENCE) {
                    isHighEnergy || chosenSpeed < 0.95f
                } else {
                    isHighEnergy
                }
            )
            val actualStartMs = startMs.coerceIn(0L, (parentDuration - sourceSpanMs).coerceAtLeast(0L))
            val actualEndMs = (actualStartMs + sourceSpanMs).coerceAtMost(parentDuration)

            plan.add(EditClipPlan(parentIdx, actualStartMs, actualEndMs, chosenSpeed.toDouble(), section.name))
            markSegmentUsed(parentIdx, selectedSceneIdx, actualStartMs, actualEndMs)
            parentAppearances[parentIdx]++
            updateCooldown(recentSceneCooldownQueue, selectedSceneIdx, fullCooldownSize)
            lastParentVideoIdx = parentIdx
            lastCutWasSpeedRamp = false
            if (chosenSpeed < 0.95f) {
                consecutiveSlowMoCuts++
                cutsSinceLastSlowEffect = 0
            } else {
                consecutiveSlowMoCuts = 0
                cutsSinceLastSlowEffect++
            }

            val actualTimelineAdvanceMs = ((actualEndMs - actualStartMs).toDouble() / chosenSpeed.toDouble())
                .roundToLong()
                .coerceAtLeast(1L)
            currentTimelineMs += actualTimelineAdvanceMs

            if (isCalmSection) {
                hasEmittedCalmCut = true
                msSinceLastCalmCut = 0L
                consecutiveCalmCuts++
            } else {
                msSinceLastCalmCut += actualTimelineAdvanceMs
                consecutiveCalmCuts = 0
            }
            cutCounter++
        }

        return plan
    }

    private fun selectNextSceneIndex(
        scenes: List<VirtualScene>,
        section: MusicSection,
        directorStyle: DirectorStyle,
        isHighEnergy: Boolean,
        hasNonDeadScenes: Boolean,
        hasCleanSubjectScenes: Boolean = true,
        minFreshThresholdMs: Long,
        lastParentVideoIdx: Int,
        recentSceneCooldownQueue: ArrayDeque<Int>,
        sceneMotionRank: FloatArray,
        getFreshUnseenMs: (Int) -> Long,
        getAverageUtilization: (Int) -> Float,
        unseenParentVideos: Set<Int> = emptySet(),
        parentAppearances: IntArray = IntArray(0),
        validParentCount: Int = 0
    ): Int {
        val sceneCount = scenes.size
        if (sceneCount <= 1) return 0

        if (unseenParentVideos.isNotEmpty()) {
            val unseenScenes = (0 until sceneCount).filter { idx ->
                val s = scenes[idx]
                s.parentVideoIdx in unseenParentVideos &&
                    (!hasCleanSubjectScenes || !s.isSubjectlessShake) &&
                    (!hasNonDeadScenes || !s.isDeadStatic)
            }
            if (unseenScenes.isNotEmpty()) {
                return unseenScenes.maxBy { idx ->
                    val scene = scenes[idx]
                    val rank = sceneMotionRank[idx]
                    val peakBonus = if (scene.actionPeaks.isNotEmpty()) 0.06f else 0f
                    val sectionFit = when (section) {
                        MusicSection.DROP, MusicSection.CLIMAX -> rank * 0.85f + peakBonus
                        MusicSection.INTRO, MusicSection.BREAKDOWN -> {
                            val calmBonus = if (scene.isAliveCalm) 0.25f else 0f
                            (1f - rank) * 0.85f + calmBonus
                        }
                        MusicSection.BUILDUP -> {
                            if (unseenParentVideos.size >= 3) {
                                (1f - abs(rank - 0.50f)) * 0.75f
                            } else {
                                rank * 0.45f
                            }
                        }
                    }
                    sectionFit + (Random.nextFloat() * 0.04f)
                }
            }
        }

        val lastImmediate = recentSceneCooldownQueue.lastOrNull() ?: -1
        val cooldownSet = recentSceneCooldownQueue.toSet()

        val rawEligible = (0 until sceneCount).filter { it !in cooldownSet }
            .ifEmpty { (0 until sceneCount).filter { it != lastImmediate } }
        val nonShakeRaw = if (hasCleanSubjectScenes) {
            rawEligible.filter { !scenes[it].isSubjectlessShake }
                .ifEmpty { (0 until sceneCount).filter { it != lastImmediate && !scenes[it].isSubjectlessShake } }
                .ifEmpty { rawEligible }
        } else {
            rawEligible
        }
        val primaryEligible = if (hasNonDeadScenes) {
            nonShakeRaw.filter { !scenes[it].isDeadStatic }
                .ifEmpty { (0 until sceneCount).filter { it != lastImmediate && !scenes[it].isDeadStatic && (!hasCleanSubjectScenes || !scenes[it].isSubjectlessShake) } }
                .ifEmpty { nonShakeRaw }
        } else {
            nonShakeRaw
        }

        val isCalmSection = section == MusicSection.INTRO || section == MusicSection.BREAKDOWN
        val effectivePrimaryEligible = if (
            isCalmSection &&
            directorStyle != DirectorStyle.ADRENALINE &&
            primaryEligible.none { scenes[it].isAliveCalm }
        ) {
            val calmMultiWindow = (0 until sceneCount).filter { idx ->
                val s = scenes[idx]
                s.isAliveCalm &&
                    !s.isDeadStatic &&
                    (!hasCleanSubjectScenes || !s.isSubjectlessShake) &&
                    s.durationMs >= 3000L
            }
            if (calmMultiWindow.isNotEmpty()) (primaryEligible + calmMultiWindow).distinct() else primaryEligible
        } else {
            primaryEligible
        }

        val freshInPrimary = effectivePrimaryEligible.filter { getFreshUnseenMs(it) >= minFreshThresholdMs }
        if (freshInPrimary.isNotEmpty()) {
            return freshInPrimary.maxBy { idx ->
                val scene = scenes[idx]
                val freshFraction = (getFreshUnseenMs(idx).toFloat() / scene.durationMs.toFloat()).coerceIn(0f, 1f)
                val utilPenalty = getAverageUtilization(idx) * 0.30f
                val deadPenalty = when {
                    scene.isSubjectlessShake && hasCleanSubjectScenes -> 0.65f
                    scene.isDeadStatic && hasNonDeadScenes -> 0.55f
                    else -> 0f
                }
                val sameParentPenalty = if (scene.parentVideoIdx == lastParentVideoIdx) {
                    if (validParentCount >= 3) 0.22f else 0.08f
                } else {
                    0f
                }
                val parentReusePenalty = if (validParentCount >= 3 && scene.parentVideoIdx in parentAppearances.indices) {
                    ((parentAppearances[scene.parentVideoIdx] - 1).coerceAtLeast(0) * 0.12f).coerceAtMost(0.36f)
                } else {
                    0f
                }

                val energyScore = when (section) {
                    MusicSection.DROP, MusicSection.CLIMAX -> {
                        val weight = when (directorStyle) {
                            DirectorStyle.ADRENALINE -> 0.85f
                            DirectorStyle.REFERENCE -> referenceProfile.highEnergyMotionWeight
                            DirectorStyle.BALANCED -> 0.70f
                        }
                        sceneMotionRank[idx] * weight
                    }
                    MusicSection.INTRO, MusicSection.BREAKDOWN -> {
                        when (directorStyle) {
                            DirectorStyle.BALANCED -> {
                                val calmBonus = if (scene.isAliveCalm) 0.35f else 0f
                                (1f - sceneMotionRank[idx]) * 0.85f + calmBonus
                            }
                            DirectorStyle.REFERENCE -> {
                                val calmBonus = if (scene.isAliveCalm) referenceProfile.calmAliveBonus else 0f
                                (1f - sceneMotionRank[idx]) * referenceProfile.calmInverseMotionWeight + calmBonus
                            }
                            DirectorStyle.ADRENALINE -> (1f - sceneMotionRank[idx]) * 0.45f
                        }
                    }
                    MusicSection.BUILDUP -> {
                        val weight = if (directorStyle == DirectorStyle.REFERENCE) referenceProfile.buildupMotionWeight else 0.35f
                        sceneMotionRank[idx] * weight
                    }
                }

                energyScore + (freshFraction * 0.35f) - utilPenalty - deadPenalty - sameParentPenalty - parentReusePenalty + (Random.nextFloat() * 0.06f)
            }
        }

        val freshOutsideImmediate = (0 until sceneCount).filter {
            it != lastImmediate &&
                (!hasNonDeadScenes || !scenes[it].isDeadStatic) &&
                (!hasCleanSubjectScenes || !scenes[it].isSubjectlessShake) &&
                getFreshUnseenMs(it) >= maxOf(1400L, minFreshThresholdMs)
        }
        if (freshOutsideImmediate.isNotEmpty()) {
            return freshOutsideImmediate.maxBy { idx ->
                val scene = scenes[idx]
                val cooldownAgeBonus = recentSceneCooldownQueue.indexOf(idx).let { pos ->
                    if (pos < 0) 0.5f else (1f - pos.toFloat() / recentSceneCooldownQueue.size.coerceAtLeast(1)) * 0.4f
                }
                val freshFraction = (getFreshUnseenMs(idx).toFloat() / scene.durationMs.toFloat()).coerceIn(0f, 1f)
                val deadPenalty = when {
                    scene.isSubjectlessShake && hasCleanSubjectScenes -> 0.65f
                    scene.isDeadStatic && hasNonDeadScenes -> 0.40f
                    else -> 0f
                }
                val calmPreference = when {
                    !isHighEnergy && directorStyle == DirectorStyle.BALANCED && scene.isAliveCalm -> 0.25f
                    !isHighEnergy && directorStyle == DirectorStyle.REFERENCE && scene.isAliveCalm -> referenceProfile.calmAliveBonus
                    else -> 0f
                }
                freshFraction * 0.6f + cooldownAgeBonus + calmPreference - deadPenalty
            }
        }

        return effectivePrimaryEligible.maxBy { idx ->
            val scene = scenes[idx]
            val utilization = getAverageUtilization(idx)
            val deadPenalty = when {
                scene.isSubjectlessShake && hasCleanSubjectScenes -> 0.65f
                scene.isDeadStatic && hasNonDeadScenes -> 0.35f
                else -> 0f
            }
            val tieBreaker = if (isHighEnergy) {
                sceneMotionRank[idx] * 0.14f
            } else {
                val calmWeight = when (directorStyle) {
                    DirectorStyle.BALANCED -> 0.22f
                    DirectorStyle.REFERENCE -> 0.18f
                    DirectorStyle.ADRENALINE -> 0.08f
                }
                (1f - sceneMotionRank[idx]) * calmWeight
            }
            (-utilization * 1.6f) + tieBreaker - deadPenalty + (Random.nextFloat() * 0.06f)
        }
    }

    private fun resolveReferenceActionPeaks(scene: VirtualScene): List<Long> {
        if (scene.actionPeaks.isNotEmpty()) return scene.actionPeaks
        if (scene.isAvoidableError) return emptyList()

        val minTime = scene.rangeStartMs + 200L
        val maxTime = scene.rangeEndMs - 200L
        if (maxTime > minTime) {
            val timelinePeaks = scene.timelineSamples
                .filter {
                    it.timeMs in minTime..maxTime &&
                        it.score >= DEAD_MOTION_THRESHOLD * 2f &&
                        !isSampleInNoSubjectZone(it.timeMs, scene.subjectTimestampsMs, scene.noSubjectTimestampsMs)
                }
                .sortedByDescending { it.score }
                .take(3)
                .map { it.timeMs }
                .sorted()
            if (timelinePeaks.isNotEmpty()) return timelinePeaks
        }

        return if (scene.motionScore >= DEAD_MOTION_THRESHOLD && scene.durationMs >= 900L) {
            listOf((scene.rangeStartMs + scene.rangeEndMs) / 2L)
        } else {
            emptyList()
        }
    }

    private fun chooseAdaptiveSpeed(
        section: MusicSection,
        isHighEnergy: Boolean,
        inFinalBurst: Boolean,
        clipDurationMs: Long,
        isScarceFootage: Boolean,
        isVeryScarceFootage: Boolean,
        hasActionPeaks: Boolean,
        videoHasFreshScenes: Boolean,
        cutCounter: Int,
        directorStyle: DirectorStyle = DirectorStyle.BALANCED,
        isAliveScene: Boolean = true,
        consecutiveSlowMoCuts: Int = 0,
        cutsSinceLastSlowEffect: Int = 0,
        remainingTimelineMs: Long = Long.MAX_VALUE
    ): Float {
        if (directorStyle == DirectorStyle.REFERENCE) {
            if (!isAliveScene || consecutiveSlowMoCuts >= 2 || referenceProfile.adaptiveSlowMoProbability <= 0f) {
                return 1.0f
            }
            if (cutCounter == 0 && !isVeryScarceFootage) {
                return 1.0f
            }
            if (remainingTimelineMs < 900L || clipDurationMs < 420L) {
                return 1.0f
            }
            val slowSpeed = referenceProfile.slowMoSpeedFactor.coerceIn(0.35f, 0.85f)
            val deepSlowSpeed = (slowSpeed - 0.05f).coerceAtLeast(0.42f)
            val maxNormalStreak = if (isScarceFootage || isVeryScarceFootage) 1 else 2
            val forceByCadence = cutsSinceLastSlowEffect >= maxNormalStreak && (!inFinalBurst || cutsSinceLastSlowEffect >= 3)
            if (forceByCadence) {
                return if (isHighEnergy && hasActionPeaks) deepSlowSpeed else slowSpeed
            }
            val scarcityBoost = if (isScarceFootage || isVeryScarceFootage) 0.15f else 0f
            return when (section) {
                MusicSection.INTRO, MusicSection.BREAKDOWN -> {
                    if (Random.nextFloat() < (referenceProfile.calmSlowMoProbability + scarcityBoost).coerceAtMost(0.85f)) {
                        slowSpeed
                    } else {
                        1.0f
                    }
                }
                MusicSection.BUILDUP -> {
                    if (Random.nextFloat() < (referenceProfile.calmSlowMoProbability * 0.85f + scarcityBoost).coerceAtMost(0.80f)) {
                        slowSpeed
                    } else {
                        1.0f
                    }
                }
                MusicSection.DROP, MusicSection.CLIMAX -> {
                    val prob = if (inFinalBurst) {
                        referenceProfile.adaptiveSlowMoProbability * 0.45f + scarcityBoost * 0.5f
                    } else {
                        referenceProfile.adaptiveSlowMoProbability + scarcityBoost
                    }
                    if (Random.nextFloat() < prob.coerceAtMost(0.85f)) {
                        if (!inFinalBurst && hasActionPeaks) deepSlowSpeed else slowSpeed
                    } else {
                        1.0f
                    }
                }
            }
        }

        if (isVeryScarceFootage) {
            return when {
                section == MusicSection.INTRO || section == MusicSection.BREAKDOWN -> 0.60f
                inFinalBurst -> if (cutCounter % 2 == 0) 0.75f else 1.0f
                clipDurationMs >= 1100L -> if (hasActionPeaks && isHighEnergy) 0.55f else 0.60f
                else -> 0.75f
            }
        }

        if (isScarceFootage) {
            return when {
                section == MusicSection.INTRO || section == MusicSection.BREAKDOWN -> 0.75f
                inFinalBurst -> 1.0f
                clipDurationMs >= 1200L && (cutCounter % 2 == 0 || hasActionPeaks) -> 0.65f
                else -> 1.0f
            }
        }

        if (isHighEnergy && !inFinalBurst && videoHasFreshScenes && hasActionPeaks && clipDurationMs >= 1300L && Random.nextFloat() < 0.22f) {
            return 0.60f
        }

        return 1.0f
    }

    private fun selectBestSegmentStartInScene(
        scene: VirtualScene,
        parentDurationMs: Long,
        sourceSpanMs: Long,
        isHighEnergy: Boolean,
        lastStartMs: Long,
        getWindowUsageStats: (Int, Long, Long) -> Float,
        overridePeaks: List<Long> = scene.actionPeaks,
        preferPeakCentering: Boolean = isHighEnergy
    ): Long {
        if (sourceSpanMs >= parentDurationMs) return 0L

        val rangeStart: Long
        val rangeEnd: Long
        if (scene.durationMs >= sourceSpanMs) {
            rangeStart = scene.rangeStartMs
            rangeEnd = scene.rangeEndMs
        } else {
            rangeStart = 0L
            rangeEnd = parentDurationMs
        }

        val maxValidStart = (rangeEnd - sourceSpanMs).coerceAtLeast(rangeStart)
        val parentIdx = scene.parentVideoIdx

        if (preferPeakCentering && overridePeaks.isNotEmpty()) {
            val freshPeakCandidates = overridePeaks.mapNotNull { peak ->
                val candidateStart = (peak - sourceSpanMs / 2L).coerceIn(rangeStart, maxValidStart)
                val avgUsage = getWindowUsageStats(parentIdx, candidateStart, candidateStart + sourceSpanMs)
                if (avgUsage < 0.20f) Pair(candidateStart, avgUsage) else null
            }
            if (freshPeakCandidates.isNotEmpty()) {
                return freshPeakCandidates.minBy { it.second }.first
            }
        }

        var bestStart = rangeStart
        var bestCost = Double.MAX_VALUE
        var t = rangeStart
        val sceneCenter = (rangeStart + maxValidStart) / 2.0
        val halfSpan = maxOf(1.0, (maxValidStart - rangeStart) / 2.0)

        while (t <= maxValidStart) {
            val avgUsage = getWindowUsageStats(parentIdx, t, t + sourceSpanMs)

            val proximityPenalty = if (lastStartMs >= 0L) {
                val dist = abs(t - lastStartMs)
                val safeSeparation = maxOf(sourceSpanMs, 1200L)
                if (dist < safeSeparation) {
                    (1.0 - dist.toDouble() / safeSeparation.toDouble()) * 650.0
                } else {
                    0.0
                }
            } else {
                0.0
            }

            // Lieve preferenza per la parte centrale della scena virtuale (evita whip-pan ai bordi)
            val centerBias = (abs(t.toDouble() - sceneCenter) / halfSpan) * 6.0

            // Valutazione attività locale nella finestra [t, t + sourceSpanMs]
            val localActivityCost = computeWindowActivityCost(
                samples = scene.timelineSamples,
                winStartMs = t,
                winEndMs = t + sourceSpanMs,
                isHighEnergy = isHighEnergy,
                subjectTimestampsMs = scene.subjectTimestampsMs,
                noSubjectTimestampsMs = scene.noSubjectTimestampsMs
            )

            val jitter = Random.nextDouble(0.0, 6.0)
            val cost = (avgUsage * 1000.0) + proximityPenalty + localActivityCost + centerBias + jitter
            if (cost < bestCost) {
                bestCost = cost
                bestStart = t
            }
            t += BIN_SIZE_MS
        }

        return bestStart
    }

    private fun computeWindowActivityCost(
        samples: List<MotionTimelineSample>,
        winStartMs: Long,
        winEndMs: Long,
        isHighEnergy: Boolean,
        subjectTimestampsMs: List<Long> = emptyList(),
        noSubjectTimestampsMs: List<Long> = emptyList()
    ): Double {
        var noSubjectPenalty = 0.0
        if (noSubjectTimestampsMs.isNotEmpty()) {
            val noSubjInWin = noSubjectTimestampsMs.count { it in (winStartMs - 650L)..(winEndMs + 650L) }
            val subjInWin = subjectTimestampsMs.count { it in (winStartMs - 350L)..(winEndMs + 350L) }
            if (noSubjInWin > 0 && subjInWin == 0) {
                return 2500.0
            }
            if (noSubjInWin > 0 && subjInWin > 0) {
                noSubjectPenalty = 1400.0 * (noSubjInWin.toDouble() / (noSubjInWin + subjInWin).toDouble())
            }
        }
        if (samples.isEmpty()) return noSubjectPenalty
        var sum = 0f
        var count = 0
        for (s in samples) {
            if (s.timeMs in winStartMs..winEndMs) {
                sum += s.score
                count++
            }
        }
        val localSad = if (count > 0) {
            sum / count
        } else {
            val mid = (winStartMs + winEndMs) / 2L
            samples.minBy { abs(it.timeMs - mid) }.score
        }

        val motionCost = if (isHighEnergy) {
            (1.0 - localSad.toDouble().coerceIn(0.0, 1.0)) * 90.0
        } else {
            when {
                localSad < DEAD_MOTION_THRESHOLD -> 180.0
                localSad > 0.55f -> 140.0
                else -> 0.0
            }
        }
        return motionCost + noSubjectPenalty
    }

    private fun computeNormalizedMotionScores(scenes: List<VirtualScene>): FloatArray {
        val n = scenes.size
        if (n == 0) return FloatArray(0)
        if (n == 1) return floatArrayOf(1.0f)

        val minScore = scenes.minOf { it.motionScore }
        val maxScore = scenes.maxOf { it.motionScore }
        val span = (maxScore - minScore).coerceAtLeast(1e-5f)

        val sortedIndices = scenes.indices.sortedBy { scenes[it].motionScore }
        val rankScores = FloatArray(n)
        for (rank in sortedIndices.indices) {
            val idx = sortedIndices[rank]
            val rankNorm = rank.toFloat() / (n - 1).toFloat()
            val valueNorm = ((scenes[idx].motionScore - minScore) / span).coerceIn(0f, 1f)
            rankScores[idx] = (rankNorm * 0.65f + valueNorm * 0.35f).coerceIn(0f, 1f)
        }
        return rankScores
    }

    private fun updateCooldown(queue: ArrayDeque<Int>, usedIdx: Int, maxCooldown: Int) {
        if (maxCooldown <= 0) return
        queue.remove(usedIdx)
        queue.addLast(usedIdx)
        while (queue.size > maxCooldown) {
            queue.removeFirst()
        }
    }
}
