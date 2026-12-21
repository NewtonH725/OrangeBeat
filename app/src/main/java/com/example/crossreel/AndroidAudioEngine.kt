package com.example.crossreel

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import androidx.annotation.RawRes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteOrder

data class AndroidAudioSession(
    val audioSource: AudioSource.RawResource,
    val spec: BundledTrackSpec,
    val slicePlan: AudioSlicePlan
)

/**
 * Motore Audio Unificato Android (Audio Engine v4):
 * 100% On-Device & Offline, seleziona tramite Shuffle-Bag su SharedPreferences
 * e analizza l'intera traccia da 60s con OnsetAudioAnalyzerCore per trovare il drop ottimale.
 */
object AndroidAudioEngine {

    private const val TAG = "AndroidAudioEngine"
    private const val PREFS_NAME = "orangebeat_audio_engine_v4"
    private const val PREF_BAG_PREFIX = "bag_"
    private const val PREF_LAST_PREFIX = "last_"
    private const val PREF_SEED_PREFIX = "variation_seed_"
    private const val DECODE_TIMEOUT_MS = 10_000L

    @RawRes
    fun resolveRawResId(trackId: String): Int = when (trackId) {
        "rock_01" -> R.raw.rock_01
        "rock_02" -> R.raw.rock_02
        "rock_03" -> R.raw.rock_03
        "rock_04" -> R.raw.rock_04
        "metal_01" -> R.raw.metal_01
        "metal_02" -> R.raw.metal_02
        "metal_03" -> R.raw.metal_03
        "metal_04" -> R.raw.metal_04
        "techno_01" -> R.raw.techno_01
        "techno_02" -> R.raw.techno_02
        "techno_03" -> R.raw.techno_03
        "techno_04" -> R.raw.techno_04
        "dubstep_01" -> R.raw.dubstep_01
        "dubstep_02" -> R.raw.dubstep_02
        "dubstep_03" -> R.raw.dubstep_03
        "dubstep_04" -> R.raw.dubstep_04
        else -> R.raw.techno_01
    }

    suspend fun prepareSession(
        context: Context,
        genreInput: String,
        targetDurationMs: Long
    ): AndroidAudioSession {
        val genre = MusicGenre.fromInput(genreInput)

        val pick = withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val store = object : BagHistoryStore {
                override fun readBagIds(genreKey: String): List<String> =
                    prefs.getString("$PREF_BAG_PREFIX$genreKey", "")
                        .orEmpty()
                        .split(',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }

                override fun readLastPickedId(genreKey: String): String? =
                    prefs.getString("$PREF_LAST_PREFIX$genreKey", null)

                override fun readVariationSeed(trackId: String): Int =
                    prefs.getInt("$PREF_SEED_PREFIX$trackId", 0)

                override fun saveSelection(
                    genreKey: String,
                    remainingBagIds: List<String>,
                    lastPickedId: String,
                    trackId: String,
                    nextVariationSeed: Int
                ) {
                    prefs.edit()
                        .putString("$PREF_BAG_PREFIX$genreKey", remainingBagIds.joinToString(","))
                        .putString("$PREF_LAST_PREFIX$genreKey", lastPickedId)
                        .putInt("$PREF_SEED_PREFIX$trackId", nextVariationSeed)
                        .apply()
                }
            }
            ShuffleBagSelector.selectNextTrackWithHistory(genre, store)
        }
        val spec = pick.track
        val variationSeed = pick.variationSeed

        val resId = resolveRawResId(spec.id)
        val slicePlan = analyzeTrackOnDefault(context, resId, spec.nominalBpm, targetDurationMs, variationSeed)

        Log.i(
            TAG,
            "Selezionato ${spec.id} (${genre.key}) -> offset=${slicePlan.startOffsetMs}ms, " +
                "BPM=${slicePlan.effectiveBpm}, beats=${slicePlan.beatTimestampsMs.size}"
        )

        return AndroidAudioSession(
            audioSource = AudioSource.RawResource(
                resId = resId,
                trackId = spec.id,
                startOffsetMs = slicePlan.startOffsetMs
            ),
            spec = spec,
            slicePlan = slicePlan
        )
    }

    private suspend fun analyzeTrackOnDefault(
        context: Context,
        @RawRes resId: Int,
        nominalBpm: Int,
        targetDurationMs: Long,
        variationSeed: Int
    ): AudioSlicePlan = withContext(Dispatchers.Default) {
        val deferred = CompletableDeferred<AudioSlicePlan>()

        val worker = Thread {
            try {
                val accumulator = decodeRawResourceToFeatures(context, resId)
                val plan = OnsetAudioAnalyzerCore.buildOptimalSlicePlan(
                    accumulator = accumulator,
                    targetDurationMs = targetDurationMs,
                    nominalBpm = nominalBpm,
                    variationSeed = variationSeed
                )
                deferred.complete(plan)
            } catch (e: Exception) {
                Log.w(TAG, "Analisi audio fallita per resId=$resId, uso fallback deterministico", e)
                deferred.complete(
                    OnsetAudioAnalyzerCore.buildFallbackSlicePlan(
                        nominalBpm = nominalBpm,
                        targetDurationMs = targetDurationMs
                    )
                )
            }
        }
        worker.name = "AudioEngineV4-Decoder"
        worker.isDaemon = true
        worker.start()

        val result = withTimeoutOrNull(DECODE_TIMEOUT_MS) { deferred.await() }
        if (result != null) {
            return@withContext result
        }

        Log.w(TAG, "Timeout decodifica audio ($DECODE_TIMEOUT_MS ms), uso griglia fallback")
        deferred.cancel()
        OnsetAudioAnalyzerCore.buildFallbackSlicePlan(
            nominalBpm = nominalBpm,
            targetDurationMs = targetDurationMs
        )
    }

    private fun decodeRawResourceToFeatures(
        context: Context,
        @RawRes resId: Int
    ): OnsetAudioAnalyzerCore.FeatureAccumulator {
        val extractor = MediaExtractor()
        val afd: AssetFileDescriptor = context.resources.openRawResourceFd(resId)
        try {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        } finally {
            afd.close()
        }

        var audioTrackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME)
            if (mime?.startsWith("audio/") == true) {
                audioTrackIndex = i
                format = f
                break
            }
        }

        if (audioTrackIndex < 0 || format == null) {
            extractor.release()
            return OnsetAudioAnalyzerCore.FeatureAccumulator()
        }

        val mime = format.getString(MediaFormat.KEY_MIME)
        if (mime == null) {
            extractor.release()
            return OnsetAudioAnalyzerCore.FeatureAccumulator()
        }

        extractor.selectTrack(audioTrackIndex)
        val sampleRate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44100)
        val channelCount = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
        val accumulator = OnsetAudioAnalyzerCore.FeatureAccumulator(sampleRate, channelCount)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val info = MediaCodec.BufferInfo()
        var isInputEOS = false
        var isOutputEOS = false

        try {
            while (!isOutputEOS && !Thread.currentThread().isInterrupted) {
                if (!isInputEOS) {
                    val inIndex = codec.dequeueInputBuffer(1000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)!!
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            isInputEOS = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(info, 1000)
                if (outIndex >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        isOutputEOS = true
                    }

                    val outBuffer = codec.getOutputBuffer(outIndex)
                    if (outBuffer != null && info.size > 0) {
                        outBuffer.position(info.offset)
                        outBuffer.limit(info.offset + info.size)
                        val shortView = outBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        accumulator.feedShortBuffer(shortView)
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }

        return accumulator
    }
}
