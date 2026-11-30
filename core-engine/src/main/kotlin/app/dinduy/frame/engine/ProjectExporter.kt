package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import app.dinduy.frame.model.AudioPlanner
import app.dinduy.frame.model.FrameEvaluator
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.TimeUs
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Exports a project. Frames are composed by the same [FrameRenderer] the preview uses (so results match exactly);
 * Media3 Transformer owns encoding and muxing for MP4 and audio files. Cancelling the calling coroutine cancels the export.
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
        val (w, h) = s.outputSize(project.canvas)
        val dur = project.durationUs
        val bitrate = s.effectiveBitrate(w, h)
        val needed = bitrate.toLong() * dur / 8_000_000L + 24L * 1024 * 1024
        if (work.usableSpace < needed * 2) return ExportOutcome.Failure(ExportError.NO_SPACE)

        val wav = renderAudioWav(project, work, onProgress, 0f, 0.1f)
        val blank = File(work, "blank.png").also { f ->
            val b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        val overlay = CompositeOverlay(context, project, w, h)
        try {
            val videoEffects = listOf<Effect>(
                Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT),
                OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)),
            )
            val videoItem = EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(blank)))
                .setDurationUs(dur)
                .setFrameRate(s.fps)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()
            val sequences = ArrayList<EditedMediaItemSequence>()
            sequences += EditedMediaItemSequence.Builder(videoItem).build()
            if (wav != null) {
                val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(wav))).setRemoveVideo(true).build()
                sequences += EditedMediaItemSequence.Builder(audioItem).build()
            }
            val composition = Composition.Builder(sequences).build()
            val out = File(work, "out.mp4")
            val error = runTransformer(
                composition = composition,
                output = out,
                videoMime = if (s.codec == VideoCodec.HEVC) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264,
                bitrate = bitrate,
                onProgress = { f, eta -> onProgress(ExportProgress(ExportStage.RENDERING, 0.1f + 0.85f * f, eta)) },
            )
            if (error != null) {
                FrameLog.e("export", "transformer failed code=${error.errorCode}", error)
                return ExportOutcome.Failure(if (work.usableSpace < 16L * 1024 * 1024) ExportError.NO_SPACE else ExportError.ENCODER_FAILED, error.errorCodeName)
            }
            onProgress(ExportProgress(ExportStage.VALIDATING, 0.96f))
            if (!validateVideo(out, dur)) return ExportOutcome.Failure(ExportError.VALIDATION_FAILED)
            onProgress(ExportProgress(ExportStage.SAVING, 0.98f))
            val name = fileName(project, "mp4")
            val uri = saver.saveVideo(out, name)
            return ExportOutcome.Success(uri, name, out.length(), "video/mp4")
        } finally {
            overlay.close()
        }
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

    /** Runs a Transformer export on the main thread, returning null on success or the [ExportException]. */
    private suspend fun runTransformer(
        composition: Composition,
        output: File,
        videoMime: String?,
        bitrate: Int?,
        onProgress: (Float, Long?) -> Unit,
    ): ExportException? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val builder = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
            if (videoMime != null) builder.setVideoMimeType(videoMime)
            if (bitrate != null) {
                builder.setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                        .build(),
                )
            }
            lateinit var transformer: Transformer
            val started = System.currentTimeMillis()
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        val f = holder.progress / 100f
                        val eta = if (f > 0.03f) ((System.currentTimeMillis() - started) * (1f - f) / f).toLong() else null
                        onProgress(f.coerceIn(0f, 1f), eta)
                    }
                    handler.postDelayed(this, 300)
                }
            }
            transformer = builder.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    if (cont.isActive) cont.resume(null)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    if (cont.isActive) cont.resume(exportException)
                }
            }).build()
            cont.invokeOnCancellation {
                handler.removeCallbacks(poll)
                handler.post { runCatching { transformer.cancel() } }
            }
            try {
                transformer.start(composition, output.path)
                handler.post(poll)
            } catch (e: Exception) {
                FrameLog.e("export", "start failed", e)
                if (cont.isActive) cont.resume(ExportException.createForUnexpected(RuntimeException(e)))
            }
        }
    }

    /** Draws a full composed frame for every video frame Transformer asks for. */
    private class CompositeOverlay(
        private val context: Context,
        private val project: Project,
        private val outW: Int,
        private val outH: Int,
    ) : BitmapOverlay() {
        private var sources: MediaSources? = null
        private var renderer: FrameRenderer? = null
        private val bitmaps = arrayOfNulls<Bitmap>(2)
        private var index = 0

        @Throws(VideoFrameProcessingException::class)
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            try {
                if (renderer == null) {
                    val resolver = UriResolver.forProject(context, project.id)
                    val s = MediaSources(context, false, resolver)
                    sources = s
                    renderer = FrameRenderer(context, s, BitmapPool(64L * 1024 * 1024), resolver)
                }
                index = 1 - index
                var bmp = bitmaps[index]
                if (bmp == null) {
                    bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    bitmaps[index] = bmp
                }
                val t = presentationTimeUs.coerceIn(0L, max(0L, project.durationUs - 1))
                renderer!!.render(FrameEvaluator.evaluate(project, t), bmp!!, outW.toFloat() / project.canvas.width)
                return bmp
            } catch (e: Throwable) {
                FrameLog.e("export", "overlay frame failed", e)
                throw VideoFrameProcessingException(e)
            }
        }

        fun close() {
            runCatching { renderer?.release() }
            runCatching { sources?.close() }
            bitmaps.forEach { it?.recycle() }
        }
    }

    // ------------------------------------------------------------------ audio

    /** Mixes all audio layers to a 16-bit stereo WAV, or returns null when the project has no audible clips. */
    private fun renderAudioWav(project: Project, work: File, onProgress: (ExportProgress) -> Unit, from: Float, to: Float): File? {
        val clips = AudioPlanner.plan(project).filter { !it.muted }
        if (clips.isEmpty()) return null
        val prep = ClipPreparer(context, UriResolver.forProject(context, project.id))
        val prepared = ArrayList<PreparedClip>()
        for ((i, c) in clips.withIndex()) {
            Thread.currentThread().let { if (it.isInterrupted) throw CancellationException() }
            prep.prepare(c)?.let { prepared += it }
            onProgress(ExportProgress(ExportStage.PREPARING_AUDIO, from + (to - from) * 0.5f * (i + 1) / clips.size))
        }
        if (prepared.isEmpty()) return null
        val wav = File(work, "mix.wav")
        AudioMixer(prepared).use { mixer ->
            val totalFrames = AudioSpec.framesForUs(project.durationUs)
            BufferedOutputStream(FileOutputStream(wav), 256 * 1024).use { os ->
                os.write(ByteArray(44))
                val block = 4096
                val shorts = ShortArray(block * 2)
                val bytes = ByteArray(block * 4)
                var frame = 0L
                while (frame < totalFrames) {
                    val n = min(block.toLong(), totalFrames - frame).toInt()
                    mixer.mix(AudioSpec.usForFrames(frame), n, shorts)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts, 0, n * 2)
                    os.write(bytes, 0, n * 4)
                    frame += n
                    if ((frame / block) % 64 == 0L) onProgress(ExportProgress(ExportStage.PREPARING_AUDIO, from + (to - from) * (0.5f + 0.5f * frame / totalFrames)))
                }
            }
        }
        val dataBytes = AudioSpec.framesForUs(project.durationUs) * 4
        RandomAccessFile(wav, "rw").use { raf ->
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt((36 + dataBytes).toInt()); h.put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(2)
            h.putInt(AudioSpec.RATE); h.putInt(AudioSpec.RATE * 4); h.putShort(4); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(dataBytes.toInt())
            raf.seek(0); raf.write(h.array())
        }
        return wav
    }

    private suspend fun exportAudio(project: Project, work: File, onProgress: (ExportProgress) -> Unit): ExportOutcome {
        val wav = renderAudioWav(project, work, onProgress, 0f, 0.4f) ?: return ExportOutcome.Failure(ExportError.NO_AUDIO)
        val item = EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(wav))).setRemoveVideo(true).build()
        val composition = Composition.Builder(listOf(EditedMediaItemSequence.Builder(item).build())).build()
        val out = File(work, "out.m4a")
        val error = runTransformer(composition, out, null, null) { f, eta -> onProgress(ExportProgress(ExportStage.RENDERING, 0.4f + 0.55f * f, eta)) }
        if (error != null) return ExportOutcome.Failure(ExportError.ENCODER_FAILED, error.errorCodeName)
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
