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
    /** True hanya untuk preview: decode asinkron per layer ([VideoPrefetcher]). Export memakai jalur sinkron yang frame-akurat. */
    private val prefetch: Boolean = false,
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

    // ---- decode asinkron (preview)
    private val prefetchers = LinkedHashMap<String, VideoPrefetcher>(8, 0.75f, true)
    private val prefetchBroken = HashSet<String>()
    private val aheadFrames = if (performanceMode) 3 else 5
    private val maxLive = if (performanceMode) 2 else 4
    private var pass = 0L
    private var noSlot = false

    /** Lama menunggu frame yang belum siap: 0 saat playback (tidak pernah memblokir), lebih lama saat diam supaya frame tepat. */
    @Volatile var waitMs = 0L

    /** True kalau frame terakhir kosong hanya karena decoder belum siap saat playback (jangan gambar kotak abu-abu). */
    var liveMiss = false
        private set

    /** Dipanggil sekali sebelum tiap frame dirender. */
    fun beginPass(waitMillis: Long) {
        pass++
        waitMs = waitMillis
    }

    private fun prefetcherFor(content: LayerContent.Video, sourceUs: Long, maxSide: Int, layerKey: String, allowEvict: Boolean): Pair<VideoPrefetcher, Int>? {
        noSlot = false
        val proxy = proxies?.lookup(content.uri)
        val srcKey = if (proxy != null) "p:" + content.uri else content.uri
        if (srcKey in prefetchBroken) return null
        var pf = prefetchers[layerKey]
        if (pf != null && (pf.sourceKey != srcKey || pf.failed)) {
            val wasFailed = pf.failed
            pf.close()
            prefetchers.remove(layerKey)
            pf = null
            if (wasFailed) {
                prefetchBroken += srcKey
                FrameLog.w("video", "prefetch decoder failed for $srcKey; using the synchronous path")
                return null
            }
        }
        if (pf == null) {
            if (prefetchers.size >= maxLive) {
                var victim: String? = null
                if (allowEvict) {
                    for ((k, v) in prefetchers) if (v.lastPass != pass) { victim = k; break }
                }
                if (victim == null) { noSlot = true; return null }
                prefetchers.remove(victim)?.close()
            }
            val src = if (proxy != null) Uri.fromFile(proxy.file) else resolver.resolve(content.uri)
            pf = VideoPrefetcher(context, src, srcKey, aheadFrames)
            prefetchers[layerKey] = pf
        }
        pf.lastPass = pass
        pf.request(sourceUs, maxSide)
        return pf to (proxy?.rotationDeg ?: content.rotationDeg)
    }

    /** Memberi tahu decoder waktu yang akan dibutuhkan (tanpa menunggu), supaya semua layer mulai bekerja paralel. */
    fun hintVideo(content: LayerContent.Video, sourceUs: Long, maxSide: Int, layerKey: String) {
        if (prefetch) prefetcherFor(content, sourceUs, maxSide, layerKey, allowEvict = true)
    }

    /** Menyiapkan decoder untuk layer yang sebentar lagi muncul (potongan tanpa jeda). Tidak pernah menggusur decoder lain. */
    fun prewarmVideo(content: LayerContent.Video, sourceUs: Long, maxSide: Int, layerKey: String) {
        if (prefetch && prefetchers.size < maxLive) prefetcherFor(content, sourceUs, maxSide, layerKey, allowEvict = false)
    }

    /**
     * Frame of a video layer at source time [sourceUs], or null if the file cannot be decoded at all.
     * The fast MediaCodec path is tried first; when a device cannot decode through it (some chipsets reject ImageReader
     * surfaces, HDR or odd profiles) the slower but very compatible MediaMetadataRetriever path takes over, so a video
     * never turns into a crash or a permanent grey box.
     */
    fun videoFrame(content: LayerContent.Video, sourceUs: Long, maxSide: Int): Bitmap? = videoFrameRotated(content, sourceUs, maxSide, null)?.bitmap

    /** Frame video beserta rotasi yang harus dipakai untuk menggambarnya (proxy punya rotasinya sendiri). */
    class DecodedFrame(val bitmap: Bitmap, val rotationDeg: Int)

    fun videoFrameRotated(content: LayerContent.Video, sourceUs: Long, maxSide: Int, layerKey: String? = null): DecodedFrame? {
        liveMiss = false
        if (prefetch && layerKey != null) {
            val r = prefetcherFor(content, sourceUs, maxSide, layerKey, allowEvict = true)
            if (r != null) {
                val f = r.first.peek(sourceUs, waitMs)
                if (f != null) return DecodedFrame(f.bitmap, r.second)
                // Playback: tidak pernah menunggu dan tidak pernah jatuh ke jalur sinkron yang lambat.
                if (waitMs <= 0L && !r.first.failed) { liveMiss = true; return null }
            } else if (noSlot && waitMs <= 0L) {
                liveMiss = true
                return null
            }
        }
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
        if (aggressive) {
            for (p in prefetchers.values) runCatching { p.close() }
            prefetchers.clear()
        }
        stills.evictAll()
        if (aggressive) {
            decoders.values.forEach { runCatching { it.close() } }
            decoders.clear()
        }
    }

    override fun close() {
        for (p in prefetchers.values) runCatching { p.close() }
        prefetchers.clear()
        decoders.values.forEach { runCatching { it.close() } }
        decoders.clear()
        fallbacks.values.forEach { runCatching { it?.close() } }
        fallbacks.clear()
        stills.evictAll()
        movies.clear()
    }
}
