package app.dinduy.frame.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** All internal audio is 44.1 kHz, stereo, 16-bit interleaved. */
object AudioSpec {
    const val RATE = 44_100
    const val CHANNELS = 2
    const val BYTES_PER_FRAME = 4

    fun framesForUs(us: Long): Long = us * RATE / 1_000_000L
    fun usForFrames(frames: Long): Long = frames * 1_000_000L / RATE
}

/** Streaming linear resampler for interleaved stereo shorts. Keeps state across blocks. */
class LinearResampler(private val srcRate: Int, private val dstRate: Int = AudioSpec.RATE) {
    private var prevL = 0
    private var prevR = 0
    private var t = 0.0
    private var primed = false

    val isPassthrough: Boolean get() = srcRate == dstRate

    /** Resamples [frames] stereo frames from [input]; returns interleaved output. */
    fun process(input: ShortArray, frames: Int): ShortArray {
        if (isPassthrough) return input.copyOf(frames * 2)
        if (frames == 0) return ShortArray(0)
        if (!primed) { prevL = input[0].toInt(); prevR = input[1].toInt(); primed = true }
        val step = srcRate.toDouble() / dstRate
        val out = ArrayList<Short>(((frames / step) * 2 + 4).toInt())
        // Index -1 refers to the previous block's last frame.
        while (true) {
            val i = Math.floor(t).toInt()
            if (i + 1 >= frames) break
            val frac = (t - i).toFloat()
            val aL: Int; val aR: Int
            if (i < 0) { aL = prevL; aR = prevR } else { aL = input[i * 2].toInt(); aR = input[i * 2 + 1].toInt() }
            val bL = input[(i + 1) * 2].toInt()
            val bR = input[(i + 1) * 2 + 1].toInt()
            out += (aL + (bL - aL) * frac).toInt().toShort()
            out += (aR + (bR - aR) * frac).toInt().toShort()
            t += step
        }
        t -= frames
        prevL = input[(frames - 1) * 2].toInt()
        prevR = input[(frames - 1) * 2 + 1].toInt()
        return out.toShortArray()
    }
}

/** Decodes a time range of an audio (or video) file to [AudioSpec] PCM using platform codecs. */
class AudioDecoder(private val context: Context, private val resolver: UriResolver) {

    /**
     * Decodes source time [inUs, outUs) and delivers interleaved stereo blocks to [sink].
     * Returns the number of frames delivered, or -1 if the file has no decodable audio.
     */
    fun decodeRange(uri: String, inUs: Long, outUs: Long, isCancelled: () -> Boolean, sink: (ShortArray, Int) -> Unit): Long {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, resolver.resolve(uri), null)
            var track = -1
            for (i in 0 until extractor.trackCount) {
                if (extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
            }
            if (track < 0) return -1
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            extractor.seekTo(inUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            var srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var srcCh = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            var resampler = LinearResampler(srcRate)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var delivered = 0L
            val deadline = System.nanoTime() + 20L * 60 * 1_000_000_000L
            while (System.nanoTime() < deadline) {
                if (isCancelled()) return delivered
                if (!inputDone) {
                    val inIdx = c.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = c.getInputBuffer(inIdx)!!
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) { c.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { c.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val out = c.dequeueOutputBuffer(info, 5_000L)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = c.outputFormat
                        val newRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        srcCh = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4
                        if (newRate != srcRate) { srcRate = newRate; resampler = LinearResampler(srcRate) }
                    }
                    out >= 0 -> {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (info.size > 0) {
                            val buf = c.getOutputBuffer(out)!!
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            var frames = toStereo(buf.order(ByteOrder.nativeOrder()), info.size, srcCh, floatPcm)
                            val bufFrames = frames.size / 2
                            val pts = info.presentationTimeUs
                            val skip = if (pts < inUs) ((inUs - pts) * srcRate / 1_000_000L).toInt().coerceIn(0, bufFrames) else 0
                            val endUs = outUs
                            val keepEnd = if (pts + bufFrames * 1_000_000L / srcRate > endUs) ((endUs - pts) * srcRate / 1_000_000L).toInt().coerceIn(0, bufFrames) else bufFrames
                            if (keepEnd > skip) {
                                val slice = frames.copyOfRange(skip * 2, keepEnd * 2)
                                val resampled = resampler.process(slice, keepEnd - skip)
                                if (resampled.isNotEmpty()) { sink(resampled, resampled.size / 2); delivered += resampled.size / 2 }
                            }
                            if (pts >= endUs) { c.releaseOutputBuffer(out, false); return delivered }
                        }
                        c.releaseOutputBuffer(out, false)
                        if (eos) return delivered
                    }
                }
            }
            return delivered
        } catch (e: Exception) {
            FrameLog.e("audio", "decode failed", e)
            return -1
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun toStereo(buf: ByteBuffer, size: Int, channels: Int, floatPcm: Boolean): ShortArray {
        val bytesPerSample = if (floatPcm) 4 else 2
        val frames = size / (bytesPerSample * channels)
        val out = ShortArray(frames * 2)
        for (f in 0 until frames) {
            val base = buf.position() + f * channels * bytesPerSample
            val l = sample(buf, base, floatPcm)
            val r = if (channels > 1) sample(buf, base + bytesPerSample, floatPcm) else l
            out[f * 2] = l
            out[f * 2 + 1] = r
        }
        return out
    }

    private fun sample(buf: ByteBuffer, index: Int, floatPcm: Boolean): Short =
        if (floatPcm) (buf.getFloat(index) * 32767f).toInt().coerceIn(-32768, 32767).toShort() else buf.getShort(index)
}
