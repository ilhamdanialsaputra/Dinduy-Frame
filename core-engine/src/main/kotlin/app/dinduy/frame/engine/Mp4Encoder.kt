package app.dinduy.frame.engine

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Platform-only MP4 writer (MediaCodec + EGL + MediaMuxer). It replaces the Media3 Transformer pipeline: frames come
 * straight from [FrameRenderer] as bitmaps, are drawn into the encoder's input surface with an exact presentation time,
 * and the already-encoded AAC track is interleaved while writing. No temporary WAV/PNG, no extra codecs, no surprises.
 */

/** AAC audio that has already been encoded and is waiting to be muxed. */
class EncodedAudio(val format: MediaFormat, val samples: List<Sample>) {
    class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)
}

internal object AacEncoder {
    /**
     * Encodes [totalFrames] stereo frames at [AudioSpec.RATE]. [pull] must fill `frames * 2` interleaved shorts.
     * [checkCancelled] should throw when the export is cancelled. Returns null when the codec produced nothing.
     */
    fun encode(totalFrames: Long, checkCancelled: () -> Unit, onProgress: (Float) -> Unit, pull: (startFrame: Long, frames: Int, out: ShortArray) -> Unit): EncodedAudio? {
        if (totalFrames <= 0) return null
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AudioSpec.RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, ExportSettings.AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val samples = ArrayList<EncodedAudio.Sample>()
            val shorts = ShortArray(4096 * 2)
            var outFormat: MediaFormat? = null
            var fed = 0L
            var inputDone = false
            var outputDone = false
            var idle = 0
            while (!outputDone) {
                checkCancelled()
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)
                        if (buf == null) {
                            codec.queueInputBuffer(idx, 0, 0, AudioSpec.usForFrames(fed), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.clear()
                            val n = min(min(buf.capacity() / 4, 4096).toLong(), totalFrames - fed).toInt()
                            if (n <= 0) {
                                codec.queueInputBuffer(idx, 0, 0, AudioSpec.usForFrames(fed), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                pull(fed, n, shorts)
                                buf.order(ByteOrder.nativeOrder()).asShortBuffer().put(shorts, 0, n * 2)
                                codec.queueInputBuffer(idx, 0, n * 4, AudioSpec.usForFrames(fed), 0)
                                fed += n
                                onProgress((fed.toFloat() / totalFrames).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                val out = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = codec.outputFormat
                    out >= 0 -> {
                        idle = 0
                        val ob = codec.getOutputBuffer(out)
                        if (ob != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size)
                            ob.get(bytes)
                            samples += EncodedAudio.Sample(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        }
                        codec.releaseOutputBuffer(out, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                    out == MediaCodec.INFO_TRY_AGAIN_LATER -> if (inputDone && ++idle > 600) throw IllegalStateException("audio encoder stalled")
                }
            }
            val of = outFormat ?: return null
            return if (samples.isEmpty()) null else EncodedAudio(of, samples)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    /** Writes audio-only .m4a. */
    fun writeM4a(file: File, audio: EncodedAudio) {
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val track = muxer.addTrack(audio.format)
            muxer.start()
            started = true
            val info = MediaCodec.BufferInfo()
            for (s in audio.samples) {
                info.set(0, s.data.size, s.ptsUs, s.flags)
                muxer.writeSampleData(track, ByteBuffer.wrap(s.data), info)
            }
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }
}

/** Draws bitmaps into a Surface (the encoder input) with GLES2, stamping each frame with an exact time. */
internal class GlSurface(private val surface: Surface, private val w: Int, private val h: Int) {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var texture = 0
    private var aPos = 0
    private var aTex = 0
    private var uTex = 0
    private val vertices: FloatBuffer = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        // x, y, u, v. The bitmap's top row is texture row 0, so the top of the picture maps to y = +1.
        put(floatArrayOf(-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f))
        position(0)
    }

    init {
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init failed" }
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no EGL config" }
            val config = configs[0]
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "no EGL context" }
            eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(eglSurface != EGL14.EGL_NO_SURFACE) { "no EGL surface" }
            check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent failed" }

            val vs = compile(GLES20.GL_VERTEX_SHADER, "attribute vec4 aPos; attribute vec2 aTex; varying vec2 vTex; void main(){ gl_Position = aPos; vTex = aTex; }")
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; varying vec2 vTex; uniform sampler2D uTex; void main(){ gl_FragColor = texture2D(uTex, vTex); }")
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
            check(ok[0] == GLES20.GL_TRUE) { "GL link failed" }
            aPos = GLES20.glGetAttribLocation(program, "aPos")
            aTex = GLES20.glGetAttribLocation(program, "aTex")
            uTex = GLES20.glGetUniformLocation(program, "uTex")
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            texture = tex[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        } catch (e: Throwable) {
            release()
            throw e
        }
    }

    private fun compile(type: Int, src: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, src)
        GLES20.glCompileShader(id)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES20.GL_TRUE) { "GL shader failed: " + GLES20.glGetShaderInfoLog(id) }
        return id
    }

    fun draw(bitmap: Bitmap, ptsNs: Long) {
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glUniform1i(uTex, 0)
        vertices.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(aPos)
        vertices.position(2)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vertices)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs)
        check(EGL14.eglSwapBuffers(display, eglSurface)) { "eglSwapBuffers failed" }
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
            if (eglSurface != EGL14.EGL_NO_SURFACE) runCatching { EGL14.eglDestroySurface(display, eglSurface) }
            if (context != EGL14.EGL_NO_CONTEXT) runCatching { EGL14.eglDestroyContext(display, context) }
            runCatching { EGL14.eglReleaseThread() }
            runCatching { EGL14.eglTerminate(display) }
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
        runCatching { surface.release() }
    }

