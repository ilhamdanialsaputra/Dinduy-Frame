package app.dinduy.frame.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface

enum class MediaKind { VIDEO, IMAGE, ANIMATED_IMAGE, AUDIO }

/** Facts about a media file. Width and height are already rotated to display orientation. */
data class MediaInfo(
    val kind: MediaKind,
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val rotationDeg: Int,
    val frameRate: Float,
    val hasAudio: Boolean,
    val displayName: String,
)

/** Why a file could not be used. Each maps to a clear English message in the UI. */
enum class ProbeFailure { UNREADABLE, UNSUPPORTED, EMPTY, NO_PERMISSION }

sealed interface ProbeResult {
    data class Ok(val info: MediaInfo) : ProbeResult
    data class Failed(val reason: ProbeFailure) : ProbeResult
}

/** Reads metadata from a URI without decoding it. Blocking: call from a background dispatcher. */
class MediaProbe(private val context: Context) {

    fun probe(uri: Uri): ProbeResult {
        val name = displayName(uri)
        val mime = (context.contentResolver.getType(uri) ?: guessMime(uri, name))?.lowercase()
        return try {
            when {
                mime == null -> ProbeResult.Failed(ProbeFailure.UNSUPPORTED)
                mime == "image/gif" -> probeGif(uri, name)
                mime.startsWith("image/") -> probeImage(uri, name)
                mime.startsWith("video/") -> probeVideo(uri, name)
                mime.startsWith("audio/") || mime == "application/ogg" -> probeAudio(uri, name)
                else -> ProbeResult.Failed(ProbeFailure.UNSUPPORTED)
            }
        } catch (e: SecurityException) {
            FrameLog.w("probe", "permission denied", e)
            ProbeResult.Failed(ProbeFailure.NO_PERMISSION)
        } catch (e: Exception) {
            FrameLog.w("probe", "probe failed", e)
            ProbeResult.Failed(ProbeFailure.UNREADABLE)
        }
    }

    private fun probeVideo(uri: Uri, name: String): ProbeResult {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            val hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            if (!hasVideo) return if (hasAudio && durMs > 0) audioInfo(durMs, name) else ProbeResult.Failed(ProbeFailure.UNSUPPORTED)
            if (durMs <= 0L) return ProbeResult.Failed(ProbeFailure.EMPTY)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (w <= 0 || h <= 0) return ProbeResult.Failed(ProbeFailure.UNSUPPORTED)
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            return ProbeResult.Ok(MediaInfo(MediaKind.VIDEO, durMs * 1000L, w, h, rot, frameRateOf(uri), hasAudio, name))
        } finally {
            runCatching { r.release() }
        }
    }

    private fun probeAudio(uri: Uri, name: String): ProbeResult {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (durMs <= 0L) return ProbeResult.Failed(ProbeFailure.EMPTY)
            return audioInfo(durMs, name)
        } finally {
            runCatching { r.release() }
        }
    }

    private fun audioInfo(durMs: Long, name: String) =
        ProbeResult.Ok(MediaInfo(MediaKind.AUDIO, durMs * 1000L, 0, 0, 0, 0f, true, name))

    private fun probeImage(uri: Uri, name: String): ProbeResult {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var w = o.outWidth
        var h = o.outHeight
        if (w <= 0 || h <= 0) return ProbeResult.Failed(ProbeFailure.UNSUPPORTED)
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrNull() ?: 1
        if (orientation in intArrayOf(5, 6, 7, 8)) { val t = w; w = h; h = t }
        return ProbeResult.Ok(MediaInfo(MediaKind.IMAGE, 0L, w, h, 0, 0f, false, name))
    }

    private fun probeGif(uri: Uri, name: String): ProbeResult {
        val meta = context.contentResolver.openInputStream(uri)?.use { GifParser.parse(it) }
            ?: return ProbeResult.Failed(ProbeFailure.UNREADABLE)
        val still = meta.frameCount < 2
        val kind = if (still) MediaKind.IMAGE else MediaKind.ANIMATED_IMAGE
        return ProbeResult.Ok(MediaInfo(kind, if (still) 0L else meta.durationUs, meta.width, meta.height, 0, 0f, false, name))
    }

    private fun frameRateOf(uri: Uri): Float {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(context, uri, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true && f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    val fps = runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }.getOrNull()
                        ?: runCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                    if (fps != null && fps in 1f..240f) return fps
                }
            }
            30f
        } catch (e: Exception) {
            30f
        } finally {
            runCatching { ex.release() }
        }
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "media"
    }

    private fun guessMime(uri: Uri, name: String): String? {
        val ext = MimeTypeMap.getFileExtensionFromUrl(uri.toString()).ifEmpty { name.substringAfterLast('.', "") }
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
    }
}
