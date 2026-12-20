package com.example.crossreel

import android.content.Context
import android.graphics.Bitmap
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Caricatore asincrono di miniature per la timeline Studio Deck.
 * - Usa tassativamente getScaledFrameAtTime(160x90) su Dispatchers.IO con Semaphore(2)
 * - Converte sempre in RGB_565 software (evita Bitmap.Config.HARDWARE e RGBA_F16 su Pixel HDR)
 * - LruCache sincronizzata limitata a 4 MB reali + clearCache() su onTrimMemory.
 */
object StudioThumbnailLoader {

    private const val THUMB_WIDTH = 160
    private const val THUMB_HEIGHT = 90
    private const val BUCKET_MS = 250L
    private const val MAX_CACHE_KB = 4 * 1024 // 4 MB max

    private val cacheLock = Any()
    private val memoryCache = object : LruCache<String, ImageBitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return ((value.width * value.height * 2) / 1024).coerceAtLeast(1)
        }
    }
    private val decodeSemaphore = Semaphore(2)

    fun peekThumbnail(uri: Uri, timeMs: Long): ImageBitmap? {
        val bucket = (timeMs.coerceAtLeast(0L) / BUCKET_MS)
        val cacheKey = "${uri}_$bucket"
        return synchronized(cacheLock) { memoryCache.get(cacheKey) }
    }

    fun clearCache() {
        synchronized(cacheLock) {
            memoryCache.evictAll()
        }
    }

    suspend fun loadThumbnail(context: Context, uri: Uri, timeMs: Long): ImageBitmap? {
        val bucket = (timeMs.coerceAtLeast(0L) / BUCKET_MS)
        val cacheKey = "${uri}_$bucket"
        synchronized(cacheLock) { memoryCache.get(cacheKey) }?.let { return it }

        val targetTimeUs = (bucket * BUCKET_MS).coerceAtLeast(0L) * 1000L
        return withContext(Dispatchers.IO) {
            synchronized(cacheLock) { memoryCache.get(cacheKey) }?.let { return@withContext it }

            decodeSemaphore.withPermit {
                synchronized(cacheLock) { memoryCache.get(cacheKey) }?.let { return@withPermit it }
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val scaled = retriever.getScaledFrameAtTime(
                        targetTimeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        THUMB_WIDTH,
                        THUMB_HEIGHT
                    ) ?: return@withPermit null

                    val compactBitmap = if (scaled.config == Bitmap.Config.RGB_565 && !scaled.isMutable) {
                        scaled
                    } else {
                        val copy565 = scaled.copy(Bitmap.Config.RGB_565, false)
                        if (copy565 != null && copy565 !== scaled) {
                            scaled.recycle()
                            copy565
                        } else {
                            scaled
                        }
                    }

                    val imageBitmap = compactBitmap.asImageBitmap()
                    synchronized(cacheLock) {
                        memoryCache.put(cacheKey, imageBitmap)
                    }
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
    var bitmap by remember(uri, bucket) {
        mutableStateOf(uri?.let { StudioThumbnailLoader.peekThumbnail(it, timeMs) })
    }

    LaunchedEffect(uri, bucket) {
        if (uri == null) {
            bitmap = null
            return@LaunchedEffect
        }
        val cached = StudioThumbnailLoader.peekThumbnail(uri, timeMs)
        if (cached != null) {
            bitmap = cached
            return@LaunchedEffect
        }
        // Debounce 90ms: evita tempeste di MediaMetadataRetriever durante SLIP rapido a 120 Hz
        delay(90L)
        bitmap = StudioThumbnailLoader.loadThumbnail(context, uri, timeMs)
    }
    return bitmap
}