    private companion object { const val EGL_RECORDABLE_ANDROID = 0x3142 }
}

/**
 * One MP4 being written. Use [open], which walks a list of safe fallbacks (HEVC to H.264, odd sizes to multiples of 16,
 * then smaller sizes) so a device that rejects the requested size still produces a file. Read [width]/[height] afterwards:
 * they are the size actually encoded.
 */
class VideoEncodeSession private constructor(
    private val codec: MediaCodec,
    private val gl: GlSurface,
    private val muxer: MediaMuxer,
    private val audio: EncodedAudio?,
    val width: Int,
    val height: Int,
    val mime: String,
) {
    private val info = MediaCodec.BufferInfo()
    private val audioInfo = MediaCodec.BufferInfo()
    private var videoTrack = -1
    private var audioTrack = -1
    private var audioIndex = 0
    private var muxerStarted = false
    private var videoSamples = 0
    private var released = false

    val encodedFrames: Int get() = videoSamples

    /** Draws one frame and pulls whatever the encoder has ready. */
    fun writeFrame(bitmap: Bitmap, ptsUs: Long) {
        gl.draw(bitmap, ptsUs * 1000L)
        drain(false)
    }

    /** Ends the stream, flushes the encoder, writes remaining audio and closes the file. */
    fun finish() {
        try {
            codec.signalEndOfInputStream()
            drain(true)
            if (muxerStarted) {
                writeAudioUpTo(Long.MAX_VALUE)
                muxer.stop()
            } else {
                throw IllegalStateException("encoder produced no output")
            }
        } finally {
            muxerStarted = false
            release()
        }
    }

    /** Stops without producing a usable file (cancel or failure). */
    fun abort() {
        if (muxerStarted) runCatching { muxer.stop() }
        muxerStarted = false
        release()
    }

    private fun release() {
        if (released) return
        released = true
        runCatching { codec.stop() }
        runCatching { codec.release() }
        gl.release()
        runCatching { muxer.release() }
    }

    private fun drain(endOfStream: Boolean) {
        var idle = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return
                    if (++idle > 600) throw IllegalStateException("video encoder stalled")
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(!muxerStarted) { "format changed twice" }
                    videoTrack = muxer.addTrack(codec.outputFormat)
                    if (audio != null) audioTrack = muxer.addTrack(audio.format)
                    muxer.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    idle = 0
                    val buffer = codec.getOutputBuffer(index)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
                    if (buffer != null && info.size > 0 && muxerStarted) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        writeAudioUpTo(info.presentationTimeUs)
                        muxer.writeSampleData(videoTrack, buffer, info)
                        videoSamples++
                    }
                    codec.releaseOutputBuffer(index, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
            }
        }
    }

    private fun writeAudioUpTo(ptsUs: Long) {
        val a = audio ?: return
        if (audioTrack < 0) return
        while (audioIndex < a.samples.size && a.samples[audioIndex].ptsUs <= ptsUs) {
            val s = a.samples[audioIndex++]
            audioInfo.set(0, s.data.size, s.ptsUs, s.flags)
            muxer.writeSampleData(audioTrack, ByteBuffer.wrap(s.data), audioInfo)
        }
    }

    companion object {
        private fun even(v: Int) = (v / 2 * 2).coerceAtLeast(2)
        private fun align16(v: Int) = ((v + 8) / 16 * 16).coerceAtLeast(16)

        fun open(output: File, width: Int, height: Int, fps: Int, bitrate: Int, hevc: Boolean, audio: EncodedAudio?): VideoEncodeSession {
            val attempts = ArrayList<Triple<String, Int, Int>>()
            val avc = MediaFormat.MIMETYPE_VIDEO_AVC
            val first = if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else avc
            attempts += Triple(first, even(width), even(height))
            if (hevc) attempts += Triple(avc, even(width), even(height))
            if (align16(width) != even(width) || align16(height) != even(height)) attempts += Triple(avc, align16(width), align16(height))
            attempts += Triple(avc, even((width * 0.75f).roundToInt()), even((height * 0.75f).roundToInt()))
            attempts += Triple(avc, even((width * 0.5f).roundToInt()), even((height * 0.5f).roundToInt()))
            var last: Throwable? = null
            for ((mime, w, h) in attempts) {
                try {
                    val scaledBitrate = (bitrate.toLong() * w * h / (width.toLong() * height).coerceAtLeast(1)).toInt().coerceAtLeast(500_000)
                    return tryOpen(output, mime, w, h, fps, scaledBitrate, audio)
                } catch (e: Throwable) {
                    FrameLog.e("encoder", "open failed mime=$mime ${w}x$h", e)
                    last = e
                    runCatching { output.delete() }
                }
            }
            throw IllegalStateException("no encoder could be opened", last)
        }

        private fun tryOpen(output: File, mime: String, w: Int, h: Int, fps: Int, bitrate: Int, audio: EncodedAudio?): VideoEncodeSession {
            var codec: MediaCodec? = null
            var gl: GlSurface? = null
            var muxer: MediaMuxer? = null
            try {
                val format = MediaFormat.createVideoFormat(mime, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                val c = MediaCodec.createEncoderByType(mime)
                codec = c
                c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surface = c.createInputSurface()
                c.start()
                gl = GlSurface(surface, w, h)
                muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                return VideoEncodeSession(c, gl, muxer, audio, w, h, mime)
            } catch (e: Throwable) {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { gl?.release() }
                runCatching { muxer?.release() }
                throw e
            }
        }
    }
}
