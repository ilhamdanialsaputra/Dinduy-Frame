package app.dinduy.frame.model

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Geometry of a layer. [position] is where the [anchor] lands on the canvas (canvas pixels, origin top-left).
 * [anchor] is a fraction of the layer box (0.5, 0.5 = center). [scale] 1 = 100 percent.
 * Rotation and skew are degrees. [crop] insets are fractions of the layer box.
 */
@Serializable
data class Transform(
    val position: AnimatedProperty<Vec2> = constant(Vec2.ZERO),
    val anchor: AnimatedProperty<Vec2> = constant(Vec2.CENTER),
    val scale: AnimatedProperty<Vec2> = constant(Vec2.ONE),
    val rotation: AnimatedProperty<Float> = constant(0f),
    val skew: AnimatedProperty<Vec2> = constant(Vec2.ZERO),
    val opacity: AnimatedProperty<Float> = constant(1f),
    val crop: AnimatedProperty<Insets> = constant(Insets.NONE),
    val flipH: Boolean = false,
    val flipV: Boolean = false,
) {
    fun mapProperties(t: PropertyTransform) = copy(
        position = t.apply(position, Vec2Space),
        anchor = t.apply(anchor, Vec2Space),
        scale = t.apply(scale, Vec2Space),
        rotation = t.apply(rotation, FloatSpace),
        skew = t.apply(skew, Vec2Space),
        opacity = t.apply(opacity, FloatSpace),
        crop = t.apply(crop, InsetsSpace),
    )
}

/**
 * Speed and time behavior of a media layer. Source window length is [SourceRange.lengthUs].
 * [freezeAtUs] (source time) shows a single frame for the whole layer.
 */
@Serializable
data class TimeRemap(
    val speed: Float = 1f,
    val reverse: Boolean = false,
    val loop: Boolean = false,
    val freezeAtUs: TimeUs? = null,
    /** Start offset (source time) inside the loop; set when a looping layer is split so playback stays seamless. */
    val phaseUs: TimeUs = 0L,
) {
    val isIdentity: Boolean get() = speed == 1f && !reverse && !loop && freezeAtUs == null && phaseUs == 0L
}

/** The trimmed part of the source media that a layer plays. For non-media layers it is 0..duration. */
@Serializable
data class SourceRange(val inUs: TimeUs = 0L, val outUs: TimeUs = 0L) {
    val lengthUs: TimeUs get() = (outUs - inUs).coerceAtLeast(0L)
}

/**
 * One item on the timeline. Order in the project list does not matter for z-order: [track] does
 * (higher track = drawn on top). Layers on the same track must not overlap in time.
 */
@Serializable
data class Layer(
    val name: String,
    val content: LayerContent,
    /** Intrinsic box size in canvas pixels before [transform] is applied. */
    val size: Vec2,
    val durationUs: TimeUs,
    val id: String = newId(),
    val track: Int = 0,
    val startUs: TimeUs = 0L,
    val source: SourceRange = SourceRange(0L, durationUs),
    val timeRemap: TimeRemap = TimeRemap(),
    val transform: Transform = Transform(),
    val blendMode: BlendMode = BlendMode.NORMAL,
    val effects: List<EffectInstance> = emptyList(),
    val parentId: String? = null,
    val locked: Boolean = false,
    val hidden: Boolean = false,
    val solo: Boolean = false,
    /** Transisi saat layer muncul / menghilang (opsional). Diletakkan paling akhir supaya pemanggil posisional lama tetap valid. */
    val transitionIn: TransitionSpec? = null,
    val transitionOut: TransitionSpec? = null,
) {
    val endUs: TimeUs get() = startUs + durationUs

    fun isActiveAt(projectTimeUs: TimeUs): Boolean = projectTimeUs >= startUs && projectTimeUs < endUs

    /** Layer-local time for [projectTimeUs]. */
    fun localTime(projectTimeUs: TimeUs): TimeUs = projectTimeUs - startUs

    /**
     * Source media time for the layer-local time [localUs], applying speed, reverse, loop and freeze.
     * Always returns a time inside the source window.
     */
    fun sourceTimeAt(localUs: TimeUs): TimeUs {
        timeRemap.freezeAtUs?.let { return it.coerceIn(source.inUs, maxOf(source.inUs, source.outUs)) }
        val window = source.lengthUs
        if (window <= 0L) return source.inUs
        val speed = timeRemap.speed.coerceIn(MIN_SPEED, MAX_SPEED).toDouble()
        var s = (localUs.coerceAtLeast(0L) * speed).toLong()
        s = if (timeRemap.loop) (s + timeRemap.phaseUs) % window else s.coerceIn(0L, window)
        // Stay strictly inside the window so a decoder never seeks past the last frame.
        val lastFrameGuard = if (s >= window) window - 1 else s
        return if (timeRemap.reverse) source.outUs - lastFrameGuard else source.inUs + lastFrameGuard
    }

    /** Timeline duration that exactly plays the source window once at the current speed. */
    fun naturalDurationUs(): TimeUs {
        val speed = timeRemap.speed.coerceIn(MIN_SPEED, MAX_SPEED).toDouble()
        return (source.lengthUs / speed).toLong().coerceAtLeast(MIN_LAYER_US)
    }

    /** Maps every animatable property of this layer (not of its group children). */
    fun mapProperties(t: PropertyTransform): Layer = copy(
        transform = transform.mapProperties(t),
        content = content.mapProperties(t),
        effects = effects.map { it.copy(amount = t.apply(it.amount, FloatSpace)) },
    )

    /** All keyframe times (layer-local) of this layer's own properties, sorted and unique. */
    fun keyframeTimes(): List<TimeUs> {
        val times = sortedSetOf<TimeUs>()
        mapProperties(object : PropertyTransform {
            override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> {
                property.keyframes.forEach { times += it.timeUs }
                return property
            }
        })
        return times.toList()
    }

    /** True if any own property has keyframes. */
    fun hasKeyframes(): Boolean = keyframeTimes().isNotEmpty()

    /** True if the two layers' time ranges overlap. */
    fun overlaps(other: Layer): Boolean = startUs < other.endUs && other.startUs < endUs

    companion object {
        const val MIN_LAYER_US: TimeUs = 33_000L
        const val MIN_SPEED = 0.05f
        const val MAX_SPEED = 20f

        /** Epsilon-aware check used by snapping code. */
        fun nearlyEqual(a: TimeUs, b: TimeUs, toleranceUs: TimeUs = 500L): Boolean = abs(a - b) <= toleranceUs
    }
}
