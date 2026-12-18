package com.example.crossreel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StudioTimelineCoreTest {

    @Test
    fun slipClip_preservesTimelineDurationAndClampsWithinSourceBounds() {
        val clips = listOf(
            EditClipPlan(videoIndex = 0, startTimeMs = 1000L, endTimeMs = 2000L, speed = 1.0, section = "DROP"),
            EditClipPlan(videoIndex = 1, startTimeMs = 500L, endTimeMs = 1500L, speed = 1.0, section = "DROP")
        )

        val beforeDur = StudioTimelineCore.clipTimelineDurationMs(clips[0])
        val slipped = StudioTimelineCore.slipClip(clips, clipIndex = 0, newStartTimeMs = 4500L, sourceVideoDurationMs = 8000L)
        assertEquals(4500L, slipped[0].startTimeMs)
        assertEquals(5500L, slipped[0].endTimeMs)
        assertEquals(beforeDur, StudioTimelineCore.clipTimelineDurationMs(slipped[0]))

        val clampedMax = StudioTimelineCore.slipClip(clips, clipIndex = 0, newStartTimeMs = 7800L, sourceVideoDurationMs = 8000L)
        assertEquals(7000L, clampedMax[0].startTimeMs)
        assertEquals(8000L, clampedMax[0].endTimeMs)
    }

    @Test
    fun trimClipDuration_withBeatSnapEnabled_snapsEndToNearestBeat() {
        val clips = listOf(
            EditClipPlan(videoIndex = 0, startTimeMs = 0L, endTimeMs = 1000L, speed = 1.0, section = "INTRO"),
            EditClipPlan(videoIndex = 1, startTimeMs = 0L, endTimeMs = 1000L, speed = 1.0, section = "DROP")
        )
        val beats = listOf(0L, 500L, 1000L, 1500L, 2000L, 2500L)

        // Clip 1 inizia a 1000ms. Chiediamo durata 920ms (fine 1920ms): deve agganciarsi al beat a 2000ms -> durata 1000ms
        val snapped = StudioTimelineCore.trimClipDuration(
            clips = clips,
            clipIndex = 1,
            desiredTimelineDurationMs = 920L,
            sourceVideoDurationMs = 6000L,
            beatSnapEnabled = true,
            beatTimestampsMs = beats
        )
        assertEquals(1000L, StudioTimelineCore.clipTimelineDurationMs(snapped[1]))
    }

    @Test
    fun changeClipSpeed_preservingTimelineDuration_adjustsSourceSpanToKeepBeatSync() {
        val clips = listOf(
            EditClipPlan(videoIndex = 0, startTimeMs = 1000L, endTimeMs = 2000L, speed = 1.0, section = "DROP")
        )
        val spedUp = StudioTimelineCore.changeClipSpeed(
            clips = clips,
            clipIndex = 0,
            newSpeed = 2.0,
            sourceVideoDurationMs = 8000L,
            preserveTimelineDuration = true
        )
        assertEquals(2.0, spedUp[0].speed, 0.001)
        assertEquals(1000L, StudioTimelineCore.clipTimelineDurationMs(spedUp[0]))
        assertEquals(2000L, spedUp[0].endTimeMs - spedUp[0].startTimeMs)
    }

    @Test
    fun splitClip_preservesTotalDurationAndOverrides() {
        val clips = listOf(
            EditClipPlan(
                videoIndex = 0,
                startTimeMs = 1000L,
                endTimeMs = 2600L,
                speed = 1.0,
                section = "DROP",
                audioVolume = 0.6f,
                flashOverride = true
            )
        )
        val split = StudioTimelineCore.splitClip(clips, clipIndex = 0)
        assertEquals(2, split.size)
        assertEquals(1000L, split[0].startTimeMs)
        assertEquals(1800L, split[0].endTimeMs)
        assertEquals(1800L, split[1].startTimeMs)
        assertEquals(2600L, split[1].endTimeMs)
        assertEquals(0.6f, split[1].audioVolume, 0.001f)
        assertEquals(true, split[1].flashOverride)
        assertTrue(abs(StudioTimelineCore.totalTimelineDurationMs(split) - 1600L) <= 2L)
    }

    @Test
    fun replaceClipSource_centersAroundPreferredPeakWithoutChangingDuration() {
        val clips = listOf(
            EditClipPlan(videoIndex = 0, startTimeMs = 500L, endTimeMs = 1500L, speed = 1.0, section = "DROP")
        )
        val replaced = StudioTimelineCore.replaceClipSource(
            clips = clips,
            clipIndex = 0,
            newVideoIndex = 2,
            newSourceDurationMs = 10_000L,
            preferredCenterMs = 6000L
        )
        assertEquals(2, replaced[0].videoIndex)
        assertEquals(5500L, replaced[0].startTimeMs)
        assertEquals(6500L, replaced[0].endTimeMs)
        assertEquals(1000L, StudioTimelineCore.clipTimelineDurationMs(replaced[0]))
    }

    @Test
    fun toggleFlashAndKenBurnsOverrides_invertEffectiveState() {
        val clips = listOf(
            EditClipPlan(videoIndex = 0, startTimeMs = 0L, endTimeMs = 1000L, speed = 1.0, section = "INTRO")
        )
        // INTRO di default ha Flash OFF e KenBurns ON
        assertFalse(StudioTimelineCore.isFlashEffective(clips[0], VfxPreset.FLASH))
        assertTrue(StudioTimelineCore.isKenBurnsEffective(clips[0]))

        val flashOn = StudioTimelineCore.toggleFlashOverride(clips, 0, VfxPreset.FLASH)
        assertTrue(StudioTimelineCore.isFlashEffective(flashOn[0], VfxPreset.FLASH))

        val kbOff = StudioTimelineCore.toggleKenBurnsOverride(flashOn, 0)
        assertFalse(StudioTimelineCore.isKenBurnsEffective(kbOff[0]))
    }

    @Test
    fun toJsonString_serializesExtendedStudioFields() {
        val json = AiDirectorCore.toJsonString(
            listOf(
                EditClipPlan(
                    videoIndex = 1,
                    startTimeMs = 200L,
                    endTimeMs = 1200L,
                    speed = 1.5,
                    section = "CLIMAX",
                    audioVolume = 0.4f,
                    flashOverride = false,
                    kenBurnsOverride = true
                )
            )
        )
        assertTrue(json.contains("\"audioVolume\":0.4"))
        assertTrue(json.contains("\"flashOverride\":false"))
        assertTrue(json.contains("\"kenBurnsOverride\":true"))
    }
}
