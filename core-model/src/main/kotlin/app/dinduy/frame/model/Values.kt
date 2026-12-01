package app.dinduy.frame.model

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/** Linear interpolation helper. */
fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** 2D vector, used for position, scale, anchor and skew. */
@Serializable
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)

    companion object {
        val ZERO = Vec2(0f, 0f)
        val ONE = Vec2(1f, 1f)
        val CENTER = Vec2(0.5f, 0.5f)
    }
}

/** Crop insets as fractions (0..1) of the layer content size. */
@Serializable
data class Insets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    /** Returns a copy with every edge clamped so the visible area never collapses to nothing. */
    fun sanitized(): Insets {
        val l = left.coerceIn(0f, 0.98f)
        val t = top.coerceIn(0f, 0.98f)
        val r = right.coerceIn(0f, 0.98f - l)
        val b = bottom.coerceIn(0f, 0.98f - t)
        return Insets(l, t, r, b)
    }

    val isEmpty: Boolean get() = left == 0f && top == 0f && right == 0f && bottom == 0f

    companion object {
        val NONE = Insets()
    }
}

/** Packed ARGB color (same layout as android.graphics.Color). */
@Serializable
data class ArgbColor(val argb: Int) {
    val alpha: Int get() = (argb ushr 24) and 0xFF
    val red: Int get() = (argb ushr 16) and 0xFF
    val green: Int get() = (argb ushr 8) and 0xFF
    val blue: Int get() = argb and 0xFF

    fun withAlpha(a: Int): ArgbColor = ArgbColor((a.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF))

    companion object {
        val WHITE = ArgbColor(0xFFFFFFFF.toInt())
        val BLACK = ArgbColor(0xFF000000.toInt())
        val TRANSPARENT = ArgbColor(0)
        fun of(a: Int, r: Int, g: Int, b: Int) = ArgbColor(
            (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        )
    }
}

@Serializable
enum class GradientKind { LINEAR, RADIAL, SWEEP }

@Serializable
data class GradientStop(val position: Float, val color: ArgbColor)

/**
 * Gradient value. Geometry is normalized to the layer box: [center] and [radius] are fractions,
 * [angleDeg] is the direction of a linear gradient (0 = left to right).
 */
@Serializable
data class GradientValue(
    val kind: GradientKind = GradientKind.LINEAR,
    val stops: List<GradientStop>,
    val angleDeg: Float = 0f,
    val center: Vec2 = Vec2.CENTER,
    val radius: Float = 0.5f,
) {
    init {
        require(stops.size >= 2) { "A gradient needs at least two stops" }
    }

    /** Color of the gradient at [p] in 0..1. */
    fun colorAt(p: Float): ArgbColor {
        val sorted = stops.sortedBy { it.position }
        if (p <= sorted.first().position) return sorted.first().color
        if (p >= sorted.last().position) return sorted.last().color
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (p >= a.position && p <= b.position) {
                val span = b.position - a.position
                val t = if (span <= 0f) 0f else (p - a.position) / span
                return ColorSpace.lerp(a.color, b.color, t)
            }
        }
        return sorted.last().color
    }

    companion object {
        fun simple(from: ArgbColor, to: ArgbColor, kind: GradientKind = GradientKind.LINEAR) =
            GradientValue(kind, listOf(GradientStop(0f, from), GradientStop(1f, to)))
    }
}

/** Describes how values of type [T] are interpolated. */
interface ValueSpace<T> {
    fun lerp(a: T, b: T, t: Float): T
}

object FloatSpace : ValueSpace<Float> {
    override fun lerp(a: Float, b: Float, t: Float) = lerpFloat(a, b, t)
}

object Vec2Space : ValueSpace<Vec2> {
    override fun lerp(a: Vec2, b: Vec2, t: Float) = Vec2(lerpFloat(a.x, b.x, t), lerpFloat(a.y, b.y, t))
}

object InsetsSpace : ValueSpace<Insets> {
    override fun lerp(a: Insets, b: Insets, t: Float) = Insets(
        lerpFloat(a.left, b.left, t), lerpFloat(a.top, b.top, t),
        lerpFloat(a.right, b.right, t), lerpFloat(a.bottom, b.bottom, t),
    )
}

object ColorSpace : ValueSpace<ArgbColor> {
    override fun lerp(a: ArgbColor, b: ArgbColor, t: Float): ArgbColor {
        fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
        return ArgbColor.of(ch(a.alpha, b.alpha), ch(a.red, b.red), ch(a.green, b.green), ch(a.blue, b.blue))
    }
}

object GradientSpace : ValueSpace<GradientValue> {
    override fun lerp(a: GradientValue, b: GradientValue, t: Float): GradientValue {
        val n = maxOf(a.stops.size, b.stops.size)
        val sa = resample(a, n)
        val sb = resample(b, n)
        val stops = List(n) { i ->
            GradientStop(
                lerpFloat(sa[i].position, sb[i].position, t),
                ColorSpace.lerp(sa[i].color, sb[i].color, t),
            )
        }
        return GradientValue(
            kind = if (t < 0.5f) a.kind else b.kind,
            stops = stops,
            angleDeg = lerpFloat(a.angleDeg, b.angleDeg, t),
            center = Vec2Space.lerp(a.center, b.center, t),
            radius = lerpFloat(a.radius, b.radius, t),
        )
    }

    /** Returns exactly [n] stops: the original stops if the count already matches, otherwise evenly sampled ones. */
    private fun resample(g: GradientValue, n: Int): List<GradientStop> {
        if (g.stops.size == n) return g.stops.sortedBy { it.position }
        return List(n) { i ->
            val p = if (n == 1) 0f else i / (n - 1).toFloat()
            GradientStop(p, g.colorAt(p))
        }
    }
}

/** Resolves the [ValueSpace] for a value type. Add new value types in [spaceFor]. */
@Suppress("UNCHECKED_CAST")
inline fun <reified T> spaceOf(): ValueSpace<T> = spaceFor(T::class) as ValueSpace<T>

/** Non-inline lookup used by [spaceOf]. */
fun spaceFor(type: KClass<*>): ValueSpace<*> = when (type) {
    Float::class -> FloatSpace
    Vec2::class -> Vec2Space
    Insets::class -> InsetsSpace
    ArgbColor::class -> ColorSpace
    GradientValue::class -> GradientSpace
    else -> throw IllegalArgumentException("No ValueSpace registered for $type")
}
