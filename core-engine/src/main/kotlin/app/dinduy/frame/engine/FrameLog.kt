package app.dinduy.frame.engine

import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import java.util.ArrayDeque

/**
 * Structured, non-sensitive logging. Messages go to logcat and into a small in-memory ring buffer that
 * the crash handler writes next to the recovery snapshot. Never log file names, URIs or text content.
 */
object FrameLog {
    private const val TAG = "DinduyFrame"
    private const val CAPACITY = 200
    private val ring = ArrayDeque<String>(CAPACITY)

    @Synchronized
    private fun push(level: Char, area: String, message: String) {
        if (ring.size >= CAPACITY) ring.removeFirst()
        ring.addLast("${System.currentTimeMillis()} $level/$area $message")
    }

    fun d(area: String, message: String) { push('D', area, message); Log.d(TAG, "[$area] $message") }
    fun i(area: String, message: String) { push('I', area, message); Log.i(TAG, "[$area] $message") }
    fun w(area: String, message: String, t: Throwable? = null) {
        push('W', area, message + (t?.let { " (${it.javaClass.simpleName})" } ?: ""))
        Log.w(TAG, "[$area] $message", t)
    }
    fun e(area: String, message: String, t: Throwable? = null) {
        push('E', area, message + (t?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""))
        Log.e(TAG, "[$area] $message", t)
    }

    /** Snapshot of recent log lines for crash reports. */
    @Synchronized
    fun recent(): List<String> = ring.toList()
}

/**
 * Last line of defence for background coroutines: a failed thumbnail, waveform, audio cache or export step must be
 * logged and dropped, never allowed to take the whole app down. Add it to launches that run off the main thread.
 */
val SafeHandler: CoroutineExceptionHandler = CoroutineExceptionHandler { _, t -> FrameLog.e("coroutine", "unhandled background failure", t) }
