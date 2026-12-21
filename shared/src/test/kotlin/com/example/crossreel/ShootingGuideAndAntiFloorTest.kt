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
        assertTrue(ShootingGuideCore.QUICK_SPECS.any { it.contains("4–12") })
        assertTrue(ShootingGuideCore.DO_TIPS.size >= 5)
        assertTrue(ShootingGuideCore.DO_TIPS.any { it.title.contains("4–12") })
        assertTrue(ShootingGuideCore.DONT_TIPS.size >= 4)
        assertTrue(ShootingGuideCore.BUTTON_LABEL.isNotBlank())
        assertTrue(ShootingGuideCore.AI_SHIELD_NOTE.contains("Anti-Pavimento", ignoreCase = true))
        assertTrue(ShootingGuideCore.CLIP_PLAN_TITLE.isNotBlank())
        assertTrue(ShootingGuideCore.CLIP_PLAN_SUBTITLE.isNotBlank())
        assertTrue(ShootingGuideCore.CLIP_PLAN_RULE_NOTE.isNotBlank())
        assertEquals(listOf(10, 15, 20, 30, 45, 60), ShootingGuideCore.CLIP_PLAN_PRESETS.map { it.reelDurationSec })
        assertTrue(
            ShootingGuideCore.CLIP_PLAN_PRESETS.all {
                it.formatHint.isNotBlank() &&
                    it.idealClipCount.isNotBlank() &&
                    it.clipDurationRange.isNotBlank() &&
                    it.totalRawFootage.isNotBlank() &&
                    it.directorSummary.isNotBlank()
            }
        )
        assertTrue(ShootingGuideCore.DO_TIPS.all { it.badge.isNotBlank() && it.title.isNotBlank() && it.description.isNotBlank() })
        assertTrue(ShootingGuideCore.DONT_TIPS.all { it.badge.isNotBlank() && it.title.isNotBlank() && it.description.isNotBlank() })
        assertTrue(ShootingGuideCore.DONT_TIPS.any { it.badge.contains("1,5") })
        assertEquals(1500L, AiDirectorCore.MIN_IMPORT_CLIP_DURATION_MS)
    }

    @Test
    fun recommendedClipCounts_includeAllClipsAndEnableSpeedRampsOn15sAnd30sReels() {
        val scenarios = listOf(
            15 to 7,  // Preset 15s: 6-8 clip da 6s
            30 to 12  // Preset 30s: 10-14 clip da 6s
        )
        val director = AiDirectorCore()

        for ((targetSec, clipCount) in scenarios) {
            val clips = (0 until clipCount).map { idx ->
                SharedVideoMetadata(
                    id = "ideal_${targetSec}_$idx",
                    durationMs = 6_000L,
                    motionScore = 0.25f + (idx % 5) * 0.16f,
                    actionPeaks = listOf(2_000L, 4_000L),
                    motionTimeline = listOf(
                        MotionTimelineSample(1_500L, 0.35f + (idx % 4) * 0.12f),
                        MotionTimelineSample(3_000L, 0.65f + (idx % 3) * 0.10f),
                        MotionTimelineSample(4_500L, 0.45f + (idx % 4) * 0.10f)
                    ),
                    subjectPresenceTimestampsMs = listOf(1_500L, 3_000L, 4_500L),
                    poseSampledTimestampsMs = listOf(1_500L, 3_000L, 4_500L)
                )
            }
            val targetMs = targetSec * 1000L
            val beats = OnsetAudioAnalyzerCore.generateRegularBeats(145.0, targetMs)
            val energy = FloatArray((targetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { idx ->
                if (idx % 14 in 6..7) 0.42f else 0.84f
            }

            for (style in DirectorStyle.entries) {
                var sawRamp = false
                repeat(8) {
                    val plan = director.generateEditPlan(
                        videos = clips,
                        beatTimestamps = beats,
                        targetDurationSec = targetSec,
                        audioEnergyBuckets = energy,
                        directorStyle = style
                    )
                    assertEquals(
                        "Preset consigliato ${targetSec}s ($clipCount clip, $style) deve includere 100% delle clip",
                        (0 until clipCount).toSet(),
                        plan.map { it.videoIndex }.toSet()
                    )
                    if (plan.any { it.speed > 1.3 }) sawRamp = true
                }
                assertTrue(
                    "Preset consigliato ${targetSec}s ($clipCount clip, $style) deve mantenere attivi gli Speed-Ramp",
                    sawRamp
                )
            }
        }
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

    @Test
    fun fullCastAllocation_includesEveryValidUserClipIncludingCalmTripodAndShort1500msClips() {
        val longMixed = SharedVideoMetadata(
            id = "long_28s",
            durationMs = 28_000L,
            motionScore = 0.86f,
            actionPeaks = listOf(4_000L, 14_000L, 23_000L),
            motionTimeline = (1..13).map { i -> MotionTimelineSample(i * 2000L, 0.86f) }
        )
        val fast1 = SharedVideoMetadata(id = "fast_1", durationMs = 7_000L, motionScore = 0.92f, actionPeaks = listOf(3000L), motionTimeline = listOf(MotionTimelineSample(2000L, 0.92f), MotionTimelineSample(5000L, 0.88f)))
        val fast2 = SharedVideoMetadata(id = "fast_2", durationMs = 7_000L, motionScore = 0.80f, actionPeaks = listOf(3500L), motionTimeline = listOf(MotionTimelineSample(2000L, 0.80f), MotionTimelineSample(5000L, 0.78f)))
        val med1 = SharedVideoMetadata(id = "med_1", durationMs = 6_000L, motionScore = 0.46f, motionTimeline = listOf(MotionTimelineSample(2000L, 0.46f), MotionTimelineSample(4500L, 0.44f)))
        val med2 = SharedVideoMetadata(id = "med_2", durationMs = 6_000L, motionScore = 0.35f, motionTimeline = listOf(MotionTimelineSample(2000L, 0.35f), MotionTimelineSample(4500L, 0.33f)))
        val med3 = SharedVideoMetadata(id = "med_3", durationMs = 6_000L, motionScore = 0.26f, motionTimeline = listOf(MotionTimelineSample(2000L, 0.26f), MotionTimelineSample(4500L, 0.28f)))
        val tripodSetup = SharedVideoMetadata(id = "tripod_calm", durationMs = 5_000L, motionScore = 0.014f, motionTimeline = listOf(MotionTimelineSample(1500L, 0.014f), MotionTimelineSample(3500L, 0.015f)))
        val calm2 = SharedVideoMetadata(id = "calm_2", durationMs = 5_500L, motionScore = 0.09f, motionTimeline = listOf(MotionTimelineSample(1800L, 0.09f), MotionTimelineSample(3800L, 0.10f)))
        val short1550 = SharedVideoMetadata(id = "short_1550", durationMs = 1_550L, motionScore = 0.58f, motionTimeline = listOf(MotionTimelineSample(600L, 0.58f), MotionTimelineSample(1100L, 0.60f)))
        val short2100 = SharedVideoMetadata(id = "short_2100", durationMs = 2_100L, motionScore = 0.64f, motionTimeline = listOf(MotionTimelineSample(700L, 0.64f), MotionTimelineSample(1500L, 0.62f)))

        val videos = listOf(longMixed, fast1, fast2, med1, med2, med3, tripodSetup, calm2, short1550, short2100)
        val targetMs = 22_000L
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, targetMs)
        val energy = FloatArray((targetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { idx ->
            if (idx in 18..24) 0.42f else 0.85f
        }
        val director = AiDirectorCore()

        for (style in DirectorStyle.entries) {
            val plan = director.generateEditPlan(
                videos = videos,
                beatTimestamps = beats,
                targetDurationSec = 22,
                audioEnergyBuckets = energy,
                directorStyle = style
            )
            val usedVideos = plan.map { it.videoIndex }.toSet()
            assertEquals(
                "Lo stile $style deve includere tutte e 10 le clip valide selezionate dall'utente (usate: $usedVideos)",
                (0..9).toSet(),
                usedVideos
            )
            val totalTimelineMs = plan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue("Durata timeline $style (${totalTimelineMs}ms) distante da ${targetMs}ms", abs(totalTimelineMs - targetMs) <= 200L)
        }
    }

    @Test
    fun fullCastAllocation_excludesFloorMistakeWhileIncludingAllOtherValidClips() {
        val floorMistake = SharedVideoMetadata(
            id = "floor_walk_error",
            durationMs = 7_000L,
            motionScore = 0.91f,
            actionPeaks = listOf(2000L, 4500L),
            motionTimeline = listOf(
                MotionTimelineSample(1500L, 0.90f, panUniformity = 0.93f),
                MotionTimelineSample(3500L, 0.92f, panUniformity = 0.94f),
                MotionTimelineSample(5500L, 0.91f, panUniformity = 0.92f)
            ),
            subjectPresenceTimestampsMs = emptyList(),
            poseSampledTimestampsMs = listOf(1000L, 2500L, 4000L, 5500L)
        )
        val validClips = (1..8).map { idx ->
            SharedVideoMetadata(
                id = "valid_$idx",
                durationMs = 6_000L,
                motionScore = 0.15f + idx * 0.08f,
                motionTimeline = listOf(MotionTimelineSample(1800L, 0.15f + idx * 0.08f), MotionTimelineSample(4200L, 0.18f + idx * 0.08f)),
                subjectPresenceTimestampsMs = listOf(1800L, 4200L),
                poseSampledTimestampsMs = listOf(1800L, 4200L)
            )
        }
        val videos = listOf(floorMistake) + validClips
        val targetMs = 20_000L
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(138.0, targetMs)
        val energy = FloatArray((targetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { 0.84f }
        val director = AiDirectorCore()

        for (style in DirectorStyle.entries) {
            val plan = director.generateEditPlan(
                videos = videos,
                beatTimestamps = beats,
                targetDurationSec = 20,
                audioEnergyBuckets = energy,
                directorStyle = style
            )
            val usedVideos = plan.map { it.videoIndex }.toSet()
            assertFalse("Lo stile $style deve escludere l'errore pavimento (indice 0)", 0 in usedVideos)
            assertEquals(
                "Lo stile $style deve includere tutte le 8 clip valide (usate: $usedVideos)",
                (1..8).toSet(),
                usedVideos
            )
        }
    }

    @Test
    fun fullCastAllocation_neverRepeatsClipsWhenMoreClipsThanCuts() {
        val clips = (0 until 16).map { idx ->
            SharedVideoMetadata(
                id = "clip_$idx",
                durationMs = 5_000L,
                motionScore = 0.20f + (idx % 5) * 0.15f,
                motionTimeline = listOf(MotionTimelineSample(1500L, 0.20f + (idx % 5) * 0.15f), MotionTimelineSample(3500L, 0.22f + (idx % 5) * 0.15f))
            )
        }
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(136.0, 8_000L)
        val energy = FloatArray(16) { 0.85f }
        val director = AiDirectorCore()

        for (style in DirectorStyle.entries) {
            val plan = director.generateEditPlan(
                videos = clips,
                beatTimestamps = beats,
                targetDurationSec = 8,
                audioEnergyBuckets = energy,
                directorStyle = style
            )
            val distinctParentTransitions = mutableListOf<Int>()
            for (c in plan) {
                if (distinctParentTransitions.lastOrNull() != c.videoIndex) {
                    distinctParentTransitions.add(c.videoIndex)
                }
            }
            assertEquals(
                "Con 16 clip su un reel da 8s ($style), nessuna clip deve essere ripetuta finché ci sono clip inedite: $distinctParentTransitions",
                distinctParentTransitions.toSet().size,
                distinctParentTransitions.size
            )
        }
    }
}
