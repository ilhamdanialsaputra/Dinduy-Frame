package app.dinduy.frame.engine

import android.graphics.ColorMatrix
import app.dinduy.frame.model.EffectKind

/**
 * Filter preset ala CapCut, murni ColorMatrix (jalan di Skia, tanpa GL dan hampir gratis).
 * Konsepnya sama dengan filter bawaan GPUImage: satu matriks 4x5 per "look", dicampur dengan matriks identitas
 * sesuai intensitas supaya slider 0..1 terasa halus.
 */
object FilterPresets {
    private val IDENTITY = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun isFilter(kind: EffectKind): Boolean = kind.isFilter

    /** Matriks 4x5 (20 angka) untuk [kind] pada [intensity] 0..1. */
    fun matrix(kind: EffectKind, intensity: Float): ColorMatrix {
        val a = intensity.coerceIn(0f, 1f)
        val full = preset(kind).array
        val out = FloatArray(20)
        for (i in 0 until 20) out[i] = IDENTITY[i] * (1f - a) + full[i] * a
        return ColorMatrix(out)
    }

    private fun sat(s: Float) = ColorMatrix().apply { setSaturation(s) }

    private fun contrast(c: Float): ColorMatrix {
        val t = (1f - c) * 128f
        return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
    }

    private fun gain(r: Float, g: Float, b: Float) =
        ColorMatrix(floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f))

    private fun offset(r: Float, g: Float, b: Float) =
        ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, r, 0f, 1f, 0f, 0f, g, 0f, 0f, 1f, 0f, b, 0f, 0f, 0f, 1f, 0f))

    private fun chain(vararg steps: ColorMatrix): ColorMatrix {
        val m = ColorMatrix()
        for (s in steps) m.postConcat(s)
        return m
    }

    private fun preset(kind: EffectKind): ColorMatrix = when (kind) {
        EffectKind.FILTER_VIVID -> chain(sat(1.45f), contrast(1.10f))
        EffectKind.FILTER_CINEMA -> chain(contrast(1.18f), sat(0.88f), gain(1.06f, 1.0f, 0.94f), offset(0f, 0f, 6f))
        EffectKind.FILTER_WARM -> chain(gain(1.10f, 1.02f, 0.88f), sat(1.08f))
        EffectKind.FILTER_COOL -> chain(gain(0.90f, 1.0f, 1.12f), sat(1.05f))
        EffectKind.FILTER_FADED -> chain(contrast(0.82f), offset(18f, 18f, 18f), sat(0.82f))
        EffectKind.FILTER_NOIR -> chain(sat(0f), contrast(1.35f), offset(-8f, -8f, -8f))
        EffectKind.FILTER_SEPIA -> ColorMatrix(
            floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        EffectKind.FILTER_SUNSET -> chain(gain(1.12f, 0.96f, 0.84f), offset(10f, 0f, 0f), sat(1.2f), contrast(1.05f))
        EffectKind.FILTER_MINT -> chain(gain(0.92f, 1.06f, 1.02f), sat(1.1f), offset(6f, 6f, 6f))
        EffectKind.FILTER_RETRO -> chain(sat(0.75f), contrast(0.95f), gain(1.05f, 1.0f, 0.85f), offset(14f, 14f, 14f))
        EffectKind.FILTER_DREAM -> chain(contrast(0.9f), offset(14f, 14f, 14f), sat(1.15f), gain(1.04f, 0.98f, 1.06f))
        EffectKind.FILTER_PUNCH -> chain(contrast(1.28f), sat(1.25f))
        else -> ColorMatrix()
    }
}
