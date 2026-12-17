package com.example.crossreel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ShootingGuideAndAntiFloorTest {

    @Test
    fun shootingGuideCore_containsAllRequiredTipsAndQuickSpecs() {
        assertTrue(ShootingGuideCore.QUICK_SPECS.size >= 4)
        assertTrue(ShootingGuideCore.DO_TIPS.size >= 5)
        assertTrue(ShootingGuideCore.DONT_TIPS.size >= 4)
        assertTrue(ShootingGuideCore.BUTTON_LABEL.isNotBlank())
        assertTrue(ShootingGuideCore.AI_SHIELD_NOTE.contains("Anti-Pavimento", ignoreCase = true))
        assertTrue(ShootingGuideCore.DO_TIPS.all { it.badge.isNotBlank() && it.title.isNotBlank() && it.description.isNotBlank() })
        assertTrue(ShootingGuideCore.DONT_TIPS.all { it.badge.isNotBlank() && it.title.isNotBlank() && it.description.isNotBlank() })
    }

    @Test
    fun antiFloorFilter_excludesFullSubjectlessFloorWalkClipAcrossAllDirectorStyles() {
        val floorWalkClip = SharedVideoMetadata(
            id = "floor_walk_mistake",
            durationMs = 8_000L,
            motionScore = 0.88f,
            actionPeaks = listOf(2000L, 4500L, 6500L),
            motionTimeline = listOf(
                MotionTimelineSample(1500L, 0.85f, panUniformity = 0.92f),
                MotionTimelineSample(3500L, 0.90f, panUniformity = 0.94f),
                MotionTimelineSample(5500L, 0.88f, panUniformity = 0.91f),
                MotionTimelineSample(7000L, 0.86f, panUniformity = 0.93f)
            ),
            subjectPresenceTimestampsMs = emptyList(),
            poseSampledTimestampsMs = listOf(1200L, 2500L, 4000L, 5500L, 7000L)
        )
        val athleteClip1 = SharedVideoMetadata(
            id = "athlete_1",
            durationMs = 9_000L,
            motionScore = 0.62f,
            actionPeaks = listOf(3000L, 6000L),
            motionTimeline = listOf(
                MotionTimelineSample(1500L, 0.45f),
                MotionTimelineSample(3000L, 0.72f),
                MotionTimelineSample(6000L, 0.68f),
                MotionTimelineSample(7500L, 0.48f)
            ),
            subjectPresenceTimestampsMs = listOf(1500L, 3000L, 4500L, 6000L, 7500L),
            poseSampledTimestampsMs = listOf(1500L, 3000L, 4500L, 6000L, 7500L)
        )
        val athleteClip2 = SharedVideoMetadata(
            id = "athlete_2",
            durationMs = 9_000L,
            motionScore = 0.58f,
            actionPeaks = listOf(2800L, 5800L),
            motionTimeline = listOf(
                MotionTimelineSample(1500L, 0.42f),
                MotionTimelineSample(2800L, 0.66f),
                MotionTimelineSample(5800L, 0.64f),
                MotionTimelineSample(7500L, 0.44f)
            ),
            subjectPresenceTimestampsMs = listOf(1500L, 2800L, 4400L, 5800L, 7500L),
            poseSampledTimestampsMs = listOf(1500L, 2800L, 4400L, 5800L, 7500L)
        )

        val videos = listOf(floorWalkClip, athleteClip1, athleteClip2)
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, 15_000L)
        val energy = FloatArray(30) { 0.85f }
        val director = AiDirectorCore()

        for (style in DirectorStyle.entries) {
            val plan = director.generateEditPlan(
                videos = videos,
                beatTimestamps = beats,
                targetDurationSec = 15,
                audioEnergyBuckets = energy,
                effectiveBpm = 140,
                directorStyle = style
            )
            assertTrue("Piano $style non deve essere vuoto", plan.isNotEmpty())
            val floorCuts = plan.count { it.videoIndex == 0 }
            assertEquals(
                "Lo stile $style non deve usare la clip pavimento senza soggetto (trovati $floorCuts tagli)",
                0,
                floorCuts
            )
        }
    }

    @Test
    fun antiFloorFilter_trimsForgottenCameraFloorTailInsideValidClip() {
        val clipWithFloorTail = SharedVideoMetadata(
            id = "athlete_then_floor_tail",
            durationMs = 10_000L,
            motionScore = 0.72f,
            actionPeaks = listOf(2500L, 4000L, 8000L),
            motionTimeline = listOf(
                MotionTimelineSample(1200L, 0.40f),
                MotionTimelineSample(2500L, 0.68f),
                MotionTimelineSample(4000L, 0.72f),
                MotionTimelineSample(5200L, 0.50f),
                MotionTimelineSample(6800L, 0.90f, panUniformity = 0.92f),
                MotionTimelineSample(8000L, 0.94f, panUniformity = 0.95f),
                MotionTimelineSample(9200L, 0.91f, panUniformity = 0.93f)
            ),
            subjectPresenceTimestampsMs = listOf(1000L, 2500L, 4000L, 5200L),
            poseSampledTimestampsMs = listOf(1000L, 2500L, 4000L, 5200L, 6800L, 8000L, 9200L)
        )
        val cleanClip = SharedVideoMetadata(
            id = "clean_athlete",
            durationMs = 8_000L,
            motionScore = 0.55f,
            actionPeaks = listOf(3000L, 5500L),
            motionTimeline = listOf(
                MotionTimelineSample(1500L, 0.45f),
                MotionTimelineSample(3000L, 0.62f),
                MotionTimelineSample(5500L, 0.60f),
                MotionTimelineSample(7000L, 0.42f)
            ),
            subjectPresenceTimestampsMs = listOf(1500L, 3000L, 5500L, 7000L),
            poseSampledTimestampsMs = listOf(1500L, 3000L, 5500L, 7000L)
        )

        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(136.0, 12_000L)
        val energy = FloatArray(24) { 0.85f }
        val director = AiDirectorCore()

        for (style in DirectorStyle.entries) {
            val plan = director.generateEditPlan(
                videos = listOf(clipWithFloorTail, cleanClip),
                beatTimestamps = beats,
                targetDurationSec = 12,
                audioEnergyBuckets = energy,
                effectiveBpm = 136,
                directorStyle = style
            )
            val tailViolations = plan.filter { it.videoIndex == 0 && it.endTimeMs > 6200L }
            assertTrue(
                "Lo stile $style deve evitare la coda pavimento 6800..9200ms (violazioni: $tailViolations)",
                tailViolations.isEmpty()
            )
            val totalTimelineMs = plan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue(abs(totalTimelineMs - 12_000L) <= 200L)
        }
    }

    @Test
    fun motionSadCore_detectsHighPanUniformityOnUniformShiftVsFocalSubject() {
        val w = MotionSadCore.FRAME_WIDTH
        val h = MotionSadCore.FRAME_HEIGHT
        val bytesPerFrame = MotionSadCore.FRAME_RGB_BYTES

        // 1. Uniform pan (all blocks move strongly across the entire frame)
        val panF1 = ByteArray(bytesPerFrame)
        val panF2 = ByteArray(bytesPerFrame)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = (y * w + x) * 3
                val v1 = ((x * 29 + y * 17) % 180)
                val v2 = (v1 + 45).coerceAtMost(255)
                panF1[p] = v1.toByte()
                panF1[p + 1] = v1.toByte()
                panF1[p + 2] = v1.toByte()
                panF2[p] = v2.toByte()
                panF2[p + 1] = v2.toByte()
                panF2[p + 2] = v2.toByte()
            }
        }
        val panTimeline = MotionSadCore.computeTimelineFromRgb24(listOf(panF1, panF2), listOf(0L, 1000L))
        assertEquals(1, panTimeline.size)
        assertTrue("Uniform pan must yield high panUniformity (${panTimeline[0].panUniformity})", panTimeline[0].panUniformity > 0.80f)

        // 2. Focal athlete motion (only central 16x16 region moves; background is static)
        val focalF1 = ByteArray(bytesPerFrame) { 20.toByte() }
        val focalF2 = ByteArray(bytesPerFrame) { 20.toByte() }
        for (y in 24 until 40) {
            for (x in 24 until 40) {
                val p = (y * w + x) * 3
                focalF2[p] = 160.toByte()
                focalF2[p + 1] = 160.toByte()
                focalF2[p + 2] = 160.toByte()
            }
        }
        val focalTimeline = MotionSadCore.computeTimelineFromRgb24(listOf(focalF1, focalF2), listOf(0L, 1000L))
        assertEquals(1, focalTimeline.size)
        assertFalse("Focal subject motion must not look like uniform floor pan", focalTimeline[0].panUniformity > 0.45f)
    }
}
