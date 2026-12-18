package com.example.crossreel

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class StudioClipPosition(
    val index: Int,
    val clip: EditClipPlan,
    val timelineStartMs: Long,
    val timelineEndMs: Long,
    val timelineDurationMs: Long
)

/**
 * Motore logico puro per l'editing manuale e ibrido di Orange-Beat Studio Deck.
 * Opera su List<EditClipPlan> in modo immutabile e deterministico, condivisibile tra Android e Desktop.
 */
object StudioTimelineCore {

    const val MIN_CLIP_TIMELINE_MS = 350L
    const val MIN_SOURCE_SPAN_MS = 260L
    const val MIN_SPEED = 0.5
    const val MAX_SPEED = 2.0
    private const val BEAT_SNAP_WINDOW_MS = 650L

    fun clipTimelineDurationMs(clip: EditClipPlan): Long {
        val spanMs = (clip.endTimeMs - clip.startTimeMs).coerceAtLeast(MIN_SOURCE_SPAN_MS)
        val safeSpeed = clip.speed.coerceIn(0.25, 4.0)
        return (spanMs.toDouble() / safeSpeed).roundToLong().coerceAtLeast(100L)
    }

    fun computeTimelinePositions(clips: List<EditClipPlan>): List<StudioClipPosition> {
        var cursorMs = 0L
        return clips.mapIndexed { index, clip ->
            val durMs = clipTimelineDurationMs(clip)
            val startMs = cursorMs
            val endMs = startMs + durMs
            cursorMs = endMs
            StudioClipPosition(
                index = index,
                clip = clip,
                timelineStartMs = startMs,
                timelineEndMs = endMs,
                timelineDurationMs = durMs
            )
        }
    }

    fun totalTimelineDurationMs(clips: List<EditClipPlan>): Long {
        if (clips.isEmpty()) return 0L
        var sum = 0L
        for (clip in clips) {
            sum += clipTimelineDurationMs(clip)
        }
        return sum
    }

    fun findClipAtTimelineMs(positions: List<StudioClipPosition>, playheadMs: Long): StudioClipPosition? {
        if (positions.isEmpty()) return null
        val total = positions.last().timelineEndMs
        val clamped = playheadMs.coerceIn(0L, total)
        return positions.firstOrNull { clamped < it.timelineEndMs } ?: positions.last()
    }

    fun sectionForTimelineFraction(fraction: Float): String {
        val f = fraction.coerceIn(0f, 1f)
        val matched = AiDirectorCore.MusicSection.entries.firstOrNull { f >= it.startPct && f < it.endPct }
            ?: AiDirectorCore.MusicSection.CLIMAX
        return matched.name
    }

    fun buildDefaultManualPlan(sourceDurationsMs: List<Long>, targetDurationMs: Long): List<EditClipPlan> {
        if (sourceDurationsMs.isEmpty()) return emptyList()
        val safeTarget = targetDurationMs.coerceAtLeast(MIN_CLIP_TIMELINE_MS * sourceDurationsMs.size)
        val perClipTarget = (safeTarget / sourceDurationsMs.size).coerceAtLeast(MIN_CLIP_TIMELINE_MS)

        val result = ArrayList<EditClipPlan>(sourceDurationsMs.size)
        var accMs = 0L
        sourceDurationsMs.forEachIndexed { idx, rawDuration ->
            val safeDur = rawDuration.coerceAtLeast(MIN_SOURCE_SPAN_MS)
            val bounds = AiDirectorCore.computeUsableBounds(safeDur)
            val usableSpan = (bounds.last - bounds.first).coerceAtLeast(MIN_SOURCE_SPAN_MS.coerceAtMost(safeDur))
            val spanMs = perClipTarget.coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeDur), usableSpan.coerceAtMost(safeDur))
            val center = (bounds.first + bounds.last) / 2L
            val start = (center - spanMs / 2L).coerceIn(0L, (safeDur - spanMs).coerceAtLeast(0L))
            val end = (start + spanMs).coerceAtMost(safeDur)

