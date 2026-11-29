package app.dinduy.frame.engine

import android.graphics.Path
import android.graphics.RectF
import app.dinduy.frame.model.ResolvedShape
import app.dinduy.frame.model.ShapeKind
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Builds Android paths for the shape layer kinds inside a (0,0,w,h) box. */
object ShapePaths {
    /** LINE and ARROW are open paths that are only stroked. */
    fun isOpen(kind: ShapeKind) = kind == ShapeKind.LINE || kind == ShapeKind.ARROW

    fun build(shape: ResolvedShape, w: Float, h: Float): Path {
        val p = Path()
        when (shape.spec.shape) {
            ShapeKind.RECTANGLE -> p.addRect(0f, 0f, w, h, Path.Direction.CW)
            ShapeKind.ROUNDED_RECTANGLE -> {
                val r = min(shape.cornerRadius, min(w, h) / 2f)
                p.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW)
            }
            ShapeKind.CIRCLE -> p.addOval(RectF(0f, 0f, w, h), Path.Direction.CW)
            ShapeKind.TRIANGLE -> {
                p.moveTo(w / 2f, 0f); p.lineTo(w, h); p.lineTo(0f, h); p.close()
            }
            ShapeKind.STAR -> star(p, w, h, shape.spec.points.coerceIn(3, 24), shape.innerRatio)
            ShapeKind.POLYGON -> polygon(p, w, h, shape.spec.points.coerceIn(3, 24))
            ShapeKind.LINE -> { p.moveTo(0f, h / 2f); p.lineTo(w, h / 2f) }
            ShapeKind.ARROW -> {
                val head = min(h, w * 0.35f).coerceAtLeast(1f)
                val y = h / 2f
                p.moveTo(0f, y); p.lineTo(w, y)
                p.moveTo(w - head, y - head / 2f); p.lineTo(w, y); p.lineTo(w - head, y + head / 2f)
            }
        }
        return p
    }

    private fun star(p: Path, w: Float, h: Float, points: Int, inner: Float) {
        val cx = w / 2f
        val cy = h / 2f
        val steps = points * 2
        for (i in 0 until steps) {
            val ang = -Math.PI / 2 + Math.PI * i / points
            val k = if (i % 2 == 0) 1f else inner
            val x = cx + (w / 2f) * k * cos(ang).toFloat()
            val y = cy + (h / 2f) * k * sin(ang).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }

    private fun polygon(p: Path, w: Float, h: Float, sides: Int) {
        val cx = w / 2f
        val cy = h / 2f
        for (i in 0 until sides) {
            val ang = -Math.PI / 2 + 2 * Math.PI * i / sides
            val x = cx + (w / 2f) * cos(ang).toFloat()
            val y = cy + (h / 2f) * sin(ang).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
    }
}
