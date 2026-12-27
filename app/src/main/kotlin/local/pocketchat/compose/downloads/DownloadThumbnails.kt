package local.pocketchat

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.*
import androidx.core.net.toUri
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object DownloadThumbCache {
    private val cache = object : LruCache<String, android.graphics.Bitmap>(HotPathPolicy.IMAGE_BYTES) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.allocationByteCount
    }
    private val missing = LruCache<String, Long>(128)
    private val locks = Array(32) { Mutex() }
    private val decoders = Dispatchers.IO.limitedParallelism(2)
    fun peek(key: String): ImageBitmap? = cache.get(key)?.asImageBitmap()

    suspend fun load(context: Context, model: DownloadRowUi): ImageBitmap? {
        val key = model.publication
        if (model.uri.isBlank()) return null
        return locks[key.hashCode() and 31].withLock {
            peek(key)?.let { return@withLock it }
            if ((missing.get(key) ?: 0L) > android.os.SystemClock.elapsedRealtime()) return@withLock null
            val decoded = withContext(decoders) {
                runCatching {
                    val uri = model.uri.toUri()
                    val resolver = context.contentResolver
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    val sample = HotPathPolicy.sample(bounds.outWidth, bounds.outHeight)
                    if (sample == 0) return@runCatching null
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                        ?.takeIf { it.allocationByteCount <= HotPathPolicy.IMAGE_BYTES }
                }.getOrNull()
            }
            if (decoded == null) missing.put(key, android.os.SystemClock.elapsedRealtime() + 60_000L)
            else cache.put(key, decoded)
            decoded?.asImageBitmap()
        }
    }
}
