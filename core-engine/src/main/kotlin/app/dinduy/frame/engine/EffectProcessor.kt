package app.dinduy.frame.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import app.dinduy.frame.model.EffectKind
import app.dinduy.frame.model.ResolvedEffect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Applies the simple one-parameter effects. Amount meanings:
 * BRIGHTNESS, CONTRAST, SATURATION: -1..1 (0 = unchanged); HUE: degrees; BLUR: radius in canvas px;
 * VIGNETTE and GRAYSCALE: 0..1; OPACITY_BOOST: -1..0 fades the layer (handled as an alpha multiplier).
 */
class EffectProcessor(private val pool: BitmapPool) {

    fun isActive(e: ResolvedEffect): Boolean = when (e.kind) {
        EffectKind.BLUR -> e.amount >= 0.5f
        EffectKind.HUE -> abs(e.amount) >= 0.5f
        EffectKind.OPACITY_BOOST -> false
        else -> abs(e.amount) >= 0.002f
    }

    fun hasVisualEffects(effects: List<ResolvedEffect>) = effects.any { isActive(it) }

    /** True kalau semua efek aktif hanya berupa matriks warna (tanpa blur / vignette), jadi bisa digambar lewat satu saveLayer murah. */
    fun isColorOnly(effects: List<ResolvedEffect>) =
        effects.none { isActive(it) && (it.kind == EffectKind.BLUR || it.kind == EffectKind.VIGNETTE) }

    /** Filter warna gabungan dari semua efek warna aktif (null kalau tidak ada). */
    fun colorFilterOf(effects: List<ResolvedEffect>): ColorMatrixColorFilter? = colorFilter(effects)

    /** Alpha multiplier contributed by OPACITY_BOOST effects. */
    fun alphaFactor(effects: List<ResolvedEffect>): Float {
        var f = 1f
        for (e in effects) if (e.kind == EffectKind.OPACITY_BOOST) f *= (1f + e.amount).coerceIn(0f, 1f)
        return f
    }

