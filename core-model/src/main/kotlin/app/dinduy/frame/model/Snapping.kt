package app.dinduy.frame.model

import kotlin.math.abs
import kotlin.math.roundToInt

/** Result of a magnetic snap. [guide] is the coordinate (or angle/time) that attracted the value, if any. */
data class SnapResult(val value: Float, val snapped: Boolean, val guide: Float?)

/** Magnetic snapping helpers shared by canvas, timeline and dial. Pure functions. */
object Snapping {
    /** Snaps [value] to the nearest of [candidates] within [threshold]. */
    fun snap(value: Float, candidates: Collection<Float>, threshold: Float): SnapResult {
        var best: Float? = null
        var bestD = threshold
        for (c in candidates) {
            val d = abs(c - value)
            if (d <= bestD) { bestD = d; best = c }
        }
        return if (best != null) SnapResult(best, true, best) else SnapResult(value, false, null)
    }

    /** Snaps an angle to multiples of [stepDeg] (default 45) within [thresholdDeg]. Handles wrap-around. */
    fun snapAngle(deg: Float, stepDeg: Float = 45f, thresholdDeg: Float = 4f): SnapResult {
        val nearest = (deg / stepDeg).roundToInt() * stepDeg
        return if (abs(nearest - deg) <= thresholdDeg) SnapResult(nearest, true, nearest) else SnapResult(deg, false, null)
    }

    /**
     * Moves a box so one of its edges or its center lands on a guide. [min], [max] are the box edges on one axis.
     * Returns the delta to add and the guide that was matched, or null if nothing is close enough.
     */
    fun snapBox(min: Float, max: Float, guides: Collection<Float>, threshold: Float): Pair<Float, Float>? {
        val center = (min + max) / 2f
        var best: Pair<Float, Float>? = null
        var bestD = threshold
        for (g in guides) {
            for (p in floatArrayOf(min, center, max)) {
                val d = abs(g - p)
                if (d <= bestD) { bestD = d; best = (g - p) to g }
            }
        }
        return best
    }

    /** Snaps a time to candidates (playhead, clip edges, keyframes, markers) within [thresholdUs]. */
    fun snapTime(timeUs: TimeUs, candidates: Collection<TimeUs>, thresholdUs: TimeUs): TimeUs? {
        var best: TimeUs? = null
        var bestD = thresholdUs
        for (c in candidates) {
            val d = abs(c - timeUs)
            if (d <= bestD) { bestD = d; best = c }
        }
        return best
    }

    /** Snaps a time span [start, start+length] so its start or end lands on a candidate. Returns the delta or null. */
    fun snapSpan(startUs: TimeUs, lengthUs: TimeUs, candidates: Collection<TimeUs>, thresholdUs: TimeUs): TimeUs? {
        val a = snapTime(startUs, candidates, thresholdUs)
        val b = snapTime(startUs + lengthUs, candidates, thresholdUs)
        val da = a?.let { it - startUs }
        val db = b?.let { it - (startUs + lengthUs) }
        return when {
            da == null -> db
            db == null -> da
            abs(da) <= abs(db) -> da
            else -> db
        }
    }
}
