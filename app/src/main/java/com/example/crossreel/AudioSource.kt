package com.example.crossreel

import androidx.annotation.RawRes

/**
 * Rappresenta la sorgente audio offline per l'analisi dei beat
 * e il montaggio finale Media3 Transformer.
 */
sealed class AudioSource {
    abstract val startOffsetMs: Long

    data class RawResource(
        @param:RawRes val resId: Int,
        val trackId: String,
        override val startOffsetMs: Long = 0L
    ) : AudioSource()
}
