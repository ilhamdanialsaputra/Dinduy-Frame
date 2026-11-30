package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Movie
import android.net.Uri
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import app.dinduy.frame.model.LayerContent
import java.io.Closeable

/**
 * Per-renderer cache of decoders and decoded stills with hard limits (LRU). Always [close] it:
 * open codecs are a scarce system resource. Use one instance per thread.
 */
class MediaSources(
    private val context: Context,
    performanceMode: Boolean = false,
    private val resolver: UriResolver = UriResolver.Identity,
) : Closeable {
    private val maxDecoders = if (performanceMode) 2 else 3
    private val decoders = object : LinkedHashMap<String, VideoFrameDecoder>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoFrameDecoder>): Boolean {
            val evict = size > maxDecoders
            if (evict) runCatching { eldest.value.close() }
            return evict
        }
    }
    private val stills = object : LruCache<String, Bitmap>(if (performanceMode) 24 * 1024 * 1024 else 64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val movies = HashMap<String, Movie?>()

    /** Frame of a video layer at source time [sourceUs], or null if the file cannot be decoded. */
    fun videoFrame(content: LayerContent.Video, sourceUs: Long, maxSide: Int): Bitmap? {
        val d = decoders.getOrPut(content.uri) { VideoFrameDecoder(context, resolver.resolve(content.uri)) }
        if (!d.isUsable) return null
        return d.frameAt(sourceUs, maxSide)
    }

    /** Decoded still image (EXIF-rotated, downsampled so the longest side is near [maxSide]). */
    fun image(uri: String, maxSide: Int): Bitmap? {
        val bucket = bucket(maxSide)
        val key = "$uri@$bucket"
        stills.get(key)?.let { if (!it.isRecycled) return it }
        val bmp = decodeStill(uri, bucket) ?: return null
        stills.put(key, bmp)
        return bmp
    }

    /** Animated GIF as an android.graphics.Movie (null if undecodable). */
    fun movie(uri: String): Movie? = movies.getOrPut(uri) {
        runCatching {
            context.contentResolver.openInputStream(resolver.resolve(uri))?.use { Movie.decodeStream(it) }
        }.onFailure { FrameLog.w("movie", "decode failed", it) }.getOrNull()
    }

    private fun bucket(maxSide: Int): Int {
        var b = 256
        while (b < maxSide && b < 4096) b *= 2
        return b
    }

    private fun decodeStill(uri: String, maxSide: Int): Bitmap? = try {
        val u = resolver.resolve(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val raw = context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val orientation = context.contentResolver.openInputStream(u)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        if (raw == null) null else applyOrientation(raw, orientation)
    } catch (e: Exception) {
        FrameLog.w("image", "decode failed", e)
        null
    }

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return src
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    /** Drops caches under memory pressure. [aggressive] also closes every decoder. */
    fun trim(aggressive: Boolean) {
        stills.evictAll()
        if (aggressive) {
            decoders.values.forEach { runCatching { it.close() } }
            decoders.clear()
        }
    }

    override fun close() {
        decoders.values.forEach { runCatching { it.close() } }
        decoders.clear()
        stills.evictAll()
        movies.clear()
    }
}
