package app.dinduy.frame.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star

/** Expressive shape vocabulary. All shapes are centered at the origin and fit in -1..1. */
object FrameShapes {
    val Circle: RoundedPolygon by lazy { RoundedPolygon.circle(numVertices = 8) }
    val Squircle: RoundedPolygon by lazy { RoundedPolygon.rectangle(width = 1.7f, height = 1.7f, rounding = CornerRounding(0.5f, 0.5f)) }
    val Pill: RoundedPolygon by lazy { RoundedPolygon.rectangle(width = 2f, height = 1.2f, rounding = CornerRounding(0.6f)) }
    val Diamond: RoundedPolygon by lazy { RoundedPolygon(numVertices = 4, rounding = CornerRounding(0.2f)) }
    val Triangle: RoundedPolygon by lazy { RoundedPolygon(numVertices = 3, rounding = CornerRounding(0.25f)) }
    val Cookie: RoundedPolygon by lazy { RoundedPolygon.star(numVerticesPerRadius = 9, innerRadius = 0.8f, rounding = CornerRounding(0.5f)) }
    val Flower: RoundedPolygon by lazy { RoundedPolygon.star(numVerticesPerRadius = 6, innerRadius = 0.62f, rounding = CornerRounding(0.5f)) }
    val Clover: RoundedPolygon by lazy { RoundedPolygon.star(numVerticesPerRadius = 4, innerRadius = 0.55f, rounding = CornerRounding(0.6f)) }
    val Burst: RoundedPolygon by lazy { RoundedPolygon.star(numVerticesPerRadius = 12, innerRadius = 0.78f, rounding = CornerRounding(0.3f)) }

    /** Shapes cycled by loading indicators. */
    val LoadingCycle: List<RoundedPolygon> by lazy { listOf(Cookie, Flower, Clover, Burst, Squircle, Diamond) }
}

/** A [Shape] that morphs between two polygons at [progress] (0 = start, 1 = end). */
class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val cubics = morph.asCubics(progress.coerceIn(0f, 1f))
        if (cubics.isNotEmpty()) {
            path.moveTo(cubics.first().anchor0X, cubics.first().anchor0Y)
            for (c in cubics) path.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
            path.close()
        }
        val m = Matrix()
        m.translate(size.width / 2f, size.height / 2f)
        m.scale(size.width / 2f, size.height / 2f)
        path.transform(m)
        return Outline.Generic(path)
    }
}

/** Remembers a [Morph] between two shapes. */
@Composable
fun rememberMorph(from: RoundedPolygon, to: RoundedPolygon): Morph = remember(from, to) { Morph(from, to) }

/**
 * Shape that springs between [from] and [to] depending on [toEnd]. The animation is physics based
 * so interrupting it (a quick second tap) never snaps.
 */
@Composable
fun animatedMorphShape(from: RoundedPolygon, to: RoundedPolygon, toEnd: Boolean): Shape {
    val morph = rememberMorph(from, to)
    val progress = remember { Animatable(if (toEnd) 1f else 0f) }
    LaunchedEffect(toEnd) { progress.animateTo(if (toEnd) 1f else 0f, FrameMotion.spatialFast()) }
    return MorphShape(morph, progress.value)
}

/** A colored box clipped to a shape that morphs with [toEnd]. */
@Composable
fun MorphBox(
    from: RoundedPolygon,
    to: RoundedPolygon,
    toEnd: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    val shape = animatedMorphShape(from, to, toEnd)
    Box(modifier.clip(shape).background(color), contentAlignment = Alignment.Center) { content() }
}

/** A static [Shape] for [polygon], for clipping decorative elements. */
@Composable
fun rememberPolygonShape(polygon: RoundedPolygon): Shape = remember(polygon) { MorphShape(Morph(polygon, polygon), 0f) }
