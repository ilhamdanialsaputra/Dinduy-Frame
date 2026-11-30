package app.dinduy.frame.model

/** Fill with all animation evaluated at a single instant. */
sealed interface ResolvedFill {
    data object None : ResolvedFill
    data class Solid(val color: ArgbColor) : ResolvedFill
    data class Gradient(val gradient: GradientValue) : ResolvedFill
}

data class ResolvedStroke(
    val fill: ResolvedFill,
    val width: Float,
    val cap: StrokeCapStyle,
    val join: StrokeJoinStyle,
    val dashLength: Float,
    val dashGap: Float,
    val miterLimit: Float,
)

data class ResolvedShadow(val color: ArgbColor, val offset: Vec2, val blur: Float)

data class ResolvedTextBackground(val color: ArgbColor, val padding: Float, val cornerRadius: Float)

data class ResolvedText(
    val spec: TextSpec,
    val fontSize: Float,
    val letterSpacing: Float,
    val lineHeight: Float,
    val fill: ResolvedFill,
    val outline: ResolvedStroke?,
    val shadow: ResolvedShadow?,
    val background: ResolvedTextBackground?,
)

data class ResolvedShape(
    val spec: ShapeSpec,
    val cornerRadius: Float,
    val innerRatio: Float,
    val fill: ResolvedFill,
    val stroke: ResolvedStroke?,
)

fun FillSpec.resolve(localUs: TimeUs): ResolvedFill = when (this) {
    FillSpec.None -> ResolvedFill.None
    is FillSpec.Solid -> ResolvedFill.Solid(color.at(localUs))
    is FillSpec.Gradient -> ResolvedFill.Gradient(gradient.at(localUs))
}

fun StrokeSpec.resolve(localUs: TimeUs) = ResolvedStroke(
    fill = fill.resolve(localUs),
    width = width.at(localUs).coerceAtLeast(0f),
    cap = cap,
    join = join,
    dashLength = dashLength.coerceAtLeast(0f),
    dashGap = dashGap.coerceAtLeast(0f),
    miterLimit = miterLimit.coerceAtLeast(1f),
)

fun TextSpec.resolve(localUs: TimeUs) = ResolvedText(
    spec = this,
    fontSize = fontSize.at(localUs).coerceIn(1f, 2000f),
    letterSpacing = letterSpacing.at(localUs),
    lineHeight = lineHeight.at(localUs).coerceIn(0.5f, 4f),
    fill = fill.resolve(localUs),
    outline = outline?.resolve(localUs),
    shadow = shadow?.let { ResolvedShadow(it.color.at(localUs), it.offset.at(localUs), it.blur.at(localUs).coerceAtLeast(0f)) },
    background = background?.let { ResolvedTextBackground(it.color.at(localUs), it.padding, it.cornerRadius) },
)

fun ShapeSpec.resolve(localUs: TimeUs) = ResolvedShape(
    spec = this,
    cornerRadius = cornerRadius.at(localUs).coerceAtLeast(0f),
    innerRatio = innerRatio.at(localUs).coerceIn(0.05f, 0.95f),
    fill = fill.resolve(localUs),
    stroke = stroke?.resolve(localUs),
)
