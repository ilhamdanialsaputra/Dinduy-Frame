package app.dinduy.frame.engine

import android.content.Context
import app.dinduy.frame.model.AudioClip
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A clip rendered to a cache file covering exactly its timeline span (speed, reverse, loop already applied). */
class PreparedClip(val clip: AudioClip, val file: File, val frames: Long)

internal fun sha1(text: String): String =
    MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * Renders [AudioClip]s to cached PCM files once, so preview and export mix from identical data and
 * editing the timeline never re-decodes unchanged clips.
 */
class ClipPreparer(context: Context, resolver: UriResolver) {
    private val dir = File(context.cacheDir, "audio").also { it.mkdirs() }
    private val decoder = AudioDecoder(context, resolver)

    /** Returns the prepared clip, or null if it is silent, empty or undecodable. */
    /** Never throws (except cancellation): a clip whose audio cannot be prepared is simply silent. */
    fun prepare(clip: AudioClip, isCancelled: () -> Boolean = { false }): PreparedClip? = try {
        prepareUnsafe(clip, isCancelled)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) {
        FrameLog.e("audio", "prepare failed", e)
        null
    }

    private fun prepareUnsafe(clip: AudioClip, isCancelled: () -> Boolean): PreparedClip? {
        if (clip.muted) return null
        val totalFrames = AudioSpec.framesForUs(clip.endUs - clip.startUs)
        if (totalFrames <= 0L) return null
        val key = sha1("${clip.uri}|${clip.sourceInUs}|${clip.sourceOutUs}|${clip.speed}|${clip.reverse}|${clip.loop}|$totalFrames")
        val out = File(dir, "$key.pcm")
        if (out.exists() && out.length() == totalFrames * AudioSpec.BYTES_PER_FRAME) {
            out.setLastModified(System.currentTimeMillis())
            return PreparedClip(clip, out, totalFrames)
        }
        val win = File(dir, sha1("${clip.uri}|${clip.sourceInUs}|${clip.sourceOutUs}") + ".win")
        if (!win.exists() || win.length() == 0L) {
            val part = File(dir, win.name + ".part")
            val delivered = BufferedOutputStream(FileOutputStream(part), 256 * 1024).use { os ->
                decoder.decodeRange(clip.uri, clip.sourceInUs, clip.sourceOutUs, isCancelled) { buf, n -> writeShorts(os, buf, n) }
            }
            if (isCancelled() || delivered <= 0L) { part.delete(); return null }
            part.renameTo(win)
        }
        val windowFrames = win.length() / AudioSpec.BYTES_PER_FRAME
        if (windowFrames <= 0L) return null

        val tmp = File(dir, "$key.part")
        try {
            BufferedOutputStream(FileOutputStream(tmp), 256 * 1024).use { os ->
                var written = 0L
                val sinkOut: (ShortArray, Int) -> Unit = { buf, n ->
                    val take = min(n.toLong(), totalFrames - written).toInt()
                    if (take > 0) { writeShorts(os, buf, take); written += take }
                }
                val stretch = abs(clip.speed - 1f) > 0.001f
                val wsola = if (stretch) StreamingWsola(clip.speed, sinkOut) else null
                val needIn = ceil(totalFrames * clip.speed.toDouble()).toLong() + 4096
                var fed = 0L
                var cursor = if (clip.reverse) windowFrames else 0L
                val block = 16_384
                RandomAccessFile(win, "r").use { raf ->
                    val bytes = ByteArray(block * AudioSpec.BYTES_PER_FRAME)
                    while (fed < needIn && written < totalFrames) {
                        if (isCancelled()) { tmp.delete(); return null }
                        val frames: Int
                        val start: Long
                        if (!clip.reverse) {
                            if (cursor >= windowFrames) { if (clip.loop) cursor = 0L else break }
                            frames = min(block.toLong(), windowFrames - cursor).toInt()
                            start = cursor
                            cursor += frames
                        } else {
                            if (cursor <= 0L) { if (clip.loop) cursor = windowFrames else break }
                            frames = min(block.toLong(), cursor).toInt()
                            start = cursor - frames
                            cursor -= frames
                        }
                        raf.seek(start * AudioSpec.BYTES_PER_FRAME)
                        raf.readFully(bytes, 0, frames * AudioSpec.BYTES_PER_FRAME)
                        val shorts = ShortArray(frames * 2)
                        ByteBuffer.wrap(bytes, 0, frames * AudioSpec.BYTES_PER_FRAME).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                        val data = if (clip.reverse) reverseFrames(shorts, frames) else shorts
                        if (wsola != null) wsola.write(data, frames) else sinkOut(data, frames)
                        fed += frames
                    }
                }
                wsola?.finish()
                if (written < totalFrames) {
                    val silence = ShortArray(8192 * 2)
                    while (written < totalFrames) {
                        val n = min(8192L, totalFrames - written).toInt()
                        writeShorts(os, silence, n)
                        written += n
                    }
                }
            }
            if (!tmp.renameTo(out)) { tmp.delete(); return null }
            return PreparedClip(clip, out, totalFrames)
        } catch (e: java.io.IOException) {
            FrameLog.e("audio", "prepare failed", e)
            tmp.delete()
            return null
        }
    }

