package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Movie
import android.media.MediaMetadataRetriever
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
    /** Hanya preview yang memberi ini; export selalu memakai file asli. */
    private val proxies: ProxyStore? = null,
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

    private val fallbacks = HashMap<String, RetrieverFrames?>()

    /**
     * Frame of a video layer at source time [sourceUs], or null if the file cannot be decoded at all.
     * The fast MediaCodec path is tried first; when a device cannot decode through it (some chipsets reject ImageReader
     * surfaces, HDR or odd profiles) the slower but very compatible MediaMetadataRetriever path takes over, so a video
     * never turns into a crash or a permanent grey box.
     */
    fun videoFrame(content: LayerContent.Video, sourceUs: Long, maxSide: Int): Bitmap? = videoFrameRotated(content, sourceUs, maxSide)?.bitmap

    /** Frame video beserta rotasi yang harus dipakai untuk menggambarnya (proxy punya rotasinya sendiri). */
    class DecodedFrame(val bitmap: Bitmap, val rotationDeg: Int)

    fun videoFrameRotated(content: LayerContent.Video, sourceUs: Long, maxSide: Int): DecodedFrame? {
        val proxy = proxies?.lookup(content.uri)
        if (proxy != null) {
            val pd = try {
                decoders.getOrPut("proxy:" + content.uri) { VideoFrameDecoder(context, Uri.fromFile(proxy.file)) }
            } catch (e: Throwable) {
                FrameLog.w("video", "proxy decoder creation failed", e)
                null
            }
            if (pd != null && pd.isUsable) {
                val pf = try { pd.frameAt(sourceUs, maxSide) } catch (e: Throwable) { FrameLog.w("video", "proxy decode failed", e); null }
                if (pf != null) return DecodedFrame(pf, proxy.rotationDeg)
            }
            // Proxy bermasalah: jatuh ke video asli di bawah.
        }
        val original = originalFrame(content, sourceUs, maxSide) ?: return null
        return DecodedFrame(original, content.rotationDeg)
    }

    private fun originalFrame(content: LayerContent.Video, sourceUs: Long, maxSide: Int): Bitmap? {
        val d = try {
            decoders.getOrPut(content.uri) { VideoFrameDecoder(context, resolver.resolve(content.uri)) }
        } catch (e: Throwable) {
            FrameLog.e("video", "decoder creation failed", e)
            null
        }
        if (d != null && d.isUsable) {
            val f = try { d.frameAt(sourceUs, maxSide) } catch (e: Throwable) { FrameLog.e("video", "decode failed", e); null }
            if (f != null) return f
        }
        DecoderGuard.init(context)
        if (DecoderGuard.retrieverDisabled) return null
        val fb = fallbacks.getOrPut(content.uri) {
            try { RetrieverFrames(context, resolver.resolve(content.uri)) } catch (e: Throwable) { FrameLog.e("video", "fallback open failed", e); null }
        } ?: return null
        return fb.frameAt(sourceUs, maxSide, content.rotationDeg)
    }

    /** Slow, compatible frame source. Returns bitmaps in the file's stored orientation (the renderer applies rotation). */
    private class RetrieverFrames(context: Context, uri: Uri) {
        private val retriever = MediaMetadataRetriever().also { DecoderGuard.begin(DecoderGuard.RETRIEVER); it.setDataSource(context, uri) }
        private var last: Bitmap? = null
        private var good = 0

        fun frameAt(us: Long, maxSide: Int, rotationDeg: Int): Bitmap? {
            return try {
                var bmp = retriever.getFrameAtTime(us.coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
                // The retriever already applies the rotation tag; undo it so the renderer's own rotation is not applied twice.
                if (rotationDeg != 0) {
                    val m = Matrix().apply { postRotate(((360 - rotationDeg) % 360).toFloat()) }
                    val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    if (r !== bmp) bmp.recycle()
                    bmp = r
                }
                val longSide = maxOf(bmp.width, bmp.height)
                if (longSide > maxSide && maxSide > 0) {
                    val k = maxSide.toFloat() / longSide
                    val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
                    if (scaled !== bmp) bmp.recycle()
                    bmp = scaled
                }
                last?.let { if (it !== bmp && !it.isRecycled) it.recycle() }
                last = bmp
                if (++good == 3) DecoderGuard.end(DecoderGuard.RETRIEVER)
                bmp
            } catch (e: Throwable) {
                FrameLog.w("video", "fallback frame failed", e)
                null
            }
        }

        fun close() {
            DecoderGuard.end(DecoderGuard.RETRIEVER)
            runCatching { retriever.release() }
            last?.let { if (!it.isRecycled) it.recycle() }
            last = null
        }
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
        fallbacks.values.forEach { runCatching { it?.close() } }
        fallbacks.clear()
        stills.evictAll()
        movies.clear()
    }
}
