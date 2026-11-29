package app.dinduy.frame.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * Plays the mixed project audio through an AudioTrack on its own thread and exposes the played position,
 * which the preview uses as the master clock so picture and sound stay in sync.
 */
class AudioOutput {
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var baseUs = 0L

    val isActive: Boolean get() = running

    /** Starts playing [mixer] from project time [fromUs] until [endUs]. */
    fun start(mixer: AudioMixer, fromUs: Long, endUs: Long, onEnded: () -> Unit) {
        stop()
        val minBuf = AudioTrack.getMinBufferSize(AudioSpec.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(AudioSpec.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minBuf, AudioSpec.RATE * 4 / 5))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            FrameLog.e("audio", "AudioTrack failed", e)
            return
        }
        track = t
        baseUs = fromUs
        running = true
        thread = Thread({
            val block = 1024
            val buf = ShortArray(block * 2)
            var frameCursor = AudioSpec.framesForUs(fromUs)
            val endFrame = AudioSpec.framesForUs(endUs)
            try {
                t.play()
                while (running && frameCursor < endFrame) {
                    mixer.mix(AudioSpec.usForFrames(frameCursor), block, buf)
                    var written = 0
                    while (written < block * 2 && running) {
                        val n = t.write(buf, written, block * 2 - written)
                        if (n < 0) { running = false; break }
                        written += n
                    }
                    frameCursor += block
                }
            } catch (e: Exception) {
                FrameLog.e("audio", "playback failed", e)
            } finally {
                val naturalEnd = running
                if (naturalEnd) {
                    // Let the buffered tail play out before reporting the end.
                    try { Thread.sleep(250) } catch (_: InterruptedException) {}
                }
                running = false
                runCatching { t.stop() }
                runCatching { t.release() }
                if (naturalEnd) onEnded()
            }
        }, "audio-out").also { it.priority = Thread.MAX_PRIORITY; it.start() }
    }

    /** Project time that is being heard right now. */
    fun positionUs(): Long {
        val t = track ?: return baseUs
        return try { baseUs + AudioSpec.usForFrames(t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) } catch (e: Exception) { baseUs }
    }

    fun stop() {
        running = false
        thread?.let { if (it !== Thread.currentThread()) runCatching { it.join(500) } }
        thread = null
        track = null
    }
}
