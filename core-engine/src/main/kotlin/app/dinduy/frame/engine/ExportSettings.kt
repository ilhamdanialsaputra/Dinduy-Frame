package app.dinduy.frame.engine

import android.net.Uri
import app.dinduy.frame.model.CanvasSpec
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ExportFormat { MP4, GIF, PNG_FRAME, PNG_SEQUENCE, AUDIO }

enum class VideoCodec { H264, HEVC }

/**
 * What to export. [outputShortSide] is the SHORT side in pixels, like "1080p" in every video app
 * (1080x1920, 1920x1080 and 1080x1080 are all "1080p"); 0 keeps the canvas size. The canvas is scaled, never distorted.
 * A [bitrate] of 0 means "automatic".
 */
data class ExportSettings(
    val format: ExportFormat = ExportFormat.MP4,
    val codec: VideoCodec = VideoCodec.H264,
    val outputShortSide: Int = 1080,
    val fps: Int = 30,
    val bitrate: Int = 0,
    /** PNG_FRAME only: which moment to capture. */
    val frameTimeUs: Long = 0L,
    val gifMaxSide: Int = 480,
    val gifFps: Int = 15,
) {
    /** Even output size (encoders need it) keeping the canvas aspect ratio. */
    fun outputSize(canvas: CanvasSpec): Pair<Int, Int> {
        val s = when {
            format == ExportFormat.GIF -> gifMaxSide.toFloat() / max(canvas.width, canvas.height)
            outputShortSide <= 0 -> 1f
            else -> outputShortSide.toFloat() / min(canvas.width, canvas.height)
        }
        val w = (canvas.width * s).roundToInt().coerceAtLeast(2)
        val h = (canvas.height * s).roundToInt().coerceAtLeast(2)
        return (w / 2 * 2).coerceAtLeast(2) to (h / 2 * 2).coerceAtLeast(2)
    }

    fun effectiveBitrate(width: Int, height: Int): Int {
        if (bitrate > 0) return bitrate
        val bpp = if (codec == VideoCodec.HEVC) 0.065 else 0.09
        return (width.toDouble() * height * fps * bpp).toInt().coerceIn(1_000_000, 80_000_000)
    }

    /**
     * Honest size estimate in BYTES. bytes = bits per second x seconds / 8, so with the duration in microseconds
     * that is bitrate x durationUs / 8_000_000. (The old UI divided by 8_000_000_000 after already converting to MB, which was 1000x too big.)
     */
    fun estimatedBytes(canvas: CanvasSpec, durationUs: Long, withAudio: Boolean = true): Long {
        val (w, h) = outputSize(canvas)
        val seconds = durationUs / 1_000_000.0
        return when (format) {
            ExportFormat.MP4 -> ((effectiveBitrate(w, h) + if (withAudio) AUDIO_BITRATE else 0) * seconds / 8.0).toLong()
            ExportFormat.AUDIO -> (AUDIO_BITRATE * seconds / 8.0).toLong()
            ExportFormat.PNG_FRAME -> (w.toLong() * h * 1.2).toLong()
            ExportFormat.PNG_SEQUENCE -> (w.toLong() * h * 1.2 * seconds * fps).toLong()
            ExportFormat.GIF -> (w.toLong() * h * 0.12 * seconds * gifFps.coerceIn(2, 30)).toLong()
        }.coerceAtLeast(1L)
    }

    companion object { const val AUDIO_BITRATE = 128_000 }
}

enum class ExportError { NO_SPACE, ENCODER_FAILED, VALIDATION_FAILED, NO_AUDIO, SAVE_FAILED, NO_PERMISSION, UNKNOWN }

sealed interface ExportOutcome {
    data class Success(val uri: Uri, val displayName: String, val bytes: Long, val mimeType: String) : ExportOutcome
    data class Failure(val error: ExportError, val detail: String = "") : ExportOutcome
    data object Cancelled : ExportOutcome
}

enum class ExportStage { PREPARING_AUDIO, RENDERING, SAVING, VALIDATING }

data class ExportProgress(val stage: ExportStage, val fraction: Float, val etaMs: Long? = null)