            val fraction = if (safeTarget > 0L) accMs.toFloat() / safeTarget.toFloat() else 0f
            result.add(
                EditClipPlan(
                    videoIndex = idx,
                    startTimeMs = start,
                    endTimeMs = end,
                    speed = 1.0,
                    section = sectionForTimelineFraction(fraction),
                    audioVolume = 0f
                )
            )
            accMs += (end - start)
        }
        return result
    }

    fun isFlashEffective(clip: EditClipPlan, globalVfxPreset: VfxPreset): Boolean {
        return clip.flashOverride ?: ((globalVfxPreset == VfxPreset.FLASH) && (clip.section == "DROP" || clip.section == "CLIMAX"))
    }

    fun isKenBurnsEffective(clip: EditClipPlan): Boolean {
        return clip.kenBurnsOverride ?: (clip.section == "INTRO" || clip.section == "BREAKDOWN")
    }

    fun slipClip(
        clips: List<EditClipPlan>,
        clipIndex: Int,
        newStartTimeMs: Long,
        sourceVideoDurationMs: Long
    ): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clip = clips[clipIndex]
        val safeSourceDur = sourceVideoDurationMs.coerceAtLeast(MIN_SOURCE_SPAN_MS)
        val spanMs = (clip.endTimeMs - clip.startTimeMs).coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur), safeSourceDur)
        val maxStart = (safeSourceDur - spanMs).coerceAtLeast(0L)
        val clampedStart = newStartTimeMs.coerceIn(0L, maxStart)
        val clampedEnd = (clampedStart + spanMs).coerceAtMost(safeSourceDur)

        val updated = clip.copy(startTimeMs = clampedStart, endTimeMs = clampedEnd)
        return clips.toMutableList().apply { set(clipIndex, updated) }
    }

    fun slipFraction(clip: EditClipPlan, sourceVideoDurationMs: Long): Float {
        val safeSourceDur = sourceVideoDurationMs.coerceAtLeast(MIN_SOURCE_SPAN_MS)
        val spanMs = (clip.endTimeMs - clip.startTimeMs).coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur), safeSourceDur)
        val maxStart = (safeSourceDur - spanMs).coerceAtLeast(0L)
        if (maxStart <= 0L) return 0f
        return (clip.startTimeMs.toFloat() / maxStart.toFloat()).coerceIn(0f, 1f)
    }

    fun startTimeFromSlipFraction(clip: EditClipPlan, sourceVideoDurationMs: Long, fraction: Float): Long {
        val safeSourceDur = sourceVideoDurationMs.coerceAtLeast(MIN_SOURCE_SPAN_MS)
        val spanMs = (clip.endTimeMs - clip.startTimeMs).coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur), safeSourceDur)
        val maxStart = (safeSourceDur - spanMs).coerceAtLeast(0L)
        return (maxStart * fraction.coerceIn(0f, 1f)).roundToLong().coerceIn(0L, maxStart)
    }

    fun snapToNearestBeat(
        targetTimelineMs: Long,
        beatTimestampsMs: List<Long>,
        minTimelineMs: Long,
        maxTimelineMs: Long
    ): Long {
        val clampedTarget = targetTimelineMs.coerceIn(minTimelineMs, maxTimelineMs.coerceAtLeast(minTimelineMs))
        if (beatTimestampsMs.isEmpty()) return clampedTarget

        val candidates = beatTimestampsMs.filter { it in minTimelineMs..maxTimelineMs }
        if (candidates.isEmpty()) return clampedTarget

        val nearest = candidates.minByOrNull { abs(it - clampedTarget) } ?: return clampedTarget
        return if (abs(nearest - clampedTarget) <= BEAT_SNAP_WINDOW_MS) nearest else clampedTarget
    }

    fun trimClipDuration(
        clips: List<EditClipPlan>,
        clipIndex: Int,
        desiredTimelineDurationMs: Long,
        sourceVideoDurationMs: Long,
        beatSnapEnabled: Boolean,
        beatTimestampsMs: List<Long>,
        trimFromStart: Boolean = false
    ): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val positions = computeTimelinePositions(clips)
        val pos = positions[clipIndex]
        val clip = pos.clip
        val safeSpeed = clip.speed.coerceIn(0.25, 4.0)
        val safeSourceDur = sourceVideoDurationMs.coerceAtLeast(MIN_SOURCE_SPAN_MS)

        val maxSourceSpan = if (!trimFromStart) {
            (safeSourceDur - clip.startTimeMs).coerceAtLeast(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur))
        } else {
            clip.endTimeMs.coerceAtLeast(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur))
        }

        val maxTimelineDur = (maxSourceSpan.toDouble() / safeSpeed).roundToLong().coerceAtLeast(MIN_CLIP_TIMELINE_MS)
        val minTimelineDur = MIN_CLIP_TIMELINE_MS.coerceAtMost(maxTimelineDur)
        val clampedDesired = desiredTimelineDurationMs.coerceIn(minTimelineDur, maxTimelineDur)

        val finalTimelineDur = if (beatSnapEnabled && beatTimestampsMs.isNotEmpty()) {
            val desiredBoundary = if (!trimFromStart) {
                pos.timelineStartMs + clampedDesired
            } else {
                pos.timelineEndMs - clampedDesired
            }
            val snappedBoundary = if (!trimFromStart) {
                snapToNearestBeat(
                    targetTimelineMs = desiredBoundary,
                    beatTimestampsMs = beatTimestampsMs,
                    minTimelineMs = pos.timelineStartMs + minTimelineDur,
                    maxTimelineMs = pos.timelineStartMs + maxTimelineDur
                )
            } else {
                snapToNearestBeat(
                    targetTimelineMs = desiredBoundary,
                    beatTimestampsMs = beatTimestampsMs,
                    minTimelineMs = (pos.timelineEndMs - maxTimelineDur).coerceAtLeast(0L),
                    maxTimelineMs = (pos.timelineEndMs - minTimelineDur).coerceAtLeast(0L)
                )
            }
            if (!trimFromStart) {
                (snappedBoundary - pos.timelineStartMs).coerceIn(minTimelineDur, maxTimelineDur)
            } else {
                (pos.timelineEndMs - snappedBoundary).coerceIn(minTimelineDur, maxTimelineDur)
            }
        } else {
            clampedDesired
        }

        val newSpanMs = (finalTimelineDur.toDouble() * safeSpeed).roundToLong()
            .coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(maxSourceSpan), maxSourceSpan)

        val (newStart, newEnd) = if (!trimFromStart) {
            val s = clip.startTimeMs.coerceIn(0L, (safeSourceDur - MIN_SOURCE_SPAN_MS).coerceAtLeast(0L))
            val e = (s + newSpanMs).coerceAtMost(safeSourceDur)
            s to e
        } else {
            val e = clip.endTimeMs.coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur), safeSourceDur)
            val s = (e - newSpanMs).coerceAtLeast(0L)
            s to e
        }

        val updated = clip.copy(startTimeMs = newStart, endTimeMs = newEnd)
        return clips.toMutableList().apply { set(clipIndex, updated) }
    }

    fun changeClipSpeed(
        clips: List<EditClipPlan>,
        clipIndex: Int,
        newSpeed: Double,
        sourceVideoDurationMs: Long,
        preserveTimelineDuration: Boolean
    ): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clip = clips[clipIndex]
        val clampedSpeed = ((newSpeed * 20.0).roundToInt() / 20.0).coerceIn(MIN_SPEED, MAX_SPEED)
        val safeSourceDur = sourceVideoDurationMs.coerceAtLeast(MIN_SOURCE_SPAN_MS)

        if (!preserveTimelineDuration) {
            val updated = clip.copy(speed = clampedSpeed)
            return clips.toMutableList().apply { set(clipIndex, updated) }
        }

        val currentTimelineDur = clipTimelineDurationMs(clip)
        val neededSpanMs = (currentTimelineDur.toDouble() * clampedSpeed).roundToLong()
            .coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur), safeSourceDur)

        val (newStart, newEnd) = when {
            clip.startTimeMs + neededSpanMs <= safeSourceDur -> {
                clip.startTimeMs to (clip.startTimeMs + neededSpanMs)
            }
            neededSpanMs <= safeSourceDur -> {
                (safeSourceDur - neededSpanMs) to safeSourceDur
            }
            else -> {
                0L to safeSourceDur
            }
        }

        val updated = clip.copy(startTimeMs = newStart, endTimeMs = newEnd, speed = clampedSpeed)
        return clips.toMutableList().apply { set(clipIndex, updated) }
    }

    fun replaceClipSource(
        clips: List<EditClipPlan>,
        clipIndex: Int,
        newVideoIndex: Int,
        newSourceDurationMs: Long,
        preferredCenterMs: Long? = null
    ): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clip = clips[clipIndex]
        val safeSourceDur = newSourceDurationMs.coerceAtLeast(MIN_SOURCE_SPAN_MS)
        val currentSpan = (clip.endTimeMs - clip.startTimeMs).coerceAtLeast(MIN_SOURCE_SPAN_MS)
        val neededSpan = currentSpan.coerceIn(MIN_SOURCE_SPAN_MS.coerceAtMost(safeSourceDur), safeSourceDur)

        val bounds = AiDirectorCore.computeUsableBounds(safeSourceDur)
        val center = (preferredCenterMs ?: ((bounds.first + bounds.last) / 2L)).coerceIn(0L, safeSourceDur)
        val maxStart = (safeSourceDur - neededSpan).coerceAtLeast(0L)
        val newStart = (center - neededSpan / 2L).coerceIn(0L, maxStart)
        val newEnd = (newStart + neededSpan).coerceAtMost(safeSourceDur)

        val updated = clip.copy(
            videoIndex = newVideoIndex,
            startTimeMs = newStart,
            endTimeMs = newEnd
        )
        return clips.toMutableList().apply { set(clipIndex, updated) }
    }

    fun splitClip(
        clips: List<EditClipPlan>,
        clipIndex: Int,
        splitOffsetTimelineMs: Long? = null
    ): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clip = clips[clipIndex]
        val timelineDur = clipTimelineDurationMs(clip)
        val sourceSpan = clip.endTimeMs - clip.startTimeMs
        if (timelineDur < MIN_CLIP_TIMELINE_MS * 2 || sourceSpan < MIN_SOURCE_SPAN_MS * 2) {
            return clips
        }

        val midSourceMs = if (splitOffsetTimelineMs != null &&
            splitOffsetTimelineMs in MIN_CLIP_TIMELINE_MS..(timelineDur - MIN_CLIP_TIMELINE_MS)
        ) {
            val offsetSource = (splitOffsetTimelineMs.toDouble() * clip.speed.coerceIn(0.25, 4.0)).roundToLong()
            (clip.startTimeMs + offsetSource).coerceIn(
                clip.startTimeMs + MIN_SOURCE_SPAN_MS,
                clip.endTimeMs - MIN_SOURCE_SPAN_MS
            )
        } else {
            (clip.startTimeMs + clip.endTimeMs) / 2L
        }

        val firstHalf = clip.copy(endTimeMs = midSourceMs)
        val secondHalf = clip.copy(startTimeMs = midSourceMs)
        val mutable = clips.toMutableList()
        mutable[clipIndex] = firstHalf
        mutable.add(clipIndex + 1, secondHalf)
        return mutable
    }

    fun moveClip(clips: List<EditClipPlan>, fromIndex: Int, toIndex: Int): List<EditClipPlan> {
        if (fromIndex !in clips.indices || toIndex !in clips.indices || fromIndex == toIndex) return clips
        val mutable = clips.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun deleteClip(clips: List<EditClipPlan>, clipIndex: Int): List<EditClipPlan> {
        if (clips.size <= 1 || clipIndex !in clips.indices) return clips
        return clips.toMutableList().apply { removeAt(clipIndex) }
    }

    fun updateClipAudioVolume(clips: List<EditClipPlan>, clipIndex: Int, volume: Float): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clamped = volume.coerceIn(0f, 1f)
        return clips.toMutableList().apply {
            set(clipIndex, clips[clipIndex].copy(audioVolume = clamped))
        }
    }

    fun toggleFlashOverride(
        clips: List<EditClipPlan>,
        clipIndex: Int,
        globalVfxPreset: VfxPreset
    ): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clip = clips[clipIndex]
        val nextValue = !isFlashEffective(clip, globalVfxPreset)
        return clips.toMutableList().apply {
            set(clipIndex, clip.copy(flashOverride = nextValue))
        }
    }

    fun toggleKenBurnsOverride(clips: List<EditClipPlan>, clipIndex: Int): List<EditClipPlan> {
        if (clipIndex !in clips.indices) return clips
        val clip = clips[clipIndex]
        val nextValue = !isKenBurnsEffective(clip)
        return clips.toMutableList().apply {
            set(clipIndex, clip.copy(kenBurnsOverride = nextValue))
        }
    }
}
