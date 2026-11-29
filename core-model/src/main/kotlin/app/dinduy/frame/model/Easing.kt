package app.dinduy.frame.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Maps normalized segment progress (0..1) to eased progress. Output may leave 0..1 (overshoot, spring).
 * Every variant must return 0 at t<=0 and 1 at t>=1 so keyframes always land exactly on their values.
 */
@Serializable
sealed interface Easing {
    fun transform(t: Float): Float

    @Serializable
    @SerialName("linear")
    data object Linear : Easing {
        override fun transform(t: Float): Float = t.coerceIn(0f, 1f)
    }

    /** Holds the start value until the next keyframe is reached. */
    @Serializable
    @SerialName("hold")
    data object Hold : Easing {
        override fun transform(t: Float): Float = if (t >= 1f) 1f else 0f
    }

    /** CSS-style cubic bezier. x values are clamped to 0..1, y values may overshoot. */
    @Serializable
    @SerialName("bezier")
    data class CubicBezier(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : Easing {
        override fun transform(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            val cx1 = x1.coerceIn(0f, 1f)
            val cx2 = x2.coerceIn(0f, 1f)
            var s = t
            for (i in 0 until 8) {
                val err = bez(s, cx1, cx2) - t
                if (abs(err) < 1e-5f) return bez(s, y1, y2)
                val d = dBez(s, cx1, cx2)
                if (abs(d) < 1e-6f) break
                s -= err / d
            }
            var lo = 0f
            var hi = 1f
            s = t
            for (i in 0 until 30) {
                val v = bez(s, cx1, cx2)
                if (abs(v - t) < 1e-5f) break
                if (v < t) lo = s else hi = s
                s = (lo + hi) / 2f
            }
            return bez(s, y1, y2)
        }

        private fun bez(s: Float, a: Float, b: Float): Float {
            val u = 1f - s
            return 3f * u * u * s * a + 3f * u * s * s * b + s * s * s
        }

        private fun dBez(s: Float, a: Float, b: Float): Float {
            val u = 1f - s
            return 3f * u * u * a + 6f * u * s * (b - a) + 3f * s * s * (1f - b)
        }
    }

    /**
     * Damped spring from 0 to 1. The physical simulation is stretched so it has settled at t = 1.
     * [stiffness] (> 0) sets the natural frequency, [dampingRatio] (> 0): below 1 bounces, 1 is critical.
     */
    @Serializable
    @SerialName("spring")
    data class Spring(val stiffness: Float = 300f, val dampingRatio: Float = 0.5f) : Easing {
        override fun transform(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            val w = sqrt(stiffness.coerceAtLeast(1f))
            val z = dampingRatio.coerceIn(0.05f, 3f)
            val settle = SETTLE_LN / (minOf(z, 1f) * w)
            val tau = t * settle
            return if (z < 1f) {
                val wd = w * sqrt(1f - z * z)
                val decay = exp(-z * w * tau)
                1f - decay * (cos(wd * tau) + (z * w / wd) * sin(wd * tau))
            } else {
                val decay = exp(-w * tau)
                1f - decay * (1f + w * tau)
            }
        }

        private companion object {
            const val SETTLE_LN = 6.9f
        }
    }
}

/** Named motion styles shown to beginners as live previews. Pro mode edits the raw [Easing]. */
enum class MotionStyle(val id: String, val easing: Easing) {
    LINEAR("linear", Easing.Linear),
    SMOOTH("smooth", Easing.CubicBezier(0.4f, 0f, 0.2f, 1f)),
    EASE_IN("ease_in", Easing.CubicBezier(0.4f, 0f, 1f, 1f)),
    EASE_OUT("ease_out", Easing.CubicBezier(0f, 0f, 0.2f, 1f)),
    EASE_IN_OUT("ease_in_out", Easing.CubicBezier(0.65f, 0f, 0.35f, 1f)),
    SNAPPY("snappy", Easing.CubicBezier(0.2f, 0f, 0f, 1f)),
    OVERSHOOT("overshoot", Easing.CubicBezier(0.34f, 1.56f, 0.64f, 1f)),
    ANTICIPATE("anticipate", Easing.CubicBezier(0.36f, 0f, 0.66f, -0.56f)),
    BOUNCY("bouncy", Easing.Spring(stiffness = 420f, dampingRatio = 0.45f)),
    ELASTIC("elastic", Easing.Spring(stiffness = 700f, dampingRatio = 0.22f)),
    GENTLE_SPRING("gentle_spring", Easing.Spring(stiffness = 180f, dampingRatio = 0.8f)),
    HOLD("hold", Easing.Hold);

    companion object {
        fun fromId(id: String): MotionStyle? = entries.firstOrNull { it.id == id }

        /** Finds the preset equal to [easing], or null for custom curves. */
        fun matching(easing: Easing): MotionStyle? = entries.firstOrNull { it.easing == easing }
    }
}

/** Evaluates easing in a numerically safe way: NaN and infinities never escape. */
fun Easing.safeTransform(t: Float): Float {
    val v = transform(t)
    return if (v.isNaN() || v.isInfinite()) (if (t >= 1f) 1f else 0f) else v
}
