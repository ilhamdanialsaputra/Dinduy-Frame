package app.dinduy.frame.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** How much the device can handle. Drives preview resolution, cache sizes and decoder counts. */
enum class PerformanceMode { AUTO, LOW, NORMAL }

data class PerformanceProfile(
    val isLowEnd: Boolean,
    /** Longest side of the preview bitmap in pixels when the picture is at rest (paused). */
    val previewMaxSide: Int,
    val bitmapPoolBytes: Long,
    /**
     * Longest side while playing or scrubbing. Lebih kecil = jauh lebih ringan (piksel yang dihitung dan di-upload ke GPU
     * turun drastis). Begitu diam, frame dirender ulang tajam di [previewMaxSide]. Sama seperti "preview quality" di CapCut.
     */
    val interactiveMaxSide: Int = previewMaxSide,
) {
    companion object {
        /** Detects capability and applies the user's [mode] override. */
        fun resolve(context: Context, mode: PerformanceMode): PerformanceProfile {
            val low = when (mode) {
                PerformanceMode.LOW -> true
                PerformanceMode.NORMAL -> false
                PerformanceMode.AUTO -> detectLowEnd(context)
            }
            return if (low) PerformanceProfile(true, 720, 16L * 1024 * 1024, interactiveMaxSide = 400)
            else PerformanceProfile(false, 1080, 48L * 1024 * 1024, interactiveMaxSide = 600)
        }

        fun detectLowEnd(context: Context): Boolean {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val ramGb = info.totalMem / (1024.0 * 1024 * 1024)
            return am.isLowRamDevice || ramGb < 3.5 || Runtime.getRuntime().availableProcessors() <= 4 || Build.VERSION.SDK_INT < 28
        }
    }
}
