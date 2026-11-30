package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.Project
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream

/**
 * Thumbnails for the timeline filmstrip, layer rows and project cards. Size-bounded LRU cache,
 * releases retrievers it no longer needs. Call from a background thread.
 */
class ThumbnailProvider(private val context: Context, private val resolver: UriResolver, cacheBytes: Int = 24 * 1024 * 1024) : Closeable {
    private val cache = object : LruCache<String, Bitmap>(cacheBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val retrievers = object : LinkedHashMap<String, MediaMetadataRetriever>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaMetadataRetriever>): Boolean {
            val evict = size > 3
            if (evict) runCatching { eldest.value.release() }
            return evict
        }
    }

    /** A frame of a video at [timeUs] (rounded to 0.5 s buckets so neighbors share cache entries), scaled to [height]. */
    @Synchronized
    fun videoThumb(uri: String, timeUs: Long, height: Int): Bitmap? {
        val bucket = (timeUs / 500_000L) * 500_000L
        val key = "v:$uri:$bucket:$height"
        cache.get(key)?.let { return it }
        return try {
            val r = retrievers.getOrPut(uri) { MediaMetadataRetriever().also { it.setDataSource(context, resolver.resolve(uri)) } }
            val raw = r.getFrameAtTime(bucket, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scaled = scale(raw, height)
            cache.put(key, scaled)
            scaled
        } catch (e: Exception) {
            FrameLog.w("thumb", "video thumb failed", e)
            retrievers.remove(uri)?.let { runCatching { it.release() } }
            null
        }
    }

    @Synchronized
    fun imageThumb(uri: String, height: Int): Bitmap? {
        val key = "i:$uri:$height"
        cache.get(key)?.let { return it }
        return try {
            val u = resolver.resolve(uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outHeight / (sample * 2) >= height) sample *= 2
            val raw = context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
            val scaled = scale(raw, height)
            cache.put(key, scaled)
            scaled
        } catch (e: Exception) {
            null
        }
    }

    /** Thumbnail for any visual media layer content, or null for generated content. */
    fun forContent(content: LayerContent, localSourceUs: Long, height: Int): Bitmap? = when (content) {
        is LayerContent.Video -> videoThumb(content.uri, localSourceUs, height)
        is LayerContent.Image -> imageThumb(content.uri, height)
        is LayerContent.AnimatedImage -> imageThumb(content.uri, height)
        else -> null
    }

    private fun scale(src: Bitmap, height: Int): Bitmap {
        if (src.height <= height) return src
        val w = (src.width * height.toFloat() / src.height).toInt().coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(src, w, height, true)
        if (out !== src) src.recycle()
        return out
    }

    override fun close() {
        retrievers.values.forEach { runCatching { it.release() } }
        retrievers.clear()
        cache.evictAll()
    }
}

/** Renders the first frame of a project into its card thumbnail. */
object ProjectThumbnailer {
    fun generate(context: Context, project: Project, target: File, maxSide: Int = 360): Boolean {
        val resolver = UriResolver.forProject(context, project.id)
        val sources = MediaSources(context, true, resolver)
        val renderer = FrameRenderer(context, sources, BitmapPool(16L * 1024 * 1024), resolver)
        return try {
            val scale = maxSide.toFloat() / maxOf(project.canvas.width, project.canvas.height)
            val bmp = Bitmap.createBitmap(
                maxOf(2, (project.canvas.width * scale).toInt()), maxOf(2, (project.canvas.height * scale).toInt()), Bitmap.Config.ARGB_8888,
            )
            renderer.render(app.dinduy.frame.model.FrameEvaluator.evaluate(project, 0L), bmp, scale)
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".tmp")
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
            tmp.renameTo(target)
        } catch (e: Exception) {
            FrameLog.w("thumb", "project thumbnail failed", e)
            false
        } finally {
            renderer.release()
            sources.close()
        }
    }

    @Suppress("unused")
    private val sdk = Build.VERSION.SDK_INT
}