    /**
     * Applies effects to [src] and returns the result. May return a different pooled bitmap; the
     * caller must release the returned one (the input is released here when replaced).
     */
    fun apply(src: Bitmap, effects: List<ResolvedEffect>, deviceScale: Float): Bitmap {
        var bmp = src
        val filter = colorFilter(effects)
        if (filter != null) {
            val out = pool.obtain(bmp.width, bmp.height)
            Canvas(out).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = filter })
            pool.release(bmp)
            bmp = out
        }
        val blur = effects.filter { it.kind == EffectKind.BLUR && isActive(it) }.sumOf { it.amount.toDouble() }.toFloat()
        if (blur > 0f) BoxBlur.blur(bmp, max(1, (blur * deviceScale).toInt()))
        val vignette = effects.filter { it.kind == EffectKind.VIGNETTE && isActive(it) }.maxOfOrNull { abs(it.amount) } ?: 0f
        if (vignette > 0f) drawVignette(bmp, vignette.coerceIn(0f, 1f))
        return bmp
    }

    private fun drawVignette(bmp: Bitmap, amount: Float) {
        val cx = bmp.width / 2f
        val cy = bmp.height / 2f
        val r = max(1f, kotlin.math.hypot(cx, cy))
        val edge = ((amount * 255).toInt() shl 24)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, r, intArrayOf(0x00000000, 0x00000000, edge), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        }
        Canvas(bmp).drawRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), paint)
    }

    private fun colorFilter(effects: List<ResolvedEffect>): ColorMatrixColorFilter? {
        val m = ColorMatrix()
        var any = false
        for (e in effects) {
            if (!isActive(e)) continue
            when (e.kind) {
                EffectKind.BRIGHTNESS -> {
                    val t = e.amount.coerceIn(-1f, 1f) * 255f
                    m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, t, 0f, 1f, 0f, 0f, t, 0f, 0f, 1f, 0f, t, 0f, 0f, 0f, 1f, 0f)))
                    any = true
                }
                EffectKind.CONTRAST -> {
                    val s = (1f + e.amount).coerceIn(0f, 2f)
                    val t = (1f - s) * 128f
                    m.postConcat(ColorMatrix(floatArrayOf(s, 0f, 0f, 0f, t, 0f, s, 0f, 0f, t, 0f, 0f, s, 0f, t, 0f, 0f, 0f, 1f, 0f)))
                    any = true
                }
                EffectKind.SATURATION -> {
                    m.postConcat(ColorMatrix().apply { setSaturation((1f + e.amount).coerceIn(0f, 2f)) })
                    any = true
                }
                EffectKind.GRAYSCALE -> {
                    m.postConcat(ColorMatrix().apply { setSaturation(1f - e.amount.coerceIn(0f, 1f)) })
                    any = true
                }
                EffectKind.HUE -> {
                    m.postConcat(hueMatrix(e.amount))
                    any = true
                }
                else -> if (e.kind.isFilter) {
                    m.postConcat(FilterPresets.matrix(e.kind, e.amount))
                    any = true
                }
            }
        }
        return if (any) ColorMatrixColorFilter(m) else null
    }

    private fun hueMatrix(deg: Float): ColorMatrix {
        val a = Math.toRadians(deg.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val lr = 0.213f
        val lg = 0.715f
        val lb = 0.072f
        return ColorMatrix(
            floatArrayOf(
                lr + c * (1 - lr) + s * (-lr), lg + c * (-lg) + s * (-lg), lb + c * (-lb) + s * (1 - lb), 0f, 0f,
                lr + c * (-lr) + s * 0.143f, lg + c * (1 - lg) + s * 0.140f, lb + c * (-lb) + s * (-0.283f), 0f, 0f,
                lr + c * (-lr) + s * (-(1 - lr)), lg + c * (-lg) + s * lg, lb + c * (1 - lb) + s * lb, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
}

/** Separable box blur on premultiplied pixels (two passes approximate a Gaussian). */
object BoxBlur {
    fun blur(bmp: Bitmap, radius: Int, passes: Int = 2) {
        if (radius <= 0) return
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a != 255) {
                px[i] = (a shl 24) or ((((c shr 16) and 255) * a / 255) shl 16) or ((((c shr 8) and 255) * a / 255) shl 8) or ((c and 255) * a / 255)
            }
        }
        val n = max(w, h)
        val pa = IntArray(n + 1)
        val pr = IntArray(n + 1)
        val pg = IntArray(n + 1)
        val pb = IntArray(n + 1)
        val out = IntArray(n)
        repeat(passes) {
            for (y in 0 until h) line(px, y * w, 1, w, radius, pa, pr, pg, pb, out)
            for (x in 0 until w) line(px, x, w, h, radius, pa, pr, pg, pb, out)
        }
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a != 255 && a != 0) {
                px[i] = (a shl 24) or (min(255, ((c shr 16) and 255) * 255 / a) shl 16) or (min(255, ((c shr 8) and 255) * 255 / a) shl 8) or min(255, (c and 255) * 255 / a)
            } else if (a == 0) px[i] = 0
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun line(px: IntArray, start: Int, step: Int, n: Int, r: Int, pa: IntArray, pr: IntArray, pg: IntArray, pb: IntArray, out: IntArray) {
        for (i in 0 until n) {
            val c = px[start + i * step]
            pa[i + 1] = pa[i] + (c ushr 24)
            pr[i + 1] = pr[i] + ((c shr 16) and 255)
            pg[i + 1] = pg[i] + ((c shr 8) and 255)
            pb[i + 1] = pb[i] + (c and 255)
        }
        for (i in 0 until n) {
            val lo = max(0, i - r)
            val hi = min(n - 1, i + r)
            val cnt = hi - lo + 1
            val a = (pa[hi + 1] - pa[lo]) / cnt
            val rr = (pr[hi + 1] - pr[lo]) / cnt
            val g = (pg[hi + 1] - pg[lo]) / cnt
            val b = (pb[hi + 1] - pb[lo]) / cnt
            out[i] = (a shl 24) or (rr shl 16) or (g shl 8) or b
        }
        for (i in 0 until n) px[start + i * step] = out[i]
    }
}
