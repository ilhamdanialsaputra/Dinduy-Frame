package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.Closeable
import kotlin.math.abs

/**
 * Random-access video frame source on top of MediaExtractor + MediaCodec in BYTE-BUFFER mode: the decoder hands us
 * its frames as YUV images in memory. (The first version rendered to an ImageReader surface; on many chipsets that
 * aborts the whole process natively, which no try/catch can stop.) Sequential access is cheap (it keeps decoding);
 * backward seeks or big jumps re-seek to the previous sync frame. Calls are synchronized; use one instance per thread.
 */
class VideoFrameDecoder(context: Context, uri: Uri) : Closeable {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null

    /** Visible frame size (before display rotation). */
    var width = 0
        private set
    var height = 0
        private set
    var durationUs = 0L
        private set
    var frameDurationUs = 33_333L
        private set

    private var lastPtsUs = Long.MIN_VALUE
    private var inputDone = false
    private var eosReached = false
    private var bitmap: Bitmap? = null
    private var bitmapPtsUs = Long.MIN_VALUE
    private var failed = false
    private var goodFrames = 0
    private var guardOpen = false

    val isUsable: Boolean get() = !failed && codec != null

    init {
        try {
            DecoderGuard.init(context)
            if (DecoderGuard.codecDisabled) throw IllegalStateException("codec path disabled by guard")
            extractor.setDataSource(context, uri, null)
            var track = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) { track = i; break }
            }
            require(track >= 0) { "no video track" }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            width = format.getInteger(MediaFormat.KEY_WIDTH)
            height = format.getInteger(MediaFormat.KEY_HEIGHT)
            durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                val fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                    ?: runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrNull()
                if (fps != null && fps in 1..240) frameDurationUs = 1_000_000L / fps
            }
            // Flexible YUV: every decoder can deliver this and getOutputImage() understands it.
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            DecoderGuard.begin(DecoderGuard.CODEC)
            guardOpen = true
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
        } catch (e: Throwable) {
            FrameLog.e("decoder", "open failed", e)
            failed = true
            close()
        }
    }

    /**
     * Returns the frame covering [targetUs] (source time) scaled so its longest side is at most [maxSide].
     * The returned bitmap is reused by the next call; draw it immediately.
     * Returns the last good frame, or null, if decoding fails.
     */
    @Synchronized
    fun frameAt(targetUs: Long, maxSide: Int): Bitmap? {
        val c = codec ?: return null
        if (failed) return bitmap
        val t = targetUs.coerceIn(0L, maxOf(0L, durationUs - 1))
        bitmap?.let { if (abs(t - bitmapPtsUs) <= frameDurationUs / 2 && fitsSize(it, maxSide)) return it }
        return try {
            if (lastPtsUs == Long.MIN_VALUE || t < lastPtsUs - frameDurationUs / 2 || t - lastPtsUs > SEEK_THRESHOLD_US) seek(c, t)
            decodeUntil(c, t, maxSide)
            bitmap
        } catch (e: Throwable) {
            FrameLog.e("decoder", "decode failed", e)
            failed = true
            bitmap
        }
    }

    private fun fitsSize(b: Bitmap, maxSide: Int): Boolean {
        val (w, h) = scaled(maxSide)
        return b.width == w && b.height == h
    }

    private fun scaled(maxSide: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (maxSide <= 0 || longest <= maxSide) return width to height
        val s = maxSide.toFloat() / longest
        return maxOf(2, (width * s).toInt()) to maxOf(2, (height * s).toInt())
    }

    private fun seek(c: MediaCodec, t: Long) {
        extractor.seekTo(t, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        c.flush()
        inputDone = false
        eosReached = false
        lastPtsUs = Long.MIN_VALUE
    }

    private fun decodeUntil(c: MediaCodec, t: Long, maxSide: Int) {
        val info = MediaCodec.BufferInfo()
        val deadline = System.nanoTime() + TIMEOUT_NS
        while (System.nanoTime() < deadline) {
            if (!inputDone) feed(c)
            val index = c.dequeueOutputBuffer(info, 10_000L)
            when {
                index >= 0 -> {
                    val pts = info.presentationTimeUs
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    val covers = pts + frameDurationUs > t
                    val wanted = (covers || eos) && info.size > 0
                    var stored = false
                    if (wanted) {
                        val image = c.getOutputImage(index)
                        if (image != null) {
                            try { store(image, maxSide); stored = true } finally { image.close() }
                        } else {
                            // The decoder produced something that is not 8-bit YUV (10-bit HDR): this path cannot show it.
                            c.releaseOutputBuffer(index, false)
                            throw IllegalStateException("decoder output is not readable as YUV")
                        }
                    }
                    c.releaseOutputBuffer(index, false)
                    lastPtsUs = pts
                    if (stored) {
                        bitmapPtsUs = pts
                        if (eos) eosReached = true
                        noteGoodFrame()
                        return
                    }
                    if (eos) { eosReached = true; return }
                }
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (eosReached) return
                else -> Unit
            }
        }
        FrameLog.w("decoder", "timeout while seeking")
    }

    private fun noteGoodFrame() {
        if (++goodFrames == 3 && guardOpen) { DecoderGuard.end(DecoderGuard.CODEC); guardOpen = false }
    }

    private fun feed(c: MediaCodec) {
        val inIndex = c.dequeueInputBuffer(0L)
        if (inIndex < 0) return
        val buf = c.getInputBuffer(inIndex) ?: return
        val size = extractor.readSampleData(buf, 0)
        if (size < 0) {
            c.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            c.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    private fun store(image: android.media.Image, maxSide: Int) {
        val (w, h) = scaled(maxSide)
        var b = bitmap
        if (b == null || b.width != w || b.height != h) {
            b?.recycle()
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap = b
        }
        YuvConverter.toBitmap(image, b)
    }

    @Synchronized
    override fun close() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        runCatching { extractor.release() }
        bitmap?.recycle()
        bitmap = null
        // A clean close means the decoder did not take the process down.
        if (guardOpen) { DecoderGuard.end(DecoderGuard.CODEC); guardOpen = false }
    }

    private companion object {
        const val SEEK_THRESHOLD_US = 1_500_000L
        const val TIMEOUT_NS = 4_000_000_000L
    }
}
