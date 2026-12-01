package app.dinduy.frame.model

import kotlin.math.sqrt

/** Simplifies a recorded value curve into a few Motion points (Douglas-Peucker with time-aware error). */
object PathSimplifier {
    /**
     * [times] are ascending, [values] are same-length vectors. Returns the indices to keep (always first and last).
     * Error of a dropped sample = distance to the straight-in-time interpolation of the kept neighbors.
     */
    fun simplify(times: LongArray, values: Array<FloatArray>, tolerance: Float): List<Int> {
        val n = times.size
        if (n <= 2) return (0 until n).toList()
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(0, n - 1))
        while (stack.isNotEmpty()) {
            val (i, j) = stack.removeLast()
            if (j - i < 2) continue
            var worst = -1
            var worstErr = tolerance
            val span = (times[j] - times[i]).toFloat()
            for (k in i + 1 until j) {
                val f = if (span <= 0f) 0f else (times[k] - times[i]) / span
                var d2 = 0f
                for (c in values[k].indices) {
                    val interp = values[i][c] + (values[j][c] - values[i][c]) * f
                    val diff = values[k][c] - interp
                    d2 += diff * diff
                }
                val err = sqrt(d2)
                if (err > worstErr) { worstErr = err; worst = k }
            }
            if (worst >= 0) {
                keep[worst] = true
                stack.addLast(intArrayOf(i, worst))
                stack.addLast(intArrayOf(worst, j))
            }
        }
        return keep.indices.filter { keep[it] }
    }
}

/** One recorded instant of a gesture on a layer. Missing channels were not touched. */
data class MotionSample(val timeUs: TimeUs, val position: Vec2?, val scale: Vec2?, val rotation: Float?)

/** Turns a live gesture recording into editable Motion points. */
object MotionRecorder {
    /**
     * Replaces the position/scale/rotation Motion points of [layer] within the recorded time range with simplified
     * points built from [samples] (project time, converted to layer-local with [layerStartUs]).
     * [tolerancePx] is the simplification error for position; scale and rotation use proportional tolerances.
     */
    fun apply(layer: Layer, samples: List<MotionSample>, layerStartUs: TimeUs, tolerancePx: Float = 2f): Layer {
        if (samples.size < 2) return layer
        val sorted = samples.sortedBy { it.timeUs }
        val local = sorted.map { it.copy(timeUs = it.timeUs - layerStartUs) }
        var t = layer.transform
        if (local.any { it.position != null }) t = t.copy(position = merge(t.position, local.mapNotNull { s -> s.position?.let { s.timeUs to floatArrayOf(it.x, it.y) } }, tolerancePx) { Vec2(it[0], it[1]) })
        if (local.any { it.scale != null }) t = t.copy(scale = merge(t.scale, local.mapNotNull { s -> s.scale?.let { s.timeUs to floatArrayOf(it.x, it.y) } }, 0.01f) { Vec2(it[0], it[1]) })
        if (local.any { it.rotation != null }) t = t.copy(rotation = merge(t.rotation, local.mapNotNull { s -> s.rotation?.let { s.timeUs to floatArrayOf(it) } }, 0.5f) { it[0] })
        return layer.copy(transform = t)
    }

    private fun <T> merge(
        existing: AnimatedProperty<T>,
        samples: List<Pair<TimeUs, FloatArray>>,
        tolerance: Float,
        make: (FloatArray) -> T,
    ): AnimatedProperty<T> {
        if (samples.size < 2) return existing
        val times = LongArray(samples.size) { samples[it].first }
        val values = Array(samples.size) { samples[it].second }
        val kept = PathSimplifier.simplify(times, values, tolerance)
        val from = times.first()
        val to = times.last()
        val fresh = kept.map { Keyframe(times[it], make(values[it]), Easing.Linear) }
        val outside = existing.keyframes.filter { it.timeUs < from || it.timeUs > to }
        return existing.copy(keyframes = (outside + fresh).sortedBy { it.timeUs })
    }
}