    /** Deletes the oldest cache files until the cache is below [maxBytes]. */
    fun trimCache(maxBytes: Long = 400L * 1024 * 1024) {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
        }
    }

    private fun reverseFrames(src: ShortArray, frames: Int): ShortArray {
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            out[i * 2] = src[(frames - 1 - i) * 2]
            out[i * 2 + 1] = src[(frames - 1 - i) * 2 + 1]
        }
        return out
    }

    private fun writeShorts(os: java.io.OutputStream, buf: ShortArray, frames: Int) {
        val bb = ByteBuffer.allocate(frames * AudioSpec.BYTES_PER_FRAME).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(buf, 0, frames * 2)
        os.write(bb.array(), 0, frames * AudioSpec.BYTES_PER_FRAME)
    }
}

/** Mixes prepared clips into interleaved stereo blocks at any project time. Same code for preview and export. */
class AudioMixer(private val prepared: List<PreparedClip>) : Closeable {
    private val files = HashMap<String, RandomAccessFile>()
    private var acc = IntArray(0)
    private var raw = ByteArray(0)

    val isEmpty: Boolean get() = prepared.isEmpty()

    /** Mixes [frames] frames starting at project time [startUs] into [out] (size >= frames * 2). */
    fun mix(startUs: Long, frames: Int, out: ShortArray) {
        if (acc.size < frames * 2) acc = IntArray(frames * 2)
        java.util.Arrays.fill(acc, 0, frames * 2, 0)
        val startFrame = AudioSpec.framesForUs(startUs)
        for (p in prepared) {
            val clipStart = AudioSpec.framesForUs(p.clip.startUs)
            val from = max(startFrame, clipStart)
            val to = min(startFrame + frames, clipStart + p.frames)
            if (from >= to) continue
            val n = (to - from).toInt()
            val raf = files.getOrPut(p.file.path) { RandomAccessFile(p.file, "r") }
            if (raw.size < n * 4) raw = ByteArray(n * 4)
            try {
                raf.seek((from - clipStart) * 4)
                raf.readFully(raw, 0, n * 4)
            } catch (e: java.io.IOException) {
                continue
            }
            val g0 = p.clip.gainAt(AudioSpec.usForFrames(from))
            val g1 = p.clip.gainAt(AudioSpec.usForFrames(to))
            if (g0 == 0f && g1 == 0f) continue
            val offset = (from - startFrame).toInt()
            for (i in 0 until n) {
                val g = g0 + (g1 - g0) * (i.toFloat() / n)
                val l = (raw[i * 4].toInt() and 0xFF) or (raw[i * 4 + 1].toInt() shl 8)
                val r = (raw[i * 4 + 2].toInt() and 0xFF) or (raw[i * 4 + 3].toInt() shl 8)
                acc[(offset + i) * 2] += (l.toShort() * g).toInt()
                acc[(offset + i) * 2 + 1] += (r.toShort() * g).toInt()
            }
        }
        for (i in 0 until frames * 2) out[i] = softClip(acc[i])
    }

    private fun softClip(v: Int): Short = if (v > 32767) 32767 else if (v < -32768) -32768 else v.toShort()

    override fun close() {
        files.values.forEach { runCatching { it.close() } }
        files.clear()
    }
}

/** Waveform peaks (one per 20 ms) extracted once per source and cached on disk. */
class WaveformExtractor(private val context: Context, resolver: UriResolver) {
    private val decoder = AudioDecoder(context, resolver)
    private val dir = File(context.cacheDir, "waveforms").also { it.mkdirs() }

    /** Returns peaks in 0..1, or null if the audio cannot be decoded. */
    fun peaks(uri: String, durationUs: Long, isCancelled: () -> Boolean = { false }): FloatArray? {
        val file = File(dir, sha1("$uri|$durationUs") + ".pk")
        if (file.exists() && file.length() > 0) return file.readBytes().let { b -> FloatArray(b.size) { (b[it].toInt() and 0xFF) / 255f } }
        val frames = AudioSpec.RATE / 50
        val list = ArrayList<Int>()
        var current = 0
        var count = 0
        val delivered = decoder.decodeRange(uri, 0L, durationUs, isCancelled) { buf, n ->
            for (i in 0 until n) {
                current = max(current, max(abs(buf[i * 2].toInt()), abs(buf[i * 2 + 1].toInt())))
                if (++count >= frames) { list += current; current = 0; count = 0 }
            }
        }
        if (isCancelled() || delivered <= 0L) return null
        if (count > 0) list += current
        val peak = max(1, list.maxOrNull() ?: 1)
        val bytes = ByteArray(list.size) { ((list[it] * 255L) / peak).toInt().toByte() }
        runCatching { file.writeBytes(bytes) }
        return FloatArray(bytes.size) { (bytes[it].toInt() and 0xFF) / 255f }
    }
}
