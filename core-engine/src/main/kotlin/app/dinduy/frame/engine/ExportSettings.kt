package app.dinduy.frame.engine

import android.net.Uri
import app.dinduy.frame.model.CanvasSpec
import kotlin.math.max
import kotlin.math.roundToInt

enum class ExportFormat { MP4, GIF, PNG_FRAME, PNG_SEQUENCE, AUDIO }

enum class VideoCodec { H264, HEVC }

/**
 * What to export. [outputLongSide] is the longest side in pixels (the canvas is scaled to it, never distorted).
 * A [bitrate] of 0 means "automatic".
 */
data class ExportSettings(
    val format: ExportFormat = ExportFormat.MP4,
    val codec: VideoCodec = VideoCodec.H264,
    val outputLongSide: Int = 1920,
    val fps: Int = 30,
    val bitrate: Int = 0,
    /** PNG_FRAME only: which moment to capture. */
    val frameTimeUs: Long = 0L,
    val gifMaxSide: Int = 480,
    val gifFps: Int = 15,
) {
    /** Even output size (encoders need it) keeping the canvas aspect ratio. */
    fun outputSize(canvas: CanvasSpec): Pair<Int, Int> {
        val long = max(canvas.width, canvas.height)
        val side = when (format) {
            ExportFormat.GIF -> gifMaxSide
            else -> outputLongSide
        }
        val s = side.toFloat() / long
        val w = (canvas.width * s).roundToInt().coerceAtLeast(2)
        val h = (canvas.height * s).roundToInt().coerceAtLeast(2)
        return (w / 2 * 2).coerceAtLeast(2) to (h / 2 * 2).coerceAtLeast(2)
    }

    fun effectiveBitrate(width: Int, height: Int): Int {
        if (bitrate > 0) return bitrate
        val bpp = if (codec == VideoCodec.HEVC) 0.065 else 0.09
        return (width.toDouble() * height * fps * bpp).toInt().coerceIn(1_000_000, 80_000_000)
    }
}

enum class ExportError { NO_SPACE, ENCODER_FAILED, VALIDATION_FAILED, NO_AUDIO, SAVE_FAILED, NO_PERMISSION, UNKNOWN }

sealed interface ExportOutcome {
    data class Success(val uri: Uri, val displayName: String, val bytes: Long, val mimeType: String) : ExportOutcome
    data class Failure(val error: ExportError, val detail: String = "") : ExportOutcome
    data object Cancelled : ExportOutcome
}

enum class ExportStage { PREPARING_AUDIO, RENDERING, SAVING, VALIDATING }

data class ExportProgress(val stage: ExportStage, val fraction: Float, val etaMs: Long? = null)
