package app.dinduy.frame.engine

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Proxy video ringan untuk PREVIEW saja (export selalu memakai file asli).
 *
 * Video 4K/HEVC/bitrate tinggi berat di-decode dan di-scrub. Setelah import, Media3 Transformer membuat salinan H.264
 * dengan sisi terpanjang <= 960 px; preview memakainya otomatis begitu siap. Aman karena:
 *  - proxy hanya dipakai kalau lolos pengecekan rasio dan durasi terhadap video asli,
 *  - rotasi proxy dibaca dari metadata proxy sendiri (bukan ditebak),
 *  - kalau apa pun gagal, preview tetap memakai video asli.
 */
@OptIn(UnstableApi::class)
class ProxyStore(private val context: Context, private val projectId: String) {

    class Proxy(val file: File, val rotationDeg: Int)

    private val cache = HashMap<String, Proxy?>()
    private val checkedAt = HashMap<String, Long>()

    private fun baseOf(uri: String): File? {
        if (!uri.startsWith(UriResolver.PROJECT_SCHEME)) return null
        val name = File(uri.removePrefix(UriResolver.PROJECT_SCHEME)).name
        return File(File(context.filesDir, "projects/$projectId/proxy"), name)
    }

    /** Proxy siap pakai untuk [uri] (referensi `pm://`), atau null. Hasil "belum ada" dicek ulang tiap ~1,5 detik. */
    @Synchronized
    fun lookup(uri: String): Proxy? {
        val base = baseOf(uri) ?: return null
        val now = SystemClock.elapsedRealtime()
        if (cache.containsKey(uri)) {
            val hit = cache[uri]
            if (hit != null || now - (checkedAt[uri] ?: 0L) < 1500L) return hit
        }
        val mp4 = File(base.path + ".mp4")
        val rot = File(base.path + ".rot")
        val found = if (mp4.length() > 0 && rot.exists()) Proxy(mp4, rot.readText().trim().toIntOrNull() ?: 0) else null
        cache[uri] = found
        checkedAt[uri] = now
        return found
    }

    /**
     * Membuat proxy untuk [uri]. [displayW] x [displayH] = ukuran tampilan video asli (sudah diputar),
     * [durationUs] = durasi asli. Mengembalikan true kalau proxy valid tersimpan.
     */
    suspend fun generate(uri: String, source: File, displayW: Int, displayH: Int, durationUs: Long): Boolean {
        val base = baseOf(uri) ?: return false
        if (lookup(uri) != null) return true
        return gate.withLock {
            withContext(Dispatchers.Main) {
                try {
                    withTimeoutOrNull(15 * 60_000L) { generateLocked(base, source, displayW, displayH, durationUs) } ?: false
                } catch (t: Throwable) {
                    FrameLog.w("proxy", "generate failed", t)
                    false
                }
            }
        }
    }

    private suspend fun generateLocked(base: File, source: File, displayW: Int, displayH: Int, durationUs: Long): Boolean {
        val dir = base.parentFile ?: return false
        dir.mkdirs()
        val tmp = File(base.path + ".tmp.mp4")
        tmp.delete()
        val scale = (MAX_SIDE.toFloat() / max(displayW, displayH)).coerceAtMost(1f)
        val tw = even((displayW * scale).roundToInt())
        val th = even((displayH * scale).roundToInt())
        val done = suspendCancellableCoroutine<Boolean> { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        FrameLog.w("proxy", "transformer error", exportException)
                        if (cont.isActive) cont.resume(false)
                    }
                })
                .build()
            val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                .setRemoveAudio(true)
                .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(tw, th, Presentation.LAYOUT_SCALE_TO_FIT))))
                .build()
            cont.invokeOnCancellation { runCatching { transformer.cancel() } }
            try {
                transformer.start(item, tmp.absolutePath)
            } catch (t: Throwable) {
                FrameLog.w("proxy", "start failed", t)
                if (cont.isActive) cont.resume(false)
            }
        }
        if (!done || tmp.length() <= 0) { tmp.delete(); return false }

        // Verifikasi sebelum dipakai.
        val mmr = MediaMetadataRetriever()
        val ok: Boolean
        var rotation = 0
        try {
            mmr.setDataSource(tmp.absolutePath)
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val swap = (rotation / 90) % 2 != 0
            val dw = if (swap) h else w
            val dh = if (swap) w else h
            val aspectOk = dw > 0 && dh > 0 && abs(dw.toFloat() / dh - displayW.toFloat() / displayH) / (displayW.toFloat() / displayH) < 0.03f
            val durOk = abs(durMs * 1000L - durationUs) <= max(400_000L, durationUs / 20)
            ok = aspectOk && durOk
        } catch (t: Throwable) {
            FrameLog.w("proxy", "verify failed", t)
            tmp.delete()
            return false
        } finally {
            runCatching { mmr.release() }
        }
        if (!ok) { FrameLog.w("proxy", "proxy rejected (aspect/duration mismatch)"); tmp.delete(); return false }
        val mp4 = File(base.path + ".mp4")
        mp4.delete()
        if (!tmp.renameTo(mp4)) { tmp.delete(); return false }
        File(base.path + ".rot").writeText(rotation.toString())
        FrameLog.i("proxy", "proxy ready ${tw}x$th")
        return true
    }

    private fun even(v: Int) = (v.coerceAtLeast(2) / 2) * 2

    private companion object {
        const val MAX_SIDE = 960
        val gate = Mutex()
    }
}
