package app.dinduy.frame.engine

import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import app.dinduy.frame.model.GradientKind
import app.dinduy.frame.model.GradientValue
import app.dinduy.frame.model.ResolvedFill
import app.dinduy.frame.model.ResolvedStroke
import app.dinduy.frame.model.StrokeCapStyle
import app.dinduy.frame.model.StrokeJoinStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Turns resolved model fills and strokes into Android paints for a (0,0,w,h) box. */
object PaintFactory {
    /** Returns a fill paint, or null when nothing should be drawn. */
    fun fill(fill: ResolvedFill, w: Float, h: Float): Paint? = when (fill) {
        ResolvedFill.None -> null
        is ResolvedFill.Solid -> Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = fill.color.argb }
        is ResolvedFill.Gradient -> Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; shader = shader(fill.gradient, w, h) }
    }

    /** Returns a stroke paint, or null when the stroke is invisible. */
    fun stroke(stroke: ResolvedStroke?, w: Float, h: Float): Paint? {
        if (stroke == null || stroke.width <= 0f || stroke.fill == ResolvedFill.None) return null
        val p = fill(stroke.fill, w, h) ?: return null
        p.style = Paint.Style.STROKE
        p.strokeWidth = stroke.width
        p.strokeMiter = stroke.miterLimit
        p.strokeCap = when (stroke.cap) {
            StrokeCapStyle.BUTT -> Paint.Cap.BUTT
            StrokeCapStyle.ROUND -> Paint.Cap.ROUND
            StrokeCapStyle.SQUARE -> Paint.Cap.SQUARE
        }
        p.strokeJoin = when (stroke.join) {
            StrokeJoinStyle.MITER -> Paint.Join.MITER
            StrokeJoinStyle.ROUND -> Paint.Join.ROUND
            StrokeJoinStyle.BEVEL -> Paint.Join.BEVEL
        }
        if (stroke.dashLength > 0f) {
            val gap = if (stroke.dashGap > 0f) stroke.dashGap else stroke.dashLength
            p.pathEffect = DashPathEffect(floatArrayOf(stroke.dashLength, gap), 0f)
        }
        return p
    }

    fun shader(g: GradientValue, w: Float, h: Float): Shader {
        val stops = g.stops.sortedBy { it.position }
        val colors = IntArray(stops.size) { stops[it].color.argb }
        val pos = FloatArray(stops.size) { stops[it].position.coerceIn(0f, 1f) }
        val cx = g.center.x * w
        val cy = g.center.y * h
        return when (g.kind) {
            GradientKind.LINEAR -> {
                val a = Math.toRadians(g.angleDeg.toDouble())
                val dx = cos(a).toFloat()
                val dy = sin(a).toFloat()
                val half = (abs(w * dx) + abs(h * dy)) / 2f
                val mx = w / 2f
                val my = h / 2f
                LinearGradient(mx - dx * half, my - dy * half, mx + dx * half, my + dy * half, colors, pos, Shader.TileMode.CLAMP)
            }
            GradientKind.RADIAL -> RadialGradient(cx, cy, max(1f, g.radius * max(w, h)), colors, pos, Shader.TileMode.CLAMP)
            GradientKind.SWEEP -> SweepGradient(cx, cy, colors, pos)
        }
    }
}
