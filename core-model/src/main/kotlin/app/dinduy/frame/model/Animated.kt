package app.dinduy.frame.model

import kotlinx.serialization.Serializable

/**
 * A value at a layer-local time. [easing] shapes the segment that STARTS at this keyframe
 * (from this keyframe to the next one).
 */
@Serializable
data class Keyframe<T>(
    val timeUs: TimeUs,
    val value: T,
    val easing: Easing = MotionStyle.SMOOTH.easing,
    val id: String = newId(),
)

/**
 * The single animation primitive used for EVERY animatable property.
 * With no keyframes the property is constant ([base]). Keyframe times are LAYER-LOCAL (0 = layer start),
 * so moving or duplicating a layer never disturbs its animation.
 * Invariant: [keyframes] are sorted by time with unique times; use [normalized] after bulk edits.
 */
@Serializable
data class AnimatedProperty<T>(
    val base: T,
    val keyframes: List<Keyframe<T>> = emptyList(),
) {
    val isAnimated: Boolean get() = keyframes.isNotEmpty()

    /** Value at [timeUs], interpolating with [space]. */
    fun valueAt(timeUs: TimeUs, space: ValueSpace<T>): T {
        val ks = keyframes
        if (ks.isEmpty()) return base
        if (timeUs <= ks.first().timeUs) return ks.first().value
        if (timeUs >= ks.last().timeUs) return ks.last().value
        var lo = 0
        var hi = ks.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (ks[mid].timeUs <= timeUs) lo = mid else hi = mid
        }
        val a = ks[lo]
        val b = ks[hi]
        val span = (b.timeUs - a.timeUs).toFloat()
        val t = if (span <= 0f) 1f else (timeUs - a.timeUs) / span
        val eased = a.easing.safeTransform(t)
        return space.lerp(a.value, b.value, eased)
    }

    /** The Motion point within [KEY_TOLERANCE_US] of [timeUs] (about half a frame), if any: "the playhead is on a point". */
    fun keyframeNear(timeUs: TimeUs): Keyframe<T>? = keyframes.minByOrNull { kotlin.math.abs(it.timeUs - timeUs) }
        ?.takeIf { kotlin.math.abs(it.timeUs - timeUs) <= KEY_TOLERANCE_US }

    /** Keyframe exactly at [timeUs], if any. */
    fun keyframeAt(timeUs: TimeUs): Keyframe<T>? = keyframes.firstOrNull { it.timeUs == timeUs }

    /** Inserts or replaces a keyframe at [timeUs]. An existing keyframe keeps its id and easing. */
    fun withKeyframe(timeUs: TimeUs, value: T, easing: Easing? = null): AnimatedProperty<T> {
        val existing = keyframeAt(timeUs)
        val kf = if (existing != null) existing.copy(value = value, easing = easing ?: existing.easing)
        else Keyframe(timeUs, value, easing ?: MotionStyle.SMOOTH.easing)
        val list = keyframes.filter { it.timeUs != timeUs } + kf
        return copy(keyframes = list.sortedBy { it.timeUs })
    }

    /**
     * Applies a user edit at [timeUs]. Motion points are NEVER created implicitly:
     * - no Motion points: the constant [base] changes;
     * - the playhead is exactly on a Motion point: that point's value changes;
     * - the property is animated but the playhead is between points: nothing changes (the user adds a point with the + button first).
     * [forceKey] is kept for source compatibility and writes a point only when explicitly true.
     */
    fun editedAt(timeUs: TimeUs, value: T, forceKey: Boolean = false): AnimatedProperty<T> = when {
        forceKey -> withKeyframe(timeUs, value)
        !isAnimated -> copy(base = value)
        else -> keyframeNear(timeUs)?.let { withKeyframe(it.timeUs, value) } ?: this
    }

    /** True when an edit at [timeUs] would be ignored because the property is animated and has no point there. */
    fun isLockedAt(timeUs: TimeUs): Boolean = isAnimated && keyframeNear(timeUs) == null

    fun withoutKeyframe(id: String): AnimatedProperty<T> = copy(keyframes = keyframes.filter { it.id != id })

    fun withoutKeyframes(ids: Set<String>): AnimatedProperty<T> = copy(keyframes = keyframes.filter { it.id !in ids })

    /** Removes all animation, baking [value] into the constant. */
    fun flattened(value: T): AnimatedProperty<T> = AnimatedProperty(value)

    fun withEasing(id: String, easing: Easing): AnimatedProperty<T> =
        copy(keyframes = keyframes.map { if (it.id == id) it.copy(easing = easing) else it })

    /** Moves keyframe [id] to [newTimeUs], replacing any other keyframe already there. */
    fun movedKeyframe(id: String, newTimeUs: TimeUs): AnimatedProperty<T> {
        val moving = keyframes.firstOrNull { it.id == id } ?: return this
        val others = keyframes.filter { it.id != id && it.timeUs != newTimeUs }
        return copy(keyframes = (others + moving.copy(timeUs = newTimeUs)).sortedBy { it.timeUs })
    }

    /** Shifts every keyframe by [deltaUs] (used when trimming the start of a layer). */
    fun shifted(deltaUs: TimeUs): AnimatedProperty<T> =
        if (deltaUs == 0L || keyframes.isEmpty()) this
        else copy(keyframes = keyframes.map { it.copy(timeUs = it.timeUs + deltaUs) })

    /** Scales keyframe times (used by speed changes): newTime = time * factor. */
    fun timeScaled(factor: Double): AnimatedProperty<T> =
        if (keyframes.isEmpty() || factor == 1.0) this
        else copy(keyframes = keyframes.map { it.copy(timeUs = (it.timeUs * factor).toLong()) }).normalized()

    /** Sorts by time and drops duplicate times (the later entry wins). */
    fun normalized(): AnimatedProperty<T> {
        if (keyframes.size < 2) return this
        val byTime = LinkedHashMap<TimeUs, Keyframe<T>>()
        for (k in keyframes.sortedBy { it.timeUs }) byTime[k.timeUs] = k
        val out = byTime.values.toList()
        return if (out == keyframes) this else copy(keyframes = out)
    }

    /** Applies [f] to every value (base and keyframes), e.g. to convert units. */
    fun mapValues(f: (T) -> T): AnimatedProperty<T> =
        AnimatedProperty(f(base), keyframes.map { it.copy(value = f(it.value)) })

    /**
     * Splits at layer-local [timeUs] for a layer split. Returns (left, right); right is re-based so its
     * time 0 equals the split point. Boundary keyframes keep the value continuous across the cut.
     */
    fun splitAt(timeUs: TimeUs, space: ValueSpace<T>): Pair<AnimatedProperty<T>, AnimatedProperty<T>> {
        if (keyframes.isEmpty()) return this to this
        val v = valueAt(timeUs, space)
        val leftKs = keyframes.filter { it.timeUs < timeUs }
        val rightKs = keyframes.filter { it.timeUs > timeUs }
        val atSplit = keyframeAt(timeUs)
        val boundaryEasing = atSplit?.easing ?: segmentEasingAt(timeUs)
        val left = if (leftKs.isEmpty() && atSplit == null) {
            copy(keyframes = listOf(Keyframe(timeUs, v, boundaryEasing)))
        } else {
            copy(keyframes = (leftKs + Keyframe(timeUs, v, Easing.Linear)).sortedBy { it.timeUs })
        }
        val rightBoundary = Keyframe(0L, v, boundaryEasing)
        val right = copy(
            base = v,
            keyframes = listOf(rightBoundary) + rightKs.map { it.copy(timeUs = it.timeUs - timeUs, id = newId()) },
        )
        return left to right
    }

    private fun segmentEasingAt(timeUs: TimeUs): Easing {
        val prev = keyframes.lastOrNull { it.timeUs < timeUs }
        return prev?.easing ?: Easing.Linear
    }
}

/** Convenience: value at [timeUs] using the registered [ValueSpace] of [T]. */
inline fun <reified T> AnimatedProperty<T>.at(timeUs: TimeUs): T = valueAt(timeUs, spaceOf<T>())

/** Creates a constant property. */
fun <T> constant(value: T): AnimatedProperty<T> = AnimatedProperty(value)

/** How close the playhead must be to a Motion point to count as being on it (half a frame at 30 fps). */
const val KEY_TOLERANCE_US: Long = 17_000L
