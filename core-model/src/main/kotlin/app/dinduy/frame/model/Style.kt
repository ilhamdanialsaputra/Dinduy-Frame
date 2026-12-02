package app.dinduy.frame.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Visits every [AnimatedProperty] of a model object. This is the single extension point for
 * operations that must touch all animatable values (split, trim, time scaling, keyframe collection).
 */
interface PropertyTransform {
    fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T>
}

@Serializable
enum class StrokeCapStyle { BUTT, ROUND, SQUARE }

@Serializable
enum class StrokeJoinStyle { MITER, ROUND, BEVEL }

/** What fills a shape or text glyphs. */
@Serializable
sealed interface FillSpec {
    @Serializable
    @SerialName("none")
    data object None : FillSpec

    @Serializable
    @SerialName("solid")
    data class Solid(val color: AnimatedProperty<ArgbColor>) : FillSpec

    @Serializable
    @SerialName("gradient")
    data class Gradient(val gradient: AnimatedProperty<GradientValue>) : FillSpec

    fun mapProperties(t: PropertyTransform): FillSpec = when (this) {
        None -> this
        is Solid -> Solid(t.apply(color, ColorSpace))
        is Gradient -> Gradient(t.apply(gradient, GradientSpace))
    }

    companion object {
        fun solid(color: ArgbColor): FillSpec = Solid(constant(color))
    }
}

/** Outline settings. [dashLength] 0 means a solid line. */
@Serializable
data class StrokeSpec(
    val fill: FillSpec = FillSpec.solid(ArgbColor.BLACK),
    val width: AnimatedProperty<Float> = constant(4f),
    val cap: StrokeCapStyle = StrokeCapStyle.ROUND,
    val join: StrokeJoinStyle = StrokeJoinStyle.ROUND,
    val dashLength: Float = 0f,
    val dashGap: Float = 0f,
    val miterLimit: Float = 4f,
) {
    fun mapProperties(t: PropertyTransform) = copy(fill = fill.mapProperties(t), width = t.apply(width, FloatSpace))
}

@Serializable
data class ShadowSpec(
    val color: AnimatedProperty<ArgbColor> = constant(ArgbColor.of(140, 0, 0, 0)),
    val offset: AnimatedProperty<Vec2> = constant(Vec2(0f, 6f)),
    val blur: AnimatedProperty<Float> = constant(12f),
) {
    fun mapProperties(t: PropertyTransform) = ShadowSpec(
        t.apply(color, ColorSpace), t.apply(offset, Vec2Space), t.apply(blur, FloatSpace),
    )
}

@Serializable
data class TextBackgroundSpec(
    val color: AnimatedProperty<ArgbColor> = constant(ArgbColor.of(200, 0, 0, 0)),
    val padding: Float = 16f,
    val cornerRadius: Float = 16f,
) {
    fun mapProperties(t: PropertyTransform) = copy(color = t.apply(color, ColorSpace))
}

@Serializable
enum class TextAlignment { START, CENTER, END, JUSTIFY }

/** Where a font comes from. */
@Serializable
sealed interface FontRef {
    /** A font shipped inside the app assets, identified by a stable id. */
    @Serializable
    @SerialName("bundled")
    data class Bundled(val id: String) : FontRef

    /** A system family such as "sans-serif", "serif", "monospace". */
    @Serializable
    @SerialName("system")
    data class System(val family: String) : FontRef

    /** A font file the user picked from the device. [uri] is persisted via a copy in project storage. */
    @Serializable
    @SerialName("file")
    data class File(val uri: String, val displayName: String) : FontRef
}

@Serializable
data class TextSpec(
    val text: String = "",
    val font: FontRef = FontRef.Bundled("google_sans_flex"),
    val fontSize: AnimatedProperty<Float> = constant(96f),
    val bold: Boolean = false,
    val italic: Boolean = false,
    val alignment: TextAlignment = TextAlignment.CENTER,
    val letterSpacing: AnimatedProperty<Float> = constant(0f),
    val lineHeight: AnimatedProperty<Float> = constant(1.15f),
    val fill: FillSpec = FillSpec.solid(ArgbColor.WHITE),
    val outline: StrokeSpec? = null,
    val shadow: ShadowSpec? = null,
    val background: TextBackgroundSpec? = null,
) {
    fun mapProperties(t: PropertyTransform) = copy(
        fontSize = t.apply(fontSize, FloatSpace),
        letterSpacing = t.apply(letterSpacing, FloatSpace),
        lineHeight = t.apply(lineHeight, FloatSpace),
        fill = fill.mapProperties(t),
        outline = outline?.mapProperties(t),
        shadow = shadow?.mapProperties(t),
        background = background?.mapProperties(t),
    )
}

@Serializable
enum class ShapeKind { RECTANGLE, ROUNDED_RECTANGLE, CIRCLE, TRIANGLE, STAR, POLYGON, LINE, ARROW }

@Serializable
data class ShapeSpec(
    val shape: ShapeKind = ShapeKind.RECTANGLE,
    /** Corner radius in layer pixels (rounded rectangle). */
    val cornerRadius: AnimatedProperty<Float> = constant(48f),
    /** Number of points for STAR and sides for POLYGON. */
    val points: Int = 5,
    /** Inner radius as a fraction of the outer radius (STAR). */
    val innerRatio: AnimatedProperty<Float> = constant(0.5f),
    val fill: FillSpec = FillSpec.solid(ArgbColor.WHITE),
    val stroke: StrokeSpec? = null,
) {
    fun mapProperties(t: PropertyTransform) = copy(
        cornerRadius = t.apply(cornerRadius, FloatSpace),
        innerRatio = t.apply(innerRatio, FloatSpace),
        fill = fill.mapProperties(t),
        stroke = stroke?.mapProperties(t),
    )
}

@Serializable
enum class BlendMode {
    NORMAL, DARKEN, MULTIPLY, COLOR_BURN, LIGHTEN, SCREEN, COLOR_DODGE, ADD,
    OVERLAY, SOFT_LIGHT, HARD_LIGHT, DIFFERENCE, EXCLUSION, HUE, SATURATION, COLOR, LUMINOSITY
}

@Serializable
enum class EffectKind {
    BRIGHTNESS, CONTRAST, SATURATION, HUE, BLUR, VIGNETTE, GRAYSCALE, OPACITY_BOOST,

    // Filter preset ala CapCut. [EffectInstance.amount] = intensitas 0..1 (0 = asli, 1 = penuh). Matriks warnanya ada di core-engine (FilterPresets).
    FILTER_VIVID, FILTER_CINEMA, FILTER_WARM, FILTER_COOL, FILTER_FADED, FILTER_NOIR,
    FILTER_SEPIA, FILTER_SUNSET, FILTER_MINT, FILTER_RETRO, FILTER_DREAM, FILTER_PUNCH;

    /** True untuk filter preset (bukan efek satu-parameter biasa). */
    val isFilter: Boolean get() = name.startsWith("FILTER_")
}

/** A simple one-parameter effect. [amount] meaning depends on [kind] (documented in the effect catalog). */
@Serializable
data class EffectInstance(
    val kind: EffectKind,
    val amount: AnimatedProperty<Float>,
    val id: String = newId(),
    val enabled: Boolean = true,
)
