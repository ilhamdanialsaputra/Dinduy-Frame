package app.dinduy.frame.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 2D affine transform: x' = a*x + c*y + tx, y' = b*x + d*y + ty.
 * Pure Kotlin so preview, export and unit tests all use identical math.
 */
data class Affine(
    val a: Float = 1f,
    val b: Float = 0f,
    val c: Float = 0f,
    val d: Float = 1f,
    val tx: Float = 0f,
    val ty: Float = 0f,
) {
    /** Returns this applied after [o] (matrix product this * o). */
    operator fun times(o: Affine) = Affine(
        a = a * o.a + c * o.b,
        b = b * o.a + d * o.b,
        c = a * o.c + c * o.d,
        d = b * o.c + d * o.d,
        tx = a * o.tx + c * o.ty + tx,
        ty = b * o.tx + d * o.ty + ty,
    )

    fun map(x: Float, y: Float) = Vec2(a * x + c * y + tx, b * x + d * y + ty)

    fun map(v: Vec2) = map(v.x, v.y)

    val determinant: Float get() = a * d - b * c

    /** Inverse, or null if the matrix is (nearly) singular. */
    fun inverse(): Affine? {
        val det = determinant
        if (abs(det) < 1e-9f) return null
        val ia = d / det
        val ib = -b / det
        val ic = -c / det
        val id = a / det
        return Affine(ia, ib, ic, id, -(ia * tx + ic * ty), -(ib * tx + id * ty))
    }

    /** Rotation angle of the x axis in degrees (valid when there is no skew). */
    val rotationDeg: Float get() = (kotlin.math.atan2(b, a) * 180.0 / PI).toFloat()

    companion object {
        val IDENTITY = Affine()

        fun translate(x: Float, y: Float) = Affine(tx = x, ty = y)

        fun scale(sx: Float, sy: Float) = Affine(a = sx, d = sy)

        fun rotate(deg: Float): Affine {
            val r = deg * PI / 180.0
            val cs = cos(r).toFloat()
            val sn = sin(r).toFloat()
            return Affine(cs, sn, -sn, cs, 0f, 0f)
        }

        /** Skew angles in degrees, clamped to +-80 so the matrix never degenerates. */
        fun skew(degX: Float, degY: Float): Affine {
            val kx = tan(degX.coerceIn(-80f, 80f) * PI / 180.0).toFloat()
            val ky = tan(degY.coerceIn(-80f, 80f) * PI / 180.0).toFloat()
            return Affine(a = 1f, b = ky, c = kx, d = 1f)
        }
    }
}
