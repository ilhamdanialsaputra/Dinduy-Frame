package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import app.dinduy.frame.model.AudioPlanner
import app.dinduy.frame.model.FrameEvaluator
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.TimeUs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Exports a project. Frames are composed by the same [FrameRenderer] the preview uses (so results match exactly);
 * MediaCodec (through [VideoEncodeSession] and [AacEncoder]) owns encoding and muxing for MP4 and audio files. Cancelling the calling coroutine cancels the export.
 * Always writes to cache first, validates, then publishes through MediaStore.
 */
class ProjectExporter(private val context: Context) {
    private val saver = MediaStoreSaver(context)

    suspend fun export(project: Project, settings: ExportSettings, onProgress: (ExportProgress) -> Unit): ExportOutcome =
        withContext(Dispatchers.Default) {
            val work = File(context.cacheDir, "export").also { it.deleteRecursively(); it.mkdirs() }
            try {
                when (settings.format) {
                    ExportFormat.MP4 -> exportMp4(project, settings, work, onProgress)
                    ExportFormat.GIF -> exportGif(project, settings, work, onProgress)
                    ExportFormat.PNG_FRAME -> exportPngFrame(project, settings, work, onProgress)
                    ExportFormat.PNG_SEQUENCE -> exportPngSequence(project, settings, onProgress)
                    ExportFormat.AUDIO -> exportAudio(project, work, onProgress)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: MediaStoreSaver.NoPermission) {
                ExportOutcome.Failure(ExportError.NO_PERMISSION)
            } catch (e: java.io.IOException) {
                FrameLog.e("export", "io failure", e)
                ExportOutcome.Failure(if (work.usableSpace < 16L * 1024 * 1024) ExportError.NO_SPACE else ExportError.SAVE_FAILED)
            } catch (e: OutOfMemoryError) {
                FrameLog.e("export", "out of memory")
                ExportOutcome.Failure(ExportError.ENCODER_FAILED, "memory")
            } catch (e: Exception) {
                FrameLog.e("export", "unexpected failure", e)
                ExportOutcome.Failure(ExportError.UNKNOWN)
            } finally {
                withContext(NonCancellable) { work.deleteRecursively() }
            }
        }

    // ------------------------------------------------------------------ MP4

    private suspend fun exportMp4(project: Project, s: ExportSettings, work: File, onProgress: (ExportProgress) -> Unit): ExportOutcome {
        val (w0, h0) = s.outputSize(project.canvas)
        val dur = project.durationUs
        val bitrate = s.effectiveBitrate(w0, h0)
        val needed = s.estimatedBytes(project.canvas, dur) + 24L * 1024 * 1024
        if (work.usableSpace < needed * 2) return ExportOutcome.Failure(ExportError.NO_SPACE)

        val audio = encodeProjectAudio(project, onProgress, 0f, 0.1f)
        val out = File(work, "out.mp4")
        val session = try {
            VideoEncodeSession.open(out, w0, h0, s.fps, bitrate, s.codec == VideoCodec.HEVC, audio)
        } catch (e: Throwable) {
            FrameLog.e("export", "could not open encoder", e)
            return ExportOutcome.Failure(ExportError.ENCODER_FAILED, "encoder")
        }
        val w = session.width
        val h = session.height
        val bmp = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            session.abort()
            return ExportOutcome.Failure(ExportError.ENCODER_FAILED, "memory")
        }
        var finished = false
        try {
            val resolver = UriResolver.forProject(context, project.id)
            val sources = MediaSources(context, false, resolver)
            val renderer = FrameRenderer(context, sources, BitmapPool(64L * 1024 * 1024), resolver)
            try {
                val fps = s.fps
                val total = max(1, (dur * fps / 1_000_000L).toInt())
                val scale = w.toFloat() / project.canvas.width
                val started = System.currentTimeMillis()
                for (i in 0 until total) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val ptsUs = i * 1_000_000L / fps
                    val t = ptsUs.coerceIn(0L, max(0L, dur - 1))
                    renderer.render(FrameEvaluator.evaluate(project, t), bmp, scale)
                    session.writeFrame(bmp, ptsUs)
                    val f = (i + 1f) / total
                    val eta = if (f > 0.03f) ((System.currentTimeMillis() - started) * (1f - f) / f).toLong() else null
                    onProgress(ExportProgress(ExportStage.RENDERING, 0.1f + 0.85f * f, eta))
                }
            } finally {
                runCatching { renderer.release() }
                runCatching { sources.close() }
            }
            session.finish()
            finished = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            FrameLog.e("export", "encoding failed", e)
            return ExportOutcome.Failure(if (work.usableSpace < 16L * 1024 * 1024) ExportError.NO_SPACE else ExportError.ENCODER_FAILED, e.javaClass.simpleName)
        } finally {
            if (!finished) session.abort()
            bmp.recycle()
        }
        onProgress(ExportProgress(ExportStage.VALIDATING, 0.96f))
        if (!validateVideo(out, dur)) return ExportOutcome.Failure(ExportError.VALIDATION_FAILED)
        onProgress(ExportProgress(ExportStage.SAVING, 0.98f))
        val name = fileName(project, "mp4")
        val uri = saver.saveVideo(out, name)
        return ExportOutcome.Success(uri, name, out.length(), "video/mp4")
    }

    private fun validateVideo(file: File, expectedUs: TimeUs): Boolean {
        if (!file.exists() || file.length() < 1024) return false
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.path)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return false
            val hasVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            hasVideo && ms * 1000L >= expectedUs * 0.7 && ms * 1000L <= expectedUs * 1.5 + 1_000_000L
        } catch (e: Exception) {
            false
        } finally {
            runCatching { r.release() }
        }
    }

    // ------------------------------------------------------------------ audio

    /** Mixes every audible clip and encodes it to AAC, or returns null when the project has nothing to hear. */
    private suspend fun encodeProjectAudio(project: Project, onProgress: (ExportProgress) -> Unit, from: Float, to: Float): EncodedAudio? {
        val ctx = kotlinx.coroutines.currentCoroutineContext()
        val clips = AudioPlanner.plan(project).filter { !it.muted }
        if (clips.isEmpty()) return null
        val prep = ClipPreparer(context, UriResolver.forProject(context, project.id))
        val prepared = ArrayList<PreparedClip>()
        for ((i, c) in clips.withIndex()) {
            ctx.ensureActive()
            try {
                prep.prepare(c)?.let { prepared += it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                FrameLog.e("export", "audio clip skipped", e)
            }
            onProgress(ExportProgress(ExportStage.PREPARING_AUDIO, from + (to - from) * 0.5f * (i + 1) / clips.size))
        }
        if (prepared.isEmpty()) return null
        return try {
            AudioMixer(prepared).use { mixer ->
                AacEncoder.encode(
                    totalFrames = AudioSpec.framesForUs(project.durationUs),
                    checkCancelled = { ctx.ensureActive() },
                    onProgress = { f -> onProgress(ExportProgress(ExportStage.PREPARING_AUDIO, from + (to - from) * (0.5f + 0.5f * f))) },
                    pull = { start, n, out -> mixer.mix(AudioSpec.usForFrames(start), n, out) },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A broken audio encoder must not stop a video export: ship the picture without sound rather than nothing.
            FrameLog.e("export", "audio encode failed, exporting without sound", e)
            null
        }
    }

    private suspend fun exportAudio(project: Project, work: File, onProgress: (ExportProgress) -> Unit): ExportOutcome {
        val audio = encodeProjectAudio(project, onProgress, 0f, 0.9f) ?: return ExportOutcome.Failure(ExportError.NO_AUDIO)
        val out = File(work, "out.m4a")
        try {
            AacEncoder.writeM4a(out, audio)
        } catch (e: Exception) {
            FrameLog.e("export", "m4a mux failed", e)
            return ExportOutcome.Failure(ExportError.ENCODER_FAILED, "mux")
        }
        if (!out.exists() || out.length() < 256) return ExportOutcome.Failure(ExportError.VALIDATION_FAILED)
        onProgress(ExportProgress(ExportStage.SAVING, 0.98f))
        val name = fileName(project, "m4a")
        return ExportOutcome.Success(saver.saveAudio(out, name), name, out.length(), "audio/mp4")
    }

    // ------------------------------------------------------------------ images and GIF

    private suspend fun withRenderer(project: Project, block: suspend (FrameRenderer) -> ExportOutcome): ExportOutcome {
        val resolver = UriResolver.forProject(context, project.id)
        val sources = MediaSources(context, false, resolver)
        val renderer = FrameRenderer(context, sources, BitmapPool(64L * 1024 * 1024), resolver)
        return try { block(renderer) } finally { renderer.release(); sources.close() }
    }

    private suspend fun exportPngFrame(project: Project, s: ExportSettings, work: File, onProgress: (ExportProgress) -> Unit): ExportOutcome =
        withRenderer(project) { renderer ->
            val (w, h) = s.outputSize(project.canvas)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val t = s.frameTimeUs.coerceIn(0L, max(0L, project.durationUs - 1))
            renderer.render(FrameEvaluator.evaluate(project, t), bmp, w.toFloat() / project.canvas.width)
            val f = File(work, "frame.png")
            FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            onProgress(ExportProgress(ExportStage.SAVING, 0.9f))
            val name = fileName(project, "png")
            ExportOutcome.Success(saver.saveImage(f, name, "image/png"), name, f.length(), "image/png")
        }

    private suspend fun exportPngSequence(project: Project, s: ExportSettings, onProgress: (ExportProgress) -> Unit): ExportOutcome =
        withRenderer(project) { renderer ->
            val (w, h) = s.outputSize(project.canvas)
            val fps = s.fps
            val total = max(1, (project.durationUs * fps / 1_000_000L).toInt())
            val folder = fileName(project, "").removeSuffix(".")
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val tmp = File(context.cacheDir, "export/seq.png").also { it.parentFile?.mkdirs() }
            var lastUri: android.net.Uri? = null
            val started = System.currentTimeMillis()
            for (i in 0 until total) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val t = (i * 1_000_000L / fps).coerceAtMost(project.durationUs - 1)
                renderer.render(FrameEvaluator.evaluate(project, t), bmp, w.toFloat() / project.canvas.width)
                FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                lastUri = saver.saveImage(tmp, "frame_%05d.png".format(i + 1), "image/png", folder)
                val f = (i + 1f) / total
                onProgress(ExportProgress(ExportStage.RENDERING, f, ((System.currentTimeMillis() - started) * (1f - f) / f).toLong()))
            }
            bmp.recycle()
            ExportOutcome.Success(lastUri!!, folder, 0L, "image/png")
        }

    private suspend fun exportGif(project: Project, s: ExportSettings, work: File, onProgress: (ExportProgress) -> Unit): ExportOutcome =
        withRenderer(project) { renderer ->
            val (w, h) = s.outputSize(project.canvas)
            val fps = s.gifFps.coerceIn(2, 30)
            val total = max(1, (project.durationUs * fps / 1_000_000L).toInt())
            val scale = w.toFloat() / project.canvas.width
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val px = IntArray(w * h)
            fun frameAt(i: Int) {
                val t = (i * 1_000_000L / fps).coerceAtMost(project.durationUs - 1)
                renderer.render(FrameEvaluator.evaluate(project, t), bmp, scale)
                bmp.getPixels(px, 0, w, 0, 0, w, h)
            }
            // Pass 1: build one palette from a handful of frames.
            val samples = ArrayList<Int>()
            val sampleCount = min(total, 8)
            for (k in 0 until sampleCount) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                frameAt(if (sampleCount == 1) 0 else k * (total - 1) / (sampleCount - 1))
                var i = 0
                while (i < px.size) { samples += px[i] and 0xFFFFFF; i += 3 }
                onProgress(ExportProgress(ExportStage.RENDERING, 0.1f * (k + 1) / sampleCount))
            }
            val palette = MedianCut.palette(samples.toIntArray())
            val mapper = PaletteMapper(palette)
            val file = File(work, "out.gif")
            val indices = ByteArray(w * h)
            val started = System.currentTimeMillis()
            BufferedOutputStream(FileOutputStream(file), 256 * 1024).use { os ->
                val enc = GifEncoder(os, w, h, palette)
                enc.writeHeader()
                for (i in 0 until total) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    frameAt(i)
                    for (p in px.indices) indices[p] = mapper.indexOf(px[p] and 0xFFFFFF).toByte()
                    enc.writeFrame(indices, (100f / fps).roundToInt())
                    val f = 0.1f + 0.85f * (i + 1f) / total
                    onProgress(ExportProgress(ExportStage.RENDERING, f, ((System.currentTimeMillis() - started) * (1f - f) / f).toLong()))
                }
                enc.finish()
            }
            bmp.recycle()
            if (file.length() < 64) return@withRenderer ExportOutcome.Failure(ExportError.VALIDATION_FAILED)
            onProgress(ExportProgress(ExportStage.SAVING, 0.98f))
            val name = fileName(project, "gif")
            ExportOutcome.Success(saver.saveImage(file, name, "image/gif"), name, file.length(), "image/gif")
        }

    private fun fileName(project: Project, ext: String): String {
        val safe = project.name.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }.trim().ifEmpty { "Dinduy Frame" }.take(40)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return if (ext.isEmpty()) "${safe}_$stamp." else "${safe}_$stamp.$ext"
    }
}
