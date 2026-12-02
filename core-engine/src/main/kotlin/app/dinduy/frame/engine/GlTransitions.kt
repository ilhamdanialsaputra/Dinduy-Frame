package app.dinduy.frame.engine

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import app.dinduy.frame.model.TransitionKind
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Menjalankan shader transisi (GL Transitions) di GPU secara offscreen: dua bitmap masuk, satu bitmap keluar.
 * Konteks EGL dibuat malas di thread pemanggil dan SELALU dilepas lagi setelah tiap pemanggilan
 * (konteks milik thread, mis. encoder video, dipulihkan), jadi aman dipakai di preview maupun export.
 * Kalau GL gagal di perangkat ini, [run] mengembalikan false dan pemanggil memakai crossfade biasa.
 */
internal class GlTransitions : Closeable {
    private class Program(val id: Int, val aPos: Int, val uFrom: Int, val uTo: Int, val uProgress: Int, val uRatio: Int)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var ready = false
    private var broken = false
    private val programs = HashMap<TransitionKind, Program?>()
    private var texFrom = 0
    private var texTo = 0
    private var texOut = 0
    private var fbo = 0
    private var outW = 0
    private var outH = 0
    private var readBuf: ByteBuffer? = null
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        position(0)
    }

    /** Hasil ditulis ke [out] (boleh sama dengan [from] atau [to]). */
    fun run(from: Bitmap, to: Bitmap, out: Bitmap, kind: TransitionKind, progress: Float): Boolean {
        if (broken) return false
        val prevDisplay = EGL14.eglGetCurrentDisplay()
        val prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val prevCtx = EGL14.eglGetCurrentContext()
        try {
            if (!ready && !init()) { broken = true; return false }
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return false
            val prog = program(kind) ?: return false
            val w = out.width
            val h = out.height
            if (!ensureTargets(w, h)) return false

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glUseProgram(prog.id)
            upload(texFrom, 0, from)
            upload(texTo, 1, to)
            GLES20.glUniform1i(prog.uFrom, 0)
            GLES20.glUniform1i(prog.uTo, 1)
            GLES20.glUniform1f(prog.uProgress, progress.coerceIn(0f, 1f))
            if (prog.uRatio >= 0) GLES20.glUniform1f(prog.uRatio, w.toFloat() / h.toFloat())
            GLES20.glEnableVertexAttribArray(prog.aPos)
            GLES20.glVertexAttribPointer(prog.aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(prog.aPos)

            val need = w * h * 4
            var buf = readBuf
            if (buf == null || buf.capacity() < need) {
                buf = ByteBuffer.allocateDirect(need).order(ByteOrder.nativeOrder())
                readBuf = buf
            }
            buf!!.clear()
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            if (GLES20.glGetError() != GLES20.GL_NO_ERROR) return false
            buf.rewind()
            out.copyPixelsFromBuffer(buf)
            return true
        } catch (t: Throwable) {
            FrameLog.e("gl", "transition failed", t)
            return false
        } finally {
            restore(prevDisplay, prevDraw, prevRead, prevCtx)
        }
    }

    private fun init(): Boolean {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] <= 0) return false
        val config = configs[0] ?: return false
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) return false
        surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (surface == EGL14.EGL_NO_SURFACE) return false
        ready = true
        return true
    }

    private fun restore(d: EGLDisplay, draw: EGLSurface, read: EGLSurface, ctx: EGLContext) {
        if (ctx != EGL14.EGL_NO_CONTEXT && d != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(d, draw, read, ctx)
        } else if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        }
    }

    private fun program(kind: TransitionKind): Program? {
        if (programs.containsKey(kind)) return programs[kind]
        val p = try { build(kind) } catch (t: Throwable) { FrameLog.w("gl", "shader $kind failed", t); null }
        programs[kind] = p
        return p
    }

    private fun build(kind: TransitionKind): Program? {
        val vs = compile(GLES20.GL_VERTEX_SHADER, GlTransitionShaders.VERTEX) ?: return null
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, GlTransitionShaders.fragment(kind)) ?: return null
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vs)
        GLES20.glAttachShader(id, fs)
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (ok[0] != GLES20.GL_TRUE) {
            FrameLog.w("gl", "link $kind: " + GLES20.glGetProgramInfoLog(id))
            GLES20.glDeleteProgram(id)
            return null
        }
        return Program(
            id,
            GLES20.glGetAttribLocation(id, "aPos"),
            GLES20.glGetUniformLocation(id, "uFrom"),
            GLES20.glGetUniformLocation(id, "uTo"),
            GLES20.glGetUniformLocation(id, "progress"),
            GLES20.glGetUniformLocation(id, "ratio"),
        )
    }

    private fun compile(type: Int, src: String): Int? {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, src)
        GLES20.glCompileShader(id)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] != GLES20.GL_TRUE) {
            FrameLog.w("gl", "compile: " + GLES20.glGetShaderInfoLog(id))
            GLES20.glDeleteShader(id)
            return null
        }
        return id
    }

    private fun newTexture(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun ensureTargets(w: Int, h: Int): Boolean {
        if (texFrom == 0) { texFrom = newTexture(); texTo = newTexture(); texOut = newTexture() }
        if (fbo == 0) {
            val f = IntArray(1)
            GLES20.glGenFramebuffers(1, f, 0)
            fbo = f[0]
        }
        if (w != outW || h != outH) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texOut)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texOut, 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return false
            outW = w
            outH = h
        }
        return true
    }

    private fun upload(tex: Int, unit: Int, bmp: Bitmap) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
    }

    override fun close() {
        if (!ready) return
        val prevDisplay = EGL14.eglGetCurrentDisplay()
        val prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val prevCtx = EGL14.eglGetCurrentContext()
        runCatching {
            if (EGL14.eglMakeCurrent(display, surface, surface, context)) {
                for (p in programs.values) if (p != null) GLES20.glDeleteProgram(p.id)
                GLES20.glDeleteTextures(3, intArrayOf(texFrom, texTo, texOut), 0)
                GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            }
        }
        programs.clear()
        runCatching {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
        }
        surface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        ready = false
        restore(prevDisplay, prevDraw, prevRead, prevCtx)
    }
}
