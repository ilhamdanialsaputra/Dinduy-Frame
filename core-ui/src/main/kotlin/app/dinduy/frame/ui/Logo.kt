package app.dinduy.frame.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Brand colors shared by the launcher icon, splash, logo and notification art. */
object FrameBrand {
    val Deep = Color(0xFF3B2A8C)
    val Violet = Color(0xFF6750A4)
    val Coral = Color(0xFFFF6B57)
    val Amber = Color(0xFFFFC83D)
    val Frame = Color(0xFFFFFFFF)
}

/**
 * The Dinduy Frame mark: four viewfinder corners (the frame), a play triangle (the motion) and a diamond (the Motion point),
 * drawn on a 108 x 108 grid whose content sits inside the 66-unit adaptive-icon safe zone.
 */
fun DrawScope.drawFrameMark(frameColor: Color, playColor: Color, diamondColor: Color) {
    val u = size.minDimension / 108f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val stroke = Stroke(5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun bracket(cx: Float, cy: Float, dx: Float, dy: Float): Path = Path().apply {
        // An L-shaped corner at (cx, cy) opening towards (dx, dy) (each +1 or -1).
        moveTo(cx * u, (cy + dy * 14f) * u)
        lineTo(cx * u, (cy + dy * 4f) * u)
        quadraticTo(cx * u, cy * u, (cx + dx * 4f) * u, cy * u)
        lineTo((cx + dx * 14f) * u, cy * u)
    }
    drawPath(bracket(24f, 24f, 1f, 1f), frameColor, style = stroke)
    drawPath(bracket(84f, 24f, -1f, 1f), frameColor, style = stroke)
    drawPath(bracket(84f, 84f, -1f, -1f), frameColor, style = stroke)
    drawPath(bracket(24f, 84f, 1f, -1f), frameColor, style = stroke)
    val play = Path().apply { moveTo(p(52f, 41f).x, p(52f, 41f).y); lineTo(p(52f, 67f).x, p(52f, 67f).y); lineTo(p(74f, 54f).x, p(74f, 54f).y); close() }
    drawPath(play, playColor)
    drawPath(play, playColor, style = Stroke(6f * u, join = StrokeJoin.Round, cap = StrokeCap.Round))
    val d = Path().apply { moveTo(p(39f, 46.5f).x, p(39f, 46.5f).y); lineTo(p(46.5f, 54f).x, p(46.5f, 54f).y); lineTo(p(39f, 61.5f).x, p(39f, 61.5f).y); lineTo(p(31.5f, 54f).x, p(31.5f, 54f).y); close() }
    drawPath(d, diamondColor)
    drawPath(d, diamondColor, style = Stroke(2.5f * u, join = StrokeJoin.Round))
}

/** The logo on its rounded gradient tile, used on the project list, onboarding and About. */
@Composable
fun FrameLogo(modifier: Modifier = Modifier, size: Dp = 96.dp, description: String? = null) {
    Canvas(modifier.size(size).semantics { if (description != null) contentDescription = description }) {
        val corner = this.size.minDimension * 0.24f
        drawRoundRect(Brush.linearGradient(listOf(FrameBrand.Violet, FrameBrand.Deep), Offset.Zero, Offset(this.size.width, this.size.height)), size = this.size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner))
        scale(1.18f) { drawFrameMark(FrameBrand.Frame, FrameBrand.Coral, FrameBrand.Amber) }
    }
}
