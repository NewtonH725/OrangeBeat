package com.example.crossreel

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Caricatore asincrono di miniature per la timeline Studio Deck.
 * Usa tassativamente getScaledFrameAtTime(160x90) su Dispatchers.IO con Semaphore(2)
 * e LruCache per prevenire OOM su clip sorgenti 4K.
 */
object StudioThumbnailLoader {

    private const val THUMB_WIDTH = 160
    private const val THUMB_HEIGHT = 90
    private const val BUCKET_MS = 250L

    private val memoryCache = LruCache<String, ImageBitmap>(72)
    private val decodeSemaphore = Semaphore(2)

    suspend fun loadThumbnail(context: Context, uri: Uri, timeMs: Long): ImageBitmap? {
        val bucket = (timeMs.coerceAtLeast(0L) / BUCKET_MS)
        val cacheKey = "${uri}_$bucket"
        memoryCache.get(cacheKey)?.let { return it }

        val targetTimeUs = (bucket * BUCKET_MS).coerceAtLeast(0L) * 1000L
        return withContext(Dispatchers.IO) {
            memoryCache.get(cacheKey)?.let { return@withContext it }

            decodeSemaphore.withPermit {
                memoryCache.get(cacheKey)?.let { return@withPermit it }
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val scaled = retriever.getScaledFrameAtTime(
                        targetTimeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        THUMB_WIDTH,
                        THUMB_HEIGHT
                    ) ?: return@withPermit null

                    val imageBitmap = scaled.asImageBitmap()
                    memoryCache.put(cacheKey, imageBitmap)
                    imageBitmap
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }
    }
}

@Composable
fun rememberClipThumbnail(uri: Uri?, timeMs: Long): ImageBitmap? {
    val context = LocalContext.current
    val bucket = (timeMs.coerceAtLeast(0L) / 250L)
    var bitmap by remember(uri, bucket) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(uri, bucket) {
        if (uri != null) {
            bitmap = StudioThumbnailLoader.loadThumbnail(context, uri, timeMs)
        } else {
            bitmap = null
        }
    }
    return bitmap
}
