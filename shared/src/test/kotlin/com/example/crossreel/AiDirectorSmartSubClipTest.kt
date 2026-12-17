package com.example.crossreel

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AiDirectorSmartSubClipTest {

    private fun buildMixed40sClip(id: String): SharedVideoMetadata {
        // 40s: 0..13s Bike 1 (calma viva ~0.16), 13..27s SkiErg (esplosiva ~0.85), 27..40s Bike 2 (calma viva ~0.18)
        val timeline = (1..19).map { idx ->
            val timeMs = idx * 2000L
            val score = when {
                timeMs < 13_000L -> 0.16f
                timeMs < 27_000L -> 0.85f
                else -> 0.18f
            }
            MotionTimelineSample(timeMs = timeMs, score = score)
        }
        return SharedVideoMetadata(
            id = id,
            durationMs = 40_000L,
            motionScore = 0.45f,
            actionPeaks = listOf(16_000L, 20_000L, 24_000L),
            motionTimeline = timeline
        )
    }

    @Test
    fun balancedMode_splitsLong40sClipAndIncludesBikeZonesIn30s45s60s() {
        val mixed40s = buildMixed40sClip("mixed_40s")
        val fastSki = SharedVideoMetadata(
            id = "fast_ski",
            durationMs = 10_000L,
            motionScore = 0.88f,
            actionPeaks = listOf(3000L, 6500L),
            motionTimeline = listOf(
                MotionTimelineSample(2000L, 0.85f),
                MotionTimelineSample(5000L, 0.90f),
                MotionTimelineSample(8000L, 0.86f)
            )
        )
        val videos = listOf(mixed40s, fastSki)
        val director = AiDirectorCore()

        for (durationSec in listOf(30, 45, 60)) {
            val targetMs = durationSec * 1000L
            val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, targetMs)
            // Energia musicale alta e costante (simula Rock/Techno dopo Best-Window Drop Scanner)
            val energy = FloatArray((targetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { 0.84f }

            val plan = director.generateEditPlan(
                videos = videos,
                beatTimestamps = beats,
                targetDurationSec = durationSec,
                audioEnergyBuckets = energy,
                effectiveBpm = 140,
                directorStyle = DirectorStyle.BALANCED
            )

            assertTrue("Il piano da ${durationSec}s non deve essere vuoto", plan.isNotEmpty())

            val totalTimelineMs = plan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue(
                "Durata timeline (${totalTimelineMs}ms) distante dal target (${targetMs}ms) su ${durationSec}s",
                abs(totalTimelineMs - targetMs) <= 200L
            )

            val bikeCuts = plan.filter { cut ->
                cut.videoIndex == 0 && (cut.endTimeMs <= 13_500L || cut.startTimeMs >= 26_500L)
            }
            assertTrue(
                "Su ${durationSec}s in modalità Bilanciato devono essere incluse le zone Bike della clip da 40s (trovate: ${bikeCuts.size})",
                bikeCuts.isNotEmpty()
            )

            val calmCuts = plan.filter { it.section == "INTRO" || it.section == "BREAKDOWN" }
            assertTrue("Su ${durationSec}s devono essere presenti sezioni INTRO/BREAKDOWN", calmCuts.isNotEmpty())

            val hasExtendedCalmCut = calmCuts.any { cut ->
                val tlMs = ((cut.endTimeMs - cut.startTimeMs) / cut.speed).toLong()
                tlMs >= 1450L
            }
            assertTrue("Almeno un intermezzo calmo su ${durationSec}s deve avere durata distesa >= 1450ms", hasExtendedCalmCut)
        }
    }

    @Test
    fun adrenalineMode_allocatesMoreTimelineToHighMotionThanBalanced() {
        val mixed40s = buildMixed40sClip("mixed_40s")
        val fastSki = SharedVideoMetadata(
            id = "fast_ski",
            durationMs = 10_000L,
            motionScore = 0.90f,
            actionPeaks = listOf(3000L, 6500L),
            motionTimeline = listOf(
                MotionTimelineSample(2000L, 0.88f),
                MotionTimelineSample(5000L, 0.92f),
                MotionTimelineSample(8000L, 0.89f)
            )
        )
        val videos = listOf(mixed40s, fastSki)
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, 45_000L)
        val energy = FloatArray(90) { 0.85f }
        val director = AiDirectorCore()

        fun highMotionMs(style: DirectorStyle): Long {
            val plan = director.generateEditPlan(
                videos = videos,
                beatTimestamps = beats,
                targetDurationSec = 45,
                audioEnergyBuckets = energy,
                effectiveBpm = 140,
                directorStyle = style
            )
            return plan.filter { cut ->
                cut.videoIndex == 1 || (cut.videoIndex == 0 && cut.startTimeMs >= 12_500L && cut.endTimeMs <= 27_500L)
            }.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
        }

        val adrenalineHighMs = highMotionMs(DirectorStyle.ADRENALINE)
        val balancedHighMs = highMotionMs(DirectorStyle.BALANCED)
        assertTrue(
            "Adrenalina (${adrenalineHighMs}ms) deve dedicare più tempo alle scene ad alto movimento rispetto a Bilanciato (${balancedHighMs}ms)",
            adrenalineHighMs > balancedHighMs
        )
    }

    @Test
    fun balancedMode_prefersAliveBikeOverDeadStaticClipInCalmSections() {
        val deadStatic = SharedVideoMetadata(
            id = "dead_wall",
            durationMs = 8_000L,
            motionScore = 0.005f,
            motionTimeline = listOf(MotionTimelineSample(2000L, 0.005f), MotionTimelineSample(5000L, 0.004f))
        )
        val bikeAlive = SharedVideoMetadata(
            id = "bike_alive",
            durationMs = 8_000L,
            motionScore = 0.16f,
            motionTimeline = listOf(MotionTimelineSample(2000L, 0.15f), MotionTimelineSample(5000L, 0.17f))
        )
        val fastSki = SharedVideoMetadata(
            id = "fast_ski",
            durationMs = 10_000L,
            motionScore = 0.88f,
            actionPeaks = listOf(3500L, 7000L),
            motionTimeline = listOf(MotionTimelineSample(3000L, 0.88f), MotionTimelineSample(7000L, 0.88f))
        )

        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, 30_000L)
        val energy = FloatArray(60) { 0.82f }
        val plan = AiDirectorCore().generateEditPlan(
            videos = listOf(deadStatic, bikeAlive, fastSki),
            beatTimestamps = beats,
            targetDurationSec = 30,
            audioEnergyBuckets = energy,
            effectiveBpm = 140,
            directorStyle = DirectorStyle.BALANCED
        )

        val calmCuts = plan.filter { it.section == "INTRO" || it.section == "BREAKDOWN" }
        assertTrue("Devono esserci tagli calmi", calmCuts.isNotEmpty())
        val bikeCalmCount = calmCuts.count { it.videoIndex == 1 }
        val deadCalmCount = calmCuts.count { it.videoIndex == 0 }
        assertTrue(
            "Le sezioni calme devono preferire la Bike viva ($bikeCalmCount) rispetto alla clip morta ($deadCalmCount)",
            bikeCalmCount > deadCalmCount
        )
    }

    @Test
    fun motionSadCore_timelineDistinguishesCalmAndDynamicSegments() {
        val w = MotionSadCore.FRAME_WIDTH
        val h = MotionSadCore.FRAME_HEIGHT
        val f0 = IntArray(w * h) { 0xFF202020.toInt() }
        val f1 = IntArray(w * h) { 0xFF202020.toInt() }
        val f2 = IntArray(w * h) { 0xFF202020.toInt() }

        // f0 -> f1: micro-oscillazione calma
        for (y in 24 until 36) {
            for (x in 24 until 36) {
                f1[y * w + x] = 0xFF343434.toInt()
            }
        }
        // f1 -> f2: movimento esplosivo su buona parte dei blocchi attivi
        for (y in 12 until 52) {
            for (x in 16 until 48) {
                f2[y * w + x] = 0xFFD0D0D0.toInt()
            }
        }

        val timeline = MotionSadCore.computeTimelineFromArgb(
            argbFrames = listOf(f0, f1, f2),
            timestampsMs = listOf(2000L, 4000L, 6000L)
        )
        assertTrue("Devono esserci 2 campioni timeline", timeline.size == 2)
        assertTrue("Il tratto calmo (${timeline[0].score}) deve avere score inferiore al tratto esplosivo (${timeline[1].score})", timeline[0].score < timeline[1].score)
        assertTrue("Il tratto esplosivo deve avere score > 0.50f (era ${timeline[1].score})", timeline[1].score > 0.50f)
    }

    @Test
    fun directorStyle_preservesBalancedAndAdrenalineOrderAndDefault() {
        assertTrue(DirectorStyle.entries.size == 3)
        assertTrue(DirectorStyle.entries[0] == DirectorStyle.BALANCED)
        assertTrue(DirectorStyle.entries[1] == DirectorStyle.ADRENALINE)
        assertTrue(DirectorStyle.entries[2] == DirectorStyle.REFERENCE)
    }

    @Test
    fun referenceMode_generatesAccurateTimelineAcross15s30s45s60sAndAvoidsDeadStatic() {
        val deadStatic = SharedVideoMetadata(
            id = "dead_wall",
            durationMs = 10_000L,
            motionScore = 0.005f,
            motionTimeline = listOf(MotionTimelineSample(2000L, 0.005f), MotionTimelineSample(6000L, 0.004f))
        )
        val mixed40s = buildMixed40sClip("mixed_40s")
        val fastSki = SharedVideoMetadata(
            id = "fast_ski",
            durationMs = 12_000L,
            motionScore = 0.89f,
            actionPeaks = listOf(3000L, 6500L, 9500L),
            motionTimeline = listOf(
                MotionTimelineSample(2500L, 0.86f),
                MotionTimelineSample(6000L, 0.91f),
                MotionTimelineSample(9500L, 0.88f)
            )
        )
        val videos = listOf(deadStatic, mixed40s, fastSki)
        val director = AiDirectorCore()

        for (durationSec in listOf(15, 30, 45, 60)) {
            val targetMs = durationSec * 1000L
            val beats = OnsetAudioAnalyzerCore.generateRegularBeats(136.0, targetMs)
            val energy = FloatArray((targetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { idx ->
                if (idx % 12 in 5..6) 0.48f else 0.82f
            }

            val plan = director.generateEditPlan(
                videos = videos,
                beatTimestamps = beats,
                targetDurationSec = durationSec,
                audioEnergyBuckets = energy,
                effectiveBpm = 136,
                directorStyle = DirectorStyle.REFERENCE
            )

            assertTrue("Il piano REFERENCE da ${durationSec}s non deve essere vuoto", plan.isNotEmpty())
            val totalTimelineMs = plan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue(
                "Durata timeline REFERENCE (${totalTimelineMs}ms) distante dal target (${targetMs}ms) su ${durationSec}s",
                abs(totalTimelineMs - targetMs) <= 200L
            )
            assertTrue(
                "Tutte le clip del piano REFERENCE devono avere intervalli validi",
                plan.all { it.startTimeMs >= 0L && it.endTimeMs > it.startTimeMs && it.speed > 0.0 }
            )
            val deadCuts = plan.count { it.videoIndex == 0 }
            val aliveCuts = plan.count { it.videoIndex != 0 }
            assertTrue(
                "REFERENCE deve evitare la clip statica morta ($deadCuts) rispetto alle clip vive ($aliveCuts)",
                aliveCuts > deadCuts
            )
        }
    }

    @Test
    fun referenceMode_respectsCustomCalibratedReferenceDirectorProfile() {
        val mixed40s = buildMixed40sClip("mixed_40s")
        val fastSki = SharedVideoMetadata(
            id = "fast_ski",
            durationMs = 12_000L,
            motionScore = 0.90f,
            actionPeaks = listOf(3000L, 6500L, 9500L),
            motionTimeline = listOf(
                MotionTimelineSample(2500L, 0.88f),
                MotionTimelineSample(6000L, 0.92f),
                MotionTimelineSample(9500L, 0.89f)
            )
        )
        val videos = listOf(mixed40s, fastSki)
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, 30_000L)
        val energy = FloatArray(60) { 0.80f }

        val rapidProfile = ReferenceDirectorProfile(
            profileId = "test-rapid",
            dropPatternShort = listOf(1, 1, 1, 1),
            dropPatternLong = listOf(1, 1, 1, 1),
            climaxPattern = listOf(1, 1, 1, 1),
            breakdownEnergyMax = 0.30f,
            dropEnergyMin = 0.65f,
            enableIntroWindowOnLongReels = false,
            highEnergyMotionWeight = 0.92f,
            speedRampProbability = 0.0f,
            adaptiveSlowMoProbability = 0.0f
        )
        val calmProfile = ReferenceDirectorProfile(
            profileId = "test-calm",
            introPattern = listOf(4, 4),
            buildupPattern = listOf(4, 2, 4),
            dropPatternShort = listOf(4, 2, 4),
            dropPatternLong = listOf(4, 2, 4),
            breakdownPattern = listOf(4, 4),
            climaxPattern = listOf(4, 2),
            breakdownEnergyMax = 0.85f,
            dropEnergyMin = 0.90f,
            enableIntroWindowOnLongReels = true,
            calmInverseMotionWeight = 0.90f,
            calmAliveBonus = 0.35f,
            speedRampProbability = 0.0f,
            adaptiveSlowMoProbability = 0.0f
        )

        val rapidPlan = AiDirectorCore(rapidProfile).generateEditPlan(
            videos = videos,
            beatTimestamps = beats,
            targetDurationSec = 30,
            audioEnergyBuckets = energy,
            effectiveBpm = 140,
            directorStyle = DirectorStyle.REFERENCE
        )
        val calmPlan = AiDirectorCore(calmProfile).generateEditPlan(
            videos = videos,
            beatTimestamps = beats,
            targetDurationSec = 30,
            audioEnergyBuckets = energy,
            effectiveBpm = 140,
            directorStyle = DirectorStyle.REFERENCE
        )

        assertTrue(
            "Il profilo rapido (${rapidPlan.size} tagli) deve produrre più tagli del profilo disteso (${calmPlan.size} tagli)",
            rapidPlan.size > calmPlan.size
        )
    }

    @Test
    fun referenceMode_appliesFrequentSlowMotionEvenWithoutMlKitActionPeaksOnAbundantFootage() {
        val rawClip1 = SharedVideoMetadata(
            id = "raw_1",
            durationMs = 15_000L,
            motionScore = 0.24f,
            actionPeaks = emptyList(),
            motionTimeline = listOf(
                MotionTimelineSample(2500L, 0.18f),
                MotionTimelineSample(6000L, 0.29f),
                MotionTimelineSample(9500L, 0.34f),
                MotionTimelineSample(12500L, 0.20f)
            )
        )
        val rawClip2 = SharedVideoMetadata(
            id = "raw_2",
            durationMs = 15_000L,
            motionScore = 0.28f,
            actionPeaks = emptyList(),
            motionTimeline = listOf(
                MotionTimelineSample(2500L, 0.22f),
                MotionTimelineSample(6500L, 0.36f),
                MotionTimelineSample(10500L, 0.30f),
                MotionTimelineSample(13000L, 0.24f)
            )
        )
        val rawClip3 = SharedVideoMetadata(
            id = "raw_3",
            durationMs = 15_000L,
            motionScore = 0.32f,
            actionPeaks = emptyList(),
            motionTimeline = listOf(
                MotionTimelineSample(3000L, 0.25f),
                MotionTimelineSample(7000L, 0.40f),
                MotionTimelineSample(11000L, 0.31f),
                MotionTimelineSample(13500L, 0.22f)
            )
        )
        val videos = listOf(rawClip1, rawClip2, rawClip3)
        val targetSec = 25
        val targetMs = targetSec * 1000L
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(145.0, targetMs)
        val energy = FloatArray((targetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { idx ->
            when {
                idx < 6 -> 0.55f
                idx in 22..29 -> 0.35f
                else -> 0.80f
            }
        }

        val plan = AiDirectorCore().generateEditPlan(
            videos = videos,
            beatTimestamps = beats,
            targetDurationSec = targetSec,
            audioEnergyBuckets = energy,
            effectiveBpm = 145,
            directorStyle = DirectorStyle.REFERENCE
        )

        assertTrue("Il piano REFERENCE non deve essere vuoto", plan.isNotEmpty())
        val totalTimelineMs = plan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
        assertTrue(
            "Durata timeline REFERENCE (${totalTimelineMs}ms) distante dal target (${targetMs}ms)",
            abs(totalTimelineMs - targetMs) <= 200L
        )
        val slowMoSegments = plan.count { it.speed < 0.95 }
        assertTrue(
            "REFERENCE deve applicare frequentemente slow-motion anche su clip grezze senza actionPeaks ML Kit (trovati: $slowMoSegments)",
            slowMoSegments >= 3
        )
    }

    @Test
    fun referenceMode_guaranteesVisibleSlowMotionOnScarceShortAndReusedClips() {
        val director = AiDirectorCore()

        // Scenario 1: clip corte scarse (4 x 3600ms -> ~13.0s utilizzabili per un reel da 15s, coverageRatio < 1.0)
        val scarceClips = (1..4).map { idx ->
            SharedVideoMetadata(
                id = "scarce_$idx",
                durationMs = 3600L,
                motionScore = 0.25f + idx * 0.05f,
                actionPeaks = emptyList(),
                motionTimeline = listOf(
                    MotionTimelineSample(900L, 0.22f + idx * 0.04f),
                    MotionTimelineSample(1800L, 0.34f + idx * 0.04f),
                    MotionTimelineSample(2700L, 0.26f + idx * 0.04f)
                )
            )
        }
        val scarceTargetMs = 15_000L
        val scarceBeats = OnsetAudioAnalyzerCore.generateRegularBeats(156.0, scarceTargetMs)
        val scarceEnergy = FloatArray((scarceTargetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { 0.80f }

        // Scenario 2: 5 clip medie (4500ms) riutilizzate per un reel da 30s a 150 BPM
        val reusedClips = (1..5).map { idx ->
            SharedVideoMetadata(
                id = "reused_$idx",
                durationMs = 4500L,
                motionScore = 0.28f + idx * 0.04f,
                actionPeaks = emptyList(),
                motionTimeline = listOf(
                    MotionTimelineSample(1100L, 0.24f + idx * 0.03f),
                    MotionTimelineSample(2250L, 0.38f + idx * 0.03f),
                    MotionTimelineSample(3400L, 0.27f + idx * 0.03f)
                )
            )
        }
        val reusedTargetMs = 30_000L
        val reusedBeats = OnsetAudioAnalyzerCore.generateRegularBeats(150.0, reusedTargetMs)
        val reusedEnergy = FloatArray((reusedTargetMs / OnsetAudioAnalyzerCore.ENERGY_BUCKET_MS).toInt()) { idx ->
            if (idx in 12..16) 0.45f else 0.82f
        }

        for (iter in 1..20) {
            val scarcePlan = director.generateEditPlan(
                videos = scarceClips,
                beatTimestamps = scarceBeats,
                targetDurationSec = 15,
                audioEnergyBuckets = scarceEnergy,
                effectiveBpm = 156,
                directorStyle = DirectorStyle.REFERENCE
            )
            val scarceTimelineMs = scarcePlan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue(
                "Iter $iter: durata timeline scarsa (${scarceTimelineMs}ms) distante da ${scarceTargetMs}ms",
                abs(scarceTimelineMs - scarceTargetMs) <= 200L
            )
            val scarceSlowSegs = scarcePlan.filter { it.speed < 0.95 }
            assertTrue(
                "Iter $iter: clip scarse devono avere >= 3 segmenti slow-motion (trovati ${scarceSlowSegs.size})",
                scarceSlowSegs.size >= 3
            )
            val scarceSlowTimeMs = scarceSlowSegs.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue(
                "Iter $iter: tempo totale slow-motion scarso (${scarceSlowTimeMs}ms) deve essere >= 3500ms",
                scarceSlowTimeMs >= 3500L
            )
            assertTrue(
                "Iter $iter: almeno uno slow-motion scarso deve durare >= 1100ms su schermo",
                scarceSlowSegs.any { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() >= 1100L }
            )

            val reusedPlan = director.generateEditPlan(
                videos = reusedClips,
                beatTimestamps = reusedBeats,
                targetDurationSec = 30,
                audioEnergyBuckets = reusedEnergy,
                effectiveBpm = 150,
                directorStyle = DirectorStyle.REFERENCE
            )
            val reusedTimelineMs = reusedPlan.sumOf { ((it.endTimeMs - it.startTimeMs) / it.speed).toLong() }
            assertTrue(
                "Iter $iter: durata timeline riutilizzata (${reusedTimelineMs}ms) distante da ${reusedTargetMs}ms",
                abs(reusedTimelineMs - reusedTargetMs) <= 200L
            )
            val reusedSlowCount = reusedPlan.count { it.speed < 0.95 }
            assertTrue(
                "Iter $iter: clip riutilizzate devono avere >= 6 segmenti slow-motion (trovati $reusedSlowCount)",
                reusedSlowCount >= 6
            )

            var cursorMs = 0L
            var hasSlowFirstHalf = false
            var hasSlowSecondHalf = false
            for (seg in reusedPlan) {
                val durMs = ((seg.endTimeMs - seg.startTimeMs) / seg.speed).toLong()
                if (seg.speed < 0.95) {
                    if (cursorMs < 15_000L) hasSlowFirstHalf = true
                    if (cursorMs >= 15_000L) hasSlowSecondHalf = true
                }
                cursorMs += durMs
            }
            assertTrue("Iter $iter: deve esserci slow-motion nella prima metà (0..15s)", hasSlowFirstHalf)
            assertTrue("Iter $iter: deve esserci slow-motion anche nella seconda metà (15..30s)", hasSlowSecondHalf)
        }
    }
}
