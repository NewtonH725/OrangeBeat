package com.example.crossreel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class AudioEngineV4Test {

    @Test
    fun shuffleBagSelector_cyclesAllTracksWithoutConsecutiveDuplicates() {
        val rng = Random(42)
        for (genre in MusicGenre.entries) {
            var bag = emptyList<String>()
            var lastId: String? = null
            val seenInCycle = mutableSetOf<String>()

            repeat(100) { idx ->
                val pick = ShuffleBagSelector.selectNextTrack(genre, bag, lastId, rng)
                if (lastId != null) {
                    assertNotEquals("Ripetizione consecutiva al passo $idx per $genre", lastId, pick.track.id)
                }
                seenInCycle.add(pick.track.id)
                bag = pick.remainingBagIds
                lastId = pick.lastPickedId

                if ((idx + 1) % 4 == 0) {
                    assertEquals("Il mazzo di $genre deve coprire tutte e 4 le tracce prima di rimescolarsi", 4, seenInCycle.size)
                    seenInCycle.clear()
                }
            }
        }
    }

    @Test
    fun onsetAnalyzer_detectsHighOctaneBpmOnCompressedBassHeavySignal() {
        val sampleRate = 44100
        val durationSec = 20
        val totalSamples = sampleRate * durationSec
        val targetBpm = 145.0
        val beatIntervalSamples = (sampleRate * 60.0 / targetBpm).toInt()

        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Basso continuo pesante a 90 Hz (simula chitarra/sub saturo)
            var sample = 7000.0 * sin(2.0 * PI * 90.0 * t)
            // Transiente percussivo netto (kick + pick/snare click) ogni beat a 145 BPM
            val posInBeat = i % beatIntervalSamples
            if (posInBeat < 1600) {
                val env = 1.0 - (posInBeat / 1600.0)
                sample += 14000.0 * env * sin(2.0 * PI * 2600.0 * t)
                sample += 10000.0 * env * sin(2.0 * PI * 110.0 * t)
            }
            val clamped = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (clamped and 0xFF).toByte()
            pcm[i * 2 + 1] = ((clamped ushr 8) and 0xFF).toByte()
        }

        val acc = OnsetAudioAnalyzerCore.FeatureAccumulator(sampleRate = sampleRate, channelCount = 1)
        acc.feedPcmChunk(pcm)
        val plan = OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
            accumulator = acc,
            targetDurationMs = 15_000L,
            nominalBpm = 145
        )

        assertTrue("BPM rilevato ${plan.effectiveBpm} fuori range atteso 140..150", plan.effectiveBpm in 140..150)
        assertTrue("Troppi pochi beat rilevati: ${plan.beatTimestampsMs.size}", plan.beatTimestampsMs.size >= 30)
    }

    @Test
    fun onsetAnalyzer_avoidsSilentBreakdownAndPicksHighEnergyWindow() {
        val sampleRate = 44100
        val totalSec = 45
        val totalSamples = sampleRate * totalSec
        val beatIntervalSamples = (sampleRate * 60.0 / 140.0).toInt()

        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val sec = i / sampleRate
            val t = i.toDouble() / sampleRate
            // Primi 22 secondi: buco/intro moscia quasi muta; secondi 22..45: drop esplosivo
            val ampScale = if (sec < 22) 0.12 else 1.0
            var sample = ampScale * 4000.0 * sin(2.0 * PI * 100.0 * t)
            val posInBeat = i % beatIntervalSamples
            if (posInBeat < 1400) {
                val env = 1.0 - (posInBeat / 1400.0)
                sample += ampScale * 15000.0 * env * sin(2.0 * PI * 2400.0 * t)
            }
            val clamped = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (clamped and 0xFF).toByte()
            pcm[i * 2 + 1] = ((clamped ushr 8) and 0xFF).toByte()
        }

        val acc = OnsetAudioAnalyzerCore.FeatureAccumulator(sampleRate = sampleRate, channelCount = 1)
        acc.feedPcmChunk(pcm)
        val plan = OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
            accumulator = acc,
            targetDurationMs = 15_000L,
            nominalBpm = 140
        )

        assertTrue(
            "startOffsetMs=${plan.startOffsetMs} deve evitare la zona lenta 0..21s e partire >= 21500ms",
            plan.startOffsetMs >= 21_500L
        )
    }

    @Test
    fun motionSadCore_activeBlockDetectsTripodSubjectMovement() {
        val w = MotionSadCore.FRAME_WIDTH
        val h = MotionSadCore.FRAME_HEIGHT
        val f1 = IntArray(w * h) { 0xFF202020.toInt() }
        val f2 = IntArray(w * h) { 0xFF202020.toInt() }

        // Soggetto attivo solo in un rettangolo 16x24 (3 blocchi su 64 -> ~6% pixel totali), sfondo 100% fermo
        for (y in 20 until 44) {
            for (x in 24 until 40) {
                f2[y * w + x] = 0xFFC8C8C8.toInt()
            }
        }

        val score = MotionSadCore.computeActiveBlockScoreFromArgb(listOf(f1, f2))
        assertTrue("Active-Block score ($score) deve rilevare chiaramente il movimento (> 0.45f) anche su sfondo statico", score > 0.45f)
    }

    @Test
    fun aiDirectorCore_startsWithPunchyCutWhenAudioEnergyIsHigh() {
        val videos = listOf(
            SharedVideoMetadata("v1", 10_000L, motionScore = 0.8f, actionPeaks = listOf(3000L, 6000L)),
            SharedVideoMetadata("v2", 10_000L, motionScore = 0.7f, actionPeaks = listOf(4000L, 7500L))
        )
        val beats = OnsetAudioAnalyzerCore.generateRegularBeats(140.0, 15_000L)
        val highEnergy = FloatArray(30) { 0.90f }

        val plan = AiDirectorCore().generateEditPlan(
            videos = videos,
            beatTimestamps = beats,
            targetDurationSec = 15,
            audioEnergyBuckets = highEnergy
        )

        assertTrue("Il piano non deve essere vuoto", plan.isNotEmpty())
        val firstCutTimelineMs = ((plan.first().endTimeMs - plan.first().startTimeMs) / plan.first().speed).toLong()
        assertTrue(
            "Il primo taglio deve essere incisivo (<= 1100ms, max 2 battiti a 140 BPM), invece è ${firstCutTimelineMs}ms",
            firstCutTimelineMs <= 1100L
        )
    }

    @Test
    fun onsetAnalyzer_populatesHighResWaveformEnvelopeAndDropTimestamp() {
        val sampleRate = 44100
        val totalSec = 20
        val totalSamples = sampleRate * totalSec
        val beatIntervalSamples = (sampleRate * 60.0 / 140.0).toInt()

        val pcm = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val sec = i / sampleRate
            val t = i.toDouble() / sampleRate
            // Primi 6 secondi leggeri (buildup), da 6s in poi drop ad alta energia
            val ampScale = if (sec < 6) 0.22 else 1.0
            var sample = ampScale * 4500.0 * sin(2.0 * PI * 95.0 * t)
            val posInBeat = i % beatIntervalSamples
            if (posInBeat < 1400) {
                val env = 1.0 - (posInBeat / 1400.0)
                sample += ampScale * 14500.0 * env * sin(2.0 * PI * 2200.0 * t)
            }
            val clamped = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i * 2] = (clamped and 0xFF).toByte()
            pcm[i * 2 + 1] = ((clamped ushr 8) and 0xFF).toByte()
        }

        val acc = OnsetAudioAnalyzerCore.FeatureAccumulator(sampleRate = sampleRate, channelCount = 1)
        acc.feedPcmChunk(pcm)
        val plan = OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
            accumulator = acc,
            targetDurationMs = 15_000L,
            nominalBpm = 140
        )

        assertTrue(
            "waveformEnvelope deve avere risoluzione 25ms (~600 frame per 15s), trovato ${plan.waveformEnvelope.size}",
            plan.waveformEnvelope.size >= 580
        )
        assertTrue(
            "dropTimestampsMs non deve essere vuoto",
            plan.dropTimestampsMs.isNotEmpty()
        )
        assertTrue(
            "Ogni dropTimestampMs deve stare dentro 0..15000ms",
            plan.dropTimestampsMs.all { it in 0L..15_000L }
        )
    }
}
